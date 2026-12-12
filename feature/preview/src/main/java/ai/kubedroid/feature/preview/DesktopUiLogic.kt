package ai.kubedroid.feature.preview

/**
 * P1.6-b3 (video_1.mp4 00:05): the pane used to show BOTH "Linux desktop
 * is not running" AND "Desktop ready · /tmp/.X11-unix/X1 verified" at the
 * same time, because the hint keyed off "no frame yet" while the status
 * keyed off the socket probe. These two facts now decide one hint:
 *
 *  - socket NOT verified            -> NOT_RUNNING (the only "not running" case)
 *  - socket verified, capture failed -> FRAME_ERROR (exact scrot/stderr text)
 *  - socket verified, no frame yet   -> WAITING (calm, never a wrong guess)
 */
enum class LinuxHint {
    WAITING,
    FRAME_ERROR,
    NOT_RUNNING,
}

object DesktopUiLogic {

    fun linuxHint(desktopAlive: Boolean, frameError: String?): LinuxHint = when {
        !desktopAlive -> LinuxHint.NOT_RUNNING
        frameError != null -> LinuxHint.FRAME_ERROR
        else -> LinuxHint.WAITING
    }
}
