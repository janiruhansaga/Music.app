package com.example.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import androidx.compose.runtime.Immutable
import com.example.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class SecurityIntegrityReport(
    val isRooted: Boolean,
    val isEmulator: Boolean,
    val isTampered: Boolean,
    val isHookOrDebuggerDetected: Boolean,
    val isDebugBuild: Boolean,
    val activeCertSha256: String,
    val isCertPinConfigured: Boolean = false,
    val isSigningVerified: Boolean = false,
    val rootSignals: List<String> = emptyList(),
    val emulatorSignals: List<String> = emptyList(),
    val tamperSignals: List<String> = emptyList(),
) {
    /**
     * In production release builds, tampering or active runtime hooks/debuggers trigger blocking
     * protection. Debug builds report posture live in Settings without locking out emulators.
     */
    val shouldBlockInRelease: Boolean
        get() = !isDebugBuild && (isTampered || isHookOrDebuggerDetected)

    val hasAnyRiskInRelease: Boolean
        get() = !isDebugBuild && (isRooted || isTampered || isHookOrDebuggerDetected)
}

/**
 * Runtime integrity & anti-tampering detector for JH Music:
 * - Root detection (su binaries, Magisk/KernelSU/SuperSU packages, test-keys, PATH probe)
 * - Emulator detection (QEMU, goldfish/ranchu hardware, SDK/BlueStacks/Nox fingerprints)
 * - APK signature verification (SHA-256 certificate pinning against BuildConfig release cert hash)
 * - Package ID, release FLAG_DEBUGGABLE, active debugger, and Frida/Xposed hook detection
 */
@Singleton
class SecurityIntegrityManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val cachedReport: SecurityIntegrityReport by lazy { runFullAudit() }

    suspend fun ensureAuditCompleted(): SecurityIntegrityReport = withContext(Dispatchers.Default) {
        cachedReport
    }

    fun runFullAudit(): SecurityIntegrityReport {
        val rootSignals = detectRootSignals()
        val emulatorSignals = detectEmulatorSignals()
        val activeCert = readActiveSigningCertSha256()
        val tamperSignals = detectTamperSignals(activeCert)
        val hookOrDebugger = detectHookOrDebugger()

        val expectedHash = SecureEndpointVault.expectedReleaseSigningCertSha256
            .replace(":", "")
            .uppercase()
        val isCertPinConfigured = expectedHash.isNotBlank()
        val actualNormalized = activeCert.replace(":", "").uppercase()
        val isSigningVerified = isCertPinConfigured &&
            actualNormalized.isNotBlank() &&
            actualNormalized == expectedHash

        return SecurityIntegrityReport(
            isRooted = rootSignals.isNotEmpty(),
            isEmulator = emulatorSignals.isNotEmpty(),
            isTampered = tamperSignals.isNotEmpty(),
            isHookOrDebuggerDetected = hookOrDebugger,
            isDebugBuild = BuildConfig.DEBUG,
            activeCertSha256 = activeCert,
            isCertPinConfigured = isCertPinConfigured,
            isSigningVerified = isSigningVerified,
            rootSignals = rootSignals,
            emulatorSignals = emulatorSignals,
            tamperSignals = tamperSignals,
        )
    }

    private fun detectRootSignals(): List<String> {
        val signals = mutableListOf<String>()

        if (Build.TAGS?.contains("test-keys", ignoreCase = true) == true) {
            signals += "OS signed with test-keys"
        }

        val suPaths = listOf(
            "/system/app/Superuser.apk",
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su",
            "/su/bin/su",
            "/sbin/magisk",
            "/data/adb/magisk",
            "/data/adb/ksu",
            "/data/adb/ap",
        )
        if (suPaths.any { path -> runCatching { File(path).exists() }.getOrDefault(false) }) {
            signals += "Root/Magisk binary detected"
        }

        val rootPackages = listOf(
            "com.topjohnwu.magisk",
            "io.github.huskydg.magisk",
            "me.weishu.kernelsu",
            "me.bmax.apatch",
            "eu.chainfire.supersu",
            "com.koushikdutta.superuser",
            "com.noshufou.android.su",
            "com.thirdparty.superuser",
            "com.yellowes.su",
        )
        val pm = context.packageManager
        val foundRootPkg = rootPackages.any { pkg ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
        }
        if (foundRootPkg) {
            signals += "Root manager package installed"
        }

        val whichSu = runCatching {
            val pathEnv = System.getenv("PATH").orEmpty()
            pathEnv.split(File.pathSeparatorChar).any { dir ->
                dir.isNotBlank() && File(dir, "su").exists()
            }
        }.getOrDefault(false)
        if (whichSu) {
            signals += "su executable reachable on PATH"
        }

        return signals
    }

    private fun detectEmulatorSignals(): List<String> {
        val signals = mutableListOf<String>()
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        val device = Build.DEVICE.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val product = Build.PRODUCT.lowercase()

        if (fingerprint.startsWith("generic") || fingerprint.startsWith("unknown") ||
            fingerprint.contains("emulator") || fingerprint.contains("sdk_gphone")
        ) {
            signals += "Emulator build fingerprint"
        }
        if (model.contains("google_sdk") || model.contains("emulator") ||
            model.contains("android sdk built for") || model.contains("droid4x")
        ) {
            signals += "Emulator device model"
        }
        if (hardware.contains("goldfish") || hardware.contains("ranchu") ||
            hardware.contains("vbox86") || hardware.contains("nox")
        ) {
            signals += "Virtual hardware ($hardware)"
        }
        if (manufacturer.contains("genymotion") ||
            (brand.startsWith("generic") && device.startsWith("generic")) ||
            product.contains("sdk_gphone") || product.contains("vbox86p") ||
            product.contains("emulator") || product.contains("simulator")
        ) {
            signals += "Emulator product/manufacturer signature"
        }

        return signals
    }

    private fun detectTamperSignals(activeCertSha256: String): List<String> {
        val signals = mutableListOf<String>()

        if (context.packageName != BuildConfig.APPLICATION_ID) {
            signals += "Package name modified (${context.packageName})"
        }

        val isAppDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!BuildConfig.DEBUG && isAppDebuggable) {
            signals += "Release APK repackaged with FLAG_DEBUGGABLE"
        }

        val expectedHash = SecureEndpointVault.expectedReleaseSigningCertSha256
            .replace(":", "")
            .uppercase()
        if (!BuildConfig.DEBUG && expectedHash.isNotBlank()) {
            val actualNormalized = activeCertSha256.replace(":", "").uppercase()
            if (actualNormalized.isBlank() || actualNormalized != expectedHash) {
                signals += "APK signing certificate mismatch"
            }
        }

        return signals
    }

    private fun detectHookOrDebugger(): Boolean {
        if (!BuildConfig.DEBUG && (Debug.isDebuggerConnected() || Debug.waitingForDebugger())) {
            return true
        }
        // Check for Xposed / LSPosed classes on the runtime classpath
        val hookClasses = listOf(
            "de.robv.android.xposed.XposedBridge",
            "de.robv.android.xposed.XposedHelpers",
            "com.saurik.substrate.MS",
        )
        val hasHookClass = hookClasses.any { cls ->
            runCatching { Class.forName(cls); true }.getOrDefault(false)
        }
        if (hasHookClass) return true

        // Check for common Frida server artifacts
        val fridaPaths = listOf(
            "/data/local/tmp/frida-server",
            "/data/local/tmp/re.frida.server",
        )
        if (fridaPaths.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            return true
        }
        return false
    }

    fun readActiveSigningCertSha256(): String {
        return runCatching {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                val signingInfo = info.signingInfo
                if (signingInfo == null) emptyArray()
                else if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
                else signingInfo.signingCertificateHistory
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures ?: emptyArray()
            }
            val certBytes = signatures.firstOrNull()?.toByteArray() ?: return@runCatching ""
            val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrDefault("")
    }
}
