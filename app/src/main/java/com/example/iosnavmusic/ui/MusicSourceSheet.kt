package com.example.iosnavmusic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.iosnavmusic.music.LocalTrack

/** Bottom sheet: pilih MP3 dari MediaStore atau masukkan URL audio stream. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicSourceSheet(
    tracks: List<LocalTrack>,
    onDismiss: () -> Unit,
    onPickTrack: (LocalTrack) -> Unit,
    onPlayUrl: (String) -> Unit
) {
    var url by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text("Musik dari HP", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            if (tracks.isEmpty()) {
                Text("Tidak ada file MP3 ditemukan.", style = MaterialTheme.typography.bodyMedium)
            }

            LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                items(tracks, key = { it.id }) { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onPickTrack(track)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(track.title, maxLines = 1)
                            Text(
                                track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Text("Stream URL (HTTP/HTTPS)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("https://contoh.com/radio.mp3") }
            )
            Button(
                onClick = {
                    onPlayUrl(url)
                    onDismiss()
                },
                enabled = url.trim().startsWith("http"),
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text("Putar URL")
            }
        }
    }
}
