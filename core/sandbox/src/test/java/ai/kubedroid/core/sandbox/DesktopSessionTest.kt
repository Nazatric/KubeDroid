package ai.kubedroid.core.sandbox

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report item 3 + report bug 1 gate — the desktop session must
 * actually start a REAL Linux desktop on DISPLAY :1: openbox + tint2 +
 * pcmanfm --desktop + terminal + feh + dbus, with xdotool/scrot/wmctrl/
 * xclip on the package list. Bug 1 hardening is pinned here too:
 * machine-id, XDG_RUNTIME_DIR, left_ptr cursor (never Xvfb
 * `-nocursor`), DEBIAN_FRONTEND noninteractive installs with LIVE
 * progress, the honest /tmp/kubedroid-desktop.log, real .desktop
 * entries, missing-binary detection, and the ~2s keeper auto-start.
 */
class DesktopSessionTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("repo root (settings.gradle.kts) not found above ${System.getProperty("user.dir")}")
    }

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
    fun `script generates machine-id and a private XDG runtime dir`() {
        val script = DesktopSession.script()
        // dbus/xdg tooling refuses a machine without an id (bug 1).
        assertTrue(
            "machine-id generation missing",
            script.contains("dbus-uuidgen --ensure=/etc/machine-id"),
        )
        assertTrue(
            "machine-id must only be written when absent/empty",
            script.contains("[ ! -s /etc/machine-id ]"),
        )
        // XDG runtime dir: exists, chmod 700, exported.
        assertTrue(script.contains("mkdir -p ${DesktopSession.XDG_RUNTIME_DIR}"))
        assertTrue(script.contains("chmod 700 ${DesktopSession.XDG_RUNTIME_DIR}"))
        assertTrue(script.contains("export XDG_RUNTIME_DIR"))
    }

    @Test
    fun `script logs everything and never discards stderr`() {
        val script = DesktopSession.script()
        // The session redirects its own stdout+stderr into $LOG (the
        // shell variable; its literal path is asserted below).
        assertTrue(
            "session log redirect missing",
            script.contains("exec >> \"\$LOG\" 2>&1"),
        )
        assertTrue(
            "log path missing",
            script.contains("LOG=${'$'}LOG_PATH").not() &&
                script.contains("LOG=${DesktopSession.LOG}"),
        )
        assertTrue(
            "session exit must be recorded",
            script.contains("desktop session exited code="),
        )
        assertTrue(script.contains("tail -n 3 ${DesktopSession.LOG}").not())
        // feh falls back to the solid #14161B backdrop, never black.
        assertTrue(
            "feh fallback missing",
            script.contains("xsetroot -solid '#14161B'"),
        )
        // Cursor: a real left_ptr inside the session too.
        assertTrue(
            "cursor missing",
            script.contains("xsetroot -cursor_name left_ptr"),
        )
        assertFalse("Xvfb -nocursor must never appear", script.contains("-nocursor"))
    }

    @Test
    fun `script writes real desktop entries for pcmanfm`() {
        val script = DesktopSession.script()
        assertTrue(script.contains("cat > /root/Desktop/Terminal.desktop"))
        assertTrue(script.contains("Exec=lxterminal"))
        assertTrue(script.contains("cat > /root/Desktop/Files.desktop"))
        assertTrue(script.contains("Exec=pcmanfm"))
        assertTrue(script.contains("chmod 755 /root/Desktop/Terminal.desktop"))
    }

    @Test
    fun `supervisor sets left_ptr before the session and never uses -nocursor`() {
        val root = repoRoot()
        val supervisor = File(
            root,
            "core/sandbox/src/main/java/ai/kubedroid/core/sandbox/SandboxSupervisor.kt",
        )
        assertTrue(supervisor.isFile)
        val text = supervisor.readText()
        assertTrue(
            "xsetroot -cursor_name left_ptr must run before the session spawn",
            text.contains("xsetroot -cursor_name left_ptr"),
        )
        assertFalse(
            "Xvfb must never be started with -nocursor",
            text.contains("\"-nocursor\""),
        )
        // Honest failure footer: the last log lines travel with the error.
        assertTrue(text.contains("tail -n 3 "))
        assertTrue(text.contains("DesktopSession.LOG"))
        // Live progress flows into the sheet status (the Installing
        // line itself is asserted in the aptScript test above).
        assertTrue(text.contains("DesktopSession.aptScript()"))
        assertTrue(text.contains("onLine = { line -> _desktopStatus.value = line }"))
        // The apt RESULT is checked: a failed install aborts start
        // with the log tail — never a silent spawn of a broken desktop.
        assertTrue(
            "startDesktop must check the apt exit code",
            text.contains("if (!apt.succeeded)"),
        )
        assertTrue(
            "apt failure must surface as an honest error",
            text.contains("desktop package install failed"),
        )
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
    fun `apt script detects any missing binary and installs noninteractively`() {
        val apt = DesktopSession.aptScript()
        // Missing-package detection: every required binary is checked.
        assertTrue("check loop missing", "for b in" in apt)
        for (binary in DesktopSession.REQUIRED_BINARIES) {
            assertTrue("binary check missing $binary", binary in apt)
            assertTrue(
                "command -v check missing for $binary",
                "command -v" in apt,
            )
        }
        assertTrue(
            "missing accumulation missing",
            "missing=" in apt,
        )
        // Noninteractive, no-recommends install of the full desktop set.
        assertTrue(
            "DEBIAN_FRONTEND missing",
            apt.contains("DEBIAN_FRONTEND=noninteractive"),
        )
        assertTrue(
            "--no-install-recommends missing",
            apt.contains("--no-install-recommends"),
        )
        for (pkg in DesktopSession.APT_PACKAGES) {
            assertTrue("apt list missing $pkg", pkg in apt)
        }
        // LIVE progress lines for the sheet + honest log destinations.
        assertTrue(
            "live progress line missing",
            apt.contains(
                "Installing Linux desktop packages (tint2, pcmanfm, lxterminal)...",
            ),
        )
        assertTrue(apt.contains("| tee -a"))
        assertTrue(apt.contains(DesktopSession.LOG))
        assertTrue(
            "honest failure (no || true swallow)",
            apt.contains("desktop package install FAILED"),
        )
        assertFalse("no silent swallow", apt.trimEnd().endsWith("|| true"))
        // apt's OWN progress must reach the sheet: the install runs
        // through tee (stdout → onLine → banner) while the rc file
        // hands back the real exit code (POSIX sh has no pipefail).
        assertTrue(
            "apt output must tee to the caller, not just the log",
            apt.contains("2>&1 | tee -a \"${'$'}LOG\""),
        )
        assertTrue(
            "inner sh must record apt's exit code",
            apt.contains("echo \\${'$'}? > /tmp/kubedroid-apt.rc"),
        )
        assertTrue(
            "outer sh must READ the recorded exit code",
            apt.contains(
                "\"${'$'}(cat /tmp/kubedroid-apt.rc 2>/dev/null)\" = \"0\"",
            ),
        )
        // xsetroot itself is detected: the pre-spawn left_ptr step is
        // pointless when the binary is the only thing missing.
        assertTrue(
            "xsetroot must be a detected required binary",
            DesktopSession.REQUIRED_BINARIES.contains("xsetroot"),
        )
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

    @Test
    fun `desktop keeper starts within two to three seconds of cold launch`() {
        // Report bug 1: Xvfb + DesktopSession must come up ~2–3s after
        // process start — never the old first-check-at-5s.
        assertTrue(DesktopKeeper.FIRST_TICK_MS > 0)
        assertTrue(
            "first tick must be within ~2–3s, was ${DesktopKeeper.FIRST_TICK_MS}ms",
            DesktopKeeper.FIRST_TICK_MS <= 3_000L,
        )
        assertEquals(2_000L, DesktopKeeper.FIRST_TICK_MS)
        assertTrue(DesktopKeeper.TICK_MS >= DesktopKeeper.FIRST_TICK_MS)

        // The app keeper must actually use these constants (source gate).
        val app = File(
            repoRoot(),
            "app/src/main/java/ai/kubedroid/app/KubeDroidApp.kt",
        )
        assertTrue(app.isFile)
        val text = app.readText()
        assertTrue(
            "keeper must use DesktopKeeper.FIRST_TICK_MS",
            text.contains("DesktopKeeper.FIRST_TICK_MS"),
        )
        assertTrue(
            "keeper must use DesktopKeeper.TICK_MS",
            text.contains("DesktopKeeper.TICK_MS"),
        )
        assertFalse(
            "stale hardcoded first delay(5_000) must be gone",
            text.contains("delay(5_000L)"),
        )
    }
}
