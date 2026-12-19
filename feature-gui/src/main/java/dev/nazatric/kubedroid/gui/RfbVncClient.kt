package dev.nazatric.kubedroid.gui

import android.graphics.Bitmap
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.util.zip.Inflater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Small authenticated RFB 3.x client. It will never resolve or connect to a non-loopback address. */
class RfbVncClient(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : GuiDisplayBackend {
    private val mutableState = MutableStateFlow<GuiConnectionState>(GuiConnectionState.DISCONNECTED)
    override val state: StateFlow<GuiConnectionState> = mutableState.asStateFlow()
    private val mutableFrame = MutableStateFlow(GuiFrameSnapshot())
    override val frameState: StateFlow<GuiFrameSnapshot> = mutableFrame.asStateFlow()
    @Volatile private var visible = true
    @Volatile private var socket: Socket? = null
    @Volatile private var output: DataOutputStream? = null
    private var readerJob: Job? = null
    private val writeLock = Any()
    private val inflater = Inflater()
    private var frame = intArrayOf()
    private var frameWidth = 0
    private var frameHeight = 0
    private var generation = 0L
    @Volatile private var diagnostic: (String, String) -> Unit = { _, _ -> }
    @Volatile private var firstFrameReported = false

    fun setDiagnosticSink(sink: (String, String) -> Unit) { diagnostic = sink }

    override suspend fun connect(host: String, port: Int, password: String) {
        require(isLoopback(host)) { "Only localhost desktop previews are allowed" }
        require(port in 1..65_535)
        disconnect()
        mutableState.value = GuiConnectionState.CONNECTING
        diagnostic("rfb_connect", "loopback=true port=$port")
        firstFrameReported = false
        withContext(Dispatchers.IO) {
            try {
                inflater.reset()
                val connection = Socket(InetAddress.getByName(host), port).apply { soTimeout = READ_TIMEOUT_MS; tcpNoDelay = true }
                socket = connection
                val input = DataInputStream(connection.getInputStream())
                output = DataOutputStream(connection.getOutputStream())
                val banner = ByteArray(12).also(input::readFully).toString(Charsets.US_ASCII)
                write(RfbProtocolCodec.negotiateProtocolVersion(banner).toByteArray(Charsets.US_ASCII))
                val version = banner.substring(8, 11).toIntOrNull() ?: 3
                if (version >= 7) {
                    val securityCount = input.readUnsignedByte()
                    require(securityCount > 0) { "Desktop rejected the connection" }
                    val securityTypes = ByteArray(securityCount).also(input::readFully)
                    require(securityTypes.any { it.toInt() == 2 }) { "Desktop does not support password login" }
                    write(byteArrayOf(2))
                } else {
                    val securityType = input.readInt()
                    require(securityType == 2) { "Desktop does not support password login" }
                }
                val challenge = ByteArray(16).also(input::readFully)
                write(RfbProtocolCodec.vncAuthEncryptChallenge(password, challenge))
                if (input.readInt() != 0) {
                    val message = if (version >= 8) {
                        val messageLength = readBoundedLength(input, MAX_REASON_BYTES, "Desktop error message")
                        ByteArray(messageLength).also(input::readFully).toString(Charsets.UTF_8)
                    } else ""
                    error(message.ifBlank { "Desktop password was not accepted" })
                }
                write(byteArrayOf(1)) // shared session
                frameWidth = input.readUnsignedShort()
                frameHeight = input.readUnsignedShort()
                require(isSupportedGuiFrame(frameWidth, frameHeight)) { "Desktop size is not supported" }
                input.readFully(ByteArray(16))
                val nameLength = readBoundedLength(input, MAX_REASON_BYTES, "Desktop name")
                input.readFully(ByteArray(nameLength))
                frame = IntArray(frameWidth * frameHeight)
                diagnostic("rfb_handshake", "authenticated=true framebuffer=${frameWidth}x$frameHeight")
                write(RfbProtocolCodec.encodeSetPixelFormat32BppRgbx())
                write(RfbProtocolCodec.encodeSetEncodings(intArrayOf(RfbProtocolCodec.RAW, RfbProtocolCodec.COPY_RECT, RfbProtocolCodec.ZLIB, RfbProtocolCodec.DESKTOP_SIZE)))
                mutableState.value = GuiConnectionState.CONNECTED
                publish()
                readerJob = scope.launch(Dispatchers.IO) { receiveLoop(input) }
            } catch (failure: Exception) {
                closeSocket()
                mutableState.value = GuiConnectionState.ERROR(failure.message?.take(120) ?: "Could not connect to desktop")
                diagnostic("error", "RFB connection failed: ${failure.javaClass.simpleName}")
                throw failure
            }
        }
    }

    private suspend fun receiveLoop(input: DataInputStream) {
        try {
            var fullFrameRequested = false
            while (socket?.isClosed == false) {
                if (!visible) { delay(250); continue }
                requestFrame(incremental = fullFrameRequested)
                fullFrameRequested = true
                when (input.readUnsignedByte()) {
                    0 -> readFramebufferUpdate(input)
                    1 -> {
                        input.readUnsignedByte() // padding
                        input.readUnsignedShort() // first color
                        val colorCount = input.readUnsignedShort()
                        input.readFully(ByteArray(colorCount * 6))
                    }
                    2 -> Unit
                    3 -> {
                        input.readFully(ByteArray(3))
                        val length = readBoundedLength(input, MAX_REASON_BYTES, "Desktop clipboard text")
                        input.readFully(ByteArray(length))
                    }
                    else -> error("Desktop sent an unsupported update")
                }
                delay(FRAME_DELAY_MS)
            }
        } catch (failure: Exception) {
            if (socket?.isClosed == false) {
                mutableState.value = GuiConnectionState.ERROR(failure.message?.take(120) ?: "Desktop connection ended")
                diagnostic("disconnect", "RFB stream ended: ${failure.javaClass.simpleName}")
            }
            closeSocket()
        }
    }

    private fun readFramebufferUpdate(input: DataInputStream) {
        input.readUnsignedByte()
        val rectCount = input.readUnsignedShort()
        repeat(rectCount) {
            val x = input.readUnsignedShort(); val y = input.readUnsignedShort()
            val width = input.readUnsignedShort(); val height = input.readUnsignedShort()
            val encoding = input.readInt()
            when (encoding) {
                RfbProtocolCodec.RAW -> {
                    val size = width.toLong() * height.toLong() * 4L
                    require(size in 1..MAX_RECT_BYTES.toLong()) { "Desktop sent an oversized frame" }
                    val data = ByteArray(size.toInt()).also(input::readFully)
                    check(RfbProtocolCodec.applyRawRect(frame, frameWidth, frameHeight, x, y, width, height, data)) { "Desktop sent an invalid frame" }
                }
                RfbProtocolCodec.COPY_RECT -> {
                    val sourceX = input.readUnsignedShort(); val sourceY = input.readUnsignedShort()
                    check(RfbProtocolCodec.applyCopyRect(frame, frameWidth, frameHeight, x, y, width, height, sourceX, sourceY)) { "Desktop sent an invalid copy" }
                }
                RfbProtocolCodec.ZLIB -> {
                    val length = readBoundedLength(input, MAX_RECT_BYTES, "Compressed desktop rectangle")
                    val data = ByteArray(length).also(input::readFully)
                    check(RfbProtocolCodec.applyZlibRect(frame, frameWidth, frameHeight, x, y, width, height, data, inflater)) { "Desktop sent an invalid compressed frame" }
                }
                RfbProtocolCodec.DESKTOP_SIZE -> {
                    require(isSupportedGuiFrame(width, height)) { "Desktop size is not supported" }
                    frameWidth = width; frameHeight = height; frame = IntArray(width * height)
                }
                else -> error("Desktop used an unsupported image format")
            }
        }
        diagnostic("framebuffer", "rectangles=$rectCount size=${frameWidth}x$frameHeight")
        if (!firstFrameReported && rectCount > 0) {
            firstFrameReported = true
            diagnostic("first_frame", "size=${frameWidth}x$frameHeight")
        }
        publish()
    }

    private fun publish() {
        mutableFrame.value = GuiFrameSnapshot(frameWidth, frameHeight, frame.copyOf(), ++generation)
    }

    private fun requestFrame(incremental: Boolean) = write(
        RfbProtocolCodec.encodeFramebufferUpdateRequest(incremental, 0, 0, frameWidth, frameHeight),
    )

    private fun write(bytes: ByteArray) {
        synchronized(writeLock) {
            output?.let { stream -> stream.write(bytes); stream.flush() }
        }
    }

    override fun pointer(buttonMask: Int, x: Int, y: Int) {
        runCatching { write(RfbProtocolCodec.encodePointerEvent(buttonMask, x, y)) }
    }

    override fun key(down: Boolean, keysym: Int) {
        runCatching { write(RfbProtocolCodec.encodeKeyEvent(down, keysym)) }
    }

    override fun setVisible(visible: Boolean) { this.visible = visible }

    fun saveScreenshotToWorkspace(targetFile: File): Result<Unit> = runCatching {
        val snapshot = frameState.value
        require(isSupportedGuiFrame(snapshot.width, snapshot.height) && snapshot.argb.size.toLong() == snapshot.width.toLong() * snapshot.height.toLong()) {
            "No desktop image is available"
        }
        targetFile.parentFile?.mkdirs()
        val bitmap = Bitmap.createBitmap(snapshot.argb, snapshot.width, snapshot.height, Bitmap.Config.ARGB_8888)
        try {
            targetFile.outputStream().use { output -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) }
        } finally {
            bitmap.recycle()
        }
    }

    override fun disconnect() {
        val wasConnected = mutableState.value == GuiConnectionState.CONNECTED || mutableState.value == GuiConnectionState.CONNECTING
        readerJob?.cancel(); readerJob = null
        closeSocket()
        if (mutableState.value !is GuiConnectionState.ERROR) mutableState.value = GuiConnectionState.DISCONNECTED
        if (wasConnected) diagnostic("rfb_disconnect", "client closed")
    }

    private fun readBoundedLength(input: DataInputStream, maximum: Int, label: String): Int {
        val length = input.readInt()
        require(length in 0..maximum) { "$label is too large" }
        return length
    }

    private fun closeSocket() {
        runCatching { socket?.close() }
        socket = null; output = null
    }

    override fun close() {
        disconnect()
        inflater.end()
        scope.cancel()
    }

    private fun isLoopback(host: String): Boolean = host == "127.0.0.1"

    companion object {
        private const val READ_TIMEOUT_MS = 10_000
        private const val FRAME_DELAY_MS = 50L
        private const val MAX_RECT_BYTES = 64 * 1024 * 1024
        private const val MAX_REASON_BYTES = 4_096
    }
}
