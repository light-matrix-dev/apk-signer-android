package com.example

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import android.net.Uri
import com.example.data.local.AppThemeMode
import com.example.di.LightSignContainer
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.OperationStatus
import com.example.engine.identity.CertificateFingerprintUtil
import com.example.ui.LightSignApp
import com.example.ui.theme.DarkVelvetPlumBg
import com.example.ui.theme.LightSignTheme
import com.example.ui.theme.LocalLightSignColors
import com.example.ui.theme.SoftPinkBg
import com.example.ui.viewmodel.SignApkViewModel
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class OfflineAndRobolectricCujTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `F1 confirm application declares zero INTERNET permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val permissions = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(
            "LIGHT SIGN must not declare INTERNET permission, found: $permissions",
            permissions.contains(android.Manifest.permission.INTERNET)
        )
        assertTrue(
            "LIGHT SIGN must declare REQUEST_INSTALL_PACKAGES for signed APK installation",
            permissions.contains(android.Manifest.permission.REQUEST_INSTALL_PACKAGES)
        )
    }

    @Test
    fun `regression SignApkViewModel signs APK without collecting identities StateFlow and recovers pending password`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = LightSignContainer(context)

        val identity = runBlocking {
            container.identityRepository.createIdentity(
                displayName = "Regression Signer",
                subjectDn = "CN=Regression Signer",
                keyAlias = "reg_signer",
                password = "SignPwd!2026".toCharArray(),
                validityYears = 25,
                algorithmOption = KeyAlgorithmOption.RSA_2048
            )
        }

        val inputApk = TestApkFactory.createUnsignedApk(
            targetFile = File(context.cacheDir, "reg_unsigned.apk"),
            packageName = "com.lightsign.regression",
            versionCode = 2,
            versionName = "2.0.0",
            minSdkVersion = 24
        )
        val originalHash = CertificateFingerprintUtil.sha256RawHex(inputApk.readBytes())
        val outputApk = File(context.cacheDir, "reg_signed.apk").apply { delete() }

        val viewModel = SignApkViewModel(
            safGateway = container.safGateway,
            workflowCoordinator = container.workflowCoordinator,
            identityRepository = container.identityRepository,
            preferencesRepository = container.preferencesRepository
        )

        // Intentionally DO NOT collect viewModel.identities (mirrors LightSignApp.kt bug condition)
        viewModel.importApk(Uri.fromFile(inputApk))
        waitForCondition {
            val s = viewModel.uiState.value
            s.status != OperationStatus.IMPORTING && s.status != OperationStatus.INSPECTING &&
                (s.importedApk != null || s.status == OperationStatus.FAILED)
        }
        val afterImport = viewModel.uiState.value
        assertEquals(
            "Import failed: status=${afterImport.status}, error=${afterImport.errorMessage}",
            OperationStatus.IDLE,
            afterImport.status
        )

        viewModel.selectIdentity(identity.id)
        // Simulate password stored before CreateDocument launches, then recreated Activity returns ""
        viewModel.preparePendingPassword("SignPwd!2026")
        viewModel.executeSigningToDestination(Uri.fromFile(outputApk), "")

        waitForCondition {
            viewModel.uiState.value.status == OperationStatus.SUCCESS ||
                viewModel.uiState.value.status == OperationStatus.FAILED
        }

        val state = viewModel.uiState.value
        assertEquals(
            "Expected SUCCESS, got ${state.status}: ${state.errorMessage}",
            OperationStatus.SUCCESS,
            state.status
        )
        assertTrue(state.signingResult?.signedSuccessfully == true)
        assertTrue(state.signingResult?.verifiedSuccessfully == true)
        assertTrue(state.signingResult?.outputFileExists == true)
        assertTrue((state.signingResult?.outputFileSizeBytes ?: 0L) > 0L)
        assertTrue(state.showResultDialog)
        assertEquals("reg_signer", state.signingResult?.signerAlias)
        assertEquals("Regression Signer", state.signingResult?.signerCommonName)
        assertTrue(outputApk.exists() && outputApk.length() > 0L)
        assertEquals(originalHash, CertificateFingerprintUtil.sha256RawHex(inputApk.readBytes()))

        val verified = container.signingEngine.verifyApk(outputApk, outputApk.name, minCheckedPlatformVersion = 24)
        assertTrue("Verified output failed: ${verified.errors}", verified.isVerified)
        assertEquals(identity.sha256Fingerprint, verified.certificates.first().sha256Fingerprint)
    }

    @Test
    fun `regression wrong password produces explicit failure dialog data and zero-byte output never reports success`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = LightSignContainer(context)

        val identity = runBlocking {
            container.identityRepository.createIdentity(
                displayName = "FailTest Signer",
                subjectDn = "CN=FailTest CN",
                keyAlias = "fail_signer",
                password = "CorrectPassword!".toCharArray(),
                validityYears = 25,
                algorithmOption = KeyAlgorithmOption.RSA_2048
            )
        }
        val inputApk = TestApkFactory.createUnsignedApk(
            targetFile = File(context.cacheDir, "fail_unsigned.apk"),
            packageName = "com.lightsign.failtest",
            versionCode = 1,
            versionName = "1.0.0",
            minSdkVersion = 24
        )
        val outputApk = File(context.cacheDir, "fail_signed.apk").apply { delete() }

        val viewModel = SignApkViewModel(
            safGateway = container.safGateway,
            workflowCoordinator = container.workflowCoordinator,
            identityRepository = container.identityRepository,
            preferencesRepository = container.preferencesRepository
        )
        viewModel.importApk(Uri.fromFile(inputApk))
        waitForCondition {
            val s = viewModel.uiState.value
            s.status != OperationStatus.IMPORTING && s.status != OperationStatus.INSPECTING &&
                (s.importedApk != null || s.status == OperationStatus.FAILED)
        }
        viewModel.selectIdentity(identity.id)
        viewModel.executeSigningToDestination(Uri.fromFile(outputApk), "WrongPassword!")
        waitForCondition {
            viewModel.uiState.value.status == OperationStatus.FAILED ||
                viewModel.uiState.value.status == OperationStatus.SUCCESS
        }

        val failedState = viewModel.uiState.value
        assertEquals(OperationStatus.FAILED, failedState.status)
        assertTrue(failedState.showResultDialog)
        val result = failedState.signingResult!!
        assertEquals(com.example.domain.model.SigningFailureStep.LOAD_KEYSTORE, result.failureStep)
        assertFalse(result.failureExceptionType.isNullOrBlank())
        assertFalse(result.failureDetail.isNullOrBlank())
        assertFalse(result.isCompleteSuccess)

        // Verify strict gate: even if signed+verified flags were true, missing/0-byte file must NOT report success
        val missingFileResult = com.example.domain.model.ApkSigningResult(
            signedSuccessfully = true,
            verifiedSuccessfully = true,
            outputFileExists = false,
            outputFileSizeBytes = 1024L
        )
        val zeroByteResult = com.example.domain.model.ApkSigningResult(
            signedSuccessfully = true,
            verifiedSuccessfully = true,
            outputFileExists = true,
            outputFileSizeBytes = 0L
        )
        assertFalse(missingFileResult.isCompleteSuccess)
        assertFalse(zeroByteResult.isCompleteSuccess)

        // Render SignApkScreen failure dialog directly and verify required texts & buttons
        composeRule.setContent {
            LightSignTheme {
                com.example.ui.screens.SignApkScreen(
                    uiState = failedState,
                    identities = listOf(identity),
                    onImportApk = {},
                    onSelectIdentity = {},
                    onUpdateSchemes = {},
                    suggestedOutputFileName = { "fail-signed.apk" },
                    onPrepareSigningPassword = {},
                    onCancelSigningPassword = {},
                    onExecuteSigning = { _, _ -> },
                    onDismissResultDialog = {},
                    onVerifySignedApk = {},
                    onNavigateCreateIdentity = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signing_result_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("❌ 签名失败").assertIsDisplayed()
        composeRule.onNodeWithText("加载PKCS12").assertIsDisplayed()
        composeRule.onNodeWithTag("signing_dialog_copy_error_button").assertIsDisplayed()
        composeRule.onNodeWithTag("signing_dialog_close_button").assertIsDisplayed()
    }

    @Test
    fun `UI success dialog displays file name, KB size, location, alias, CN and instant verify button`() {
        val successResult = com.example.domain.model.ApkSigningResult(
            signedSuccessfully = true,
            verifiedSuccessfully = true,
            outputFileName = "demo-signed.apk",
            outputDestinationLabel = "内部存储/Download/demo-signed.apk",
            outputFileExists = true,
            outputFileSizeBytes = 49_152L,
            signerAlias = "release_key",
            signerCommonName = "LightSign Studio",
            schemesApplied = listOf("v2", "v3")
        )
        assertTrue(successResult.isCompleteSuccess)

        composeRule.setContent {
            LightSignTheme {
                com.example.ui.screens.SignApkScreen(
                    uiState = com.example.ui.viewmodel.SignApkUiState(
                        status = OperationStatus.SUCCESS,
                        signingResult = successResult,
                        showResultDialog = true
                    ),
                    identities = emptyList(),
                    onImportApk = {},
                    onSelectIdentity = {},
                    onUpdateSchemes = {},
                    suggestedOutputFileName = { "demo-signed.apk" },
                    onPrepareSigningPassword = {},
                    onCancelSigningPassword = {},
                    onExecuteSigning = { _, _ -> },
                    onDismissResultDialog = {},
                    onVerifySignedApk = {},
                    onNavigateCreateIdentity = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signing_result_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("✅ 签名完成").assertIsDisplayed()
        composeRule.onNodeWithText("demo-signed.apk").assertIsDisplayed()
        composeRule.onNodeWithText("48.00 KB").assertIsDisplayed()
        composeRule.onNodeWithText("内部存储/Download/demo-signed.apk").assertIsDisplayed()
        composeRule.onNodeWithText("release_key").assertIsDisplayed()
        composeRule.onNodeWithText("LightSign Studio").assertIsDisplayed()
        composeRule.onNodeWithTag("signing_dialog_install_button").assertIsDisplayed()
        composeRule.onNodeWithTag("signing_dialog_verify_button").assertIsDisplayed()
        composeRule.onNodeWithTag("signing_dialog_close_button").assertIsDisplayed()
    }

    @Test
    fun `SettingsScreen renders dynamic package name, developer King_J_Elizabeth, links, and update check`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = LightSignContainer(context)

        composeRule.setContent {
            LightSignTheme {
                LightSignApp(container = container)
            }
        }
        composeRule.waitForIdle()

        // Navigate via top-right Settings gear icon
        composeRule.onNodeWithTag("topbar_settings_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("设置").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_brand_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_share_app_button").assertIsDisplayed()

        // Trigger update check dialog while the top brand card is visible
        composeRule.onNodeWithTag("settings_check_update_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("update_dialog_close_button"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("当前已是最新版本").assertIsDisplayed()
        composeRule.onNodeWithTag("update_dialog_close_button").performClick()

        composeRule.onNodeWithTag("settings_install_permission_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_clear_cache_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_telegram_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_github_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_changelog_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_package_name_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.packageName).assertIsDisplayed()
        composeRule.onNodeWithText("King.J.Elizabeth").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_copy_package_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_copy_diagnostics_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_privacy_license_row").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `ApkInstallerHelper never exposes file scheme and uses FileProvider content URI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleApk = TestApkFactory.createUnsignedApk(
            targetFile = File(context.cacheDir, "install_check.apk"),
            packageName = "com.lightsign.installcheck",
            versionCode = 1,
            versionName = "1.0.0",
            minSdkVersion = 24
        )
        val uriResult = com.example.util.ApkInstallerHelper.resolveInstallUri(context, sampleApk)
        assertTrue("Expected FileProvider URI, got error: ${uriResult.exceptionOrNull()}", uriResult.isSuccess)
        val uri = uriResult.getOrThrow()
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)
    }

    private fun waitForCondition(timeoutMillis: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(25)
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun `CUJ theme switcher switches between Light and Dark Rose modes and persists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = LightSignContainer(context)
        runBlocking {
            container.preferencesRepository.updateThemeMode(AppThemeMode.LIGHT)
        }

        var observedIsDark = false
        var observedBg = SoftPinkBg

        composeRule.setContent {
            val mode by container.preferencesRepository.themeMode.collectAsStateWithLifecycle(
                initialValue = AppThemeMode.LIGHT
            )
            LightSignTheme(themeMode = mode) {
                observedIsDark = LocalLightSignColors.current.isDark
                observedBg = MaterialTheme.colorScheme.background
                LightSignApp(container = container, themeMode = mode)
            }
        }
        composeRule.waitForIdle()
        assertFalse(observedIsDark)
        assertEquals(SoftPinkBg, observedBg)

        // Open theme switcher dialog and choose Dark Mode
        composeRule.onNodeWithTag("topbar_theme_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("外观主题").assertIsDisplayed()
        composeRule.onNodeWithText("跟随系统").assertIsDisplayed()
        composeRule.onNodeWithText("浅色模式").assertIsDisplayed()
        composeRule.onNodeWithText("暗色模式").assertIsDisplayed()

        composeRule.onNodeWithTag("theme_option_dark").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { observedIsDark }

        assertTrue(observedIsDark)
        assertEquals(DarkVelvetPlumBg, observedBg)
        val persisted = runBlocking { container.preferencesRepository.themeMode.first() }
        assertEquals(AppThemeMode.DARK, persisted)

        // Switch back to Follow System
        composeRule.onNodeWithTag("topbar_theme_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_option_follow_system").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { container.preferencesRepository.themeMode.first() } == AppThemeMode.FOLLOW_SYSTEM
        }
    }

    @Test
    fun `CUJ home branding, navigation, and create identity flow`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = LightSignContainer(context)

        composeRule.setContent {
            LightSignTheme {
                LightSignApp(container = container)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_branding_card").assertIsDisplayed()
        composeRule.onNodeWithText("100% 离线 · 零联网").assertIsDisplayed()

        // Navigate to Identities via tile
        composeRule.onNodeWithTag("home_identities_tile").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("identities_create_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("identities_create_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Fill Create Identity form and generate key pair + certificate
        composeRule.onNodeWithTag("create_display_name_input").performScrollTo().performTextInput("Test Studio Key")
        composeRule.onNodeWithTag("create_cn_input").performScrollTo().performTextInput("LightSign Test")
        composeRule.onNodeWithTag("create_password_input").performScrollTo().performTextInput("SecretKey#99")
        composeRule.onNodeWithTag("create_confirm_password_input").performScrollTo().performTextInput("SecretKey#99")
        composeRule.onNodeWithTag("create_identity_submit_button").performScrollTo().performClick()

        // Wait for async RSA 2048 generation on IO dispatcher
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodes(hasTestTag("created_identity_result_card"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("created_identity_result_card").assertIsDisplayed()

        // Navigate back and verify Sign screen is accessible
        composeRule.onNodeWithTag("topbar_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_sign").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sign_select_apk_button").assertIsDisplayed()
    }

    @Test
    fun `core signing CertificateValidityState and streaming sha256FileHex work accurately`() {
        val now = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        assertEquals(
            com.example.domain.model.CertificateValidityState.VALID,
            com.example.domain.model.CertificateValidityState.evaluate(now - dayMs, now + 90 * dayMs, now)
        )
        assertEquals(
            com.example.domain.model.CertificateValidityState.EXPIRING_SOON,
            com.example.domain.model.CertificateValidityState.evaluate(now - dayMs, now + 15 * dayMs, now)
        )
        assertEquals(
            com.example.domain.model.CertificateValidityState.EXPIRED,
            com.example.domain.model.CertificateValidityState.evaluate(now - 365 * dayMs, now - dayMs, now)
        )
        assertEquals(
            com.example.domain.model.CertificateValidityState.NOT_YET_VALID,
            com.example.domain.model.CertificateValidityState.evaluate(now + 2 * dayMs, now + 365 * dayMs, now)
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleApk = TestApkFactory.createUnsignedApk(
            targetFile = File(context.cacheDir, "digest_check.apk"),
            packageName = "com.lightsign.digest",
            versionCode = 1,
            versionName = "1.0.0",
            minSdkVersion = 24
        )
        val rawHash = CertificateFingerprintUtil.sha256RawHex(sampleApk.readBytes())
        val streamHash = CertificateFingerprintUtil.sha256FileHex(sampleApk)
        assertEquals(rawHash, streamHash)
    }

    @Test
    fun `UI pre-sign guard shows match badge, mismatch warning, debuggable alert, and output SHA-256`() {
        val now = System.currentTimeMillis()
        val yearMs = 365L * 24L * 60L * 60L * 1000L
        val certMatching = com.example.domain.model.CertificateDetails(
            subjectDn = "CN=Release",
            issuerDn = "CN=Release",
            serialNumberHex = "1234",
            validFromMillis = now - yearMs,
            validUntilMillis = now + yearMs,
            sha256Fingerprint = "AA:BB:CC:DD",
            sha1Fingerprint = "11:22:33",
            sigAlgName = "SHA256withRSA",
            publicKeyAlgorithm = "RSA",
            keySizeBits = 2048,
            version = 3
        )
        val idMismatch = com.example.domain.model.SigningIdentity(
            id = "id_mismatch",
            displayName = "Other Key",
            keystoreFormat = "PKCS12",
            keyAlias = "other_key",
            subjectDn = "CN=Other",
            validFromMillis = now - yearMs,
            validUntilMillis = now + yearMs,
            sha256Fingerprint = "EE:FF:00:11",
            sha1Fingerprint = "44:55:66",
            publicKeyAlgorithm = "RSA",
            keySizeBits = 2048,
            createdAtMillis = now,
            keystoreFileName = "other.p12",
            publicCertDerBase64 = ""
        )
        val idMatch = idMismatch.copy(
            id = "id_match",
            displayName = "Matched Key",
            keyAlias = "matched_key",
            sha256Fingerprint = "AA:BB:CC:DD"
        )
        val apk = com.example.domain.model.ApkPackageInfo(
            fileName = "sample-debug.apk",
            fileSizeBytes = 2048L,
            packageName = "com.example.debugapp",
            versionName = "1.0.0",
            versionCode = 1,
            minSdkVersion = 24,
            targetSdkVersion = 35,
            isSigned = true,
            isSignatureValid = true,
            signatureSchemes = listOf("v2"),
            certificates = listOf(certMatching),
            verificationErrors = emptyList(),
            verificationWarnings = emptyList(),
            apkFileSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            isDebuggable = true
        )

        composeRule.setContent {
            LightSignTheme {
                com.example.ui.screens.SignApkScreen(
                    uiState = com.example.ui.viewmodel.SignApkUiState(
                        importedApk = apk,
                        selectedIdentityId = idMismatch.id,
                        signingResult = com.example.domain.model.ApkSigningResult(
                            signedSuccessfully = true,
                            verifiedSuccessfully = true,
                            outputFileName = "out.apk",
                            outputFileExists = true,
                            outputFileSizeBytes = 4096L,
                            outputFileSha256 = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
                            signerAlias = "other_key",
                            signerCommonName = "Other"
                        ),
                        showResultDialog = false
                    ),
                    identities = listOf(idMatch, idMismatch),
                    onImportApk = {},
                    onSelectIdentity = {},
                    onUpdateSchemes = {},
                    suggestedOutputFileName = { "out.apk" },
                    onPrepareSigningPassword = {},
                    onCancelSigningPassword = {},
                    onExecuteSigning = { _, _ -> },
                    onDismissResultDialog = {},
                    onVerifySignedApk = {},
                    onNavigateCreateIdentity = {}
                )
            }
        }
        composeRule.waitForIdle()

        val list = composeRule.onNode(androidx.compose.ui.test.hasScrollToIndexAction())
        list.performScrollToNode(androidx.compose.ui.test.hasText("匹配源包"))
        composeRule.onNodeWithText("匹配源包").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("sign_preset_full"))
        composeRule.onNodeWithTag("sign_preset_full").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_preset_modern").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_preset_v2_only").assertIsDisplayed()
        val mismatchText = "预检预警：所选身份与源 APK 签名指纹不一致，重签后将无法直接覆盖原包安装（需卸载旧版）。"
        list.performScrollToNode(androidx.compose.ui.test.hasText(mismatchText))
        composeRule.onNodeWithText(mismatchText).assertIsDisplayed()
        val debuggableText = "预检提醒：源 APK 为调试包（debuggable=\"true\"），不建议作为正式版对外分发。"
        list.performScrollToNode(androidx.compose.ui.test.hasText(debuggableText))
        composeRule.onNodeWithText(debuggableText).assertIsDisplayed()
        list.performScrollToNode(androidx.compose.ui.test.hasText("输出 SHA-256"))
        composeRule.onNodeWithText("输出 SHA-256").assertIsDisplayed()
    }
}
