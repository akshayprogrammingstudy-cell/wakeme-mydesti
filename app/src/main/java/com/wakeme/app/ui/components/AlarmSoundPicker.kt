package com.wakeme.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private fun resolveAudioDisplayName(context: Context, uriString: String): String {
    return runCatching {
        val uri = Uri.parse(uriString)
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Custom audio selected"
}

@Composable
fun AlarmSoundPicker(
    soundUri: String?,
    onSoundUriChange: (String?) -> Unit
) {
    val context = LocalContext.current
    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onSoundUriChange(uri.toString())
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text("Alarm sound", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = soundUri == null || soundUri == "system:alarm",
                onClick = { onSoundUriChange(null) },
                label = { Text("Default") }
            )
            FilterChip(
                selected = soundUri == "system:ringtone",
                onClick = { onSoundUriChange("system:ringtone") },
                label = { Text("Ringtone") }
            )
            FilterChip(
                selected = soundUri == "system:notification",
                onClick = { onSoundUriChange("system:notification") },
                label = { Text("Notification") }
            )
        }
        OutlinedButton(
            onClick = { audioPicker.launch(arrayOf("audio/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (soundUri?.startsWith("content:") == true) {
                    "Choose another audio file"
                } else {
                    "Choose from Downloads or files"
                }
            )
        }
        if (soundUri?.startsWith("content:") == true) {
            val fileName = remember(soundUri) { resolveAudioDisplayName(context, soundUri) }
            Text(
                text = "Selected: $fileName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "Spotify playback cannot be used as an alarm here. Choose an audio file stored on your device for a custom wake-up sound.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/")))
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Open Spotify") }
    }
}
