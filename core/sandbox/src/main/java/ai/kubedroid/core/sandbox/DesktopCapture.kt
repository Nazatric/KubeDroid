package ai.kubedroid.core.sandbox

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-shot Xvfb framebuffer capture: `scrot` inside the container, the
 * frame streamed OUT through the same channel as every other guest op,
 * host-side downscale. Shared by the `linux_gui_screenshot` MCP tool and
 * the Live Preview pane so both read the same pixels.
 *
 * P1.6 device (POCO X7 Pro): the guest rootfs is a Shroot mount — its
 * files are INVISIBLE to the Android host, so the old host-side
 * `File(storeRoot + "/root/.kubedroid/shot.png").readBytes()` always
 * failed with `shot.png read failed` even though scrot had produced the
 * frame (`Desktop ready · /tmp/.X11-unix/X1 verified`). The frame now
 * travels as ONE line of base64 stdout (`base64 -w0`) and is decoded on
 * the host by the pure [decodeBase64Frame] — unit tested without any
 * Android/Robolectric dependency.
 *
 * NOTE: `ContainerRunner`'s capture guard is pre-append
 * (`if (output.length < 32 * 1024) appendLine`), so a SINGLE large line
 * passes through in full — that is why the frame must be one wrapped-
 * free line (`base64 -w0`), never folded.
 */
object DesktopCapture {
    private const val SHOT_TIMEOUT_MS = 30_000L

    /**
     * P1.6-b3: capture WITH the exact failure reason. The Live Preview
     * used to render "Linux desktop is not running" for every failure —
     * including scrot errors while /tmp/.X11-unix/X1 was verified — so
     * the pane now shows the real stderr instead of a wrong guess.
     */
    data class CaptureOutcome(val png: ByteArray?, val error: String?) {
        override fun equals(other: Any?): Boolean =
            other is CaptureOutcome && png.contentEquals(other.png) && error == other.error
        override fun hashCode(): Int = (png?.contentHashCode() ?: 0) * 31 + (error?.hashCode() ?: 0)
    }

    /** Wire format for the frame (Live Preview polls JPEG — far fewer bytes at 4 fps). */
    enum class FrameFormat { PNG, JPEG }

    suspend fun captureDetailed(
        paths: SandboxPaths,
        engine: EngineChoice,
        maxWidth: Int,
        format: FrameFormat = FrameFormat.PNG,
    ): CaptureOutcome = withContext(Dispatchers.IO) {
        val runner = ContainerRunner(paths)
        val up = runner.sh(
            engine,
            "test -S /tmp/.X11-unix/X1 && echo XVFB_UP || echo XVFB_DOWN",
            5_000L,
        )
        if (!up.succeeded || "XVFB_UP" !in up.output) {
            return@withContext CaptureOutcome(
                null,
                "display socket /tmp/.X11-unix/X1 is not present (Xvfb not running)",
            )
        }

        // P1.6 device fix: no host-side file read — the guest FS is a
        // Shroot store the Android host cannot see. scrot writes inside
        // the guest, base64 streams the bytes out as ONE stdout line
        // (stderr silenced so the captured output is pure base64).
        val jpeg = format == FrameFormat.JPEG
        val shotPath = if (jpeg) "/tmp/.kd_shot.jpg" else "/tmp/.kd_shot.png"
        val quality = if (jpeg) "-q 60 " else ""
        val capture = runner.sh(
            engine,
            "rm -f $shotPath && " +
                "DISPLAY=:1 scrot ${quality}-o $shotPath >/dev/null 2>&1 && " +
                "base64 -w0 $shotPath 2>/dev/null; " +
                "rm -f $shotPath",
            SHOT_TIMEOUT_MS,
        )
        if (!capture.succeeded) {
            val detail = capture.output.trim().takeLast(400).ifEmpty {
                "scrot exited ${capture.exitCode} with no output"
            }
            return@withContext CaptureOutcome(null, detail)
        }

        val bytes = decodeBase64Frame(capture.output, allowJpeg = jpeg)
            ?: return@withContext CaptureOutcome(
                null,
                "frame not decodable (base64: ${capture.output.trim().take(40)}…)",
            )
        val scaled = downscale(bytes, maxWidth, jpeg)
            ?: return@withContext CaptureOutcome(null, "frame decode failed (corrupt frame)")
        CaptureOutcome(scaled, null)
    }

    /** Downscaled PNG bytes, or null when Xvfb/capture/readback fails. */
    suspend fun capturePng(
        paths: SandboxPaths,
        engine: EngineChoice,
        maxWidth: Int,
    ): ByteArray? = captureDetailed(paths, engine, maxWidth).png

    private fun downscale(bytes: ByteArray, maxWidth: Int, jpeg: Boolean): ByteArray? {
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return null
        val scale = (maxWidth.toFloat() / bitmap.width).coerceAtMost(1f)
        val scaled = if (scale >= 1f) {
            bitmap
        } else {
            android.graphics.Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        }
        val out = java.io.ByteArrayOutputStream()
        if (jpeg) {
            // Device item 3: ~4 fps polling — JPEG q70 is a fraction of
            // PNG bytes for the same perceptual desktop frame.
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, out)
        } else {
            scaled.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return out.toByteArray()
    }
}

/**
 * Decodes the single-line base64 produced by the capture script into
 * PNG bytes — or null when the payload is not a real PNG (noise-prefixed
 * output, truncation, empty capture). Pure JVM (`java.util.Base64`) so
 * `DesktopCaptureDecodeTest` runs without Robolectric.
 */
fun decodeBase64Frame(rawOutput: String, allowJpeg: Boolean = false): ByteArray? {
    // The captured output may carry stray lines around the payload;
    // the frame line is the longest base64-looking run.
    val compact = rawOutput.lineSequence()
        .map { it.trim() }
        .filter { it.length >= 64 && it.all { c -> c in BASE64_ALPHABET } }
        .maxByOrNull { it.length }
        ?: return null
    val bytes = try {
        java.util.Base64.getDecoder().decode(compact)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (bytes.size < 8) return null
    // PNG magic: 89 50 4E 47 0D 0A 1A 0A
    val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    for (i in png.indices) {
        if (bytes[i] != png[i]) {
            // JPEG magic: FF D8 FF — only when the caller asked for it
            // (Live Preview's fast path); PNG-only callers stay strict.
            if (allowJpeg && bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) {
                return bytes
            }
            return null
        }
    }
    return bytes
}

private val BASE64_ALPHABET: Set<Char> =
    ("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=" as String).toSet()
