package dev.nazatric.kubedroid

import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashRecoveryRecorderTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun crashDetailsAreBoundedReadableAndClearable() {
        val directory = temporaryFolder.newFolder()
        CrashRecoveryRecorder.write(directory, Thread("worker"), IllegalStateException("test failure"))

        val report = CrashRecoveryRecorder.read(directory)
        assertNotNull(report)
        assertTrue(report!!.contains("Thread: worker"))
        assertTrue(report.contains("test failure"))
        assertTrue(report.length <= 12_000)

        CrashRecoveryRecorder.clear(directory)
        assertNull(CrashRecoveryRecorder.read(directory))
        assertTrue(File(directory, "last-crash.txt").let { !it.exists() })
    }

    @Test fun crashReportSecretsAreRedactedBeforeWriteAndRead() {
        val directory = temporaryFolder.newFolder()
        CrashRecoveryRecorder.write(directory, Thread("worker"), IllegalStateException("Authorization: Bearer private-token api_key=private-key"))
        val report = CrashRecoveryRecorder.read(directory).orEmpty()
        assertTrue(report.contains("[redacted]"))
        assertTrue(!report.contains("private-token"))
        assertTrue(!report.contains("private-key"))
    }

    @Test fun missingOrUnreadableCrashRecordsAreIgnored() {
        val directory = temporaryFolder.newFolder()
        assertNull(CrashRecoveryRecorder.read(directory))
    }
}
