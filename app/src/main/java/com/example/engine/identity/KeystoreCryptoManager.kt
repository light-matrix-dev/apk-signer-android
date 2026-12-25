package com.example.engine.identity

import android.util.Base64
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.SigningIdentity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Arrays
import java.util.Date
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class UnlockedKeyMaterial(
    val privateKey: PrivateKey,
    val certificateChain: List<X509Certificate>
)

@Serializable
data class EncryptedBackupEnvelope(
    val format: String = "LIGHT_SIGN_ENCRYPTED_BACKUP",
    val version: Int = 1,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = 210_000,
    val cipher: String = "AES/GCM/NoPadding",
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String
)

@Serializable
private data class BackupInnerPayload(
    val displayName: String,
    val keystoreFormat: String,
    val keyAlias: String,
    val subjectDn: String,
    val sha256Fingerprint: String,
    val createdAtMillis: Long,
    val pkcs12Base64: String
)

class KeystoreCryptoManager(
    private val identitiesDir: File
) {
    private val bcProvider = BouncyCastleProvider()
    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        identitiesDir.mkdirs()
    }

    fun createIdentity(
        displayName: String,
        subjectDn: String,
        keyAlias: String,
        password: CharArray,
        validityYears: Int,
        algorithmOption: KeyAlgorithmOption = KeyAlgorithmOption.RSA_2048
    ): SigningIdentity {
        require(displayName.isNotBlank()) { "Identity name is required." }
        require(keyAlias.isNotBlank()) { "Key alias is required." }
        require(password.size >= 6) { "Password must be at least 6 characters." }
        require(validityYears in 1..100) { "Validity must be between 1 and 100 years." }

        val normalizedAlias = keyAlias.trim()
        val id = UUID.randomUUID().toString()
        val keystoreFileName = "$id.p12"
        val keystoreFile = File(identitiesDir, keystoreFileName)

        try {
            val keyPairGenerator = KeyPairGenerator.getInstance(algorithmOption.algorithm)
            if (algorithmOption.algorithm == "EC") {
                keyPairGenerator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
            } else {
                keyPairGenerator.initialize(algorithmOption.keySizeBits, secureRandom)
            }
            val keyPair = keyPairGenerator.generateKeyPair()

            val nowMillis = System.currentTimeMillis()
            val notBefore = Date(nowMillis - 60_000L) // 1 min clock-skew cushion
            val notAfter = Date(nowMillis + validityYears.toLong() * 365L * 24L * 60L * 60L * 1000L)
            val serialNumber = BigInteger(128, secureRandom).abs().max(BigInteger.ONE)

            val x500Name = X500Name(subjectDn.trim())
            val certBuilder = JcaX509v3CertificateBuilder(
                x500Name,
                serialNumber,
                notBefore,
                notAfter,
                x500Name,
                keyPair.public
            )

            val extUtils = JcaX509ExtensionUtils()
            certBuilder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
            certBuilder.addExtension(
                Extension.keyUsage,
                true,
                KeyUsage(KeyUsage.digitalSignature)
            )
            certBuilder.addExtension(
                Extension.subjectKeyIdentifier,
                false,
                extUtils.createSubjectKeyIdentifier(keyPair.public)
            )

            val contentSigner = JcaContentSignerBuilder(algorithmOption.sigAlg)
                .setProvider(bcProvider)
                .build(keyPair.private)

            val holder = certBuilder.build(contentSigner)
            val certificate = JcaX509CertificateConverter()
                .setProvider(bcProvider)
                .getCertificate(holder)

            certificate.verify(keyPair.public)

            val keyStore = KeyStore.getInstance("PKCS12")
            keyStore.load(null, null)
            keyStore.setKeyEntry(
                normalizedAlias,
                keyPair.private,
                password,
                arrayOf(certificate)
            )

            keystoreFile.outputStream().use { out ->
                keyStore.store(out, password)
            }

            val details = CertificateFingerprintUtil.toCertificateDetails(certificate)
            val certBase64 = Base64.encodeToString(certificate.encoded, Base64.NO_WRAP)

            return SigningIdentity(
                id = id,
                displayName = displayName.trim(),
                keystoreFormat = "PKCS12",
                keyAlias = normalizedAlias,
                subjectDn = details.subjectDn,
                validFromMillis = details.validFromMillis,
                validUntilMillis = details.validUntilMillis,
                sha256Fingerprint = details.sha256Fingerprint,
                sha1Fingerprint = details.sha1Fingerprint,
                publicKeyAlgorithm = details.publicKeyAlgorithm,
                keySizeBits = details.keySizeBits,
                createdAtMillis = nowMillis,
                keystoreFileName = keystoreFileName,
                publicCertDerBase64 = certBase64
            )
        } catch (e: Exception) {
            keystoreFile.delete()
            throw IllegalStateException("Failed to create signing identity: ${e.message}", e)
        }
    }

    fun unlockKeyMaterial(
        identity: SigningIdentity,
        password: CharArray
    ): UnlockedKeyMaterial {
        val keystoreFile = resolveKeystoreFile(identity.keystoreFileName)
        require(keystoreFile.exists()) { "Keystore file not found on device." }

        val keyStore = KeyStore.getInstance(identity.keystoreFormat)
        keystoreFile.inputStream().use { input ->
            keyStore.load(input, password)
        }

        val aliasToUse = resolveAlias(keyStore, identity.keyAlias)
            ?: throw IllegalStateException("Key alias '${identity.keyAlias}' not found in keystore.")

        val key = keyStore.getKey(aliasToUse, password) as? PrivateKey
            ?: throw IllegalStateException("Invalid password or missing private key for alias '$aliasToUse'.")

        val chain = keyStore.getCertificateChain(aliasToUse)
            ?.mapNotNull { it as? X509Certificate }
            ?: listOfNotNull(keyStore.getCertificate(aliasToUse) as? X509Certificate)

        require(chain.isNotEmpty()) { "Certificate chain is empty for alias '$aliasToUse'." }
        return UnlockedKeyMaterial(privateKey = key, certificateChain = chain)
    }

    fun exportEncryptedBackup(
        identity: SigningIdentity,
        identityPassword: CharArray,
        backupPassword: CharArray
    ): ByteArray {
        require(backupPassword.size >= 6) { "Backup password must be at least 6 characters." }

        // Verify identity password by actually unlocking private key & cert chain
        val unlocked = unlockKeyMaterial(identity, identityPassword)

        // Re-pack into a clean PKCS12 protected by the confirmed backup password
        val portableP12Bytes = ByteArrayOutputStream().use { baos ->
            val exportStore = KeyStore.getInstance("PKCS12")
            exportStore.load(null, null)
            exportStore.setKeyEntry(
                identity.keyAlias,
                unlocked.privateKey,
                backupPassword,
                unlocked.certificateChain.toTypedArray()
            )
            exportStore.store(baos, backupPassword)
            baos.toByteArray()
        }

        val inner = BackupInnerPayload(
            displayName = identity.displayName,
            keystoreFormat = "PKCS12",
            keyAlias = identity.keyAlias,
            subjectDn = identity.subjectDn,
            sha256Fingerprint = identity.sha256Fingerprint,
            createdAtMillis = identity.createdAtMillis,
            pkcs12Base64 = Base64.encodeToString(portableP12Bytes, Base64.NO_WRAP)
        )
        val plaintext = json.encodeToString(inner).toByteArray(StandardCharsets.UTF_8)

        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val iterations = 210_000
        val aesKey = deriveAesKey(backupPassword, salt, iterations)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(BACKUP_AAD)
        val ciphertext = cipher.doFinal(plaintext)

        Arrays.fill(plaintext, 0.toByte())
        Arrays.fill(portableP12Bytes, 0.toByte())

        val envelope = EncryptedBackupEnvelope(
            iterations = iterations,
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        )
        return json.encodeToString(envelope).toByteArray(StandardCharsets.UTF_8)
    }

    fun restoreFromBackupOrKeystore(
        rawBytes: ByteArray,
        password: CharArray,
        overrideDisplayName: String? = null,
        preferredAlias: String? = null
    ): SigningIdentity {
        require(rawBytes.isNotEmpty()) { "Selected backup/keystore file is empty." }
        require(password.isNotEmpty()) { "Password is required to decrypt and restore." }

        val asText = rawBytes.toString(StandardCharsets.UTF_8).trimStart()
        return if (asText.startsWith("{") && asText.contains("LIGHT_SIGN_ENCRYPTED_BACKUP")) {
            restoreFromEncryptedBackup(asText, password, overrideDisplayName)
        } else {
            importRawKeystore(rawBytes, password, overrideDisplayName, preferredAlias)
        }
    }

    private fun restoreFromEncryptedBackup(
        envelopeJson: String,
        password: CharArray,
        overrideDisplayName: String?
    ): SigningIdentity {
        val envelope = try {
            json.decodeFromString<EncryptedBackupEnvelope>(envelopeJson)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid LIGHT SIGN backup format: ${e.message}", e)
        }

        val salt = Base64.decode(envelope.saltBase64, Base64.NO_WRAP)
        val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)

        val aesKey = deriveAesKey(password, salt, envelope.iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(BACKUP_AAD)

        val plaintext = try {
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw IllegalStateException("Wrong backup password or corrupted/tampered backup file.", e)
        }

        val payload = json.decodeFromString<BackupInnerPayload>(
            plaintext.toString(StandardCharsets.UTF_8)
        )
        Arrays.fill(plaintext, 0.toByte())

        val p12Bytes = Base64.decode(payload.pkcs12Base64, Base64.NO_WRAP)
        val restored = importRawKeystore(
            rawBytes = p12Bytes,
            password = password,
            overrideDisplayName = overrideDisplayName?.takeIf { it.isNotBlank() } ?: payload.displayName,
            preferredAlias = payload.keyAlias
        )
        Arrays.fill(p12Bytes, 0.toByte())

        if (!restored.sha256Fingerprint.equals(payload.sha256Fingerprint, ignoreCase = true)) {
            deleteKeystoreFile(restored.keystoreFileName)
            throw IllegalStateException("Restored certificate fingerprint does not match backup metadata.")
        }
        return restored
    }

    private fun importRawKeystore(
        rawBytes: ByteArray,
        password: CharArray,
        overrideDisplayName: String?,
        preferredAlias: String?
    ): SigningIdentity {
        val (loadedStore, formatUsed) = loadPkcs12OrJks(rawBytes, password)
        val alias = resolveAlias(loadedStore, preferredAlias)
            ?: throw IllegalStateException("No private key entry found in keystore.")

        val privateKey = loadedStore.getKey(alias, password) as? PrivateKey
            ?: throw IllegalStateException("Could not unlock private key for alias '$alias'. Verify password.")

        val chain = loadedStore.getCertificateChain(alias)
            ?.mapNotNull { it as? X509Certificate }
            ?: listOfNotNull(loadedStore.getCertificate(alias) as? X509Certificate)

        require(chain.isNotEmpty()) { "Keystore entry '$alias' contains no X.509 certificate." }
        val leafCert = chain.first()

        // Normalize into portable PKCS12 stored locally
        val id = UUID.randomUUID().toString()
        val fileName = "$id.p12"
        val destFile = File(identitiesDir, fileName)

        val normalizedStore = KeyStore.getInstance("PKCS12")
        normalizedStore.load(null, null)
        normalizedStore.setKeyEntry(alias, privateKey, password, chain.toTypedArray())
        destFile.outputStream().use { out ->
            normalizedStore.store(out, password)
        }

        val details = CertificateFingerprintUtil.toCertificateDetails(leafCert)
        val certBase64 = Base64.encodeToString(leafCert.encoded, Base64.NO_WRAP)

        return SigningIdentity(
            id = id,
            displayName = overrideDisplayName?.takeIf { it.isNotBlank() } ?: alias,
            keystoreFormat = if (formatUsed == "PKCS12") "PKCS12" else "PKCS12 (from $formatUsed)",
            keyAlias = alias,
            subjectDn = details.subjectDn,
            validFromMillis = details.validFromMillis,
            validUntilMillis = details.validUntilMillis,
            sha256Fingerprint = details.sha256Fingerprint,
            sha1Fingerprint = details.sha1Fingerprint,
            publicKeyAlgorithm = details.publicKeyAlgorithm,
            keySizeBits = details.keySizeBits,
            createdAtMillis = System.currentTimeMillis(),
            keystoreFileName = fileName,
            publicCertDerBase64 = certBase64
        )
    }

    private fun loadPkcs12OrJks(rawBytes: ByteArray, password: CharArray): Pair<KeyStore, String> {
        val candidates = listOf("PKCS12", "BKS", "JKS")
        var lastError: Exception? = null
        for (type in candidates) {
            try {
                val ks = KeyStore.getInstance(type)
                ByteArrayInputStream(rawBytes).use { input ->
                    ks.load(input, password)
                }
                if (ks.aliases().hasMoreElements()) {
                    return ks to type
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            "Unable to open keystore/backup with the provided password (${lastError?.message ?: "unsupported format"})."
        )
    }

    private fun resolveAlias(keyStore: KeyStore, preferredAlias: String?): String? {
        if (!preferredAlias.isNullOrBlank() && keyStore.containsAlias(preferredAlias) && keyStore.isKeyEntry(preferredAlias)) {
            return preferredAlias
        }
        val aliases = keyStore.aliases()
        while (aliases.hasMoreElements()) {
            val candidate = aliases.nextElement()
            if (keyStore.isKeyEntry(candidate)) {
                return candidate
            }
        }
        return null
    }

    fun decodePublicCertificate(publicCertDerBase64: String): X509Certificate? {
        return runCatching {
            val bytes = Base64.decode(publicCertDerBase64, Base64.NO_WRAP)
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(bytes)) as? X509Certificate
        }.getOrNull()
    }

    fun deleteKeystoreFile(keystoreFileName: String) {
        val file = resolveKeystoreFile(keystoreFileName)
        if (file.exists()) {
            file.delete()
        }
    }

    private fun resolveKeystoreFile(keystoreFileName: String): File {
        val candidate = File(identitiesDir, keystoreFileName).canonicalFile
        val base = identitiesDir.canonicalFile
        require(candidate.path.startsWith(base.path + File.separator)) {
            "Invalid keystore file path."
        }
        return candidate
    }

    private fun deriveAesKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }

    companion object {
        private val BACKUP_AAD = "LIGHTSIGN_BACKUP_V1".toByteArray(StandardCharsets.UTF_8)
    }
}
