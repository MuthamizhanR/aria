package com.solstice.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.solstice.app.data.db.FeedPostEntity
import com.solstice.app.data.db.MemoryNodeEntity
import com.solstice.app.ui.theme.LocalSolsticeColors
import com.solstice.app.viewmodel.SolsticeUiState
import java.io.File

@Composable
fun SanctuaryFeedScreen(
    state: SolsticeUiState,
    onImportPhotoMemory: (Uri) -> Unit,
    onLogSanctuarySearch: (String, Boolean) -> Unit,
    onToggleLike: (FeedPostEntity) -> Unit,
    onDeleteFeedPost: (FeedPostEntity) -> Unit,
    onUpdateMemory: (MemoryNodeEntity) -> Unit,
    onDeleteMemory: (MemoryNodeEntity) -> Unit,
    onExportEncryptedVault: (Uri) -> Unit,
    onRestoreEncryptedVault: (Uri) -> Unit,
    onSyncDriveApi: () -> Unit,
    onRestoreDriveApi: () -> Unit,
    onSyncMoodiaryMcp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalSolsticeColors.current
    var searchOrThought by remember { mutableStateOf("") }
    var memoryQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var editingMemory by remember { mutableStateOf<MemoryNodeEntity?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onImportPhotoMemory(uri) }

    val vaultCreateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) onExportEncryptedVault(uri) }

    val vaultOpenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onRestoreEncryptedVault(uri) }

    if (editingMemory != null) {
        EditMemoryDialog(
            node = editingMemory!!,
            onDismiss = { editingMemory = null },
            onSave = { updated ->
                onUpdateMemory(updated)
                editingMemory = null
            }
        )
    }

    val categories = remember(state.memories) {
        listOf("ALL") + state.memories.map { it.category }.distinct().sorted()
    }
    val filteredMemories = remember(state.memories, memoryQuery, selectedCategory) {
        val q = memoryQuery.trim().lowercase()
        state.memories.filter { node ->
            (selectedCategory == "ALL" || node.category == selectedCategory) &&
                (q.isEmpty() || node.content.lowercase().contains(q) || node.tags.lowercase().contains(q))
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live BitChord Music Awareness Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.sleepViolet.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = ext.sleepViolet, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("BitChord Live Music Mind", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = if (state.isNotificationListenerEnabled) {
                                    "Connected · Listening to your music vibe"
                                } else {
                                    "Permission needed to sense live playback"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.isNotificationListenerEnabled) ext.healthMint else ext.looksGold
                            )
                        }
                        if (state.isNotificationListenerEnabled) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "Connected", tint = ext.healthMint, modifier = Modifier.size(20.dp))
                        }
                    }

                    val latest = state.musicTracks.firstOrNull()
                    if (latest != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("${latest.title} — ${latest.artist}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Vibe: ${latest.inferredVibe} · ${state.musicTracks.size} tracks remembered",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.looksGold
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().testTag("bitchord_permission_button")
                    ) {
                        Text(
                            if (state.isNotificationListenerEnabled) "Manage Notification Access"
                            else "Grant BitChord Notification Access"
                        )
                    }
                }
            }
        }

        // 2. Digital Mind Vault + Drive Cloud Sync + SAF Export/Restore
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ext.healthMint.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = ext.healthMint, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Encrypted Digital Mind Vault", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${state.memories.size} long-term memories · AES-256-GCM Zero-Knowledge",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.healthMint
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onSyncDriveApi,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f).testTag("drive_cloud_sync_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Drive Sync")
                        }
                        OutlinedButton(
                            onClick = onRestoreDriveApi,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f).testTag("drive_cloud_restore_button")
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Drive Restore")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { vaultCreateLauncher.launch("solstice_mind_${System.currentTimeMillis()}.solsticevault") },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Export File")
                        }
                        OutlinedButton(
                            onClick = { vaultOpenLauncher.launch(arrayOf("*/*")) },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Import File")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onSyncMoodiaryMcp,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Moodiary MCP")
                        }
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Photo")
                        }
                    }
                }
            }
        }

        // 3. Digital Mind Memory Vault Browser (Search, Filter, Edit, Delete)
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Psychology, contentDescription = null, tint = ext.companionRose, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Aria's Long-Term Memory Vault (${filteredMemories.size})", style = MaterialTheme.typography.titleLarge)
                    }
                    OutlinedTextField(
                        value = memoryQuery,
                        onValueChange = { memoryQuery = it },
                        label = { Text("Search what Aria remembers...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("memory_search_input"),
                        shape = RoundedCornerShape(16.dp)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(categories) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat.replace('_', ' ')) }
                            )
                        }
                    }
                    filteredMemories.take(12).forEach { node ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${node.category.replace('_', ' ')} · Priority ${node.importance}/10",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.looksGold
                                    )
                                    Text(node.content, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                                }
                                IconButton(onClick = { editingMemory = node }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit memory", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteMemory(node) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete memory", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Built-in Private Sanctuary Reflection Bar
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Private Sanctuary Reflection", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = searchOrThought,
                        onValueChange = { searchOrThought = it },
                        label = { Text("Share a private thought or curiosity for Aria...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)
                    )
                    Button(
                        onClick = {
                            if (searchOrThought.isNotBlank()) {
                                onLogSanctuarySearch(searchOrThought, true)
                                searchOrThought = ""
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().testTag("sanctuary_post_button")
                    ) {
                        Text("Post to Mindful Feed & Remember")
                    }
                }
            }
        }

        // 5. Mindful Feed Stream
        items(state.feedPosts, key = { it.id }) { post ->
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(post.author, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(post.moodTag, style = MaterialTheme.typography.labelMedium, color = ext.looksGold)
                        }
                        Row {
                            IconButton(onClick = { onToggleLike(post) }) {
                                Icon(
                                    imageVector = if (post.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like post",
                                    tint = if (post.liked) ext.companionRose else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteFeedPost(post) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete post",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (post.imageUri.isNotBlank()) {
                        AsyncImage(
                            model = File(post.imageUri),
                            contentDescription = "Memory photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                    }

                    Text(post.caption, style = MaterialTheme.typography.bodyLarge)

                    if (post.ariaReflection.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "Aria: ${post.ariaReflection}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ext.companionRose,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun EditMemoryDialog(
    node: MemoryNodeEntity,
    onDismiss: () -> Unit,
    onSave: (MemoryNodeEntity) -> Unit
) {
    var content by remember(node) { mutableStateOf(node.content) }
    var tags by remember(node) { mutableStateOf(node.tags) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Aria's Memory") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Memory text") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(node.copy(content = content.trim(), tags = tags.trim())) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
