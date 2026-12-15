package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report item 3 gate — the desktop session script must actually
 * start a REAL Linux desktop on DISPLAY :1: openbox + tint2 +
 * pcmanfm --desktop + terminal + feh + dbus, with xdotool/scrot/wmctrl/
 * xclip on the package list and an on-demand apt path for upgrades.
 */
class DesktopSessionTest {

    @Test
    fun `script pins DISPLAY1 and every desktop component`() {
        val script = DesktopSession.script()
        assertTrue(script.contains("DISPLAY=:1"))
        assertTrue("openbox missing", "openbox &" in script)
        assertTrue("tint2 missing", "tint2 &" in script)
        assertTrue("pcmanfm --desktop missing", "pcmanfm --desktop &" in script)
        assertTrue("terminal missing", "lxterminal &" in script)
        assertTrue("feh missing", "feh --bg-fill" in script)
        assertTrue("wait missing", "wait" in script)
    }

    @Test
    fun `command prefers dbus-run-session with plain sh fallback`() {
        val command = DesktopSession.command()
        assertEquals("sh", command.first())
        val body = command.last()
        assertTrue("dbus-run-session wrapper missing", "dbus-run-session" in body)
        assertTrue("plain sh fallback missing", "else exec sh -c" in body)
        assertTrue("script embedded", "pcmanfm --desktop" in body)
        // Quoted so the embedded newlines survive `sh -c`.
        assertTrue("script must be single-quoted", "'DISPLAY=:1" in body)
    }

    @Test
    fun `shell quote survives embedded single quotes`() {
        val quoted = DesktopSession.shellQuote("echo 'hi'")
        assertEquals("'echo '\\''hi'\\'''", quoted)
    }

    @Test
    fun `apt script installs the desktop set and is a no-op when present`() {
        val apt = DesktopSession.aptScript()
        assertTrue("guard missing", "command -v tint2" in apt)
        for (pkg in DesktopSession.APT_PACKAGES) {
            assertTrue("apt list missing $pkg", pkg in apt)
        }
        // Never fail the desktop start when offline.
        assertTrue("must degrade gracefully", apt.endsWith("|| true"))
    }

    @Test
    fun `package list covers the report's verified toolchain`() {
        val required = listOf(
            "tint2", "pcmanfm", "lxterminal", "feh", "dbus-x11",
            "fonts-dejavu-core", "wmctrl", "xclip",
            "wget", "sudo", "iproute2", "net-tools", "python3-pip",
            // pre-existing, re-asserted per the report:
            "ca-certificates", "curl", "git", "python3",
            "xdotool", "scrot", "openbox", "xvfb", "x11-xserver-utils",
        )
        for (pkg in required) {
            assertTrue(
                "CORE_PACKAGES missing $pkg",
                SandboxAssets.CORE_PACKAGES.contains(pkg),
            )
        }
        // M4.5 bloat rule still holds.
        for (bloat in listOf("nodejs", "npm", "imagemagick")) {
            assertTrue(
                "$bloat must stay out",
                !SandboxAssets.CORE_PACKAGES.contains(bloat),
            )
        }
    }
}
