package com.eva.assistant.feature.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eva.assistant.core.model.MemoryFact
import com.eva.assistant.core.ui.components.EvaGlassCard
import com.eva.assistant.core.ui.components.EvaTopBar
import com.eva.assistant.core.ui.theme.EvaColors

@Composable
fun MemoryScreen(
    state: MemoryUiState,
    isOnline: Boolean,
    versionLabel: String,
    onBack: () -> Unit,
    onSaveMemory: (String, String, String) -> Unit,
    onUpdateMemory: (MemoryFact) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onToggleReminder: (Long, Boolean) -> Unit,
    onDeleteReminder: (Long) -> Unit,
    onClearHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingFact by remember { mutableStateOf<MemoryFact?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = EvaColors.PurplePrimary,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add Memory")
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(EvaColors.BackgroundBrush)
                .systemBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                EvaTopBar(
                    versionLabel = versionLabel,
                    isOnline = isOnline,
                    showBackButton = true,
                    onLeadingClick = onBack,
                    onVersionClick = onOpenSettings,
                    onNotificationsClick = onOpenSettings
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EVA Memory & Vault",
                        style = MaterialTheme.typography.titleMedium,
                        color = EvaColors.TextPrimary
                    )
                    TextButton(onClick = onClearHistory) {
                        Text("Clear History", color = EvaColors.ErrorRed)
                    }
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    contentColor = EvaColors.CyanGlow
                ) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Memories") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Notes") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Reminders") })
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (selectedTab) {
                        0 -> {
                            if (state.memories.isEmpty()) {
                                item {
                                    EmptyStateCard("No saved memories yet, Boss. Tap + to add your preferences, routines, or language rules.")
                                }
                            } else {
                                items(state.memories, key = { it.id }) { fact ->
                                    EvaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${fact.category} • ${fact.key}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = EvaColors.CyanSoft
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = fact.value,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = EvaColors.TextPrimary
                                                )
                                            }
                                            IconButton(onClick = { editingFact = fact }) {
                                                Icon(Icons.Rounded.Edit, "Edit", tint = EvaColors.TextSecondary)
                                            }
                                            IconButton(onClick = { onDeleteMemory(fact.id) }) {
                                                Icon(Icons.Rounded.DeleteOutline, "Delete", tint = EvaColors.ErrorRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        1 -> {
                            if (state.notes.isEmpty()) {
                                item { EmptyStateCard("No local notes yet, Boss. Say \"Hey EVA, save a note\" anytime.") }
                            } else {
                                items(state.notes, key = { it.id }) { note ->
                                    EvaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(note.title, style = MaterialTheme.typography.titleMedium, color = EvaColors.TextPrimary)
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(note.content, style = MaterialTheme.typography.bodySmall, color = EvaColors.TextSecondary)
                                            }
                                            IconButton(onClick = { onDeleteNote(note.id) }) {
                                                Icon(Icons.Rounded.DeleteOutline, "Delete", tint = EvaColors.ErrorRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            if (state.reminders.isEmpty()) {
                                item { EmptyStateCard("No reminders yet, Boss. Say \"Hey EVA, create a reminder for tomorrow\".") }
                            } else {
                                items(state.reminders, key = { it.id }) { rem ->
                                    EvaGlassCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { onToggleReminder(rem.id, !rem.isCompleted) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = if (rem.isCompleted) EvaColors.OnlineGreen else EvaColors.TextMuted
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = rem.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = EvaColors.TextPrimary,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(onClick = { onDeleteReminder(rem.id) }) {
                                                Icon(Icons.Rounded.DeleteOutline, "Delete", tint = EvaColors.ErrorRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        MemoryEditorDialog(
            initialFact = null,
            onDismiss = { showAddDialog = false },
            onConfirm = { cat, k, v ->
                onSaveMemory(cat, k, v)
                showAddDialog = false
            }
        )
    }

    editingFact?.let { fact ->
        MemoryEditorDialog(
            initialFact = fact,
            onDismiss = { editingFact = null },
            onConfirm = { cat, k, v ->
                onUpdateMemory(fact.copy(category = cat, key = k, value = v))
                editingFact = null
            }
        )
    }
}

@Composable
private fun EmptyStateCard(message: String) {
    EvaGlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = EvaColors.TextSecondary,
            modifier = Modifier.padding(18.dp)
        )
    }
}

@Composable
private fun MemoryEditorDialog(
    initialFact: MemoryFact?,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit
) {
    var category by remember { mutableStateOf(initialFact?.category ?: "Preference") }
    var key by remember { mutableStateOf(initialFact?.key ?: "") }
    var value by remember { mutableStateOf(initialFact?.value ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0C1252),
        title = {
            Text(
                text = if (initialFact == null) "Add Memory" else "Edit Memory",
                color = EvaColors.TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") })
                OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("Topic / Key") })
                OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("Detail") })
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(category, key, value) }) {
                Text("Save", color = EvaColors.CyanGlow)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = EvaColors.TextMuted)
            }
        }
    )
}
