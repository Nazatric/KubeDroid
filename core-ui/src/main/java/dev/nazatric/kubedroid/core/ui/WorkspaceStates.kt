package dev.nazatric.kubedroid.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun WorkspaceEmptyState(title: String, message: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, contentDescription = null, tint = WorkspaceThemeColors.textSecondary, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, color = WorkspaceThemeColors.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(message, color = WorkspaceThemeColors.textSecondary)
    }
}

@Composable
fun WorkspaceLoadingState(label: String = "Loading") {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = WorkspaceThemeColors.accent)
        Spacer(Modifier.height(12.dp))
        Text(label, color = WorkspaceThemeColors.textSecondary)
    }
}

@Composable
fun WorkspaceErrorState(onRetry: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onRetry) {
        Icon(WorkspaceIcons.Retry, contentDescription = "Retry", modifier = Modifier.size(18.dp))
        Text("Retry")
    }
}
