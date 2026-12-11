package ai.kubedroid.core.apksandbox

import android.app.Activity
import android.view.Choreographer
import android.view.ViewTreeObserver
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Waits until the view tree stops changing after an injected input: a
 * global-layout listener counts passes while Choreographer ticks frames;
 * when [quietFrames] consecutive frames pass with no new layout, the tree
 * is quiescent and the caller may snapshot/diff. Hard timeout so a
 * permanently animating screen can never hang a tool call.
 */
object FrameQuiescence {

    suspend fun awaitQuiet(activity: Activity, quietFrames: Int = 2, timeoutMs: Long = 800): Boolean =
        suspendCancellableCoroutine { continuation ->
            val decor = activity.window?.decorView
            if (decor == null || !decor.isAttachedToWindow) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            var layouts = 0
            var quiet = 0
            var lastLayouts = -1
            val startedAt = System.currentTimeMillis()
            val choreographer = Choreographer.getInstance()

            val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { layouts++ }
            decor.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)

            val frameCallback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!continuation.isActive) {
                        cleanup()
                        return
                    }
                    if (layouts == lastLayouts) {
                        quiet++
                    } else {
                        quiet = 0
                        lastLayouts = layouts
                    }
                    val expired = System.currentTimeMillis() - startedAt >= timeoutMs
                    if (quiet >= quietFrames || expired) {
                        cleanup()
                        continuation.resume(quiet >= quietFrames)
                    } else {
                        choreographer.postFrameCallback(this)
                    }
                }

                private fun cleanup() {
                    choreographer.removeFrameCallback(this)
                    decor.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                }
            }
            choreographer.postFrameCallback(frameCallback)
            continuation.invokeOnCancellation {
                choreographer.removeFrameCallback(frameCallback)
                decor.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
            }
        }
}
