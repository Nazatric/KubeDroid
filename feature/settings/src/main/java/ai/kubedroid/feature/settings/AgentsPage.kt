package ai.kubedroid.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.GuestSession
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.TerminalSessionStore
import ai.kubedroid.core.sandbox.TerminalTabKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Agents & CLIs (Part 2): live CLI versions probed inside the Shroot
 * guest, Install/Update/Restart that run VISIBLY in a real terminal
 * tab (the shared openTabFlow gate — zero hidden scripts), and the
 * `/connect` tip card: API keys & OAuth accounts (Google AI Ultra,
 * Claude, OpenAI, GitHub Copilot, Gemini) connect natively inside each
 * CLI.
 */
@Composable
internal fun AgentsContent(onOpenTab: (TerminalTabKind) -> Unit) {
    val scope = rememberCoroutineScope()
    val store = TerminalSessionStore.global

    // Live version probe: one bounded guest exec, parsed per CLI.
    val versions by produceState(initialValue = emptyMap<String, String>()) {
        value = withContext(Dispatchers.IO) { probeCliVersions() }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = stringResource(R.string.agents_tip_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.agents_tip_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }

    // Real restart: tear down every live OpenCode tab, then open a
    // fresh one through the same spawn gate (report bug 6c keeps this
    // next to a separate, visible Update action).
    val restartOpenCode: () -> Unit = {
        store.tabs.value
            .filter { it.kind == TerminalTabKind.OPENCODE }
            .forEach { tab ->
                store.closeTab(tab.id)
                tab.session?.let { session ->
                    scope.launch { runCatching { session.close() } }
                }
            }
        onOpenTab(TerminalTabKind.OPENCODE)
    }
    AgentRow(
        icon = DesignR.drawable.brand_opencode,
        name = "OpenCode",
        version = versions["opencode"],
        // Report bug 6c: BOTH actions — Update runs `opencode upgrade`
        // visibly in a real terminal tab; Restart relaunches the TUI.
        actions = listOf(
            stringResource(R.string.agents_update) to {
                onOpenTab(TerminalTabKind.OPENCODE_UPDATE)
            },
            stringResource(R.string.agents_restart_opencode) to restartOpenCode,
        ),
    )
    AgentRow(
        icon = DesignR.drawable.brand_claude,
        name = "Claude Code",
        version = versions["claude"],
        actions = listOf(
            stringResource(R.string.agents_install_update) to {
                onOpenTab(TerminalTabKind.CLAUDE)
            },
        ),
    )
    AgentRow(
        icon = DesignR.drawable.brand_openai,
        name = "Codex",
        version = versions["codex"],
        actions = listOf(
            stringResource(R.string.agents_install_update) to {
                onOpenTab(TerminalTabKind.CODEX)
            },
        ),
    )
    AgentRow(
        icon = DesignR.drawable.brand_antigravity,
        name = "Antigravity",
        version = versions["agy"],
        // Report bug 6b: a WORKING Install / Update button — the pinned
        // upstream installer runs VISIBLY in a real terminal tab (the
        // shared openTabFlow gate, never a hidden ViewModel script).
        actions = listOf(
            stringResource(R.string.agents_install_update) to {
                onOpenTab(TerminalTabKind.ANTIGRAVITY)
            },
        ),
    )
}

@Composable
private fun AgentRow(
    icon: Int,
    name: String,
    version: String?,
    actions: List<Pair<String, () -> Unit>>,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    text = version ?: stringResource(R.string.agents_version_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (actions.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    actions.forEach { (label, onClick) ->
                        TextButton(onClick = onClick) {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Device item 5 gate — the probe must see CLIs installed OUTSIDE the
 * default PATH (`/root/.opencode/bin` is where the pinned opencode
 * v2.5.1 lands). Pure script builder (JVM-testable).
 */
internal fun cliVersionScript(
    clis: List<String> = listOf("opencode", "claude", "codex", "agy"),
): String = buildList {
    add("export PATH=\"/root/.opencode/bin:/usr/local/bin:/root/.local/bin:${'$'}PATH\"")
    add("for c in ${clis.joinToString(" ")}; do")
    add("  if command -v \"${'$'}c\" >/dev/null 2>&1; then")
    add("    v=${'$'}(${'$'}c --version 2>/dev/null | head -1)")
    add("    echo \"${'$'}c=${'$'}{v:-found}\"")
    add("  else")
    add("    echo \"${'$'}c=missing\"")
    add("  fi")
    add("done")
}.joinToString("\n")

/** Pure parser: `cmd=version` lines -> map (missing entries dropped). */
internal fun parseCliVersions(output: String): Map<String, String> =
    output.lineSequence()
        .mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.take(idx) to line.substring(idx + 1).trim()
        }
        .toMap()
        .filterValues { it != "missing" }

/** One bounded guest exec: `cmd=version` lines for each known CLI. */
private suspend fun probeCliVersions(): Map<String, String> {
    val engine = SandboxRuntime.state.value.engine ?: return emptyMap()
    val guest = GuestSession.activeFor(engine) ?: return emptyMap()
    val result = runCatching {
        guest.exec(cliVersionScript(), 15_000)
    }.getOrNull() ?: return emptyMap()
    if (!result.succeeded) return emptyMap()
    return parseCliVersions(result.output)
}
