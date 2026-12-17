package com.lanaudit.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lanaudit.app.data.RouterClientListParser
import com.lanaudit.app.ui.theme.AuditColors

@Composable
fun ImportClientListDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var rawText by remember { mutableStateOf("") }
    val previewCount = remember(rawText) { RouterClientListParser.parse(rawText).size }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuditColors.Surface,
        title = {
            Text(
                text = "Import Router Client List",
                style = MaterialTheme.typography.titleMedium,
                color = AuditColors.TextPrimary
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Paste DHCP clients or attached devices copied from your router web interface (table text or CSV). Local IPv4, MAC addresses, and hostnames are parsed offline and merged into your device list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuditColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp),
                    placeholder = {
                        Text(
                            text = "Example device list (never paste passwords):\nOffice-Printer  192.0.2.42  02:00:00:00:00:42\nLiving-Room-TV  192.0.2.58  02:00:00:00:00:58",
                            style = MaterialTheme.typography.bodySmall,
                            color = AuditColors.TextMuted
                        )
                    },
                    textStyle = MaterialTheme.typography.bodySmall,
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (previewCount > 0) {
                        "Detected $previewCount local device entries ready to import."
                    } else {
                        "Waiting for lines containing local IPv4 addresses..."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (previewCount > 0) AuditColors.Emerald else AuditColors.TextMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(rawText) },
                enabled = previewCount > 0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuditColors.Cyan,
                    contentColor = Color(0xFF041420)
                )
            ) {
                Text("Import ($previewCount)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = AuditColors.TextSecondary)
            }
        }
    )
}
