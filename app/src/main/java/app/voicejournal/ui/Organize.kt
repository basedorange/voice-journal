@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.voicejournal.data.Folder

/** Colour for a mood score: teal at 1, coral at 10. */
fun moodColor(mood: Double): Color = lerp(MoodLow, MoodHigh, ((mood - 1) / 9).toFloat().coerceIn(0f, 1f))

@Composable
fun MoodPicker(mood: Int?, onPick: (Int?) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (n in 1..10) {
                val selected = mood == n
                Box(
                    Modifier.weight(1f).height(44.dp).clip(CircleShape)
                        .background(if (selected) moodColor(n.toDouble()) else c.surfaceContainer)
                        // Announced as a choice, with which one is picked.
                        .selectable(selected = selected, role = Role.RadioButton) { onPick(if (selected) null else n) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$n", style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = if (selected) Color.White else c.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp)) {
            Text("low", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("great", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
fun FolderPicker(folders: List<Folder>, selectedId: Long?, onPick: (Long?) -> Unit, onCreate: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val current = folders.firstOrNull { it.id == selectedId }
    Box {
        Pill(current?.name ?: "No folder", selected = current != null, onClick = { open = true },
            leading = Icons.Outlined.Folder)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.medium) {
            DropdownMenuItem(text = { Text("No folder") }, onClick = { onPick(null); open = false })
            folders.forEach { f ->
                DropdownMenuItem(text = { Text(f.name) }, onClick = { onPick(f.id); open = false })
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("New folder…") },
                leadingIcon = { Icon(Icons.Filled.Add, null) },
                onClick = { open = false; creating = true },
            )
        }
    }
    if (creating) NameDialog("New folder", "", onDismiss = { creating = false }) { onCreate(it); creating = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditor(
    tags: List<String>,
    suggestions: List<String>,
    suggesting: Boolean,
    noIdeas: Boolean = false,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onSuggest: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    var input by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { t ->
                    Pill("#$t", selected = false, onClick = { onRemove(t) },
                        trailing = Icons.Filled.Close, trailingDescription = "Remove $t")
                }
            }
        }
        if (noIdeas && !suggesting && suggestions.isEmpty()) {
            Text("No tag ideas for this one. Type a tag below.", style = MaterialTheme.typography.labelMedium,
                color = c.onSurfaceVariant)
        }
        if (suggestions.isNotEmpty() || suggesting) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (suggesting) Text("Finding tag ideas…", style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                suggestions.forEach { s ->
                    Surface(onClick = { onAdd(s) }, shape = CircleShape, color = Color.Transparent,
                        contentColor = c.secondary, border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.45f))) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(s, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text("Add a tag") }, singleLine = true,
                modifier = Modifier.weight(1f),
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = c.surfaceContainer, unfocusedContainerColor = c.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (input.isNotBlank()) { onAdd(input); input = "" } }),
                trailingIcon = {
                    if (input.isNotBlank()) TextButton(onClick = { onAdd(input); input = "" }) { Text("Add") }
                },
            )
            if (onSuggest != null && !suggesting) {
                TextButton(onClick = onSuggest) {
                    Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Suggest")
                }
            }
        }
    }
}

@Composable
fun FolderFilterRow(
    folders: List<Folder>,
    selected: Long?,
    onSelect: (Long?) -> Unit,
    onNew: () -> Unit,
    onManage: (Folder) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Pill("All", selected = selected == null, onClick = { onSelect(null) })
        folders.forEach { f ->
            val isSel = selected == f.id
            Pill(
                f.name, selected = isSel, onClick = { if (isSel) onManage(f) else onSelect(f.id) },
                trailing = if (isSel) Icons.Filled.MoreHoriz else null, trailingDescription = "Rename or delete",
            )
        }
        Pill("New folder", selected = false, onClick = onNew, leading = Icons.Filled.Add)
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
