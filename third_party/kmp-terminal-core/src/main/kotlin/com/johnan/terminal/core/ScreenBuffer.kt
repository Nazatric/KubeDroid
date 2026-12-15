package com.johnan.terminal.core

/**
 * 2D terminal screen grid managing primary/alternate buffers, cursor state, scroll margins, and scrollback.
 */
class ScreenBuffer(
    initialRows: Int,
    initialCols: Int,
    private val maxScrollback: Int = 1000,
    private val maxImageMemoryBytes: Int = 32 * 1024 * 1024,
    private val autoWrapDefault: Boolean = true,
    private val tabStopInterval: Int = 8,
    private val graphemeClusteringDefault: Boolean = true,
) {
    var rows: Int = initialRows
        private set
    var cols: Int = initialCols
        private set

    private var primaryBuffer: Array<TerminalRow> = Array(rows) { TerminalRow(cols) }
    private var alternateBuffer: Array<TerminalRow> = Array(rows) { TerminalRow(cols) }
    private var buffer: Array<TerminalRow> = primaryBuffer
    private var isAlternateScreen: Boolean = false

    /** True while the alternate screen buffer is active (?47/?1047/?1049h). */
    val alternateScreenActive: Boolean get() = isAlternateScreen

    private val images = LinkedHashMap<Int, TerminalImage>()
    private var totalImageBytes: Int = 0
    private var nextInternalImageId: Int = 0x7FFF_0000
    private var nextImageVersion: Long = 1L
    private val primaryPlacements = ArrayList<TerminalImagePlacement>()
    private val alternatePlacements = ArrayList<TerminalImagePlacement>()

    var scrollTop: Int = 0
        internal set
    var scrollBottom: Int = rows - 1
        internal set

    private val scrollback: ArrayDeque<TerminalRow> = ArrayDeque()

    var scrollbackVersion: Long = 0
        private set

    var promptMarksVersion: Long = 0
        private set

    var graphicsVersion: Long = 0
        private set

    var cursorRow: Int = 0
        private set
    var cursorCol: Int = 0
        private set

    var cursorVisible: Boolean = true

    var autoWrapMode: Boolean = autoWrapDefault
        private set
    var graphemeClusteringEnabled: Boolean = graphemeClusteringDefault
        private set
    private var pendingWrap: Boolean = false
    private var tabStops: BooleanArray = createDefaultTabStops(initialCols, tabStopInterval)

    private var lastClusterRow: Int = -1
    private var lastClusterCol: Int = -1
    private var lastSignificantCodepoint: Int = 0
    private var lastClusterState: Int = CLUSTER_NONE
    private var lastClusterCanAcceptSkinTone: Boolean = false

    fun setGraphemeClusteringEnabled(enabled: Boolean) {
        graphemeClusteringEnabled = enabled
        if (!enabled) {
            resetGraphemeState()
        }
    }

    private fun resetGraphemeState() {
        lastClusterRow = -1
        lastClusterCol = -1
        lastSignificantCodepoint = 0
        lastClusterState = CLUSTER_NONE
        lastClusterCanAcceptSkinTone = false
    }

    private var currentForeground: TerminalColor = TerminalColor.Default
    private var currentBackground: TerminalColor = TerminalColor.Default
    private var currentBold: Boolean = false
    private var currentItalic: Boolean = false
    private var currentUnderline: Boolean = false
    private var currentUnderlineStyle: UnderlineStyle = UnderlineStyle.NONE
    private var currentReverse: Boolean = false
    private var currentDim: Boolean = false
    private var currentBlink: Boolean = false
    private var currentStrikethrough: Boolean = false
    private var currentOverline: Boolean = false
    private var currentConceal: Boolean = false
    private var currentUnderlineColor: TerminalColor = TerminalColor.Default

    var currentHyperlinkUrl: String? = null
        private set

    fun setHyperlinkUrl(url: String?) {
        currentHyperlinkUrl = url
    }

    private val promptMarks = ArrayList<PromptMark>()

    private var primaryKeyboardFlags: Int = 0
    private var alternateKeyboardFlags: Int = 0
    private val primaryKeyboardStack = IntArray(16)
    private var primaryKeyboardStackSize: Int = 0
    private val alternateKeyboardStack = IntArray(16)
    private var alternateKeyboardStackSize: Int = 0

    val kittyKeyboardFlags: Int
        get() = if (isAlternateScreen) alternateKeyboardFlags else primaryKeyboardFlags

    /**
     * Returns a deep, fully independent copy of this buffer: primary and alternate rows, scrollback, cursor,
     * saved cursor, scroll region, wrap state and current text attributes.
     *
     * Scrollback rows are shared by reference because they are immutable once inserted: every insertion
     * stores a fresh `copy()` and nothing mutates a stored row afterwards, including during reflow.
     */
    fun copy(): ScreenBuffer {
        val clone = ScreenBuffer(
            rows,
            cols,
            maxScrollback,
            maxImageMemoryBytes,
            autoWrapDefault,
            tabStopInterval,
            graphemeClusteringDefault,
        )
        clone.primaryBuffer = Array(primaryBuffer.size) { primaryBuffer[it].copy() }
        clone.alternateBuffer = Array(alternateBuffer.size) { alternateBuffer[it].copy() }
        clone.isAlternateScreen = isAlternateScreen
        clone.buffer = if (isAlternateScreen) clone.alternateBuffer else clone.primaryBuffer
        clone.scrollTop = scrollTop
        clone.scrollBottom = scrollBottom
        clone.scrollback.addAll(scrollback)
        clone.scrollbackVersion = scrollbackVersion
        clone.promptMarksVersion = promptMarksVersion
        clone.graphicsVersion = graphicsVersion
        clone.cursorRow = cursorRow
        clone.cursorCol = cursorCol
        clone.cursorVisible = cursorVisible
        clone.autoWrapMode = autoWrapMode
        clone.graphemeClusteringEnabled = graphemeClusteringEnabled
        clone.pendingWrap = pendingWrap
        clone.lastClusterRow = lastClusterRow
        clone.lastClusterCol = lastClusterCol
        clone.lastSignificantCodepoint = lastSignificantCodepoint
        clone.lastClusterState = lastClusterState
        clone.lastClusterCanAcceptSkinTone = lastClusterCanAcceptSkinTone
        clone.tabStops = tabStops.copyOf()
        clone.currentForeground = currentForeground
        clone.currentBackground = currentBackground
        clone.currentBold = currentBold
        clone.currentItalic = currentItalic
        clone.currentUnderline = currentUnderline
        clone.currentUnderlineStyle = currentUnderlineStyle
        clone.currentReverse = currentReverse
        clone.currentDim = currentDim
        clone.currentBlink = currentBlink
        clone.currentStrikethrough = currentStrikethrough
        clone.currentOverline = currentOverline
        clone.currentConceal = currentConceal
        clone.currentUnderlineColor = currentUnderlineColor
        clone.savedCursorRow = savedCursorRow
        clone.savedCursorCol = savedCursorCol
        clone.images.putAll(images)
        clone.totalImageBytes = totalImageBytes
        clone.nextInternalImageId = nextInternalImageId
        clone.nextImageVersion = nextImageVersion
        clone.primaryPlacements.addAll(primaryPlacements)
        clone.alternatePlacements.addAll(alternatePlacements)
        clone.currentHyperlinkUrl = currentHyperlinkUrl
        clone.promptMarks.addAll(promptMarks)
        clone.primaryKeyboardFlags = primaryKeyboardFlags
        clone.alternateKeyboardFlags = alternateKeyboardFlags
        clone.primaryKeyboardStackSize = primaryKeyboardStackSize
        clone.alternateKeyboardStackSize = alternateKeyboardStackSize
        primaryKeyboardStack.copyInto(clone.primaryKeyboardStack)
        alternateKeyboardStack.copyInto(clone.alternateKeyboardStack)
        // Every var in this class is copied above; rows/cols and maxScrollback come from the constructor.
        return clone
    }

    /**
     * Returns the cell at the given row and column index, or [TerminalCell.EMPTY] if out of bounds.
     */
    fun getCell(
        row: Int,
        col: Int,
    ): TerminalCell {
        if (row < 0 || row >= rows || col < 0 || col >= cols) {
            return TerminalCell.EMPTY
        }
        return buffer[row][col]
    }

    /**
     * Returns a copy of the cell row at the given row index.
     */
    fun getRow(row: Int): Array<TerminalCell> {
        if (row < 0 || row >= rows) {
            return Array(cols) { TerminalCell.EMPTY }
        }
        return buffer[row].copyOf()
    }

    /**
     * Returns a snapshot list containing copies of all active visible rows.
     */
    fun getAllRows(): List<Array<TerminalCell>> {
        val list = ArrayList<Array<TerminalCell>>(buffer.size)
        for (i in buffer.indices) {
            list.add(buffer[i].copyOf())
        }
        return list
    }

    /**
     * Returns true if the given row of the active screen soft-wrapped into the next row (its text continues
     * on the following row), or false if not or if [row] is out of bounds.
     */
    fun isRowWrapped(row: Int): Boolean = row in 0 until rows && buffer[row].isWrapped

    /**
     * Returns true if the scrollback row at [index] (`0 until scrollbackSize`) soft-wrapped into the next row.
     */
    fun isScrollbackRowWrapped(index: Int): Boolean =
        index in scrollback.indices && scrollback[index].isWrapped

    /**
     * Returns true if the absolute line [absLine] (`0 until scrollbackSize + rows`) soft-wrapped into the next row.
     */
    fun isLineWrapped(absLine: Int): Boolean = when {
        absLine < 0 -> false
        absLine < scrollback.size -> scrollback[absLine].isWrapped
        absLine < scrollback.size + rows -> buffer[absLine - scrollback.size].isWrapped
        else -> false
    }

    internal fun getTerminalRow(row: Int): TerminalRow = buffer[row]

    /**
     * Returns a lazily materialized snapshot list of rows currently in scrollback history.
     */
    fun getScrollback(): List<Array<TerminalCell>> {
        if (scrollback.isEmpty()) return emptyList()
        val snapshotRows = ArrayList<TerminalRow>(scrollback.size)
        snapshotRows.addAll(scrollback)
        return LazyScrollbackList(snapshotRows)
    }

    val scrollbackSize: Int get() = scrollback.size

    fun getImages(): Map<Int, TerminalImage> =
        if (images.isEmpty()) emptyMap() else LinkedHashMap(images)

    fun getImage(id: Int): TerminalImage? = images[id]

    fun findLatestImageByNumber(imageNumber: Int): TerminalImage? =
        images.values.lastOrNull { it.imageNumber == imageNumber }

    fun allocateInternalImageId(): Int = nextInternalImageId++

    fun nextVersion(): Long = nextImageVersion++

    fun getPlacements(): List<TerminalImagePlacement> {
        val list = if (isAlternateScreen) alternatePlacements else primaryPlacements
        return if (list.isEmpty()) emptyList() else list.toList()
    }

    fun storeImage(image: TerminalImage): Boolean {
        if (image.byteSize > maxImageMemoryBytes) return false
        val existing = images.remove(image.id)
        if (existing != null) {
            totalImageBytes -= existing.byteSize
        }
        while (totalImageBytes + image.byteSize > maxImageMemoryBytes && images.isNotEmpty()) {
            val oldestKey = images.keys.first()
            val evicted = images.remove(oldestKey)!!
            totalImageBytes -= evicted.byteSize
            primaryPlacements.removeAll { it.imageId == oldestKey && !it.isVirtual }
            alternatePlacements.removeAll { it.imageId == oldestKey && !it.isVirtual }
        }
        images[image.id] = image
        totalImageBytes += image.byteSize
        graphicsVersion++
        return true
    }

    fun addPlacement(placement: TerminalImagePlacement) {
        val activePlacements = if (isAlternateScreen) alternatePlacements else primaryPlacements
        if (placement.imageId > 0 && placement.placementId > 0) {
            activePlacements.removeAll { it.imageId == placement.imageId && it.placementId == placement.placementId }
        }
        activePlacements.add(placement)
        resyncChildPlacements(activePlacements, placement)
        graphicsVersion++
    }

    fun findPlacement(imageId: Int, placementId: Int = 0): TerminalImagePlacement? {
        if (imageId <= 0) return null
        val activePlacements = if (isAlternateScreen) alternatePlacements else primaryPlacements
        for (i in activePlacements.size - 1 downTo 0) {
            val p = activePlacements[i]
            if (p.imageId == imageId && (placementId == 0 || p.placementId == placementId)) {
                return p
            }
        }
        return null
    }

    fun wouldCreatePlacementCycle(
        imageId: Int,
        placementId: Int,
        parentImageId: Int,
        parentPlacementId: Int,
    ): Boolean {
        if (parentImageId <= 0) return false
        if (parentImageId == imageId &&
            (parentPlacementId == 0 || placementId == 0 || parentPlacementId == placementId)
        ) {
            return true
        }
        val activePlacements = if (isAlternateScreen) alternatePlacements else primaryPlacements
        var curImgId = parentImageId
        var curPlId = parentPlacementId
        var steps = 0
        val maxSteps = activePlacements.size + 1
        while (curImgId > 0 && steps < maxSteps) {
            val current = findPlacement(curImgId, curPlId) ?: return false
            val nextImg = current.parentImageId
            val nextPl = current.parentPlacementId
            if (nextImg <= 0) return false
            if (nextImg == imageId && (nextPl == 0 || placementId == 0 || nextPl == placementId)) {
                return true
            }
            curImgId = nextImg
            curPlId = nextPl
            steps++
        }
        return false
    }

    private fun resyncChildPlacements(
        activePlacements: MutableList<TerminalImagePlacement>,
        parent: TerminalImagePlacement,
        visitedDepth: Int = 0,
    ) {
        if (visitedDepth > activePlacements.size) return
        val updatedChildren = ArrayList<TerminalImagePlacement>()
        for (i in 0 until activePlacements.size) {
            val child = activePlacements[i]
            if (child.parentImageId == parent.imageId &&
                (child.parentPlacementId == 0 || child.parentPlacementId == parent.placementId)
            ) {
                val nextAnchor = parent.anchorLine + child.relativeRowOffset
                val nextCol = parent.col + child.relativeColOffset
                if (child.anchorLine != nextAnchor || child.col != nextCol) {
                    val updated = child.copy(anchorLine = nextAnchor, col = nextCol)
                    activePlacements[i] = updated
                    updatedChildren.add(updated)
                }
            }
        }
        for (i in 0 until updatedChildren.size) {
            resyncChildPlacements(activePlacements, updatedChildren[i], visitedDepth + 1)
        }
    }

    fun updateImageAnimation(
        imageId: Int,
        transform: (TerminalImage) -> TerminalImage,
    ): Boolean {
        val existing = images[imageId] ?: return false
        val updated = transform(existing)
        val newSize = updated.byteSize
        if (newSize > maxImageMemoryBytes) return false
        val delta = newSize - existing.byteSize
        while (totalImageBytes + delta > maxImageMemoryBytes && images.size > 1) {
            val oldestOtherKey = images.keys.firstOrNull { it != imageId } ?: break
            val evicted = images.remove(oldestOtherKey) ?: break
            totalImageBytes -= evicted.byteSize
            primaryPlacements.removeAll { it.imageId == oldestOtherKey && !it.isVirtual }
            alternatePlacements.removeAll { it.imageId == oldestOtherKey && !it.isVirtual }
        }
        if (totalImageBytes + delta > maxImageMemoryBytes) return false
        images[imageId] = updated
        totalImageBytes += delta
        graphicsVersion++
        return true
    }

    fun deleteKittyGraphics(
        mode: Char,
        id: Int = 0,
        imageNumber: Int = 0,
        placementId: Int = 0,
        x: Int = 0,
        y: Int = 0,
        z: Int = 0,
    ) {
        val activePlacements = if (isAlternateScreen) alternatePlacements else primaryPlacements
        val currentScreenRowOffset = if (isAlternateScreen) 0 else scrollback.size
        val isUppercase = mode.isUpperCase()
        val lowerMode = mode.lowercaseChar()

        if (lowerMode == 'f') {
            val targetIds = when {
                id > 0 -> listOf(id)
                imageNumber > 0 -> images.values.filter { it.imageNumber == imageNumber }.map { it.id }
                else -> images.keys.toList()
            }
            for (imgId in targetIds) {
                val img = images[imgId] ?: continue
                if (img.frames.isNotEmpty()) {
                    val freedBytes = img.frames.sumOf { it.rgbaBytes.size }
                    totalImageBytes -= freedBytes
                    images[imgId] = img.copyWithAnimation(
                        frames = emptyList(),
                        currentFrameIndex = 0,
                        animationState = KittyAnimationState.STOPPED,
                        version = nextVersion(),
                    )
                }
            }
            graphicsVersion++
            return
        }

        val removedCandidateIds = mutableSetOf<Int>()
        if (lowerMode == 'i' && id > 0) {
            removedCandidateIds.add(id)
        } else if (lowerMode == 'n' && imageNumber > 0) {
            for ((imgId, img) in images) {
                if (img.imageNumber == imageNumber) {
                    removedCandidateIds.add(imgId)
                }
            }
        }

        val removedPlacements = ArrayList<TerminalImagePlacement>()
        val iterator = activePlacements.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            val matches = when (lowerMode) {
                'a' -> !p.isVirtual
                'i' -> p.imageId == id && (placementId == 0 || p.placementId == placementId)
                'n' -> {
                    val img = images[p.imageId]
                    img != null && img.imageNumber == imageNumber
                }
                'c' -> {
                    val cursorAbsLine = currentScreenRowOffset + cursorRow
                    cursorCol in p.col until (p.col + p.cols) &&
                        cursorAbsLine in p.anchorLine until (p.anchorLine + p.rows)
                }
                'p' -> {
                    val cellCol = x - 1
                    val cellAbsLine = currentScreenRowOffset + (y - 1)
                    cellCol in p.col until (p.col + p.cols) &&
                        cellAbsLine in p.anchorLine until (p.anchorLine + p.rows)
                }
                'x' -> (x - 1) in p.col until (p.col + p.cols)
                'y' -> (currentScreenRowOffset + y - 1) in p.anchorLine until (p.anchorLine + p.rows)
                'z' -> p.zIndex == z
                else -> false
            }
            if (matches) {
                iterator.remove()
                removedPlacements.add(p)
                removedCandidateIds.add(p.imageId)
            }
        }

        if (removedPlacements.isNotEmpty()) {
            var idx = 0
            while (idx < removedPlacements.size) {
                val parent = removedPlacements[idx++]
                val childIter = activePlacements.iterator()
                while (childIter.hasNext()) {
                    val child = childIter.next()
                    if (child.parentImageId == parent.imageId &&
                        (child.parentPlacementId == 0 || child.parentPlacementId == parent.placementId)
                    ) {
                        childIter.remove()
                        removedPlacements.add(child)
                        removedCandidateIds.add(child.imageId)
                    }
                }
            }
        }

        if (isUppercase) {
            for (candidateId in removedCandidateIds) {
                val stillReferenced = primaryPlacements.any { it.imageId == candidateId } ||
                    alternatePlacements.any { it.imageId == candidateId }
                if (!stillReferenced) {
                    val removed = images.remove(candidateId)
                    if (removed != null) {
                        totalImageBytes -= removed.byteSize
                    }
                }
            }
        }
        graphicsVersion++
    }

    internal fun getScrollbackRow(index: Int): Array<TerminalCell> = scrollback[index].copyOf()

    internal fun getScrollbackTerminalRow(index: Int): TerminalRow = scrollback[index]

    private fun cleanPairedHalf(row: TerminalRow, col: Int) {
        if (col < 0 || col >= cols) return
        if (row.isWideSpacerAt(col) && col > 0) {
            row.clearCells(col - 1, col)
        }
        if (row.widthAt(col) == 2 && col + 1 < cols) {
            row.clearCells(col + 1, col + 2)
        }
    }

    /**
     * Writes a 32-bit Unicode [codepoint] at the current cursor position with active attributes,
     * supporting fullwidth/CJK/emoji characters and handling DECAWM auto-wrap.
     */
    fun writeCodepoint(codepoint: Int) {
        val w = UnicodeWidth.wcwidth(codepoint)
        if (w <= 0) {
            val diagIdx = KittyUnicodePlaceholders.diacriticToIndex(codepoint)
            if (diagIdx >= 0) {
                val targetRowIdx = if (lastClusterRow in 0 until rows) lastClusterRow else cursorRow
                val targetCol = if (lastClusterRow in 0 until rows && lastClusterCol in 0 until cols) {
                    lastClusterCol
                } else if (pendingWrap) {
                    cursorCol
                } else {
                    cursorCol - 1
                }
                if (targetRowIdx in 0 until rows && targetCol in 0 until cols) {
                    val targetRow = buffer[targetRowIdx]
                    if (targetRow.codepoints[targetCol] == KITTY_PLACEHOLDER_CODEPOINT) {
                        val prevInfo = targetRow.getKittyPlaceholderInfo(targetCol)
                        if (KittyUnicodePlaceholders.getDiacriticCount(prevInfo) < 3) {
                            targetRow.setKittyPlaceholderInfo(
                                targetCol,
                                KittyUnicodePlaceholders.appendDiacriticIndex(prevInfo, diagIdx),
                            )
                            targetRow.incrementVersion()
                        }
                        return
                    }
                }
            }

            if (codepoint == 0 || codepoint < 0x20 || codepoint in 0x7F..0x9F) {
                return
            }
            if (lastClusterRow !in 0 until rows || lastClusterCol !in 0 until cols) {
                return
            }

            val targetRow = buffer[lastClusterRow]
            if (targetRow.codepoints[lastClusterCol] == KITTY_PLACEHOLDER_CODEPOINT) {
                return
            }
            when (codepoint) {
                UnicodeWidth.VS16 -> {
                    if (targetRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                        targetRow.incrementVersion()
                    }
                    val baseCp = targetRow.codepoints[lastClusterCol]
                    if (graphemeClusteringEnabled &&
                        targetRow.widthAt(lastClusterCol) == 1 &&
                        UnicodeWidth.canPromoteWithVs16(baseCp)
                    ) {
                        promoteLastClusterToWide()
                    }
                    if (UnicodeWidth.isExtendedPictographic(baseCp)) {
                        lastClusterState = CLUSTER_EXT_PICTOGRAPHIC
                    }
                }
                UnicodeWidth.VS15 -> {
                    val hadNoExtra = targetRow.getExtraCluster(lastClusterCol) == null
                    if (targetRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                        targetRow.incrementVersion()
                    }
                    val baseCp = targetRow.codepoints[lastClusterCol]
                    if (hadNoExtra &&
                        graphemeClusteringEnabled &&
                        targetRow.widthAt(lastClusterCol) == 2 &&
                        UnicodeWidth.canDemoteWithVs15(baseCp)
                    ) {
                        demoteLastClusterToNarrow()
                    }
                }
                UnicodeWidth.ZWJ -> {
                    if (targetRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                        targetRow.incrementVersion()
                    }
                    if (graphemeClusteringEnabled && lastClusterState == CLUSTER_EXT_PICTOGRAPHIC) {
                        lastClusterState = CLUSTER_EXT_PICTOGRAPHIC_ZWJ
                    }
                }
                else -> {
                    if (targetRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                        targetRow.incrementVersion()
                    }
                }
            }
            return
        }

        if (graphemeClusteringEnabled && lastClusterRow in 0 until rows && lastClusterCol in 0 until cols) {
            val clusterRow = buffer[lastClusterRow]
            if (lastClusterState == CLUSTER_EXT_PICTOGRAPHIC_ZWJ && UnicodeWidth.isExtendedPictographic(codepoint)) {
                if (clusterRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                    clusterRow.incrementVersion()
                }
                if (clusterRow.widthAt(lastClusterCol) == 1) {
                    promoteLastClusterToWide()
                }
                lastSignificantCodepoint = codepoint
                lastClusterState = CLUSTER_EXT_PICTOGRAPHIC
                lastClusterCanAcceptSkinTone = UnicodeWidth.isEmojiModifierBase(codepoint)
                return
            }
            if (UnicodeWidth.isEmojiModifier(codepoint) && lastClusterCanAcceptSkinTone) {
                if (clusterRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                    clusterRow.incrementVersion()
                }
                if (clusterRow.widthAt(lastClusterCol) == 1) {
                    promoteLastClusterToWide()
                }
                lastClusterCanAcceptSkinTone = false
                return
            }
            if (lastClusterState == CLUSTER_REGIONAL_INDICATOR_ODD && UnicodeWidth.isRegionalIndicator(codepoint)) {
                if (clusterRow.appendExtraCodepoint(lastClusterCol, codepoint)) {
                    clusterRow.incrementVersion()
                }
                lastClusterState = CLUSTER_NORMAL
                return
            }
        }

        if (pendingWrap) {
            buffer[cursorRow].isWrapped = true
            cursorCol = 0
            cursorRow++
            if (cursorRow > scrollBottom) {
                scrollUp()
                cursorRow = scrollBottom
            } else if (cursorRow >= rows) {
                cursorRow = rows - 1
            }
            pendingWrap = false
        }

        if (w == 2 && cursorCol == cols - 1 && cols >= 2) {
            if (autoWrapMode) {
                val row = buffer[cursorRow]
                if (row.clearCells(cursorCol, cursorCol + 1)) {
                    row.incrementVersion()
                }
                row.isWrapped = true
                row.wrappedForWideChar = true
                cursorCol = 0
                cursorRow++
                if (cursorRow > scrollBottom) {
                    scrollUp()
                    cursorRow = scrollBottom
                } else if (cursorRow >= rows) {
                    cursorRow = rows - 1
                }
            } else {
                return
            }
        }

        if (cursorRow in 0 until rows && cursorCol in 0 until cols) {
            val writtenCol = cursorCol
            val row = buffer[cursorRow]
            cleanPairedHalf(row, writtenCol)
            if (w == 2 && writtenCol + 1 < cols) {
                cleanPairedHalf(row, writtenCol + 1)
            }

            val fgRawColor = TerminalColor.toRawColorInt(currentForeground)
            val bgRawColor = TerminalColor.toRawColorInt(currentBackground)
            val ucRawColor = TerminalColor.toRawColorInt(currentUnderlineColor)
            val primaryAttrs = TerminalRow.packAttrs(
                bold = currentBold,
                italic = currentItalic,
                underline = currentUnderline,
                reverse = currentReverse,
                dim = currentDim,
                blink = currentBlink,
                strikethrough = currentStrikethrough,
                overline = currentOverline,
                conceal = currentConceal,
                width = w,
                isWideSpacer = false,
                underlineStyle = currentUnderlineStyle,
            )
            var changed = row.setPrimitiveCell(
                index = writtenCol,
                codepoint = codepoint,
                fgRawColor = fgRawColor,
                bgRawColor = bgRawColor,
                packedAttrs = primaryAttrs,
                underlineColorRaw = ucRawColor,
                hyperlinkUrl = currentHyperlinkUrl,
            )

            if (w == 2 && writtenCol + 1 < cols) {
                val spacerAttrs = TerminalRow.packAttrs(
                    bold = currentBold,
                    italic = currentItalic,
                    underline = currentUnderline,
                    reverse = currentReverse,
                    dim = currentDim,
                    blink = currentBlink,
                    strikethrough = currentStrikethrough,
                    overline = currentOverline,
                    conceal = currentConceal,
                    width = 0,
                    isWideSpacer = true,
                    underlineStyle = currentUnderlineStyle,
                )
                if (row.setPrimitiveCell(
                        index = writtenCol + 1,
                        codepoint = ' '.code,
                        fgRawColor = fgRawColor,
                        bgRawColor = bgRawColor,
                        packedAttrs = spacerAttrs,
                        underlineColorRaw = ucRawColor,
                        hyperlinkUrl = currentHyperlinkUrl,
                    )
                ) {
                    changed = true
                }
            }

            if (changed) {
                row.incrementVersion()
            }

            lastClusterRow = cursorRow
            lastClusterCol = writtenCol
            lastSignificantCodepoint = codepoint
            lastClusterCanAcceptSkinTone = UnicodeWidth.isEmojiModifierBase(codepoint)
            lastClusterState = when {
                UnicodeWidth.isRegionalIndicator(codepoint) -> CLUSTER_REGIONAL_INDICATOR_ODD
                UnicodeWidth.isExtendedPictographic(codepoint) -> CLUSTER_EXT_PICTOGRAPHIC
                else -> CLUSTER_NORMAL
            }
        }

        cursorCol += w

        if (cursorCol >= cols) {
            if (autoWrapMode) {
                pendingWrap = true
                cursorCol = cols - 1
            } else {
                cursorCol = cols - 1
            }
        }
    }

    private fun promoteLastClusterToWide() {
        val rowIdx = lastClusterRow
        val colIdx = lastClusterCol
        if (rowIdx !in 0 until rows || colIdx !in 0 until cols) return

        if (colIdx + 1 < cols) {
            val row = buffer[rowIdx]
            cleanPairedHalf(row, colIdx + 1)
            row.setWidthFlag(colIdx, wide = true)

            val fg = row.fgRaw[colIdx]
            val bg = row.bgRaw[colIdx]
            val baseAttrs = row.attrs[colIdx]
            val spacerAttrs = (baseAttrs and TerminalRow.ATTR_WIDE_CHAR.inv()) or TerminalRow.ATTR_WIDE_SPACER
            val uc = row.underlineColors?.get(colIdx) ?: TerminalColor.RAW_COLOR_DEFAULT
            val hl = row.hyperlinks?.get(colIdx)
            row.setPrimitiveCell(
                index = colIdx + 1,
                codepoint = ' '.code,
                fgRawColor = fg,
                bgRawColor = bg,
                packedAttrs = spacerAttrs,
                underlineColorRaw = uc,
                hyperlinkUrl = hl,
                extraCluster = null,
            )
            row.incrementVersion()

            cursorRow = rowIdx
            if (colIdx + 2 >= cols) {
                cursorCol = cols - 1
                pendingWrap = autoWrapMode
            } else {
                cursorCol = colIdx + 2
                pendingWrap = false
            }
        } else if (cols >= 2) {
            if (!autoWrapMode) return
            val oldRow = buffer[rowIdx]
            val cp = oldRow.codepoints[colIdx]
            val fg = oldRow.fgRaw[colIdx]
            val bg = oldRow.bgRaw[colIdx]
            val baseAttrs = (oldRow.attrs[colIdx] and TerminalRow.ATTR_WIDE_SPACER.inv()) or TerminalRow.ATTR_WIDE_CHAR
            val uc = oldRow.underlineColors?.get(colIdx) ?: TerminalColor.RAW_COLOR_DEFAULT
            val kitty = oldRow.getKittyPlaceholderInfo(colIdx)
            val hl = oldRow.hyperlinks?.get(colIdx)
            val extra = oldRow.getExtraCluster(colIdx)

            val savedSigCp = lastSignificantCodepoint
            val savedState = lastClusterState
            val savedSkinTone = lastClusterCanAcceptSkinTone

            if (oldRow.clearCells(colIdx, colIdx + 1)) {
                oldRow.incrementVersion()
            }
            oldRow.isWrapped = true
            oldRow.wrappedForWideChar = true

            var newRowIdx = rowIdx + 1
            if (newRowIdx > scrollBottom) {
                scrollUp()
                newRowIdx = scrollBottom
            } else if (newRowIdx >= rows) {
                newRowIdx = rows - 1
            }

            val newRow = buffer[newRowIdx]
            cleanPairedHalf(newRow, 0)
            cleanPairedHalf(newRow, 1)
            newRow.setPrimitiveCell(
                index = 0,
                codepoint = cp,
                fgRawColor = fg,
                bgRawColor = bg,
                packedAttrs = baseAttrs,
                underlineColorRaw = uc,
                kittyInfo = kitty,
                hyperlinkUrl = hl,
                extraCluster = extra,
            )
            val spacerAttrs = (baseAttrs and TerminalRow.ATTR_WIDE_CHAR.inv()) or TerminalRow.ATTR_WIDE_SPACER
            newRow.setPrimitiveCell(
                index = 1,
                codepoint = ' '.code,
                fgRawColor = fg,
                bgRawColor = bg,
                packedAttrs = spacerAttrs,
                underlineColorRaw = uc,
                hyperlinkUrl = hl,
                extraCluster = null,
            )
            newRow.incrementVersion()

            lastClusterRow = newRowIdx
            lastClusterCol = 0
            lastSignificantCodepoint = savedSigCp
            lastClusterState = savedState
            lastClusterCanAcceptSkinTone = savedSkinTone

            cursorRow = newRowIdx
            if (cols == 2) {
                cursorCol = 1
                pendingWrap = true
            } else {
                cursorCol = 2
                pendingWrap = false
            }
        }
    }

    private fun demoteLastClusterToNarrow() {
        val rowIdx = lastClusterRow
        val colIdx = lastClusterCol
        if (rowIdx !in 0 until rows || colIdx !in 0 until cols) return

        val row = buffer[rowIdx]
        row.setWidthFlag(colIdx, wide = false)
        if (colIdx + 1 < cols && row.isWideSpacerAt(colIdx + 1)) {
            row.clearCells(colIdx + 1, colIdx + 2)
        }
        row.incrementVersion()

        cursorRow = rowIdx
        cursorCol = (colIdx + 1).coerceAtMost(cols - 1)
        pendingWrap = false
    }

    /**
     * Writes a single character at the current cursor position with active attributes, handling DECAWM auto-wrap.
     */
    fun writeChar(char: Char) {
        writeCodepoint(char.code)
    }

    /**
     * Writes a batch of characters sequentially starting at cursor position with active attributes.
     */
    fun writeText(text: CharSequence) {
        val len = text.length
        if (len == 0) return

        var needsGraphemeOrWidePath = false
        for (k in 0 until len) {
            val code = text[k].code
            if (code < 0x20 || code >= 0x7F) {
                needsGraphemeOrWidePath = true
                break
            }
        }

        if (needsGraphemeOrWidePath) {
            var idx = 0
            while (idx < len) {
                val c = text[idx]
                val cp = if (c.isHighSurrogate() && idx + 1 < len && text[idx + 1].isLowSurrogate()) {
                    val high = c.code
                    val low = text[idx + 1].code
                    idx += 2
                    ((high - 0xD800) shl 10) + (low - 0xDC00) + 0x10000
                } else {
                    idx++
                    c.code
                }
                writeCodepoint(cp)
            }
            return
        }

        var lastWrittenRow = -1
        var lastWrittenCol = -1
        var i = 0
        while (i < len) {
            if (pendingWrap) {
                buffer[cursorRow].isWrapped = true
                cursorCol = 0
                cursorRow++
                if (cursorRow > scrollBottom) {
                    scrollUp()
                    cursorRow = scrollBottom
                } else if (cursorRow >= rows) {
                    cursorRow = rows - 1
                }
                pendingWrap = false
            }

            if (cursorRow < 0 || cursorRow >= rows) {
                cursorRow = cursorRow.coerceIn(0, rows - 1)
            }

            if (cursorCol >= cols) cursorCol = cols - 1
            if (cursorCol < 0) cursorCol = 0

            val space = cols - cursorCol
            val remaining = len - i
            val count = minOf(space, remaining)

            val fgRawColor = TerminalColor.toRawColorInt(currentForeground)
            val bgRawColor = TerminalColor.toRawColorInt(currentBackground)
            val ucRawColor = TerminalColor.toRawColorInt(currentUnderlineColor)
            val hl = currentHyperlinkUrl
            val packedAttrs = TerminalRow.packAttrs(
                bold = currentBold,
                italic = currentItalic,
                underline = currentUnderline,
                reverse = currentReverse,
                dim = currentDim,
                blink = currentBlink,
                strikethrough = currentStrikethrough,
                overline = currentOverline,
                conceal = currentConceal,
                width = 1,
                isWideSpacer = false,
                underlineStyle = currentUnderlineStyle,
            )

            val currentRow = buffer[cursorRow]
            var changed = false
            for (k in 0 until count) {
                val col = cursorCol + k
                cleanPairedHalf(currentRow, col)
                if (currentRow.setPrimitiveCell(
                        index = col,
                        codepoint = text[i + k].code,
                        fgRawColor = fgRawColor,
                        bgRawColor = bgRawColor,
                        packedAttrs = packedAttrs,
                        underlineColorRaw = ucRawColor,
                        hyperlinkUrl = hl,
                    )
                ) {
                    changed = true
                }
            }
            if (changed) {
                currentRow.incrementVersion()
            }

            if (count > 0) {
                lastWrittenRow = cursorRow
                lastWrittenCol = cursorCol + count - 1
            }

            cursorCol += count
            i += count

            if (cursorCol >= cols) {
                if (autoWrapMode) {
                    pendingWrap = true
                    cursorCol = cols - 1
                } else {
                    cursorCol = cols - 1
                }
            }
        }

        if (lastWrittenRow in 0 until rows && lastWrittenCol in 0 until cols) {
            lastClusterRow = lastWrittenRow
            lastClusterCol = lastWrittenCol
            lastSignificantCodepoint = text[len - 1].code
            lastClusterState = CLUSTER_NORMAL
            lastClusterCanAcceptSkinTone = false
        }
    }

    /**
     * Sets absolute cursor position. If [originMode] is true, position is relative to scrolling margins.
     */
    fun setCursorPosition(
        row: Int,
        col: Int,
        originMode: Boolean = false,
    ) {
        pendingWrap = false
        resetGraphemeState()
        val finalRow =
            if (originMode) {
                (scrollTop + row).coerceIn(scrollTop, scrollBottom)
            } else {
                row.coerceIn(0, rows - 1)
            }
        cursorRow = finalRow
        cursorCol = col.coerceIn(0, cols - 1)
    }

    fun moveCursor(
        deltaRow: Int,
        deltaCol: Int,
    ) {
        pendingWrap = false
        resetGraphemeState()
        cursorRow = (cursorRow + deltaRow).coerceIn(0, rows - 1)
        cursorCol = (cursorCol + deltaCol).coerceIn(0, cols - 1)
    }

    fun carriageReturn() {
        pendingWrap = false
        resetGraphemeState()
        cursorCol = 0
    }

    fun lineFeed() {
        pendingWrap = false
        resetGraphemeState()
        cursorRow++
        if (cursorRow >= scrollTop && cursorRow > scrollBottom) {
            scrollUp()
            cursorRow = scrollBottom
        } else if (cursorRow >= rows) {
            cursorRow = rows - 1
        }
    }

    fun cursorUp(count: Int = 1) {
        pendingWrap = false
        resetGraphemeState()
        val newRow = cursorRow - count
        if (cursorRow >= scrollTop && newRow < scrollTop) {
            scrollDown()
            cursorRow = scrollTop
        } else {
            cursorRow = newRow.coerceAtLeast(0)
        }
    }

    fun cursorDown(count: Int = 1) {
        pendingWrap = false
        resetGraphemeState()
        cursorRow = (cursorRow + count).coerceAtMost(rows - 1)
    }

    fun cursorForward(count: Int = 1) {
        pendingWrap = false
        resetGraphemeState()
        cursorCol = (cursorCol + count).coerceAtMost(cols - 1)
    }

    fun cursorBackward(count: Int = 1) {
        pendingWrap = false
        resetGraphemeState()
        cursorCol = (cursorCol - count).coerceAtLeast(0)
    }

    fun clearScrollback() {
        resetGraphemeState()
        if (scrollback.isEmpty()) return
        val removed = scrollback.size
        scrollback.clear()
        scrollbackVersion++
        if (primaryPlacements.isNotEmpty()) {
            val iter = primaryPlacements.listIterator()
            while (iter.hasNext()) {
                val p = iter.next()
                val updated = p.copy(anchorLine = p.anchorLine - removed)
                if (updated.anchorLine + updated.rows <= 0) {
                    iter.remove()
                } else {
                    iter.set(updated)
                }
            }
            graphicsVersion++
        }
        if (promptMarks.isNotEmpty()) {
            val markIter = promptMarks.listIterator()
            while (markIter.hasNext()) {
                val m = markIter.next()
                if (m.absLine - removed < 0) {
                    markIter.remove()
                } else {
                    markIter.set(m.copy(absLine = m.absLine - removed))
                }
            }
            promptMarksVersion++
        }
    }

    fun clearScreen() {
        pendingWrap = false
        resetGraphemeState()
        val activePlacements = if (isAlternateScreen) alternatePlacements else primaryPlacements
        if (activePlacements.removeAll { !it.isVirtual }) {
            graphicsVersion++
        }
        for (row in 0 until rows) {
            val terminalRow = buffer[row]
            if (terminalRow.clearCells(0, cols)) {
                terminalRow.incrementVersion()
            }
        }
    }

    fun clearToEndOfScreen() {
        pendingWrap = false
        resetGraphemeState()
        val currentRow = buffer[cursorRow]
        cleanPairedHalf(currentRow, cursorCol)
        if (currentRow.clearCells(cursorCol, cols)) {
            currentRow.incrementVersion()
        }

        for (row in (cursorRow + 1) until rows) {
            val terminalRow = buffer[row]
            if (terminalRow.clearCells(0, cols)) {
                terminalRow.incrementVersion()
            }
        }
    }

    fun clearToStartOfScreen() {
        pendingWrap = false
        resetGraphemeState()
        for (row in 0 until cursorRow) {
            val terminalRow = buffer[row]
            if (terminalRow.clearCells(0, cols)) {
                terminalRow.incrementVersion()
            }
        }
        val currentRow = buffer[cursorRow]
        cleanPairedHalf(currentRow, cursorCol)
        if (currentRow.clearCells(0, cursorCol + 1)) {
            currentRow.incrementVersion()
        }
    }

    fun clearLine() {
        pendingWrap = false
        resetGraphemeState()
        val currentRow = buffer[cursorRow]
        if (currentRow.clearCells(0, cols)) {
            currentRow.incrementVersion()
        }
    }

    fun clearToEndOfLine() {
        pendingWrap = false
        resetGraphemeState()
        val currentRow = buffer[cursorRow]
        cleanPairedHalf(currentRow, cursorCol)
        if (currentRow.clearCells(cursorCol, cols)) {
            currentRow.incrementVersion()
        }
    }

    fun clearToStartOfLine() {
        pendingWrap = false
        resetGraphemeState()
        val currentRow = buffer[cursorRow]
        cleanPairedHalf(currentRow, cursorCol)
        if (currentRow.clearCells(0, cursorCol + 1)) {
            currentRow.incrementVersion()
        }
    }

    fun scrollUp(lines: Int) {
        val count = lines.coerceAtMost(scrollBottom - scrollTop + 1)
        repeat(count) { scrollUp() }
    }

    private fun scrollUp() {
        resetGraphemeState()
        if (scrollTop == 0 && scrollBottom == rows - 1) {
            if (isAlternateScreen) {
                if (alternatePlacements.isNotEmpty()) {
                    val iter = alternatePlacements.listIterator()
                    while (iter.hasNext()) {
                        val p = iter.next()
                        val updated = p.copy(anchorLine = p.anchorLine - 1)
                        if (updated.anchorLine + updated.rows <= 0) {
                            iter.remove()
                        } else {
                            iter.set(updated)
                        }
                    }
                    graphicsVersion++
                }
            } else {
                val droppingScrollback = maxScrollback == 0 || scrollback.size >= maxScrollback
                if (droppingScrollback && primaryPlacements.isNotEmpty()) {
                    val iter = primaryPlacements.listIterator()
                    while (iter.hasNext()) {
                        val p = iter.next()
                        val updated = p.copy(anchorLine = p.anchorLine - 1)
                        if (updated.anchorLine + updated.rows <= 0) {
                            iter.remove()
                        } else {
                            iter.set(updated)
                        }
                    }
                    graphicsVersion++
                }
                if (droppingScrollback && promptMarks.isNotEmpty()) {
                    val markIter = promptMarks.listIterator()
                    while (markIter.hasNext()) {
                        val m = markIter.next()
                        if (m.absLine - 1 < 0) {
                            markIter.remove()
                        } else {
                            markIter.set(m.copy(absLine = m.absLine - 1))
                        }
                    }
                    promptMarksVersion++
                }
                if (maxScrollback > 0) {
                    if (scrollback.size >= maxScrollback) {
                        scrollback.removeFirst()
                    }
                    scrollback.addLast(buffer[scrollTop].copy())
                    scrollbackVersion++
                }
            }
        }

        val topRow = buffer[scrollTop]
        for (row in scrollTop until scrollBottom) {
            buffer[row] = buffer[row + 1]
        }

        if (topRow.clearCells(0, cols)) {
            topRow.incrementVersion()
        }
        buffer[scrollBottom] = topRow
    }

    fun scrollDown(lines: Int) {
        val count = lines.coerceAtMost(scrollBottom - scrollTop + 1)
        repeat(count) { scrollDown() }
    }

    fun scrollDown() {
        resetGraphemeState()
        val bottomRow = buffer[scrollBottom]
        for (row in scrollBottom downTo scrollTop + 1) {
            buffer[row] = buffer[row - 1]
        }

        if (bottomRow.clearCells(0, cols)) {
            bottomRow.incrementVersion()
        }
        buffer[scrollTop] = bottomRow
    }

    fun setTextAttributes(
        foreground: TerminalColor? = null,
        background: TerminalColor? = null,
        bold: Boolean? = null,
        italic: Boolean? = null,
        underline: Boolean? = null,
        reverse: Boolean? = null,
        dim: Boolean? = null,
        blink: Boolean? = null,
        strikethrough: Boolean? = null,
        overline: Boolean? = null,
        conceal: Boolean? = null,
        underlineColor: TerminalColor? = null,
        underlineStyle: UnderlineStyle? = null,
    ) {
        foreground?.let { currentForeground = it }
        background?.let { currentBackground = it }
        bold?.let { currentBold = it }
        italic?.let { currentItalic = it }
        underline?.let {
            currentUnderline = it
            if (!it) {
                currentUnderlineStyle = UnderlineStyle.NONE
            } else if (underlineStyle == null && currentUnderlineStyle == UnderlineStyle.NONE) {
                currentUnderlineStyle = UnderlineStyle.SINGLE
            }
        }
        underlineStyle?.let {
            currentUnderlineStyle = it
            currentUnderline = it != UnderlineStyle.NONE
        }
        reverse?.let { currentReverse = it }
        dim?.let { currentDim = it }
        blink?.let { currentBlink = it }
        strikethrough?.let { currentStrikethrough = it }
        overline?.let { currentOverline = it }
        conceal?.let { currentConceal = it }
        underlineColor?.let { currentUnderlineColor = it }
    }

    fun resetTextAttributes() {
        currentForeground = TerminalColor.Default
        currentBackground = TerminalColor.Default
        currentBold = false
        currentItalic = false
        currentUnderline = false
        currentUnderlineStyle = UnderlineStyle.NONE
        currentReverse = false
        currentDim = false
        currentBlink = false
        currentStrikethrough = false
        currentOverline = false
        currentConceal = false
        currentUnderlineColor = TerminalColor.Default
    }

    fun formatCurrentSgr(): String {
        val sb = StringBuilder("0")
        if (currentBold) sb.append(";1")
        if (currentDim) sb.append(";2")
        if (currentItalic) sb.append(";3")
        if (currentUnderline || currentUnderlineStyle != UnderlineStyle.NONE) {
            if (currentUnderlineStyle == UnderlineStyle.SINGLE || currentUnderlineStyle == UnderlineStyle.NONE) {
                sb.append(";4")
            } else {
                sb.append(";4:").append(currentUnderlineStyle.ordinal)
            }
        }
        if (currentBlink) sb.append(";5")
        if (currentReverse) sb.append(";7")
        if (currentConceal) sb.append(";8")
        if (currentStrikethrough) sb.append(";9")
        if (currentOverline) sb.append(";53")
        appendSgrColor(sb, currentForeground, isBackground = false)
        appendSgrColor(sb, currentBackground, isBackground = true)
        when (val uc = currentUnderlineColor) {
            is TerminalColor.Default -> Unit
            is TerminalColor.Standard -> sb.append(";58;5;").append(uc.code)
            is TerminalColor.Palette256 -> sb.append(";58;5;").append(uc.code)
            is TerminalColor.Rgb -> sb.append(";58;2;").append(uc.r).append(';').append(uc.g).append(';').append(uc.b)
        }
        return sb.toString()
    }

    private fun appendSgrColor(
        sb: StringBuilder,
        color: TerminalColor,
        isBackground: Boolean,
    ) {
        when (color) {
            is TerminalColor.Default -> Unit
            is TerminalColor.Standard -> {
                val base = if (isBackground) 40 else 30
                val brightBase = if (isBackground) 100 else 90
                when (color.code) {
                    in 0..7 -> sb.append(';').append(base + color.code)
                    in 8..15 -> sb.append(';').append(brightBase + (color.code - 8))
                    else -> sb.append(';').append(if (isBackground) "48;5;" else "38;5;").append(color.code)
                }
            }
            is TerminalColor.Palette256 -> {
                sb.append(';').append(if (isBackground) "48;5;" else "38;5;").append(color.code)
            }
            is TerminalColor.Rgb -> {
                sb.append(';')
                    .append(if (isBackground) "48;2;" else "38;2;")
                    .append(color.r)
                    .append(';')
                    .append(color.g)
                    .append(';')
                    .append(color.b)
            }
        }
    }

    fun setTabStop() {
        if (cursorCol in tabStops.indices) {
            tabStops[cursorCol] = true
        }
    }

    fun clearTabStop(mode: Int = 0) {
        when (mode) {
            0 -> if (cursorCol in tabStops.indices) {
                tabStops[cursorCol] = false
            }
            3 -> tabStops.fill(false)
        }
    }

    fun nextTabStop(count: Int = 1) {
        if (cols <= 0) return
        pendingWrap = false
        resetGraphemeState()
        val steps = count.coerceAtLeast(1)
        var col = cursorCol
        repeat(steps) {
            var found = -1
            for (c in (col + 1) until cols) {
                if (c < tabStops.size && tabStops[c]) {
                    found = c
                    break
                }
            }
            col = if (found >= 0) found else cols - 1
        }
        cursorCol = col.coerceIn(0, cols - 1)
    }

    fun previousTabStop(count: Int = 1) {
        if (cols <= 0) return
        pendingWrap = false
        resetGraphemeState()
        val steps = count.coerceAtLeast(1)
        var col = cursorCol
        repeat(steps) {
            var found = -1
            for (c in (col - 1) downTo 0) {
                if (c < tabStops.size && tabStops[c]) {
                    found = c
                    break
                }
            }
            col = if (found >= 0) found else 0
        }
        cursorCol = col.coerceIn(0, cols - 1)
    }

    fun resetTabStops() {
        tabStops = createDefaultTabStops(cols, tabStopInterval)
    }

    private fun resizeTabStops(oldCols: Int, newCols: Int) {
        if (newCols == oldCols) return
        val step = tabStopInterval.coerceAtLeast(1)
        tabStops = BooleanArray(newCols) { c ->
            if (c < oldCols && c < tabStops.size) {
                tabStops[c]
            } else {
                c > 0 && c % step == 0
            }
        }
    }

    fun setAutoWrapMode(enabled: Boolean) {
        autoWrapMode = enabled
        if (!enabled) {
            pendingWrap = false
        }
    }

    private var savedCursorRow: Int = 0
    private var savedCursorCol: Int = 0

    fun saveCursor() {
        savedCursorRow = cursorRow
        savedCursorCol = cursorCol
    }

    fun restoreCursor() {
        pendingWrap = false
        resetGraphemeState()
        cursorRow = savedCursorRow
        cursorCol = savedCursorCol
    }

    fun resetSavedCursor() {
        savedCursorRow = 0
        savedCursorCol = 0
    }

    fun useAlternateScreen() {
        if (!isAlternateScreen) {
            resetGraphemeState()
            saveCursor()
            buffer = alternateBuffer
            isAlternateScreen = true
            graphicsVersion++
            clearScreen()
            cursorRow = 0
            cursorCol = 0
            resetScrollingRegion()
            alternateKeyboardFlags = 0
            alternateKeyboardStackSize = 0
        }
    }

    fun usePrimaryScreen() {
        if (isAlternateScreen) {
            resetGraphemeState()
            buffer = primaryBuffer
            isAlternateScreen = false
            graphicsVersion++
            restoreCursor()
            resetScrollingRegion()
            alternateKeyboardFlags = 0
            alternateKeyboardStackSize = 0
        }
    }

    fun pushKittyKeyboardFlags(flags: Int) {
        val masked = flags and KittyKeyboardProtocol.ALL_FLAGS_MASK
        if (isAlternateScreen) {
            if (alternateKeyboardStackSize == 16) {
                alternateKeyboardStack.copyInto(alternateKeyboardStack, 0, 1, 16)
                alternateKeyboardStack[15] = alternateKeyboardFlags
            } else {
                alternateKeyboardStack[alternateKeyboardStackSize++] = alternateKeyboardFlags
            }
            alternateKeyboardFlags = masked
        } else {
            if (primaryKeyboardStackSize == 16) {
                primaryKeyboardStack.copyInto(primaryKeyboardStack, 0, 1, 16)
                primaryKeyboardStack[15] = primaryKeyboardFlags
            } else {
                primaryKeyboardStack[primaryKeyboardStackSize++] = primaryKeyboardFlags
            }
            primaryKeyboardFlags = masked
        }
    }

    fun popKittyKeyboardFlags(count: Int = 1) {
        val n = count.coerceAtLeast(1)
        if (isAlternateScreen) {
            if (n <= alternateKeyboardStackSize) {
                alternateKeyboardStackSize -= n
                alternateKeyboardFlags = alternateKeyboardStack[alternateKeyboardStackSize]
            } else {
                alternateKeyboardStackSize = 0
                alternateKeyboardFlags = 0
            }
        } else {
            if (n <= primaryKeyboardStackSize) {
                primaryKeyboardStackSize -= n
                primaryKeyboardFlags = primaryKeyboardStack[primaryKeyboardStackSize]
            } else {
                primaryKeyboardStackSize = 0
                primaryKeyboardFlags = 0
            }
        }
    }

    fun setKittyKeyboardFlags(flags: Int, mode: Int = 1) {
        val masked = flags and KittyKeyboardProtocol.ALL_FLAGS_MASK
        val current = kittyKeyboardFlags
        val updated = when (mode) {
            1 -> masked
            2 -> current or masked
            3 -> current and masked.inv()
            else -> current
        }
        if (isAlternateScreen) {
            alternateKeyboardFlags = updated
        } else {
            primaryKeyboardFlags = updated
        }
    }

    fun resetKittyKeyboardFlags() {
        primaryKeyboardFlags = 0
        alternateKeyboardFlags = 0
        primaryKeyboardStackSize = 0
        alternateKeyboardStackSize = 0
    }

    fun isUsingAlternateScreen(): Boolean = isAlternateScreen

    fun insertLines(count: Int = 1) {
        pendingWrap = false
        resetGraphemeState()
        if (cursorRow < scrollTop || cursorRow > scrollBottom) return

        val linesToInsert = count.coerceIn(1, scrollBottom - cursorRow + 1)
        for (i in 0 until linesToInsert) {
            val bottomRow = buffer[scrollBottom]
            for (row in scrollBottom downTo cursorRow + 1) {
                buffer[row] = buffer[row - 1]
            }
            if (bottomRow.clearCells(0, cols)) {
                bottomRow.incrementVersion()
            }
            buffer[cursorRow] = bottomRow
        }
    }

    fun deleteLines(count: Int = 1) {
        pendingWrap = false
        resetGraphemeState()
        if (cursorRow < scrollTop || cursorRow > scrollBottom) return

        val linesToDelete = count.coerceIn(1, scrollBottom - cursorRow + 1)
        for (i in 0 until linesToDelete) {
            val cursorRowRef = buffer[cursorRow]
            for (row in cursorRow until scrollBottom) {
                buffer[row] = buffer[row + 1]
            }
            if (cursorRowRef.clearCells(0, cols)) {
                cursorRowRef.incrementVersion()
            }
            buffer[scrollBottom] = cursorRowRef
        }
    }

    fun deleteCharacters(count: Int) {
        pendingWrap = false
        resetGraphemeState()
        val deleteCount = count.coerceIn(0, cols - cursorCol)
        if (deleteCount <= 0) return

        val currentRow = buffer[cursorRow]
        var changed = false
        if (currentRow.isWideSpacerAt(cursorCol) && cursorCol > 0) {
            if (currentRow.clearCells(cursorCol - 1, cursorCol + 1)) changed = true
        }
        val rightBoundary = cursorCol + deleteCount
        if (rightBoundary < cols && currentRow.isWideSpacerAt(rightBoundary)) {
            if (currentRow.clearCells(rightBoundary, rightBoundary + 1)) changed = true
        }

        for (col in cursorCol until (cols - deleteCount)) {
            if (currentRow.copyCellFrom(col, currentRow, col + deleteCount)) {
                changed = true
            }
        }

        if (currentRow.clearCells(cols - deleteCount, cols)) {
            changed = true
        }

        if (changed) {
            currentRow.incrementVersion()
        }
    }

    fun insertCharacters(count: Int) {
        pendingWrap = false
        resetGraphemeState()
        val insertCount = count.coerceIn(0, cols - cursorCol)
        if (insertCount <= 0) return

        val currentRow = buffer[cursorRow]
        var changed = false
        if (currentRow.isWideSpacerAt(cursorCol) && cursorCol > 0) {
            if (currentRow.clearCells(cursorCol - 1, cursorCol + 1)) changed = true
        }
        val dropBoundary = cols - insertCount
        if (dropBoundary in 1 until cols && currentRow.isWideSpacerAt(dropBoundary)) {
            if (currentRow.clearCells(dropBoundary - 1, dropBoundary)) changed = true
        }

        for (col in (cols - 1) downTo (cursorCol + insertCount)) {
            if (currentRow.copyCellFrom(col, currentRow, col - insertCount)) {
                changed = true
            }
        }

        if (currentRow.clearCells(cursorCol, cursorCol + insertCount)) {
            changed = true
        }

        if (changed) {
            currentRow.incrementVersion()
        }
    }

    fun eraseCharacters(count: Int) {
        pendingWrap = false
        resetGraphemeState()
        val eraseCount = count.coerceIn(0, cols - cursorCol)
        if (eraseCount <= 0) return

        val currentRow = buffer[cursorRow]
        cleanPairedHalf(currentRow, cursorCol)
        cleanPairedHalf(currentRow, cursorCol + eraseCount - 1)
        if (currentRow.clearCells(cursorCol, cursorCol + eraseCount)) {
            currentRow.incrementVersion()
        }
    }

    fun setScrollingRegion(
        top: Int,
        bottom: Int,
    ) {
        scrollTop = top.coerceIn(0, rows - 1)
        scrollBottom = bottom.coerceIn(scrollTop, rows - 1)
    }

    fun resetScrollingRegion() {
        scrollTop = 0
        scrollBottom = rows - 1
    }

    fun recordPromptMark(type: PromptMarkType, exitCode: Int? = null) {
        if (isAlternateScreen) return
        val absLine = scrollback.size + cursorRow
        val maxMarks = maxScrollback + rows + 256
        if (promptMarks.size >= maxMarks) {
            promptMarks.removeAt(0)
        }
        promptMarks.add(PromptMark(type = type, absLine = absLine, col = cursorCol, exitCode = exitCode))
        promptMarksVersion++
    }

    fun getPromptMarks(): List<PromptMark> = if (promptMarks.isEmpty()) emptyList() else promptMarks.toList()

    fun clearPromptMarks() {
        if (promptMarks.isNotEmpty()) {
            promptMarks.clear()
            promptMarksVersion++
        }
    }

    fun findPreviousPromptLine(fromAbsLine: Int): Int? =
        promptMarks.lastOrNull { it.type == PromptMarkType.PROMPT_START && it.absLine < fromAbsLine }?.absLine

    fun findNextPromptLine(fromAbsLine: Int): Int? =
        promptMarks.firstOrNull { it.type == PromptMarkType.PROMPT_START && it.absLine > fromAbsLine }?.absLine

    fun extractLastCommandOutput(): String? {
        val lastOutputIdx = promptMarks.indexOfLast { it.type == PromptMarkType.OUTPUT_START }
        if (lastOutputIdx < 0) return null
        val startMark = promptMarks[lastOutputIdx]
        var endMark: PromptMark? = null
        for (i in (lastOutputIdx + 1) until promptMarks.size) {
            if (promptMarks[i].type == PromptMarkType.COMMAND_FINISHED ||
                promptMarks[i].type == PromptMarkType.PROMPT_START
            ) {
                endMark = promptMarks[i]
                break
            }
        }
        val totalLines = scrollback.size + rows
        val startLine = startMark.absLine.coerceIn(0, totalLines - 1)
        val endLine = (endMark?.absLine ?: (scrollback.size + cursorRow)).coerceIn(startLine, totalLines - 1)
        val startCol = startMark.col
        val endCol = endMark?.col ?: cursorCol

        val lines = ArrayList<String>()
        for (absIdx in startLine..endLine) {
            val termRow = if (absIdx < scrollback.size) {
                scrollback[absIdx]
            } else {
                buffer[absIdx - scrollback.size]
            }
            val fromCol = if (absIdx == startLine) startCol.coerceIn(0, termRow.cols) else 0
            val toCol = if (absIdx == endLine) endCol.coerceIn(fromCol, termRow.cols) else termRow.cols
            val sb = StringBuilder()
            for (c in fromCol until toCol) {
                termRow.appendGlyphTo(c, sb)
            }
            lines.add(sb.toString().trimEnd())
        }
        while (lines.isNotEmpty() && lines.first().isEmpty()) {
            lines.removeAt(0)
        }
        while (lines.isNotEmpty() && lines.last().isEmpty()) {
            lines.removeAt(lines.lastIndex)
        }
        return lines.joinToString("\n")
    }

    companion object {
        private const val CLUSTER_NONE = 0
        private const val CLUSTER_NORMAL = 1
        private const val CLUSTER_EXT_PICTOGRAPHIC = 2
        private const val CLUSTER_EXT_PICTOGRAPHIC_ZWJ = 3
        private const val CLUSTER_REGIONAL_INDICATOR_ODD = 4

        private val urlPattern = Regex("(https?://[\\w\\-\\._~:/?#\\[\\]@!$&'()*+,;=]+)")

        private fun createDefaultTabStops(colCount: Int, interval: Int): BooleanArray {
            val step = interval.coerceAtLeast(1)
            return BooleanArray(colCount.coerceAtLeast(0)) { c -> c > 0 && c % step == 0 }
        }

        private object UrlCache {
            private const val MAX_ENTRIES = 1000
            private val cache = LinkedHashMap<Array<TerminalCell>, List<UrlRange>>()

            fun getOrPut(row: Array<TerminalCell>, compute: () -> List<UrlRange>): List<UrlRange> {
                var value = cache[row]
                if (value == null) {
                    value = compute()
                    cache[row] = value
                    if (cache.size > MAX_ENTRIES) {
                        val iterator = cache.entries.iterator()
                        if (iterator.hasNext()) {
                            iterator.next()
                            iterator.remove()
                        }
                    }
                }
                return value
            }
        }

        /**
         * Finds URL match boundaries within a row of terminal cells.
         */
        fun getUrlRanges(row: Array<TerminalCell>): List<UrlRange> = UrlCache.getOrPut(row) {
            val ranges = mutableListOf<UrlRange>()
            var col = 0
            while (col < row.size) {
                val link = row[col].hyperlinkUrl
                if (!link.isNullOrEmpty()) {
                    val startCol = col
                    while (col < row.size && row[col].hyperlinkUrl == link) {
                        col++
                    }
                    ranges.add(UrlRange(startCol, col, url = link))
                } else {
                    col++
                }
            }

            val explicitCount = ranges.size
            val text = TerminalRowCharSequence(row)
            val matches = urlPattern.findAll(text)
            var addedRegex = false

            for (match in matches) {
                val start = match.range.first
                val end = match.range.last + 1
                if (ranges.none { maxOf(it.startCol, start) < minOf(it.endCol, end) }) {
                    ranges.add(UrlRange(start, end, url = null))
                    addedRegex = true
                }
            }

            if (ranges.isEmpty()) {
                emptyList()
            } else {
                if (explicitCount > 0 && addedRegex) {
                    ranges.sortBy { it.startCol }
                }
                ranges.toList()
            }
        }

        /**
         * Extracts plain text URL string from a cell row given a [UrlRange].
         */
        fun extractUrl(row: Array<TerminalCell>, range: UrlRange): String {
            if (range.url != null) return range.url
            val len = range.endCol - range.startCol
            if (len <= 0) return ""
            val chars = CharArray(len)
            for (i in 0 until len) {
                chars[i] = row[range.startCol + i].char
            }
            return chars.concatToString()
        }
    }

    private class TerminalRowCharSequence(
        private val row: Array<TerminalCell>,
        private val start: Int = 0,
        private val end: Int = row.size,
    ) : CharSequence {
        override val length: Int get() = end - start

        override fun get(index: Int): Char {
            if (index < 0 || index >= length) throw IndexOutOfBoundsException("Index: $index, Length: $length")
            return row[start + index].char
        }

        override fun subSequence(
            startIndex: Int,
            endIndex: Int,
        ): CharSequence {
            if (startIndex < 0 || endIndex > length || startIndex > endIndex) {
                throw IndexOutOfBoundsException()
            }
            return TerminalRowCharSequence(row, start + startIndex, start + endIndex)
        }

        override fun toString(): String {
            val len = length
            if (len <= 0) return ""
            val chars = CharArray(len)
            for (i in 0 until len) {
                chars[i] = row[start + i].char
            }
            return chars.concatToString()
        }
    }

    private class LazyScrollbackList(
        private val rows: List<TerminalRow>,
        private val maxCachedRows: Int = 256,
    ) : AbstractList<Array<TerminalCell>>(),
        RandomAccess {
        private val materialized = LinkedHashMap<Int, Array<TerminalCell>>()

        override val size: Int
            get() = rows.size

        override fun get(index: Int): Array<TerminalCell> {
            val cached = materialized.remove(index)
            if (cached != null) {
                materialized[index] = cached
                return cached
            }

            val rowSnapshot = rows[index].copyOf()
            if (materialized.size >= maxCachedRows) {
                val iter = materialized.entries.iterator()
                if (iter.hasNext()) {
                    iter.next()
                    iter.remove()
                }
            }
            materialized[index] = rowSnapshot
            return rowSnapshot
        }
    }

    /**
     * Searches all visible and scrollback rows for the specified query string.
     */
    fun search(
        query: String,
        ignoreCase: Boolean = true,
    ): List<TerminalMatch> = search(query, SearchOptions(ignoreCase = ignoreCase))

    /**
     * Searches all visible and scrollback rows using the provided [SearchOptions],
     * joining soft-wrapped physical rows into logical lines before matching.
     */
    fun search(
        query: String,
        options: SearchOptions,
    ): List<TerminalMatch> {
        if (query.isEmpty() || cols <= 0) return emptyList()

        val compiledRegex = if (options.useRegex) {
            try {
                val regexOptions = if (options.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                Regex(query, regexOptions)
            } catch (_: Exception) {
                return emptyList()
            }
        } else {
            null
        }

        val totalLines = scrollback.size + rows
        if (totalLines <= 0) return emptyList()

        fun getAbsRow(absIdx: Int): TerminalRow =
            if (absIdx < scrollback.size) scrollback[absIdx] else buffer[absIdx - scrollback.size]

        val isQueryOnlySpaces = !options.useRegex && query.all { it == ' ' }
        val initialCapacity = maxOf(cols * 2, 16)
        val logicalText = StringBuilder(initialCapacity)
        var rowMap = IntArray(initialCapacity)
        var colMap = IntArray(initialCapacity)
        val matches = mutableListOf<TerminalMatch>()

        var absRow = 0
        while (absRow < totalLines) {
            val startLine = absRow
            var endLine = absRow
            while (endLine + 1 < totalLines && getAbsRow(endLine).isWrapped) {
                endLine++
            }
            absRow = endLine + 1

            if (!isQueryOnlySpaces) {
                var allEmpty = true
                for (r in startLine..endLine) {
                    if (!getAbsRow(r).isEmpty()) {
                        allEmpty = false
                        break
                    }
                }
                if (allEmpty) continue
            }

            logicalText.setLength(0)
            for (r in startLine..endLine) {
                val rowObj = getAbsRow(r)
                val colLimit = if (r < endLine) {
                    if (rowObj.wrappedForWideChar && rowObj.cols >= 2 && rowObj.isCellDefault(rowObj.cols - 1)) {
                        rowObj.cols - 1
                    } else {
                        rowObj.cols
                    }
                } else if (isQueryOnlySpaces) {
                    rowObj.cols
                } else {
                    var lastUsed = -1
                    for (c in rowObj.cols - 1 downTo 0) {
                        if (!rowObj.isCellDefault(c)) {
                            lastUsed = c
                            break
                        }
                    }
                    lastUsed + 1
                }

                for (c in 0 until colLimit) {
                    if (rowObj.isWideSpacerAt(c)) continue
                    val before = logicalText.length
                    rowObj.appendGlyphTo(c, logicalText)
                    val after = logicalText.length
                    if (after > rowMap.size) {
                        var newSize = rowMap.size * 2
                        while (newSize < after) newSize *= 2
                        rowMap = rowMap.copyOf(newSize)
                        colMap = colMap.copyOf(newSize)
                    }
                    for (k in before until after) {
                        rowMap[k] = r
                        colMap[k] = c
                    }
                }
            }

            if (logicalText.isEmpty()) continue
            val text = logicalText.toString()

            fun emitMatch(matchStart: Int, matchEndExclusive: Int) {
                if (matchEndExclusive <= matchStart) return
                if (options.wholeWord && !isWholeWordBoundary(text, matchStart, matchEndExclusive)) return
                val startRow = rowMap[matchStart]
                val startCol = colMap[matchStart]
                val lastCharIdx = matchEndExclusive - 1
                val endRow = rowMap[lastCharIdx]
                val lastCol = colMap[lastCharIdx]
                val endCol = lastCol + getAbsRow(endRow).widthAt(lastCol).coerceAtLeast(1)
                matches.add(
                    TerminalMatch(
                        startRow = startRow,
                        startCol = startCol,
                        endRow = endRow,
                        endCol = endCol,
                    ),
                )
            }

            if (compiledRegex != null) {
                for (m in compiledRegex.findAll(text)) {
                    if (!m.range.isEmpty()) {
                        emitMatch(m.range.first, m.range.last + 1)
                    }
                }
            } else {
                var searchStart = 0
                val qLen = query.length
                while (searchStart <= text.length - qLen) {
                    val idx = text.indexOf(query, searchStart, ignoreCase = options.ignoreCase)
                    if (idx < 0) break
                    emitMatch(idx, idx + qLen)
                    searchStart = idx + 1
                }
            }
        }

        return matches
    }

    private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun isWholeWordBoundary(
        text: String,
        start: Int,
        endExclusive: Int,
    ): Boolean {
        if (start > 0 && isWordChar(text[start]) && isWordChar(text[start - 1])) {
            return false
        }
        if (endExclusive < text.length && isWordChar(text[endExclusive - 1]) && isWordChar(text[endExclusive])) {
            return false
        }
        return true
    }

    /**
     * Resizes screen buffer dimensions while preserving existing text content.
     *
     * @return true if dimensions changed, false if unchanged.
     */
    fun resize(
        newRows: Int,
        newCols: Int,
    ): Boolean {
        if (newRows == rows && newCols == cols) return false
        if (newRows <= 0 || newCols <= 0) return false
        resetGraphemeState()

        val newPrimaryBuffer: Array<TerminalRow>
        val newAlternateBuffer: Array<TerminalRow>

        if (isAlternateScreen) {
            val rowsToCopy = minOf(rows, newRows)
            val colsToCopy = minOf(cols, newCols)

            newPrimaryBuffer =
                Array(newRows) { i ->
                    val newRow = TerminalRow(newCols)
                    if (i < rowsToCopy) {
                        val oldRow = primaryBuffer[i]
                        if (!oldRow.isEmpty()) {
                            newRow.copyRangeFrom(0, oldRow, 0, colsToCopy)
                            if (newCols < cols && colsToCopy > 0 && newRow.widthAt(colsToCopy - 1) == 2) {
                                newRow.clearCells(colsToCopy - 1, colsToCopy)
                                newRow.recalculateNonDefaultCells()
                            }
                        }
                    }
                    newRow
                }

            newAlternateBuffer =
                Array(newRows) { i ->
                    val newRow = TerminalRow(newCols)
                    if (i < rowsToCopy) {
                        val oldRow = alternateBuffer[i]
                        if (!oldRow.isEmpty()) {
                            newRow.copyRangeFrom(0, oldRow, 0, colsToCopy)
                            if (newCols < cols && colsToCopy > 0 && newRow.widthAt(colsToCopy - 1) == 2) {
                                newRow.clearCells(colsToCopy - 1, colsToCopy)
                                newRow.recalculateNonDefaultCells()
                            }
                        }
                    }
                    newRow
                }

            resizeTabStops(cols, newCols)
            rows = newRows
            cols = newCols
            primaryBuffer = newPrimaryBuffer
            alternateBuffer = newAlternateBuffer
            buffer = alternateBuffer

            cursorRow = cursorRow.coerceIn(0, newRows - 1)
            cursorCol = cursorCol.coerceIn(0, newCols - 1)
            pendingWrap = false
            scrollTop = 0
            scrollBottom = newRows - 1
            return true
        }

        val rowsToCopy = minOf(rows, newRows)
        val colsToCopy = minOf(cols, newCols)
        newAlternateBuffer =
            Array(newRows) { i ->
                val newRow = TerminalRow(newCols)
                if (i < rowsToCopy) {
                    val oldRow = alternateBuffer[i]
                    if (!oldRow.isEmpty()) {
                        newRow.copyRangeFrom(0, oldRow, 0, colsToCopy)
                        if (newCols < cols && colsToCopy > 0 && newRow.widthAt(colsToCopy - 1) == 2) {
                            newRow.clearCells(colsToCopy - 1, colsToCopy)
                            newRow.recalculateNonDefaultCells()
                        }
                    }
                }
                newRow
            }

        if (newCols == cols) {
            val commonRows = minOf(rows, newRows)
            newPrimaryBuffer =
                Array(newRows) { i ->
                    if (i < commonRows) primaryBuffer[i] else TerminalRow(newCols)
                }

            rows = newRows
            cols = newCols
            primaryBuffer = newPrimaryBuffer
            alternateBuffer = newAlternateBuffer
            buffer = primaryBuffer

            cursorRow = cursorRow.coerceIn(0, newRows - 1)
            cursorCol = cursorCol.coerceIn(0, newCols - 1)
            pendingWrap = false
            scrollTop = 0
            scrollBottom = newRows - 1
            return true
        }

        // Primary buffer soft-wrap reflow when newCols != cols
        var lastNonEmptyRow = -1
        for (r in rows - 1 downTo 0) {
            if (!primaryBuffer[r].isEmpty() || primaryBuffer[r].isWrapped) {
                lastNonEmptyRow = r
                break
            }
        }
        if (lastNonEmptyRow in 0 until (rows - 1) && primaryBuffer[lastNonEmptyRow].isWrapped) {
            lastNonEmptyRow++
        }

        if (lastNonEmptyRow == -1) {
            resizeTabStops(cols, newCols)
            rows = newRows
            cols = newCols
            primaryBuffer = Array(newRows) { TerminalRow(newCols) }
            alternateBuffer = newAlternateBuffer
            buffer = primaryBuffer
            cursorRow = cursorRow.coerceIn(0, newRows - 1)
            cursorCol = cursorCol.coerceIn(0, newCols - 1)
            pendingWrap = false
            scrollTop = 0
            scrollBottom = newRows - 1
            return true
        }

        val maxActiveRow = lastNonEmptyRow

        class LogicalLine(
            val cells: List<TerminalCell>,
            val hasCursor: Boolean,
            val cursorOffset: Int,
        )

        val logicalLines = mutableListOf<LogicalLine>()
        var r = 0
        while (r <= maxActiveRow) {
            val startR = r
            val lineCells = mutableListOf<TerminalCell>()
            var lineHasCursor = false
            var lineCursorOffset = -1
            var omittedPads = 0

            while (r <= maxActiveRow) {
                val rowObj = primaryBuffer[r]
                val isWrappedWidePad =
                    rowObj.isWrapped &&
                        rowObj.wrappedForWideChar &&
                        r < maxActiveRow &&
                        cols >= 2 &&
                        rowObj.isCellDefault(cols - 1)

                if (r == cursorRow) {
                    lineHasCursor = true
                    val clampedCol = if (isWrappedWidePad) cursorCol.coerceAtMost(cols - 2) else cursorCol
                    lineCursorOffset = (r - startR) * cols + clampedCol - omittedPads
                }

                if (rowObj.isWrapped && r < maxActiveRow) {
                    val endCol = if (isWrappedWidePad) cols - 1 else cols
                    for (c in 0 until endCol) {
                        lineCells.add(rowObj[c])
                    }
                    if (isWrappedWidePad) {
                        omittedPads++
                    }
                    r++
                } else {
                    var lastUsed = -1
                    for (c in cols - 1 downTo 0) {
                        if (!rowObj.isCellDefault(c)) {
                            lastUsed = c
                            break
                        }
                    }
                    val count = lastUsed + 1
                    for (c in 0 until count) {
                        lineCells.add(rowObj[c])
                    }
                    r++
                    break
                }
            }

            logicalLines.add(
                LogicalLine(
                    cells = lineCells,
                    hasCursor = lineHasCursor,
                    cursorOffset = lineCursorOffset,
                ),
            )
        }

        val reflowedRows = mutableListOf<TerminalRow>()
        var newCursorRow = 0
        var newCursorCol = 0

        for (line in logicalLines) {
            val lineStartRowIndex = reflowedRows.size
            if (line.cells.isEmpty()) {
                val emptyRow = TerminalRow(newCols)
                reflowedRows.add(emptyRow)
                if (line.hasCursor) {
                    newCursorRow = lineStartRowIndex
                    newCursorCol = minOf(line.cursorOffset.coerceAtLeast(0), newCols - 1)
                }
            } else {
                var currentRow = TerminalRow(newCols)
                var destCol = 0
                var mappedCursorRow = -1
                var mappedCursorCol = 0

                var c = 0
                while (c < line.cells.size) {
                    val cell = line.cells[c]
                    val hasSpacer = cell.width == 2 && c + 1 < line.cells.size && line.cells[c + 1].isWideSpacer
                    val unitWidth = if (cell.width == 2 && newCols >= 2) 2 else 1
                    val step = if (hasSpacer) 2 else 1

                    if (unitWidth == 2 && destCol == newCols - 1) {
                        currentRow.isWrapped = true
                        currentRow.wrappedForWideChar = true
                        currentRow.incrementVersion()
                        reflowedRows.add(currentRow)
                        currentRow = TerminalRow(newCols)
                        destCol = 0
                    } else if (destCol >= newCols) {
                        currentRow.isWrapped = true
                        currentRow.incrementVersion()
                        reflowedRows.add(currentRow)
                        currentRow = TerminalRow(newCols)
                        destCol = 0
                    }

                    if (line.hasCursor && (line.cursorOffset == c || (hasSpacer && line.cursorOffset == c + 1))) {
                        mappedCursorRow = reflowedRows.size
                        mappedCursorCol = destCol
                    }

                    if (unitWidth == 2) {
                        currentRow.setCell(destCol, cell)
                        val spacerCell = if (hasSpacer) {
                            line.cells[c + 1]
                        } else {
                            TerminalCell.createCodepoint(
                                codepoint = ' '.code,
                                foregroundColor = cell.foregroundColor,
                                backgroundColor = cell.backgroundColor,
                                bold = cell.bold,
                                italic = cell.italic,
                                underline = cell.underline,
                                reverse = cell.reverse,
                                dim = cell.dim,
                                blink = cell.blink,
                                strikethrough = cell.strikethrough,
                                overline = cell.overline,
                                conceal = cell.conceal,
                                width = 0,
                                isWideSpacer = true,
                                underlineColor = cell.underlineColor,
                                underlineStyle = cell.underlineStyle,
                                hyperlinkUrl = cell.hyperlinkUrl,
                            )
                        }
                        currentRow.setCell(destCol + 1, spacerCell)
                        destCol += 2
                    } else {
                        if (cell.width == 2 && newCols == 1) {
                            currentRow.setCell(destCol, cell.copy(width = 1))
                        } else {
                            currentRow.setCell(destCol, cell)
                        }
                        destCol += 1
                    }

                    c += step
                }

                currentRow.isWrapped = false
                currentRow.incrementVersion()
                reflowedRows.add(currentRow)

                if (line.hasCursor) {
                    if (mappedCursorRow >= 0) {
                        newCursorRow = mappedCursorRow
                        newCursorCol = mappedCursorCol
                    } else {
                        val extra = (line.cursorOffset - line.cells.size).coerceAtLeast(0)
                        val endPos = destCol + extra
                        newCursorRow = reflowedRows.size - 1
                        newCursorCol = endPos.coerceAtMost(newCols - 1).coerceAtLeast(0)
                    }
                }
            }
        }

        if (cursorRow > lastNonEmptyRow) {
            newCursorRow = reflowedRows.size + (cursorRow - lastNonEmptyRow - 1)
            newCursorCol = cursorCol
        }

        val overflowCount = maxOf(0, reflowedRows.size - newRows)
        for (i in 0 until overflowCount) {
            if (maxScrollback == 0) break
            if (scrollback.size >= maxScrollback) {
                scrollback.removeFirst()
            }
            scrollback.addLast(reflowedRows[i])
            scrollbackVersion++
        }

        newPrimaryBuffer =
            Array(newRows) { i ->
                val reflowIdx = overflowCount + i
                if (reflowIdx < reflowedRows.size) {
                    reflowedRows[reflowIdx]
                } else {
                    TerminalRow(newCols)
                }
            }

        cursorRow = (newCursorRow - overflowCount).coerceIn(0, newRows - 1)
        cursorCol = newCursorCol.coerceIn(0, newCols - 1)
        resizeTabStops(cols, newCols)
        rows = newRows
        cols = newCols
        primaryBuffer = newPrimaryBuffer
        alternateBuffer = newAlternateBuffer
        buffer = primaryBuffer
        pendingWrap = false
        scrollTop = 0
        scrollBottom = newRows - 1

        return true
    }
}

/**
 * Character column range representing a detected URL.
 */
data class UrlRange(
    val startCol: Int,
    val endCol: Int,
    val url: String? = null,
)
