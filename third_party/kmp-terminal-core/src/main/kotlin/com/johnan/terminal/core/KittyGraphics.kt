package com.johnan.terminal.core

/**
 * Image format codes defined in the Kitty Graphics Protocol.
 */
enum class KittyImageFormat(
    val code: Int
) {
    RGB(24),
    RGBA(32),
    PNG(100),
    ;

    companion object {
        fun fromCode(code: Int): KittyImageFormat? = entries.find { it.code == code }
    }
}

/**
 * Playback state for animated Kitty graphics images.
 */
enum class KittyAnimationState {
    STOPPED,
    LOADING,
    RUNNING,
}

/**
 * Additional animation frame (2..N) attached to a [TerminalImage].
 *
 * @property frameNumber 1-based frame index (>= 2).
 * @property widthPx Frame width in pixels.
 * @property heightPx Frame height in pixels.
 * @property rgbaBytes Raw decoded 32-bit RGBA pixel byte array.
 * @property gapMs Display duration for this frame in milliseconds before advancing.
 */
class TerminalImageFrame(
    val frameNumber: Int,
    val widthPx: Int,
    val heightPx: Int,
    val rgbaBytes: ByteArray,
    val gapMs: Int = 40,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TerminalImageFrame) return false
        return frameNumber == other.frameNumber &&
            widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            gapMs == other.gapMs &&
            rgbaBytes.contentEquals(other.rgbaBytes)
    }

    override fun hashCode(): Int {
        var result = frameNumber
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + gapMs
        result = 31 * result + rgbaBytes.contentHashCode()
        return result
    }
}

/**
 * In-memory representation of an image loaded via the Kitty Graphics or DEC Sixel protocol.
 *
 * @property id Unique terminal image ID.
 * @property imageNumber Client-assigned image number (0 if unassigned).
 * @property widthPx Image width in pixels.
 * @property heightPx Image height in pixels.
 * @property rgbaBytes Raw decoded 32-bit RGBA pixel byte array (length = widthPx * heightPx * 4).
 * @property encodedPngBytes Original compressed PNG bytes if transferred as PNG, or null.
 * @property version Monotonic version counter incremented when images are stored or updated.
 * @property frames Optional animation frames (2..N); empty for static images.
 * @property rootGapMs Display duration of the root frame (frame 1) in milliseconds.
 * @property currentFrameIndex 0-based active frame index (`0` = root frame).
 * @property animationState Playback state controlled via Kitty `a=a`.
 * @property loopCount Kitty `v=` loop policy (`0` = default, `1` = infinite, `N > 1` = `N - 1` loops).
 */
class TerminalImage(
    val id: Int,
    val imageNumber: Int = 0,
    val widthPx: Int,
    val heightPx: Int,
    val rgbaBytes: ByteArray,
    val encodedPngBytes: ByteArray? = null,
    val version: Long = 0L,
    val frames: List<TerminalImageFrame> = emptyList(),
    val rootGapMs: Int = 40,
    val currentFrameIndex: Int = 0,
    val animationState: KittyAnimationState = KittyAnimationState.STOPPED,
    val loopCount: Int = 0,
) {
    val totalFrameCount: Int get() = 1 + frames.size

    val byteSize: Int
        get() {
            var total = rgbaBytes.size + (encodedPngBytes?.size ?: 0)
            for (i in 0 until frames.size) {
                total += frames[i].rgbaBytes.size
            }
            return total
        }

    fun getFrameRgbaBytes(frameIndex: Int): ByteArray =
        if (frameIndex <= 0 || frameIndex > frames.size) {
            rgbaBytes
        } else {
            frames[frameIndex - 1].rgbaBytes
        }

    fun getFrameGapMs(frameIndex: Int): Int =
        if (frameIndex <= 0 || frameIndex > frames.size) {
            rootGapMs
        } else {
            frames[frameIndex - 1].gapMs
        }

    fun copyWithAnimation(
        rgbaBytes: ByteArray = this.rgbaBytes,
        frames: List<TerminalImageFrame> = this.frames,
        rootGapMs: Int = this.rootGapMs,
        currentFrameIndex: Int = this.currentFrameIndex,
        animationState: KittyAnimationState = this.animationState,
        loopCount: Int = this.loopCount,
        version: Long = this.version,
    ): TerminalImage = TerminalImage(
        id = id,
        imageNumber = imageNumber,
        widthPx = widthPx,
        heightPx = heightPx,
        rgbaBytes = rgbaBytes,
        encodedPngBytes = if (rgbaBytes === this.rgbaBytes) encodedPngBytes else null,
        version = version,
        frames = frames,
        rootGapMs = rootGapMs,
        currentFrameIndex = currentFrameIndex,
        animationState = animationState,
        loopCount = loopCount,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TerminalImage) return false
        return id == other.id && version == other.version
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + version.hashCode()
        return result
    }

    override fun toString(): String =
        "TerminalImage(id=$id, imageNumber=$imageNumber, widthPx=$widthPx, heightPx=$heightPx, " +
            "byteSize=$byteSize, frames=$totalFrameCount, version=$version)"
}

/**
 * Placement instance of a [TerminalImage] anchored to a character cell on the terminal grid.
 *
 * @property imageId ID of the referenced [TerminalImage].
 * @property placementId Client-assigned placement ID (0 if unassigned).
 * @property anchorLine Target absolute line (scrollback + screen row on primary, screen row on alternate).
 * @property col Target 0-based column.
 * @property cols Number of columns the image spans.
 * @property rows Number of rows the image spans.
 * @property srcX Source rectangle X offset in image pixels (0 = left).
 * @property srcY Source rectangle Y offset in image pixels (0 = top).
 * @property srcWidth Source rectangle width in image pixels (0 = full width).
 * @property srcHeight Source rectangle height in image pixels (0 = full height).
 * @property cellOffsetX Sub-cell horizontal pixel offset within the anchor cell.
 * @property cellOffsetY Sub-cell vertical pixel offset within the anchor cell.
 * @property zIndex Stacking order relative to cell background rects and text.
 * @property isVirtual Virtual placement flag (U=1); virtual placements do not advance the cursor.
 * @property parentImageId Parent image ID (`P=`) for relative placements, or `0` if standalone.
 * @property parentPlacementId Parent placement ID (`Q=`) for relative placements, or `0`.
 * @property relativeColOffset Column offset (`H=`) relative to the parent placement.
 * @property relativeRowOffset Row offset (`V=`) relative to the parent placement.
 */
data class TerminalImagePlacement(
    val imageId: Int,
    val placementId: Int = 0,
    val anchorLine: Int,
    val col: Int,
    val cols: Int,
    val rows: Int,
    val srcX: Int = 0,
    val srcY: Int = 0,
    val srcWidth: Int = 0,
    val srcHeight: Int = 0,
    val cellOffsetX: Int = 0,
    val cellOffsetY: Int = 0,
    val zIndex: Int = 0,
    val isVirtual: Boolean = false,
    val parentImageId: Int = 0,
    val parentPlacementId: Int = 0,
    val relativeColOffset: Int = 0,
    val relativeRowOffset: Int = 0,
)
