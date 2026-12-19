package dev.nazatric.kubedroid

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import dev.nazatric.kubedroid.core.runtime.DiagnosticSecretRedactor

/** Keeps a small local diagnostic when a fatal app error forces Android to restart the process. */
internal object CrashRecoveryRecorder {
    private const val FILE_NAME = "last-crash.txt"
    private const val MAX_REPORT_CHARS = 12_000

    fun install(filesDirectory: File) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is RecordingHandler) return
        Thread.setDefaultUncaughtExceptionHandler(RecordingHandler(filesDirectory, previous))
    }

    fun read(filesDirectory: File): String? = runCatching {
        File(filesDirectory, FILE_NAME).takeIf(File::isFile)?.readText()?.take(MAX_REPORT_CHARS)
    }.getOrNull()?.let(DiagnosticSecretRedactor::redact)?.takeIf(String::isNotBlank)

    fun clear(filesDirectory: File) {
        runCatching { File(filesDirectory, FILE_NAME).delete() }
    }

    internal fun write(filesDirectory: File, thread: Thread, failure: Throwable) {
        runCatching {
            val detail = DiagnosticSecretRedactor.redact(
                StringWriter().also { writer -> failure.printStackTrace(PrintWriter(writer)) }.toString(),
            ).take(MAX_REPORT_CHARS)
            val target = File(filesDirectory, FILE_NAME)
            val temporary = File(filesDirectory, "$FILE_NAME.tmp")
            temporary.writeText(DiagnosticSecretRedactor.redact("Thread: ${thread.name.take(120)}\n$detail"))
            if (!temporary.renameTo(target)) {
                target.writeText(temporary.readText().take(MAX_REPORT_CHARS))
                temporary.delete()
            }
        }
    }

    private class RecordingHandler(
        private val filesDirectory: File,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, failure: Throwable) {
            write(filesDirectory, thread, failure)
            previous?.uncaughtException(thread, failure)
        }
    }
}
