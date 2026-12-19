package dev.nazatric.kubedroid

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxCommandRunnerCancellationSafetyTest {
    @Test
    fun readerIoFailureIsContainedAndTeardownJoinsWithinBound() {
        val process = FakeProcess()
        val uncaught = mutableListOf<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> synchronized(uncaught) { uncaught += error } }
        val reader = Thread({ runCatching { process.inputStream.read() } }, "test-command-reader").apply { isDaemon = true; start() }
        val startedAt = System.nanoTime()
        try {
            stopProcessAndJoin(process, reader)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        val elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertFalse(process.isAlive)
        assertFalse(reader.isAlive)
        assertTrue("teardown should be bounded", elapsedMillis < 2_500)
        assertTrue(synchronized(uncaught) { uncaught.isEmpty() })
    }

    private class FakeProcess : Process() {
        @Volatile private var alive = true
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = object : ByteArrayInputStream(byteArrayOf()) {
            override fun read(): Int = throw IOException("closed reader")
        }
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun waitFor(): Int { alive = false; return 0 }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean { alive = false; return true }
        override fun exitValue(): Int = if (alive) throw IllegalThreadStateException("still running") else 0
        override fun destroy() { alive = false }
        override fun destroyForcibly(): Process { alive = false; return this }
        override fun isAlive(): Boolean = alive
    }
}
