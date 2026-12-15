package ai.kubedroid.feature.preview

/**
 * Device report item 3 — Interact mode: frame touches map to the real
 * Xvfb desktop (1280x720) through xdotool. Pure mapping + script
 * builders (JVM-testable); execution happens through ContainerRunner.
 */
object LinuxDesktopInput {

    const val DESKTOP_WIDTH = 1280
    const val DESKTOP_HEIGHT = 720

    /** Frame pixel -> desktop X (1-based grid not needed;0-based px). */
    fun mapX(frameX: Float, frameWidth: Int): Int {
        if (frameWidth <= 0) return 0
        return (frameX / frameWidth * DESKTOP_WIDTH).toInt().coerceIn(0, DESKTOP_WIDTH - 1)
    }

    /** Frame pixel -> desktop Y. */
    fun mapY(frameY: Float, frameHeight: Int): Int {
        if (frameHeight <= 0) return 0
        return (frameY / frameHeight * DESKTOP_HEIGHT).toInt().coerceIn(0, DESKTOP_HEIGHT - 1)
    }

    /** Single tap = move + left click (OpenCode rows, buttons). */
    fun tapScript(x: Int, y: Int): String =
        "DISPLAY=:1 xdotool mousemove $x $y click 1"

    /** Press-drag-release — the full xdotool gesture in ONE call. */
    fun dragScript(fromX: Int, fromY: Int, toX: Int, toY: Int): String =
        "DISPLAY=:1 xdotool mousemove $fromX $fromY mousedown 1 " +
            "mousemove $toX $toY mouseup 1"

    /** Live drag step (button already down): throttled move only. */
    fun moveScript(x: Int, y: Int): String =
        "DISPLAY=:1 xdotool mousemove $x $y"

    /** Button already down — release at the current position. */
    fun releaseScript(x: Int, y: Int): String =
        "DISPLAY=:1 xdotool mouseup 1 at $x $y"

    /** Press at the drag origin (after the slop is crossed). */
    fun pressScript(x: Int, y: Int): String =
        "DISPLAY=:1 xdotool mousemove $x $y mousedown 1"

    /** Wheel notch: button4 = up, button5 = down, at the finger cell. */
    fun wheelScript(x: Int, y: Int, down: Boolean): String {
        val button = if (down) 5 else 4
        return "DISPLAY=:1 xdotool mousemove $x $y click $button"
    }
}
