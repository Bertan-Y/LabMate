package com.labmate.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.*
import com.labmate.app.logic.AssignNormalize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoTab(
    project: Project,
    repository: LabMateRepository,
    onUpdate: (Project) -> Unit,
    onProcedurePicker: () -> Unit,
    onTodoClick: (String) -> Unit,
    atamaAdaylari: List<String> = emptyList(),
    kendiAdim: String = ""
) {
    val context = LocalContext.current
    val errorColor = MaterialTheme.colorScheme.error
    val onErrorColor = MaterialTheme.colorScheme.onError

    val currentProject by rememberUpdatedState(project)
    val currentOnUpdate by rememberUpdatedState(onUpdate)

    var showAddDialog by remember { mutableStateOf(false) }
    var todoToDelete by remember { mutableStateOf<TodoItem?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("GÖREVLER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(project.todoList, key = { _, item -> item.id }) { _, item ->
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = {
                            if (it == SwipeToDismissBoxValue.EndToStart) {
                                todoToDelete = item
                                false
                            } else false
                        }
                    )

                    SwipeToDismissBox(
                        state = dismissState,
                        enableDismissFromStartToEnd = false,
                        backgroundContent = {
                            val isSwiping = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart ||
                                dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
                            val color = if (isSwiping) errorColor else Color.Transparent
                            Box(
                                modifier = Modifier.fillMaxSize().background(color, RoundedCornerShape(15.dp)).padding(horizontal = 20.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                if (isSwiping) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = onErrorColor)
                                }
                            }
                        }
                    ) {
                        val bagliDeneyAdi = remember(project.experiments, item.experimentId) {
                            item.experimentId?.let { eid ->
                                project.experiments.find { it.id == eid }?.ad
                            }
                        }
                        TodoCard(
                            item = item,
                            kendiAdim = kendiAdim,
                            bagliDeneyAdi = bagliDeneyAdi,
                            onToggle = {
                                val email = repository.currentUserEmail.orEmpty()
                                val atananMi = com.labmate.app.logic.ExperimentPlannerLogic.atananArastirmaciMi(
                                    item,
                                    kendiAdim,
                                    email
                                )
                                if (!atananMi) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Bu görevi yalnızca atanan araştırmacılar tamamlayabilir veya iptal edebilir.",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    val proj = currentProject
                                    val guncelGorev = if (item.done) {
                                        com.labmate.app.logic.ExperimentPlannerLogic.goreviYenidenAc(item, kendiAdim, email)
                                    } else {
                                        com.labmate.app.logic.ExperimentPlannerLogic.goreviTamamla(item, kendiAdim, email)
                                    } ?: item.copy(done = !item.done)
                                    val newList = java.util.concurrent.CopyOnWriteArrayList(
                                        proj.todoList.map { todo ->
                                            if (todo.id == item.id) guncelGorev else todo
                                        }
                                    )
                                    currentOnUpdate(proj.copy(todoList = newList))
                                }
                            },
                            onClick = {
                                onTodoClick(item.id)
                            }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Yeni Görev Ekle", tint = MaterialTheme.colorScheme.onPrimary)
        }

        if (showAddDialog) {
            var taskTitle by remember { mutableStateOf("") }
            var secilenler by remember { mutableStateOf(listOf("Araştırmacı")) }
            var dueDate by remember { mutableStateOf("") }
            var reminder by remember { mutableStateOf("Yok") }
            var expandedReminder by remember { mutableStateOf(false) }
            val reminderOptions = listOf("Yok", "10 dakika önce", "1 saat önce", "1 gün önce")

            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Yeni Görev Ekle", fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = taskTitle,
                            onValueChange = { taskTitle = it },
                            label = { Text("Görev Adı*") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        AtamaSecici(
                            secilenler = secilenler,
                            onDegisiklik = { secilenler = it },
                            adaylar = atamaAdaylari,
                            kendiAdim = kendiAdim
                        )
                        OutlinedTextField(
                            value = dueDate,
                            onValueChange = { dueDate = it },
                            label = { Text("Bitiş Tarihi (Örn: 25.06.2026)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        ExposedDropdownMenuBox(
                            expanded = expandedReminder,
                            onExpandedChange = { expandedReminder = !expandedReminder }
                        ) {
                            OutlinedTextField(
                                value = reminder,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Hatırlatıcı") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedReminder) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expandedReminder,
                                onDismissRequest = { expandedReminder = false }
                            ) {
                                reminderOptions.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            reminder = option
                                            expandedReminder = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (taskTitle.isNotBlank()) {
                                val atamaListe = secilenler.map { it.trim() }.filter { it.isNotEmpty() }
                                val temizDue = dueDate.trim().ifEmpty { null }
                                val newItem = TodoItem(
                                    task = taskTitle.trim(),
                                    assignee = atamaListe.joinToString(", "),
                                    assignedTo = java.util.concurrent.CopyOnWriteArrayList(atamaListe),
                                    dueDate = temizDue,
                                    planDate = temizDue,
                                    createdBy = kendiAdim.ifBlank { "Araştırmacı" },
                                    taskStatus = com.labmate.app.logic.ExperimentPlannerLogic.STATUS_PLANNED,
                                    reminders = if (reminder != "Yok") java.util.concurrent.CopyOnWriteArrayList(listOf(reminder)) else java.util.concurrent.CopyOnWriteArrayList()
                                )
                                val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.todoList).apply { add(newItem) }
                                onUpdate(project.copy(todoList = updatedList))
                                showAddDialog = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Ekle", color = MaterialTheme.colorScheme.onPrimary)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("İptal", color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            )
        }

        todoToDelete?.let { item ->
            AlertDialog(
                onDismissRequest = { todoToDelete = null },
                title = { Text("Görevi Sil") },
                text = { Text("\"${item.task}\" görevini silmek istediğinize emin misiniz?") },
                confirmButton = {
                    Button(
                        onClick = {
                            val proj = currentProject
                            val mevcutSilinenler = proj.getExtra()["deleted_todo_ids"]
                                ?.takeIf { el -> el.isJsonArray }?.asJsonArray
                            val yeniSilinenArr = com.google.gson.JsonArray()
                            val gorulen = mutableSetOf<String>()
                            mevcutSilinenler?.forEach { el ->
                                if (el.isJsonPrimitive) {
                                    val s = el.asString.trim()
                                    if (s.isNotEmpty() && gorulen.add(s)) yeniSilinenArr.add(s)
                                }
                            }
                            if (item.id.isNotBlank() && gorulen.add(item.id)) {
                                yeniSilinenArr.add(item.id)
                            }
                            proj.setExtra("deleted_todo_ids", yeniSilinenArr)
                            val newList = java.util.concurrent.CopyOnWriteArrayList(
                                proj.todoList.filterNot { todo -> todo.id == item.id }
                            )
                            currentOnUpdate(proj.copy(todoList = newList))
                            todoToDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { todoToDelete = null }) {
                        Text("İptal")
                    }
                }
            )
        }
    }
}

@Composable
fun TodoCard(
    item: TodoItem,
    kendiAdim: String = "",
    bagliDeneyAdi: String? = null,
    onToggle: () -> Unit,
    onClick: () -> Unit
) {
    // Qt `panels_proje.py:293-295 _todo_listele`: tamamlandıysa completed_by, değilse assigned_to.
    val atama = AssignNormalize.gorevGorunumu(item, kendiAdim)
    val durum = com.labmate.app.logic.ExperimentPlannerLogic.gorevDurumu(item)
    val iptalMi = durum == com.labmate.app.logic.ExperimentPlannerLogic.STATUS_CANCELLED
    val ertelemeBekliyorMu = durum == com.labmate.app.logic.ExperimentPlannerLogic.STATUS_POSTPONE_PENDING
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = item.done, onCheckedChange = { onToggle() })
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.task,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (item.done || iptalMi) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (item.done || iptalMi) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    if (!item.dueDate.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.Rounded.DateRange, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(item.dueDate!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (item.reminders.isNotEmpty() && item.reminders.first() != "Yok") {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.Rounded.Notifications, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(item.reminders.first(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                if (atama != AssignNormalize.BOS_GORUNUM) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(atama, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                if (!bagliDeneyAdi.isNullOrBlank() || ertelemeBekliyorMu || iptalMi) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        if (!bagliDeneyAdi.isNullOrBlank()) {
                            Text(
                                "🧪 $bagliDeneyAdi",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (ertelemeBekliyorMu) {
                            Text(
                                "⏳ Erteleme Bekliyor",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFE65100)
                            )
                        } else if (iptalMi) {
                            Text(
                                "🚫 İptal Edildi",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
