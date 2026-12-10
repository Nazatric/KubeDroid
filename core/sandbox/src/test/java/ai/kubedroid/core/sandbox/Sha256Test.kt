package ai.kubedroid.core.sandbox

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Sha256Test {

    @Test
    fun `known vector hashes correctly`() {
        val digest = Sha256.of("abc".byteInputStream())
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            digest,
        )
    }

    @Test
    fun `incremental digest seeded with a prefix matches the whole-file digest`() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val file = Files.createTempFile("kubedroid-sha", ".bin").toFile()
        file.writeBytes(bytes)

        val split = 77_777
        // Seed with the first `split` bytes as if they were a partial download.
        val prefix = file.inputStream().use { input ->
            val buffer = ByteArray(split)
            input.readFully(buffer)
            buffer
        }
        val seeded = Sha256.Incremental().update(prefix, prefix.size)
        val rest = bytes.copyOfRange(split, bytes.size)
        val combined = seeded.update(rest, rest.size).finish()

        val expected = Sha256.of(bytes.inputStream())
        assertEquals(expected, combined)
        assertNotEquals(expected, Sha256.Incremental().finish())
        file.delete()
    }

    @Test
    fun `resume planner maps server responses to actions`() {
        val expected = "0".repeat(64)

        assertEquals(
            ResumePlanner.Action.COMPLETE,
            ResumePlanner.plan(10, 206, expected, expected).action,
        )
        assertEquals(
            ResumePlanner.Action.APPEND,
            ResumePlanner.plan(10, 206, expected, "deadbeef").action,
        )
        assertEquals(
            ResumePlanner.Action.RESTART,
            ResumePlanner.plan(10, 200, expected, "deadbeef").action,
        )
        assertEquals(
            ResumePlanner.Action.RESTART,
            ResumePlanner.plan(10, 416, expected, "deadbeef").action,
        )
        assertEquals(
            ResumePlanner.Action.FAIL,
            ResumePlanner.plan(10, 404, expected, "deadbeef").action,
        )
        assertEquals(
            ResumePlanner.Action.FAIL,
            ResumePlanner.plan(0, 503, expected, null).action,
        )
    }

    @Test
    fun `resume planner prefers a matching digest over the response code`() {
        val expected = "A".repeat(64)
        val plan = ResumePlanner.plan(99, 404, expected, expected)
        assertEquals(ResumePlanner.Action.COMPLETE, plan.action)
        assertTrue(plan.reason.contains("sha256"))
    }
}

private fun java.io.InputStream.readFully(buffer: ByteArray) {
    var offset = 0
    while (offset < buffer.size) {
        val read = read(buffer, offset, buffer.size - offset)
        require(read >= 0) { "unexpected end of stream" }
        offset += read
    }
}
