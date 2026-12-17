package com.lanaudit.app.ui.screens.v492

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lanaudit.app.diagnostics.InteractivePlaybookEngine
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybooksScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onToggleStep: (String) -> Unit,
    onNavigateDestination: (BriefingDestination) -> Unit,
    onShareSummary: (String) -> Unit
) {
    val playbooks = uiState.playbooks
    var selectedId by remember(playbooks) { mutableStateOf(playbooks.firstOrNull()?.id) }
    val selected = playbooks.firstOrNull { it.id == selectedId } ?: playbooks.firstOrNull()

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Executable Network Playbooks", color = AuditColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary)
                    }
                },
                actions = {
                    if (selected != null) {
                        IconButton(onClick = { onShareSummary(InteractivePlaybookEngine.formatSummaryText(selected)) }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share Playbook Summary", tint = AuditColors.Cyan)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AuditColors.Background)
            )
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "pb_selector") {
                Text(
                    "State-aware offline runbooks automatically recognise conditions already satisfied on your handset or network.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    playbooks.forEach { pb ->
                        val active = pb.id == selected?.id
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selectedId = pb.id },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (active) AuditColors.SurfaceElevated else AuditColors.Surface
                            ),
                            border = BorderStroke(1.dp, if (active) AuditColors.Cyan else AuditColors.Border)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(pb.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                    Text(pb.category, style = MaterialTheme.typography.labelSmall, color = AuditColors.Cyan)
                                }
                                StatusPill(
                                    "${pb.completedCount}/${pb.totalCount}",
                                    if (pb.completedCount == pb.totalCount) AuditColors.Emerald else AuditColors.Cyan,
                                    if (pb.completedCount == pb.totalCount) AuditColors.EmeraldMuted else AuditColors.CyanMuted
                                )
                            }
                        }
                    }
                }
            }

            if (selected != null) {
                item(key = "pb_header_${selected.id}") {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                        border = BorderStroke(1.dp, AuditColors.Border)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(selected.title, style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                            Text(selected.summary, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            LinearProgressIndicator(
                                progress = { selected.progressFraction },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = AuditColors.Emerald,
                                trackColor = AuditColors.SurfaceElevated
                            )
                        }
                    }
                }

                items(selected.steps, key = { it.id }) { step ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                        border = BorderStroke(1.dp, if (step.isDone) AuditColors.Emerald.copy(alpha = 0.45f) else AuditColors.Border)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (step.autoDetected) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Auto-verified", tint = AuditColors.Emerald, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Checkbox(
                                        checked = step.manuallyCompleted,
                                        onCheckedChange = { onToggleStep(step.id) },
                                        colors = CheckboxDefaults.colors(checkedColor = AuditColors.Cyan)
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(step.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                    if (step.autoDetected && !step.autoReason.isNullOrBlank()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = AuditColors.Emerald, modifier = Modifier.size(13.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Auto-detected: ${step.autoReason}", style = MaterialTheme.typography.labelSmall, color = AuditColors.Emerald)
                                        }
                                    }
                                }
                            }
                            Text(step.guidance, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            if (step.destination != null) {
                                OutlinedButton(
                                    onClick = { onNavigateDestination(step.destination) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(step.destinationLabel ?: "Open Tool")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
