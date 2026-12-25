package com.example.engine.identity

import com.example.domain.model.CertificateDetails
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey

object CertificateFingerprintUtil {

    fun sha256Fingerprint(cert: X509Certificate): String =
        digestHex(cert.encoded, "SHA-256")

    fun sha1Fingerprint(cert: X509Certificate): String =
        digestHex(cert.encoded, "SHA-1")

    fun digestHex(bytes: ByteArray, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    fun sha256RawHex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256FileHex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun toCertificateDetails(cert: X509Certificate): CertificateDetails {
        val keyBits = when (val pub = cert.publicKey) {
            is RSAPublicKey -> pub.modulus.bitLength()
            is ECPublicKey -> pub.params?.order?.bitLength() ?: 256
            else -> 0
        }
        return CertificateDetails(
            subjectDn = cert.subjectX500Principal.name,
            issuerDn = cert.issuerX500Principal.name,
            serialNumberHex = cert.serialNumber.toString(16).uppercase(),
            validFromMillis = cert.notBefore.time,
            validUntilMillis = cert.notAfter.time,
            sha256Fingerprint = sha256Fingerprint(cert),
            sha1Fingerprint = sha1Fingerprint(cert),
            sigAlgName = cert.sigAlgName,
            publicKeyAlgorithm = cert.publicKey.algorithm,
            keySizeBits = keyBits,
            version = cert.version
        )
    }
}
