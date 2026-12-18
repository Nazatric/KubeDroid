package dev.nazatric.kubedroid.gui

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RfbVncLoopbackServerTest {
    @Test fun authenticatesDecodesFrameAndSendsPointerAndKeyEvents(): Unit = runBlocking {
        val listener = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val serverFailure = AtomicReference<Throwable?>()
        val receivedEvents = AtomicReference(false)
        val server = Thread {
            try {
                listener.accept().use { socket -> serveFakeRfb(socket, receivedEvents) }
            } catch (failure: Throwable) {
                serverFailure.set(failure)
            } finally { runCatching { listener.close() } }
        }.apply { isDaemon = true; start() }

        val client = RfbVncClient()
        try {
            client.connect("127.0.0.1", listener.localPort, "password")
            val frame = withTimeout(5_000) { client.frameState.first { it.generation >= 2 } }
            assertEquals(1, frame.width)
            assertEquals(1, frame.height)
            assertEquals(0xff112233.toInt(), frame.argb.single())
            client.pointer(1, 0, 0)
            client.pointer(0, 0, 0)
            client.key(true, 0xff0d)
            client.key(false, 0xff0d)
            withTimeout(5_000) {
                while (!receivedEvents.get()) kotlinx.coroutines.delay(10)
            }
            assertTrue(receivedEvents.get())
            assertTrue(client.state.value == GuiConnectionState.CONNECTED)
        } finally {
            client.close()
            listener.close()
            server.join(2_000)
        }
        serverFailure.get()?.let { throw AssertionError("Fake RFB server failed", it) }
        Unit
    }

    @Test fun rejectsNonLoopbackHostsBeforeConnecting() = runBlocking {
        val client = RfbVncClient()
        try {
            val result = runCatching { client.connect("example.com", 5901, "password") }
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("localhost"))
        } finally { client.close() }
    }

    private fun serveFakeRfb(socket: Socket, receivedEvents: AtomicReference<Boolean>) {
        socket.soTimeout = 5_000
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        output.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII)); output.flush()
        val version = ByteArray(12).also(input::readFully).toString(Charsets.US_ASCII)
        check(version == "RFB 003.008\n")
        output.write(byteArrayOf(1, 2)); output.flush()
        check(input.readUnsignedByte() == 2)
        val challenge = ByteArray(16) { it.toByte() }
        output.write(challenge); output.flush()
        val response = ByteArray(16).also(input::readFully)
        val expected = byteArrayOf(0xb8.toByte(), 0x66, 0x92.toByte(), 0x41, 0x25, 0xc8.toByte(), 0xee.toByte(), 0xbb.toByte(), 0x9d.toByte(), 0xeb.toByte(), 0xc1.toByte(), 0xdb.toByte(), 0x61, 0xc5.toByte(), 0x38, 0xe2.toByte())
        check(response.contentEquals(expected))
        output.writeInt(0); output.flush()
        check(input.readUnsignedByte() == 1)
        output.writeShort(1); output.writeShort(1)
        output.write(byteArrayOf(32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
        output.writeInt(0); output.flush()
        check(input.readUnsignedByte() == 0); input.readFully(ByteArray(19))
        check(input.readUnsignedByte() == 2)
        val encHeader = ByteArray(3).also(input::readFully)
        val encCount = ((encHeader[1].toInt() and 0xff) shl 8) or (encHeader[2].toInt() and 0xff)
        input.readFully(ByteArray(encCount * 4))
        check(input.readUnsignedByte() == 3); input.readFully(ByteArray(9))
        output.write(byteArrayOf(0, 0, 0, 1)) // framebuffer update, one rectangle
        output.writeShort(0); output.writeShort(0); output.writeShort(1); output.writeShort(1); output.writeInt(0)
        output.write(byteArrayOf(0x33, 0x22, 0x11, 0)); output.flush()
        var pointerDown = false
        var keyDown = false
        while (!pointerDown || !keyDown) {
            when (input.readUnsignedByte()) {
                3 -> input.readFully(ByteArray(9))
                5 -> {
                    val packet = ByteArray(5).also(input::readFully)
                    if ((packet[0].toInt() and 0xff) == 1) pointerDown = true
                }
                4 -> {
                    val packet = ByteArray(7).also(input::readFully)
                    if ((packet[0].toInt() and 0xff) == 1) keyDown = true
                }
                else -> error("Unexpected client input packet")
            }
        }
        receivedEvents.set(pointerDown && keyDown)
        Thread.sleep(1_000)
    }
}
