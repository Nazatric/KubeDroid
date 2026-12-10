package ai.kubedroid.feature.onboarding

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.system.Os
import ai.kubedroid.core.common.Format
import ai.kubedroid.core.sandbox.KernelSupport
import androidx.core.content.pm.PackageInfoCompat

/**
 * Live facts about this device, read fresh on every pre-flight run.
 * The provider is an interface so verdict/summary logic stays testable.
 */
data class SystemFacts(
    val kernelName: String,
    val kernelRelease: String,
    val machine: String,
    val abis: List<String>,
    val androidRelease: String,
    val sdkInt: Int,
    val cores: Int,
    val totalBytes: Long,
    val freeBytes: Long,
    val appVersionName: String,
    val appVersionCode: Long,
    val uptimeMs: Long,
)

interface SystemInfoProvider {
    fun collect(packageName: String): SystemFacts
}

class AndroidSystemInfo(private val context: Context) : SystemInfoProvider {

    override fun collect(packageName: String): SystemFacts {
        val uname = Os.uname()
        val stat = android.os.StatFs(context.filesDir.path)
        val packageInfo = context.packageManager.getPackageInfo(packageName, 0)
        return SystemFacts(
            kernelName = uname.sysname,
            kernelRelease = uname.release,
            machine = uname.machine,
            abis = Build.SUPPORTED_ABIS.toList(),
            androidRelease = Build.VERSION.RELEASE ?: Build.VERSION.INCREMENTAL,
            sdkInt = Build.VERSION.SDK_INT,
            cores = Runtime.getRuntime().availableProcessors(),
            totalBytes = stat.totalBytes.toLong(),
            freeBytes = stat.availableBytes.toLong(),
            appVersionName = packageInfo.versionName ?: "unknown",
            appVersionCode = PackageInfoCompat.getLongVersionCode(packageInfo),
            uptimeMs = SystemClock.elapsedRealtime(),
        )
    }
}

/** One row of the pre-flight report: label + monospace value. */
data class FactRow(val label: String, val value: String)

/**
 * Turns raw facts into report rows and a readiness verdict. Pure logic —
 * the Android specifics stay in [AndroidSystemInfo].
 */
object PreflightLogic {

    fun rows(facts: SystemFacts): List<FactRow> = listOf(
        FactRow("Kernel", "${facts.kernelName} ${facts.kernelRelease}"),
        FactRow("Architecture", facts.abis.joinToString(", ")),
        FactRow("Android", "${facts.androidRelease} (API ${facts.sdkInt})"),
        FactRow("CPU cores", facts.cores.toString()),
        FactRow(
            "Storage",
            "${Format.bytes(facts.freeBytes)} free of ${Format.bytes(facts.totalBytes)}",
        ),
        FactRow("App", "${facts.appVersionName} (${facts.appVersionCode})"),
        FactRow("Uptime", Format.duration(facts.uptimeMs)),
    )

    fun verdict(
        grants: Map<PermissionKind, Grant>,
        kernelRelease: String,
    ): PreflightVerdict {
        val missing = OnboardingGate.missingRequired(grants)
        return PreflightVerdict(
            ready = missing.isEmpty(),
            missingLabels = missing.map { OnboardingGate.labelOf(it) },
            engineNote = KernelSupport.explanation(kernelRelease),
            overlayGranted = grants[PermissionKind.OVERLAY] == Grant.GRANTED,
        )
    }
}

data class PreflightVerdict(
    val ready: Boolean,
    val missingLabels: List<String>,
    val engineNote: String,
    val overlayGranted: Boolean,
)
