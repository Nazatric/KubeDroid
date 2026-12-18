package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxSetupScriptsTest {
    @Test fun ubuntuSetupUsesMinimalPackagesAndVerifiedNode22Arm64Archive() {
        val script = LinuxSetupScripts.setupToolsCommand(LinuxDistro.UBUNTU)
        assertTrue(script.contains("export DEBIAN_FRONTEND=noninteractive"))
        assertTrue(script.indexOf("dpkg --configure -a || true") < script.indexOf("apt-get -o Acquire::Retries=2 update"))
        assertTrue(script.contains("git curl ca-certificates xz-utils python3-minimal"))
        assertFalse(script.contains("apt-get install -y --no-install-recommends git curl ca-certificates nodejs npm"))
        assertTrue(script.contains("base=https://nodejs.org/dist/latest-v22.x"))
        assertTrue(script.contains("SHASUMS256.txt"))
        assertTrue(script.contains("node-v22\\.[0-9]+\\.[0-9]+-linux-arm64\\.tar\\.xz"))
        assertTrue(script.contains("sha256sum -c -"))
        assertTrue(script.contains("echo \"Unpacking Node.js...\""))
        assertTrue(script.contains("tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1 --no-same-owner"))
        assertTrue(script.contains("chmod 0755 /usr/local/bin/node /usr/local/bin/npm /usr/local/bin/npx"))
        assertTrue(script.contains("node /usr/local/lib/node_modules/npm/bin/npm-cli.js -v"))
        assertTrue(script.contains("if command -v node >/dev/null 2>&1 && [ -f /usr/local/lib/node_modules/npm/bin/npm-cli.js ]"))
        assertTrue(script.contains("[ \"${'$'}major\" -eq 22 ]"))
        assertTrue(script.contains("Done! Node "))
        assertTrue(script.contains("git are ready."))
    }

    @Test fun alpineToolInstallRemainsLightweight() {
        val script = LinuxSetupScripts.setupToolsCommand(LinuxDistro.ALPINE)
        assertTrue(script.contains("apk add --no-cache git curl ca-certificates nodejs npm python3"))
        assertFalse(script.contains("apt-get"))
    }

    @Test fun agentWrapperSupportsAllActionsAndLocksInstall() {
        val script = LinuxSetupScripts.agentWrapperScript()
        listOf("install)", "uninstall)", "login|run|acp)", "run_npm install -g", "run_npm uninstall -g", "run_npm()", "node /usr/local/lib/node_modules/npm/bin/npm-cli.js", "chmod 0755 \"/usr/local/bin/${'$'}binary\"", "XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME", "opencode --print-logs acp", "gemini --experimental-acp").forEach {
            assertTrue("Missing $it", script.contains(it))
        }
        assertTrue(script.contains("/tmp/kubedroid-agent-install.lock"))
        assertTrue(script.contains("trap 'rm -f \"${'$'}lock\"' EXIT"))
        assertFalse(script.contains("npx -y"))
    }
}
