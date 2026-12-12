package ai.kubedroid.core.sandbox

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

/**
 * One-shot Xvfb framebuffer capture: `scrot` inside the container, PNG
 * read back from the guest filesystem, host-side downscale. Shared by the
 * `linux_gui_screenshot` MCP tool and the Live Preview pane so both read
 * the same pixels through the same code path.
 */
object DesktopCapture {
    private const val SHOT_TIMEOUT_MS = 30_000L
    private const val PATH_TIMEOUT_MS = 5_000L

    /** Downscaled PNG bytes, or null when Xvfb/capture/readback fails. */
    suspend fun capturePng(
        paths: SandboxPaths,
        engine: EngineChoice,
        maxWidth: Int,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val runner = ContainerRunner(paths)
        val up = runner.sh(
            engine,
            "test -S /tmp/.X11-unix/X1 && echo XVFB_UP || echo XVFB_DOWN",
            5_000L,
        )
        if (!up.succeeded || "XVFB_UP" !in up.output) return@withContext null

        val capture = runner.sh(
            engine,
            buildString {
                append("mkdir -p /root/.kubedroid && ")
                append("DISPLAY=:1 scrot -o /root/.kubedroid/shot.png && echo SHOT_OK || ")
                append("{ echo SHOT_FAIL; }")
            },
            SHOT_TIMEOUT_MS,
        )
        if (!capture.succeeded || "SHOT_OK" !in capture.output) return@withContext null

        val file = guestFile(paths, engine, "root/.kubedroid/shot.png")
            ?: return@withContext null
        val bytes = runCatching { file.readBytes() }.getOrNull()
            ?: return@withContext null
        downscalePng(bytes, maxWidth)
    }

    /** Host-visible path of a guest file (proot rootfs; shroot store via `path`). */
    private fun guestFile(paths: SandboxPaths, engine: EngineChoice, relative: String): File? =
        when (engine) {
            EngineChoice.PROOT -> File(paths.rootfs, relative)
            EngineChoice.SHROOT -> {
                // The session captured the store root during its handshake
                // (the lease makes a live `shroot path` call unsafe); only
                // pre-session code runs the direct query, lease-serialized.
                val cached = GuestSession.activeFor(engine)?.storeRoot
                val root = cached ?: runCatching {
                    kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                        GuestLease.mutex.withLock {
                            val result = execCapture(shrootPathCommand(paths), PATH_TIMEOUT_MS)
                            result.output.trim().takeIf {
                                it.isNotEmpty() && result.exitCode == 0
                            }
                        }
                    }
                }.getOrNull()
                root?.let { File(it, relative) }
            }
        }

    private fun shrootPathCommand(paths: SandboxPaths): List<String> = listOf(
        paths.shrootCli.absolutePath,
        "--library", paths.shrootLibrary.absolutePath,
        "--runtime", paths.shrootRuntimeDir().absolutePath,
        "path", SandboxCommand.ENV_NAME,
    )

    private fun downscalePng(bytes: ByteArray, maxWidth: Int): ByteArray? {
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
        scaled.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return out.toByteArray()
    }
}
