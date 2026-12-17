package com.lanaudit.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.lanaudit.app.model.FindingSeverity
import com.lanaudit.app.model.SecurityAssessment
import com.lanaudit.app.model.SecurityFinding
import com.lanaudit.app.ui.components.StatusPill
import com.lanaudit.app.ui.theme.AuditColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityScoreDetailScreen(
    assessment: SecurityAssessment?,
    onBack: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.UK) }

    Scaffold(
        containerColor = AuditColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AuditColors.Background,
                    titleContentColor = AuditColors.TextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Security Scoring Breakdown", style = MaterialTheme.typography.titleMedium) }
            )
        }
    ) { innerPadding ->
        if (assessment == null) {
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp)) {
                Text("Run an audit to calculate your transparent security score.", color = AuditColors.TextSecondary)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "score_summary") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Cyan.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("SECURITY SCORE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text(
                                    text = "${assessment.score} / 100",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (assessment.insufficientData) AuditColors.TextSecondary else AuditColors.Cyan
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("ASSESSMENT COVERAGE", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                                Text("${assessment.coveragePercent}%", style = MaterialTheme.typography.titleLarge, color = AuditColors.Emerald)
                            }
                        }

                        if (assessment.insufficientData) {
                            Surface(shape = RoundedCornerShape(8.dp), color = AuditColors.AmberMuted) {
                                Text(
                                    text = "Assessment coverage is currently below 35%. Complete a local audit and verify router checklist items before relying on the score.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AuditColors.Amber,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Text(
                            text = "How this is calculated: Score is computed strictly over assessed checks. Missing Android permissions never deduct points, and unknown manual settings never receive automatic credit — instead they lower Assessment Coverage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextSecondary
                        )
                    }
                }
            }

            item(key = "category_weights") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
                    border = BorderStroke(1.dp, AuditColors.Border)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Category Weights & Coverage", style = MaterialTheme.typography.titleMedium, color = AuditColors.TextPrimary)
                        assessment.categorySummaries.forEach { cat ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${cat.category.displayLabel} (${cat.weight}%)", style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                                    Text(
                                        text = coverageLabel(cat.coveragePercent, cat.earnedPoints, cat.weight),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AuditColors.Cyan
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (cat.coveragePercent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                    color = AuditColors.Cyan,
                                    trackColor = AuditColors.SurfaceElevated
                                )
                            }
                        }
                    }
                }
            }

            item(key = "findings_header") {
                Text(
                    text = "Findings & Pending Verifications (${assessment.findings.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = AuditColors.TextPrimary
                )
            }

            items(assessment.findings, key = { it.id }) { finding ->
                ExpandableFindingCard(finding = finding, dateStr = dateFmt.format(Date(finding.assessedAtEpochMs)))
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ExpandableFindingCard(finding: SecurityFinding, dateStr: String) {
    var expanded by remember { mutableStateOf(finding.severity == FindingSeverity.HIGH || finding.severity == FindingSeverity.MEDIUM) }
    val (fg, bg) = when (finding.severity) {
        FindingSeverity.HIGH -> AuditColors.Coral to AuditColors.CoralMuted
        FindingSeverity.MEDIUM -> AuditColors.Amber to AuditColors.AmberMuted
        FindingSeverity.LOW -> AuditColors.Cyan to AuditColors.CyanMuted
        FindingSeverity.INFORMATIONAL -> AuditColors.Emerald to AuditColors.EmeraldMuted
        FindingSeverity.UNKNOWN -> AuditColors.TextSecondary to AuditColors.SurfaceElevated
    }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = AuditColors.Surface),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(finding.severity.displayLabel, fg, bg)
                        StatusPill(finding.verificationState.displayLabel, AuditColors.TextSecondary, AuditColors.SurfaceElevated)
                        if (finding.pointsDeducted > 0) {
                            StatusPill("-${finding.pointsDeducted} pts", AuditColors.Coral, AuditColors.CoralMuted)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(finding.title, style = MaterialTheme.typography.titleSmall, color = AuditColors.TextPrimary)
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = AuditColors.TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Evidence: ${finding.evidence}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextPrimary)
                    Text("Explanation: ${finding.explanation}", style = MaterialTheme.typography.bodySmall, color = AuditColors.TextSecondary)
                    Text("Recommended Action: ${finding.recommendation}", style = MaterialTheme.typography.bodySmall, color = AuditColors.Cyan)
                    Text("Verification Method: ${finding.verificationMethod}  •  Assessed $dateStr", style = MaterialTheme.typography.labelSmall, color = AuditColors.TextMuted)
                }
            }
        }
    }
}

internal fun coverageLabel(coverage: Int, earned: Double, weight: Int): String =
    "Coverage $coverage% \u00b7 " + "%.1f".format(java.util.Locale.UK, earned) + "/$weight"
