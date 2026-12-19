package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.agent.ProjectEntry
import dev.nazatric.kubedroid.core.agent.ProjectWorkspace
import dev.nazatric.kubedroid.core.agent.WorkspaceGit
import dev.nazatric.kubedroid.core.agent.GitCommandExecutor
import dev.nazatric.kubedroid.core.runtime.GitWorktreeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.nazatric.kubedroid.core.agent.SourceLanguage
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.tactileClickable
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectWorkspaceSheet(
    workspace: ProjectWorkspace,
    git: WorkspaceGit,
    gitExecutor: GitCommandExecutor,
    commandRunner: LinuxCommandRunner,
    activeProject: String?,
    onProjectSelected: (String?) -> Unit,
    onInjectInstructions: (File, String) -> Unit = { _, _ -> },
    onExport: (File) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    val scope = rememberCoroutineScope()
    val tokenStore = remember { GitHubTokenStore() }
    var projects by remember { mutableStateOf(workspace.projects()) }
    var selected by remember(activeProject) { mutableStateOf(activeProject?.let(workspace::project)) }
    var files by remember(selected?.name) { mutableStateOf(selected?.let { workspace.files(it.name) }.orEmpty()) }
    val agentInstructions = remember(selected?.name) {
        selected?.let { runCatching { workspace.readAgentInstructions(it.name) }.getOrNull() }
    }
    var viewingInstructions by remember(selected?.name) { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var cloneUrl by remember { mutableStateOf("") }
    var gitOutput by remember { mutableStateOf<String?>(null) }
    var diffReview by remember { mutableStateOf<String?>(null) }
    var commitMessage by remember { mutableStateOf("") }
    var worktreeName by remember { mutableStateOf("") }
    var worktreeBranch by remember { mutableStateOf("") }
    var commandText by remember { mutableStateOf("") }
    var commandOutput by remember { mutableStateOf<String?>(null) }
    var gitWorking by remember { mutableStateOf(false) }
    var editingFile by remember { mutableStateOf<String?>(null) }
    var editorText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRevert by remember { mutableStateOf(false) }
    var createPullRequest by remember { mutableStateOf(false) }
    fun runGit(action: () -> dev.nazatric.kubedroid.core.agent.GitResult) {
        scope.launch {
            gitWorking = true
            val result = withContext(Dispatchers.IO) { runCatching(action).getOrElse { dev.nazatric.kubedroid.core.agent.GitResult(false, it.message ?: "Git failed") } }
            gitOutput = result.message
            gitWorking = false
            if (result.success) selected?.let { selected = workspace.project(it.name); files = workspace.files(it.name) }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.canvas) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    Modifier.size(48.dp).tactileClickable(onClick = onDismiss)
                        .semantics { contentDescription = "Back" },
                    color = colors.surfaceLow,
                    shape = WorkspaceShapes.composer,
                ) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WorkspaceIconView(WorkspaceIcons.ArrowLeft, contentDescription = "Back")
                    }
                }
                Text("Projects", color = colors.textPrimary, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 12.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newProjectName,
                    onValueChange = { newProjectName = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("New project") },
                    singleLine = true,
                    shape = WorkspaceShapes.composer,
                )
                Surface(
                    modifier = Modifier.width(88.dp).height(52.dp).tactileClickable(enabled = newProjectName.isNotBlank()) {
                        runCatching { workspace.create(newProjectName) }
                            .onSuccess { created -> projects = workspace.projects(); selected = created; files = emptyList(); onProjectSelected(created.name); newProjectName = "" }
                            .onFailure { error = it.message ?: "Could not create project" }
                    }.semantics { contentDescription = "Create project" },
                    color = if (newProjectName.isNotBlank()) colors.accent else colors.surfaceLow,
                    shape = WorkspaceShapes.composer,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Create", color = if (newProjectName.isNotBlank()) colors.onAccent else colors.textMuted)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = cloneUrl,
                    onValueChange = { cloneUrl = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("HTTPS repository link") },
                    singleLine = true,
                    shape = WorkspaceShapes.composer,
                )
                Surface(
                    modifier = Modifier.width(88.dp).height(52.dp).tactileClickable(
                        enabled = !gitWorking && cloneUrl.isNotBlank() && newProjectName.isNotBlank(),
                    ) {
                        val created = runCatching { workspace.create(newProjectName) }.getOrElse {
                            error = it.message ?: "Could not create project"
                            null
                        }
                        if (created != null) {
                            gitWorking = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { git.clone(cloneUrl.trim(), created.directory, tokenStore.read()) }
                                gitOutput = result.message
                                gitWorking = false
                                projects = workspace.projects()
                                if (result.success) {
                                    selected = workspace.project(created.name)
                                    files = workspace.files(created.name)
                                    onProjectSelected(created.name)
                                    newProjectName = ""
                                    cloneUrl = ""
                                } else error = result.message
                            }
                        }
                    }.semantics { contentDescription = "Clone project" },
                    color = if (!gitWorking && cloneUrl.isNotBlank() && newProjectName.isNotBlank()) colors.accent else colors.surfaceLow,
                    shape = WorkspaceShapes.composer,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (gitWorking) "Cloning" else "Clone", color = if (!gitWorking && cloneUrl.isNotBlank() && newProjectName.isNotBlank()) colors.onAccent else colors.textMuted)
                    }
                }
            }
            if (selected == null) {
                if (projects.isEmpty()) {
                    Text("No projects yet", color = colors.textSecondary, modifier = Modifier.padding(vertical = 20.dp))
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(projects, key = { it.name }) { project ->
                        ProjectRow(project, activeProject == project.name) {
                            selected = project
                            files = workspace.files(project.name)
                            onProjectSelected(project.name)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { selected = null }) { Text("All projects") }
                    Text(selected!!.name, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { onExport(selected!!.directory) }) { Text("Export") }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surfaceLow,
                    shape = WorkspaceShapes.composer,
                    border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Project memory", color = colors.textPrimary, style = MaterialTheme.typography.labelLarge)
                                Text(if (agentInstructions == null) "No root AGENTS.md" else "AGENTS.md is available to the agent", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(
                                enabled = !agentInstructions.isNullOrBlank(),
                                onClick = { viewingInstructions = true },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("View") }
                            TextButton(
                                enabled = !agentInstructions.isNullOrBlank(),
                                onClick = { agentInstructions?.let { instructions -> selected?.let { project -> onInjectInstructions(project.directory, instructions) } } },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Use in chat") }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = commandText,
                        onValueChange = { commandText = it.take(8_192) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Linux command") },
                        singleLine = true,
                        shape = WorkspaceShapes.composer,
                    )
                    TextButton(
                        enabled = !gitWorking && commandText.isNotBlank(),
                        onClick = {
                            gitWorking = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { commandRunner.run(commandText, selected!!.directory) }
                                commandOutput = result.output
                                gitWorking = false
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(if (gitWorking) "Running" else "Run") }
                }
                commandOutput?.let { Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                if (selected!!.isGitRepository) TextButton(
                    enabled = !gitWorking, onClick = { createPullRequest = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Create GitHub pull request") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !gitWorking, onClick = { runGit { git.status(selected!!.directory) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Status") }
                    TextButton(enabled = !gitWorking, onClick = {
                        val project = selected!!
                        scope.launch {
                            gitWorking = true
                            val result = withContext(Dispatchers.IO) { git.diff(project.directory) }
                            gitOutput = result.message
                            gitWorking = false
                            if (result.success) diffReview = result.message
                        }
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Diff") }
                    TextButton(enabled = !gitWorking && selected!!.isGitRepository, onClick = {
                        val project = selected!!
                        scope.launch {
                            gitWorking = true
                            val result = withContext(Dispatchers.IO) { git.stagedDiff(project.directory) }
                            gitOutput = result.message
                            gitWorking = false
                            if (result.success) diffReview = result.message
                        }
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Staged") }
                    if (!selected!!.isGitRepository) {
                        TextButton(enabled = !gitWorking, onClick = { runGit { git.initialize(selected!!.directory) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Start Git") }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !gitWorking && selected!!.isGitRepository, onClick = { runGit { git.addAll(selected!!.directory) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Stage all") }
                    TextButton(enabled = !gitWorking && selected!!.isGitRepository, onClick = { runGit { git.unstageAll(selected!!.directory) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Unstage all") }
                    TextButton(enabled = !gitWorking && selected!!.isGitRepository, onClick = { confirmRevert = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Discard") }
                }
                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = { commitMessage = it.take(200) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Commit message") },
                    singleLine = true,
                    shape = WorkspaceShapes.composer,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = !gitWorking && selected!!.isGitRepository && commitMessage.isNotBlank(),
                        onClick = { runGit { git.commit(selected!!.directory, commitMessage.trim()) } },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Commit") }
                    TextButton(enabled = !gitWorking && selected!!.isGitRepository, onClick = { runGit { git.pull(selected!!.directory, tokenStore.read()) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Pull") }
                    TextButton(enabled = !gitWorking && selected!!.isGitRepository, onClick = { runGit { git.push(selected!!.directory, tokenStore.read()) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Push") }
                }
                if (selected!!.isGitRepository) {
                    TextButton(
                        enabled = !gitWorking,
                        onClick = { runGit { git.checkpoint(selected!!.directory, "Before further edits") } },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Save non-destructive checkpoint") }
                    Text("Tracked changes only; the working files stay in place.", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                }
                if (selected!!.isGitRepository) {
                    Text("Worktrees", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(worktreeName, { worktreeName = it.take(48) }, Modifier.weight(1f), label = { Text("Name") }, singleLine = true, shape = WorkspaceShapes.composer)
                        OutlinedTextField(worktreeBranch, { worktreeBranch = it.take(80) }, Modifier.weight(1f), label = { Text("Branch") }, singleLine = true, shape = WorkspaceShapes.composer)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = !gitWorking && worktreeName.isNotBlank() && worktreeBranch.isNotBlank(),
                            onClick = {
                                val project = selected!!
                                val manager = GitWorktreeManager(gitExecutor, File(project.directory, ".kubedroid/worktrees"))
                                runGit { manager.add(project.directory, worktreeName.trim(), worktreeBranch.trim(), tokenStore.read()) }
                            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Create") }
                        TextButton(
                            enabled = !gitWorking,
                            onClick = {
                                val project = selected!!
                                val manager = GitWorktreeManager(gitExecutor, File(project.directory, ".kubedroid/worktrees"))
                                runGit { manager.list(project.directory) }
                            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("List") }
                        TextButton(
                            enabled = !gitWorking && worktreeName.isNotBlank(),
                            onClick = {
                                val project = selected!!
                                val manager = GitWorktreeManager(gitExecutor, File(project.directory, ".kubedroid/worktrees"))
                                runGit { manager.remove(project.directory, worktreeName.trim()) }
                            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Remove") }
                    }
                }
                gitOutput?.let { Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(files, key = { it.path }) { file ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).tactileClickable {
                                runCatching { workspace.read(selected!!.name, file.path) }
                                    .onSuccess { editorText = it; editingFile = file.path }
                                    .onFailure { error = it.message ?: "Could not open file" }
                            },
                            color = colors.surfaceRaised,
                            shape = WorkspaceShapes.composer,
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(file.path, Modifier.weight(1f), color = colors.textPrimary)
                                Text(SourceLanguage.fromPath(file.path), color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (selected!!.isGitRepository) {
                    Text("Git project", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                }
            }
            error?.let { message ->
                AlertDialog(
                    onDismissRequest = { error = null },
                    containerColor = colors.surface,
                    title = { Text("Could not finish") },
                    text = { Text(message) },
                    confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
                )
            }
        }
        }
    }
    if (viewingInstructions && agentInstructions != null) {
        Dialog(
            onDismissRequest = { viewingInstructions = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = colors.canvas) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${selected?.name ?: "Project"} · AGENTS.md", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { viewingInstructions = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        item {
                            Text(
                                agentInstructions,
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                color = colors.textSecondary,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }
            }
        }
    }
    diffReview?.let { diff -> DiffReviewScreen(diff) { diffReview = null } }
    if (createPullRequest) GitHubPullRequestDialog(tokenStore) { createPullRequest = false }
    if (confirmRevert) AlertDialog(
        onDismissRequest = { confirmRevert = false },
        containerColor = colors.surface,
        title = { Text("Discard unstaged changes?") },
        text = { Text("This permanently removes uncommitted file edits in this project.") },
        confirmButton = { TextButton(onClick = { confirmRevert = false; runGit { git.revertAll(selected!!.directory) } }) { Text("Discard changes") } },
        dismissButton = { TextButton(onClick = { confirmRevert = false }) { Text("Cancel") } },
    )
    editingFile?.let { path ->
        AlertDialog(
            onDismissRequest = { editingFile = null },
            containerColor = colors.surface,
            title = { Text(path) },
            text = {
                Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(SourceLanguage.fromPath(path), color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                    TextField(
                        value = editorText,
                        onValueChange = { editorText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        visualTransformation = SimpleSyntaxHighlight(colors.accent, colors.success),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { workspace.write(selected!!.name, path, editorText) }
                        .onSuccess { files = workspace.files(selected!!.name); editingFile = null }
                        .onFailure { error = it.message ?: "Could not save file" }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingFile = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ProjectRow(project: ProjectEntry, active: Boolean, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).tactileClickable(onClick = onClick),
        color = if (active) colors.surfaceRaised else colors.surface,
        shape = WorkspaceShapes.composer,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(project.name, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                if (project.isGitRepository) Text("Git", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (active) Text("Active", color = colors.accent, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private class SimpleSyntaxHighlight(private val keywordColor: androidx.compose.ui.graphics.Color, private val stringColor: androidx.compose.ui.graphics.Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val result = buildAnnotatedString {
            append(text)
            val keywords = setOf("fun", "val", "var", "class", "return", "if", "else", "for", "while", "import", "from", "def", "const", "let", "function", "true", "false", "null")
            Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b").findAll(text).forEach { match ->
                if (match.value in keywords) addStyle(SpanStyle(color = keywordColor), match.range.first, match.range.last + 1)
            }
            Regex("\"[^\"]*\"|'[^']*'").findAll(text).forEach { match ->
                addStyle(SpanStyle(color = stringColor), match.range.first, match.range.last + 1)
            }
        }
        return TransformedText(result, androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
}
