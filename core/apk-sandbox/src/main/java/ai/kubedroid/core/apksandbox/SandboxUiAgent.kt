package ai.kubedroid.core.apksandbox

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.PixelCopy
import android.widget.EditText
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Clean-room in-process observer for sandboxed APKs.
 *
 * Registered two ways on purpose: as a normal
 * [Application.ActivityLifecycleCallbacks] (system-delivered events for
 * every activity, guest or host) and through BlackBox's own
 * [BlackBoxCore.addAppLifecycleCallback] (guest application create/destroy
 * hooks). Handlers are idempotent, so a double-delivery is harmless.
 *
 * Only activities whose component package differs from the host are
 * treated as sandboxed; host activities (our launcher, trampolines) are
 * ignored. Every mutation happens on the main thread; the agent server
 * marshals tool calls in via [onUi].
 */
object SandboxUiAgent : AppLifecycleCallback() {

    /** A guest activity is started (used by `sandbox_status`). */
    data class RunningApk(val packageName: String, val activity: String)

    /** Result of [snapshotDiff]: fresh snapshot + optional ref-keyed diff. */
    data class SnapshotDiffResult(
        val snapshot: Snapshot,
        val previousActivity: String?,
        val diff: DiffEngine.Diff?,
    )

    // Lazy: the JVM unit tests read `registered` without a Looper existing.
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var app: Application? = null
    private var hostPackage: String = ""
    private var current = WeakReference<Activity>(null)
    private val started = LinkedHashMap<String, String>() // pkg -> component
    private var lastSnapshot: Snapshot? = null

    /** True after [register]; false degrades `apk_*` UI tools with a clear message. */
    @Volatile
    var registered: Boolean = false
        private set

    fun register(application: Application) {
        if (registered) return
        app = application
        hostPackage = application.packageName
        application.registerActivityLifecycleCallbacks(this)
        BlackBoxCore.get().addAppLifecycleCallback(this)
        registered = true
    }

    // -------------------------------------------------- lifecycle tracking

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = track(activity)

    override fun onActivityStarted(activity: Activity) = track(activity)

    override fun onActivityResumed(activity: Activity) = track(activity)

    override fun onActivityPaused(activity: Activity) {
        if (isGuest(activity) && current.get() === activity) {
            // Keep it until the next resume decides; paused ≠ gone.
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (isGuest(activity)) {
            started.remove(activity.componentName.packageName)
            if (current.get() === activity) current = WeakReference(null)
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (isGuest(activity)) {
            started.remove(activity.componentName.packageName)
            if (current.get() === activity) current = WeakReference(null)
        }
    }

    /** BlackBox guest-application hook — records the package even pre-activity. */
    override fun afterApplicationOnCreate(
        packageName: String?,
        processName: String?,
        application: Application?,
        userId: Int,
    ) {
        if (packageName != null) started.putIfAbsent(packageName, packageName)
    }

    private fun track(activity: Activity) {
        if (!isGuest(activity)) return
        current = WeakReference(activity)
        started[activity.componentName.packageName] = activity.componentName.flattenToString()
    }

    private fun isGuest(activity: Activity): Boolean {
        if (hostPackage.isEmpty()) return false
        val pkg = activity.componentName.packageName
        return pkg.isNotEmpty() && pkg != hostPackage
    }

    // ------------------------------------------------------ tool surface

    /** Runs [block] on the main thread (suspend-aware: quiescence awaits inside). */
    private suspend fun <T> onUi(block: suspend () -> T): T = withContext(Dispatchers.Main) {
        block()
    }

    private fun requireActivity(): Activity {
        if (!registered) {
            throw IllegalStateException("sandbox agent is not registered (ApkSandbox init did not run)")
        }
        val activity = current.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            throw IllegalStateException("no sandboxed APK is in the foreground — launch one first")
        }
        return activity
    }

    fun runningApks(): List<RunningApk> = started.map { (pkg, component) ->
        RunningApk(pkg, component)
    }

    /** `@eN` snapshot of the resumed guest activity. */
    suspend fun snapshot(): Snapshot {
        val activity = onUi { requireActivity() }
        val snapshot = onUi { capture(activity) }
        lastSnapshot = snapshot
        return snapshot
    }

    /** Diff against the previous snapshot taken by [snapshot]/[snapshotDiff]. */
    suspend fun snapshotDiff(): SnapshotDiffResult {
        val activity = onUi { requireActivity() }
        val next = onUi { capture(activity) }
        val previous = lastSnapshot
        val diff = if (previous != null && previous.activity == next.activity) {
            DiffEngine.diff(previous, next)
        } else {
            null // activity switched or first read: header only, no lines
        }
        lastSnapshot = next
        return SnapshotDiffResult(next, previous?.activity, diff)
    }

    suspend fun tap(x: Int, y: Int): String {
        val activity = onUi { requireActivity() }
        return onUi {
            val now = SystemClock.uptimeMillis()
            val decor = activity.window.decorView
            dispatch(decor, MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat(), 0))
            dispatch(decor, MotionEvent.obtain(now, now + 16, MotionEvent.ACTION_UP, x.toFloat(), y.toFloat(), 0))
            FrameQuiescence.awaitQuiet(activity)
            "tapped ($x, $y)"
        }
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): String {
        val activity = onUi { requireActivity() }
        return onUi {
            val decor = activity.window.decorView
            val start = SystemClock.uptimeMillis()
            val steps = (durationMs / 16).toInt().coerceIn(4, 60)
            dispatch(decor, MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x1.toFloat(), y1.toFloat(), 0))
            for (step in 1..steps) {
                val fraction = step.toFloat() / steps
                val x = x1 + (x2 - x1) * fraction
                val y = y1 + (y2 - y1) * fraction
                val at = start + durationMs * step / steps
                dispatch(decor, MotionEvent.obtain(start, at, MotionEvent.ACTION_MOVE, x, y, 0))
            }
            dispatch(decor, MotionEvent.obtain(start, start + durationMs, MotionEvent.ACTION_UP, x2.toFloat(), y2.toFloat(), 0))
            FrameQuiescence.awaitQuiet(activity)
            "swiped ($x1, $y1) -> ($x2, $y2) over ${durationMs}ms"
        }
    }

    suspend fun type(text: String): String {
        val activity = onUi { requireActivity() }
        return onUi {
            val target = activity.currentFocus as? EditText
                ?: throw IllegalStateException(
                    "no focused EditText — tap the field with apk_tap first",
                )
            val editable = target.text
            val at = target.selectionEnd.takeIf { it in 0..editable.length } ?: editable.length
            editable.replace(at, at, text)
            FrameQuiescence.awaitQuiet(activity)
            "typed ${text.length} chars into ${target.javaClass.simpleName}"
        }
    }

    suspend fun key(keyCode: Int, metaState: Int): String {
        val activity = onUi { requireActivity() }
        return onUi {
            val decor = activity.window.decorView
            val now = SystemClock.uptimeMillis()
            decor.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, metaState))
            decor.dispatchKeyEvent(KeyEvent(now, now + 16, KeyEvent.ACTION_UP, keyCode, metaState))
            FrameQuiescence.awaitQuiet(activity)
            "keycode $keyCode (meta $metaState)"
        }
    }

    /** PixelCopy of the resumed window → downscaled PNG, Base64. */
    suspend fun screenshot(maxWidth: Int): Pair<String, Int> {
        val activity = onUi { requireActivity() }
        val full = onUi { pixelCopy(activity) }
        val scaled = downscale(full, maxWidth)
        val bytes = ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        if (scaled !== full) scaled.recycle()
        full.recycle()
        return Base64.encodeToString(bytes, Base64.NO_WRAP) to bytes.size
    }

    /** `{activity, package, host_pid}` for status/spectator headers. */
    suspend fun statusJson(): String = onUi {
        val activity = current.get()?.takeIf { isGuest(it) }
        val pkg = activity?.componentName?.packageName
        buildString {
            append("{")
            append("\"activity\":\"").append(activity?.componentName?.flattenToString() ?: "").append("\",")
            append("\"package\":\"").append(pkg ?: "").append("\",")
            append("\"host_pid\":").append(android.os.Process.myPid())
            append("}")
        }
    }

    // -------------------------------------------------------- internals

    private fun dispatch(decor: View, event: MotionEvent) {
        try {
            decor.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun capture(activity: Activity): Snapshot {
        val decor = activity.window.decorView
        val raw = ArrayList<SnapshotIndex.RawNode>(128)
        val location = IntArray(2)
        val host = hostPackage

        fun walk(view: View) {
            if (raw.size >= SnapshotIndex.MAX_NODES) return
            if (view.visibility != View.VISIBLE) return
            view.getLocationInWindow(location)
            raw.add(
                SnapshotIndex.RawNode(
                    cls = view.javaClass.simpleName.ifBlank { view.javaClass.name },
                    text = (view as? TextView)?.text?.toString().orEmpty(),
                    desc = view.contentDescription?.toString().orEmpty(),
                    x = location[0],
                    y = location[1],
                    w = view.width,
                    h = view.height,
                    enabled = view.isEnabled,
                    clickable = view.isClickable || view.isLongClickable,
                    focused = view.isFocused,
                    editable = view is EditText,
                ),
            )
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) walk(view.getChildAt(index))
            }
        }
        walk(decor)
        val component = activity.componentName.flattenToString().ifEmpty { host }
        return SnapshotIndex.build(component, raw)
    }

    private suspend fun pixelCopy(activity: Activity): Bitmap =
        suspendCancellableCoroutine { continuation ->
            mainHandler.post {
                try {
                    val decor = activity.window.decorView
                    val width = decor.width.coerceAtLeast(1)
                    val height = decor.height.coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    PixelCopy.request(activity.window, bitmap, { result ->
                        if (result == PixelCopy.SUCCESS) {
                            continuation.resume(bitmap)
                        } else {
                            bitmap.recycle()
                            continuation.resumeWithException(
                                IllegalStateException("PixelCopy failed (code $result)"),
                            )
                        }
                    }, mainHandler)
                } catch (t: Throwable) {
                    continuation.resumeWithException(t)
                }
            }
        }

    private fun downscale(source: Bitmap, maxWidth: Int): Bitmap {
        val scale = (maxWidth.toFloat() / source.width).coerceAtMost(1f)
        if (scale >= 1f) return source
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }
}
