package com.lanaudit.app.ui.screens.v492

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.BriefingDestination
import com.lanaudit.app.model.TravelReadinessVerdict
import com.lanaudit.app.ui.LanAuditUiState
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelReadinessScreen(
    uiState: LanAuditUiState,
    onBack: () -> Unit,
    onNavigateDestination: (BriefingDestination) -> Unit
) {
    val report = uiState.travelReadiness
    val verdictColor = when (report?.verdict) {
        TravelReadinessVerdict.READY -> AuditColors.Emerald
        TravelReadinessVerdict.CAUTION -> AuditColors.Amber
        else -> AuditColors.Coral
    }
    val verdictBg = when (report?.verdict) {
        TravelReadinessVerdict.READY -> AuditColors.EmeraldMuted
        TravelReadinessVerdict.CAUTION -> AuditColors.AmberMuted
        else -> AuditColors.CoralMuted
    }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                title = { Text("Travel Wi-Fi Readiness", color = AuditColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuditColors.TextPrimary)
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
            if (report != null) {
                item(key = "tr_header") {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                        border = BorderStroke(1.dp, verdictColor.copy(alpha = 0.55f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.FlightTakeoff, contentDescription = null, tint = verdictColor, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("${report.scorePercent}% Ready", style = MaterialTheme.typography.titleLarge, color = AuditColors.TextPrimary)
                                }
                                StatusPill(report.verdict.displayLabel, verdictColor, verdictBg)
                            }
                            LinearProgressIndicator(
                                progress = { report.scorePercent / 100f },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = verdictColor,
                                trackColor = AuditColors.SurfaceElevated
                            )
                            Text(report.summary, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            Text(
                                "100% offline local check — inspects handset transport, Private DNS, captive portal state, VPN profile expectation, and app privacy locks.",
                                style = MaterialTheme.typography.labelSmall,
                                color = AuditColors.TextMuted
                            )
                        }
                    }
                }

                items(report.checks, key = { it.id }) { check ->
                    val icon = when {
                        check.passed -> Icons.Rounded.CheckCircle
                        check.warningOnly -> Icons.Rounded.WarningAmber
                        else -> Icons.Rounded.ErrorOutline
                    }
                    val tint = when {
                        check.passed -> AuditColors.Emerald
                        check.warningOnly -> AuditColors.Amber
                        else -> AuditColors.Coral
                    }
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                        border = BorderStroke(1.dp, AuditColors.Border)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(check.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                }
                                StatusPill(check.statusLabel, tint, AuditColors.SurfaceElevated)
                            }
                            Text(check.detail, style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                            if (!check.passed && check.destination != null) {
                                OutlinedButton(
                                    onClick = { onNavigateDestination(check.destination) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Review & Harden")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
