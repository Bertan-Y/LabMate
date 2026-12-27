package com.labmate.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Experiment
import com.labmate.app.data.Project
import com.labmate.app.data.TodoItem
import com.labmate.app.logic.AssignNormalize
import com.labmate.app.logic.ExperimentPlannerLogic
import com.labmate.app.notifications.NotificationHelper
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

private val GUN_KISA_ADLAR = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
private val AY_KISA_TR = DateTimeFormatter.ofPattern("dd MMM", Locale("tr", "TR"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyExperimentPlannerCard(
    project: Project,
    experiment: Experiment,
    kendiAdim: String,
    kullaniciEmail: String,
    atamaAdaylari: List<String>,
    onUpdateProject: (Project) -> Unit,
    onProcedureClick: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    var currentWeekMonday by remember {
        mutableStateOf(ExperimentPlannerLogic.haftaBasiPazartesi(LocalDate.now()))
    }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var showAllWeekTasks by remember { mutableStateOf(false) }

    var showEditResponsibleDialog by remember { mutableStateOf(false) }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var selectedTaskForDetail by remember { mutableStateOf<TodoItem?>(null) }

    val weekDays = remember(currentWeekMonday) {
        ExperimentPlannerLogic.haftaninGunleri(currentWeekMonday)
    }

    val experimentTasks = remember(project.todoList, experiment.id) {
        ExperimentPlannerLogic.deneyGorevleri(project.todoList, experiment.id)
    }

    val pendingPostponeTasks = remember(experimentTasks) {
        experimentTasks.filter {
            ExperimentPlannerLogic.gorevDurumu(it) == ExperimentPlannerLogic.STATUS_POSTPONE_PENDING
        }
    }

    val selectedDateStr = remember(selectedDate) {
        ExperimentPlannerLogic.formatTarih(selectedDate)
    }

    val weekTasks = remember(experimentTasks, weekDays) {
        val weekSet = weekDays.map { ExperimentPlannerLogic.formatTarih(it) }.toSet()
        experimentTasks.filter { ExperimentPlannerLogic.etkinPlanTarihi(it) in weekSet }
    }

    val displayedTasks = remember(experimentTasks, selectedDateStr, showAllWeekTasks, weekTasks) {
        if (showAllWeekTasks) {
            weekTasks
        } else {
            ExperimentPlannerLogic.guneAitDeneyGorevleri(project.todoList, experiment.id, selectedDateStr)
        }
    }

    val tumAdaylar = remember(atamaAdaylari, experiment.arastirmacilar, kendiAdim) {
        (atamaAdaylari + experiment.arastirmacilar.orEmpty())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { kendiAdim.isNotBlank() && AssignNormalize.adEslesir(it, kendiAdim) }
            .distinct()
    }

    fun updateTodoItemInProject(updatedTodo: TodoItem) {
        val updatedTodos = CopyOnWriteArrayList(
            project.todoList.map { if (it.id == updatedTodo.id) updatedTodo else it }
        )
        onUpdateProject(project.copy(todoList = updatedTodos))
        if (selectedTaskForDetail?.id == updatedTodo.id) {
            selectedTaskForDetail = updatedTodo
        }
    }

    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Başlık ve Yeni Görev Butonu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            "Haftalık Deney Planlayıcı",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Görevler proje yapılacaklar listesiyle senkronizedir",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                FilledTonalButton(
                    onClick = { showAddTaskDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.AddTask, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Görev Ata", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Divider(color = MaterialTheme.colorScheme.outlineVariant)

            // Opsiyonel Deney Sorumlusu Satırı
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditResponsibleDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                "Deney Sorumlusu (Opsiyonel)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val sorumluMetin = experiment.sorumlu?.trim()?.takeIf { it.isNotEmpty() }
                                ?: "Belirtilmedi (Erteleme talepleri görevi oluşturana gider)"
                            Text(
                                sorumluMetin,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (experiment.sorumlu.isNullOrBlank())
                                    MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    TextButton(onClick = { showEditResponsibleDialog = true }) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Seç", fontSize = 12.sp)
                    }
                }
            }

            // Bekleyen Erteleme Talebi Uyarısı
            if (pendingPostponeTasks.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFFFF3E0),
                    border = BorderStroke(1.dp, Color(0xFFFF9800)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.ScheduleSend,
                                contentDescription = null,
                                tint = Color(0xFFE65100),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "${pendingPostponeTasks.size} Görev İçin Erteleme Onayı Bekleniyor",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFFE65100)
                            )
                        }
                        pendingPostponeTasks.forEach { pt ->
                            val req = pt.postponeRequest
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.7f))
                                    .clickable { selectedTaskForDetail = pt }
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pt.task, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Color(0xFF3E2723))
                                    if (req != null) {
                                        Text(
                                            "${req.previousDate} → ${req.requestedDate} (${req.requestedBy}) • Onaycı: ${req.approver}",
                                            fontSize = 11.sp,
                                            color = Color(0xFF5D4037)
                                        )
                                    }
                                }
                                Text("İncele ›", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                            }
                        }
                    }
                }
            }

            // Hafta Navigasyon Çubuğu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        currentWeekMonday = currentWeekMonday.minusWeeks(1)
                        selectedDate = currentWeekMonday
                    }
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Önceki Hafta")
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val haftaSonu = currentWeekMonday.plusDays(6)
                    Text(
                        "${ExperimentPlannerLogic.formatTarih(currentWeekMonday)} - ${ExperimentPlannerLogic.formatTarih(haftaSonu)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val buHaftaBasi = ExperimentPlannerLogic.haftaBasiPazartesi(LocalDate.now())
                        if (currentWeekMonday != buHaftaBasi) {
                            Text(
                                "Bu Haftaya Dön",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    currentWeekMonday = buHaftaBasi
                                    selectedDate = LocalDate.now()
                                }
                            )
                        }
                        Text(
                            if (showAllWeekTasks) "Görünüm: Tüm Hafta (${weekTasks.size})"
                            else "Görünüm: Seçili Gün (${displayedTasks.size})",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { showAllWeekTasks = !showAllWeekTasks }
                        )
                    }
                }

                IconButton(
                    onClick = {
                        currentWeekMonday = currentWeekMonday.plusWeeks(1)
                        selectedDate = currentWeekMonday
                    }
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Sonraki Hafta")
                }
            }

            // 7 Günlük Şerit (Pzt - Paz)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(weekDays.size) { idx ->
                    val day = weekDays[idx]
                    val dayStr = ExperimentPlannerLogic.formatTarih(day)
                    val isSelected = !showAllWeekTasks && day == selectedDate
                    val isToday = day == LocalDate.now()
                    val dayTasks = experimentTasks.filter {
                        ExperimentPlannerLogic.etkinPlanTarihi(it) == dayStr
                    }
                    val hasPending = dayTasks.any {
                        ExperimentPlannerLogic.gorevDurumu(it) == ExperimentPlannerLogic.STATUS_POSTPONE_PENDING
                    }
                    val allDone = dayTasks.isNotEmpty() && dayTasks.all {
                        ExperimentPlannerLogic.gorevDurumu(it) == ExperimentPlannerLogic.STATUS_DONE
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.primary
                            isToday -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        },
                        border = if (isToday && !isSelected)
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        else null,
                        modifier = Modifier
                            .width(56.dp)
                            .clickable {
                                showAllWeekTasks = false
                                selectedDate = day
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                GUN_KISA_ADLAR[idx],
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                day.dayOfMonth.toString(),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            // Görev rozeti
                            if (dayTasks.isNotEmpty()) {
                                val badgeColor = when {
                                    hasPending -> Color(0xFFFF9800)
                                    allDone -> Color(0xFF00BFA5)
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val badgeTextColor = when {
                                    hasPending || allDone -> Color.White
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onPrimary
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = badgeColor
                                ) {
                                    Text(
                                        "${dayTasks.size}",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeTextColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }
                    }
                }
            }

            // Seçili Gün veya Hafta Filtre Başlığı
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (showAllWeekTasks) "Bu Haftanın Görevleri (${displayedTasks.size})"
                    else "${selectedDate.format(AY_KISA_TR)} (${GUN_KISA_ADLAR[selectedDate.dayOfWeek.value - 1]}) Görevleri",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FilterChip(
                    selected = showAllWeekTasks,
                    onClick = { showAllWeekTasks = !showAllWeekTasks },
                    label = { Text(if (showAllWeekTasks) "Güne Dön" else "Tüm Haftayı Göster", fontSize = 11.sp) }
                )
            }

            // Görev Listesi
            if (displayedTasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (showAllWeekTasks) "Bu hafta için planlanmış deney görevi yok."
                            else "Seçili gün ($selectedDateStr) için görev planlanmamış.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showAddTaskDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("$selectedDateStr Tarihine Görev Planla", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    displayedTasks.forEach { task ->
                        val status = ExperimentPlannerLogic.gorevDurumu(task)
                        val atananMi = ExperimentPlannerLogic.atananArastirmaciMi(task, kendiAdim, kullaniciEmail)
                        val atamaGorunum = AssignNormalize.gorevGorunumu(task, kendiAdim)

                        val statusBadge = when (status) {
                            ExperimentPlannerLogic.STATUS_DONE -> Triple("✅ Tamamlandı", Color(0xFFE0F2F1), Color(0xFF00796B))
                            ExperimentPlannerLogic.STATUS_CANCELLED -> Triple("🚫 İptal Edildi", Color(0xFFFFEBEE), Color(0xFFC62828))
                            ExperimentPlannerLogic.STATUS_POSTPONE_PENDING -> Triple("⏳ Erteleme Bekliyor", Color(0xFFFFF3E0), Color(0xFFE65100))
                            else -> Triple("📋 Planlandı", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                1.dp,
                                when (status) {
                                    ExperimentPlannerLogic.STATUS_POSTPONE_PENDING -> Color(0xFFFF9800)
                                    ExperimentPlannerLogic.STATUS_DONE -> Color(0xFF00BFA5).copy(alpha = 0.5f)
                                    ExperimentPlannerLogic.STATUS_CANCELLED -> MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedTaskForDetail = task }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = task.done,
                                    onCheckedChange = {
                                        if (!atananMi) {
                                            Toast.makeText(
                                                context,
                                                "Bu görevi yalnızca atanan araştırmacılar tamamlayabilir veya iptal edebilir.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            val updated = if (task.done) {
                                                ExperimentPlannerLogic.goreviYenidenAc(task, kendiAdim, kullaniciEmail)
                                            } else {
                                                ExperimentPlannerLogic.goreviTamamla(task, kendiAdim, kullaniciEmail)
                                            }
                                            if (updated != null) {
                                                updateTodoItemInProject(updated)
                                            }
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            task.task,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            textDecoration = if (task.done || status == ExperimentPlannerLogic.STATUS_CANCELLED)
                                                TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (task.done || status == ExperimentPlannerLogic.STATUS_CANCELLED)
                                                MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = statusBadge.second
                                        ) {
                                            Text(
                                                statusBadge.first,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = statusBadge.third,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            "📅 ${ExperimentPlannerLogic.etkinPlanTarihi(task)}",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (atamaGorunum != AssignNormalize.BOS_GORUNUM) {
                                            Text(
                                                "👤 $atamaGorunum",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                        if (!atananMi) {
                                            Icon(
                                                Icons.Rounded.Lock,
                                                contentDescription = "Sadece atanan onaylayabilir",
                                                modifier = Modifier.size(12.dp),
                                                tint = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                    }

                                    val req = task.postponeRequest
                                    if (req != null && req.status == ExperimentPlannerLogic.POSTPONE_REJECTED) {
                                        Text(
                                            "⚠️ Erteleme talebi (${req.requestedDate}) reddedildi — eski tarihte kaldı",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.error,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 1. Opsiyonel Deney Sorumlusu Düzenleme Dialogu
    if (showEditResponsibleDialog) {
        var secilenSorumlu by remember { mutableStateOf(experiment.sorumlu?.trim().orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditResponsibleDialog = false },
            title = { Text("Deney Sorumlusu (Opsiyonel)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Deney sorumlusu belirlendiğinde, bu deneydeki görev erteleme talepleri öncelikle deney sorumlusunun onayına düşer. Boş bırakılırsa görevi oluşturan kişiye gider.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = secilenSorumlu,
                        onValueChange = { secilenSorumlu = it },
                        label = { Text("Sorumlu Araştırmacı Adı") },
                        placeholder = { Text("Araştırmacı seçin veya yazın...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (tumAdaylar.isNotEmpty()) {
                        Text(
                            "Hızlı Seçim:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(tumAdaylar) { aday ->
                                FilterChip(
                                    selected = secilenSorumlu.equals(aday, ignoreCase = true),
                                    onClick = { secilenSorumlu = aday },
                                    label = { Text(aday, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val yeniSorumlu = secilenSorumlu.trim().ifEmpty { null }
                    val guncelExp = experiment.copy(sorumlu = yeniSorumlu)
                    val guncelExps = CopyOnWriteArrayList(
                        project.experiments.map { if (it.id == experiment.id) guncelExp else it }
                    )
                    onUpdateProject(project.copy(experiments = guncelExps))
                    showEditResponsibleDialog = false
                }) {
                    Text("Kaydet")
                }
            },
            dismissButton = {
                Row {
                    if (!experiment.sorumlu.isNullOrBlank()) {
                        TextButton(onClick = {
                            val guncelExp = experiment.copy(sorumlu = null)
                            val guncelExps = CopyOnWriteArrayList(
                                project.experiments.map { if (it.id == experiment.id) guncelExp else it }
                            )
                            onUpdateProject(project.copy(experiments = guncelExps))
                            showEditResponsibleDialog = false
                        }) {
                            Text("Temizle", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showEditResponsibleDialog = false }) {
                        Text("İptal")
                    }
                }
            }
        )
    }

    // 2. Yeni Planlı Görev Ekleme Dialogu
    if (showAddTaskDialog) {
        var baslik by remember { mutableStateOf("") }
        var aciklama by remember { mutableStateOf("") }
        var tarihMetni by remember { mutableStateOf(selectedDateStr) }
        var secilenKisiler by remember {
            mutableStateOf(
                if (kendiAdim.isNotBlank()) listOf(kendiAdim)
                else tumAdaylar.take(1).ifEmpty { listOf("Araştırmacı") }
            )
        }
        var seciliProsedurId by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddTaskDialog = false },
            title = { Text("Deney Görevi Planla", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = baslik,
                        onValueChange = { baslik = it },
                        label = { Text("Görev Başlığı*") },
                        placeholder = { Text("Örn: PCR karışımını hazırla") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = aciklama,
                        onValueChange = { aciklama = it },
                        label = { Text("Detaylı Açıklama (Opsiyonel)") },
                        placeholder = { Text("Görev sırasında dikkat edilecek notlar...") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    OutlinedTextField(
                        value = tarihMetni,
                        onValueChange = { tarihMetni = it },
                        label = { Text("Planlanan Tarih (GG.AA.YYYY)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    // Haftanın günlerinden hızlı tarih seçimi
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(weekDays.size) { idx ->
                            val gunStr = ExperimentPlannerLogic.formatTarih(weekDays[idx])
                            FilterChip(
                                selected = tarihMetni == gunStr,
                                onClick = { tarihMetni = gunStr },
                                label = { Text("${GUN_KISA_ADLAR[idx]} (${weekDays[idx].dayOfMonth})", fontSize = 11.sp) }
                            )
                        }
                    }

                    AtamaSecici(
                        secilenler = secilenKisiler,
                        onDegisiklik = { secilenKisiler = it },
                        adaylar = tumAdaylar,
                        kendiAdim = kendiAdim,
                        etiket = "Görev Atanan Araştırmacılar* (Yalnızca atananlar onaylayabilir)"
                    )

                    if (project.procedures.isNotEmpty()) {
                        Text(
                            "Bağlı Prosedür (Opsiyonel):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.Bold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(project.procedures, key = { it.id }) { proc ->
                                val secili = seciliProsedurId == proc.id
                                FilterChip(
                                    selected = secili,
                                    onClick = { seciliProsedurId = if (secili) null else proc.id },
                                    label = { Text(proc.ad, fontSize = 11.sp, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = baslik.isNotBlank() && secilenKisiler.any { it.isNotBlank() },
                    onClick = {
                        val atamaListe = secilenKisiler.map { it.trim() }.filter { it.isNotEmpty() }
                            .ifEmpty { listOf(kendiAdim.ifBlank { "Araştırmacı" }) }
                        val temizTarih = tarihMetni.trim().ifEmpty { selectedDateStr }
                        val yeniGorev = TodoItem(
                            task = baslik.trim(),
                            description = aciklama.trim(),
                            date = ExperimentPlannerLogic.formatTarih(LocalDate.now()),
                            dueDate = temizTarih,
                            planDate = temizTarih,
                            experimentId = experiment.id,
                            taskStatus = ExperimentPlannerLogic.STATUS_PLANNED,
                            createdBy = kendiAdim.ifBlank { "Araştırmacı" },
                            assignee = atamaListe.joinToString(", "),
                            assignedTo = CopyOnWriteArrayList(atamaListe),
                            attachedProcedures = if (seciliProsedurId != null)
                                CopyOnWriteArrayList(listOf(seciliProsedurId!!))
                            else CopyOnWriteArrayList()
                        )
                        val guncelTodoList = CopyOnWriteArrayList(project.todoList).apply { add(yeniGorev) }
                        onUpdateProject(project.copy(todoList = guncelTodoList))
                        ExperimentPlannerLogic.parseTarih(temizTarih)?.let { parsed ->
                            selectedDate = parsed
                            currentWeekMonday = ExperimentPlannerLogic.haftaBasiPazartesi(parsed)
                        }
                        showAddTaskDialog = false
                    }
                ) {
                    Text("Planla ve Ekle")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTaskDialog = false }) {
                    Text("İptal")
                }
            }
        )
    }

    // 3. Görev Detay ve Erteleme Talebi / Onay BottomSheet
    selectedTaskForDetail?.let { task ->
        PlanTaskDetailBottomSheet(
            project = project,
            experiment = experiment,
            task = task,
            kendiAdim = kendiAdim,
            kullaniciEmail = kullaniciEmail,
            onDismiss = { selectedTaskForDetail = null },
            onUpdateTask = { updated -> updateTodoItemInProject(updated) },
            onProcedureClick = onProcedureClick
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanTaskDetailBottomSheet(
    project: Project,
    experiment: Experiment?,
    task: TodoItem,
    kendiAdim: String,
    kullaniciEmail: String,
    onDismiss: () -> Unit,
    onUpdateTask: (TodoItem) -> Unit,
    onProcedureClick: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val status = ExperimentPlannerLogic.gorevDurumu(task)
    val atananMi = ExperimentPlannerLogic.atananArastirmaciMi(task, kendiAdim, kullaniciEmail)
    val onaylayabilirMi = ExperimentPlannerLogic.ertelemeOnaylayabilirMi(task, experiment, kendiAdim, kullaniciEmail)
    val onayciKim = ExperimentPlannerLogic.ertelemeOnaycisiBelirle(experiment, task)

    var showPostponeForm by remember { mutableStateOf(false) }
    val mevcutPlanTarihi = ExperimentPlannerLogic.etkinPlanTarihi(task)
    val varsayilanYeniTarih = remember(mevcutPlanTarihi) {
        val base = ExperimentPlannerLogic.parseTarih(mevcutPlanTarihi) ?: LocalDate.now()
        ExperimentPlannerLogic.formatTarih(base.plusDays(1))
    }
    var ertelemeTarihi by remember(task.id) { mutableStateOf(varsayilanYeniTarih) }
    var ertelemeNedeni by remember(task.id) { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Üst Başlık ve Durum Rozeti
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    task.task,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                val durumMetin = when (status) {
                    ExperimentPlannerLogic.STATUS_DONE -> "✅ Tamamlandı"
                    ExperimentPlannerLogic.STATUS_CANCELLED -> "🚫 İptal Edildi"
                    ExperimentPlannerLogic.STATUS_POSTPONE_PENDING -> "⏳ Erteleme Bekliyor"
                    else -> "📋 Planlandı"
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        durumMetin,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Bilgi Kartı
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Planlanan Tarih:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(mevcutPlanTarihi.ifBlank { "Belirtilmedi" }, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Atanan Araştırmacılar:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            AssignNormalize.gorevGorunumu(task, kendiAdim),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!task.createdBy.isNullOrBlank()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Görevi Oluşturan:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(task.createdBy!!, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (experiment != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Deney Sorumlusu:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                experiment.sorumlu?.takeIf { it.isNotBlank() } ?: "Atanmadı (Oluşturana gider)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Erteleme Onay Yetkilisi:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(onayciKim, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                    }
                    if (!task.completedBy.isNullOrBlank() && task.done) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Tamamlayan:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(task.completedBy!!, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00796B))
                        }
                    }
                    if (!task.cancelledBy.isNullOrBlank() && status == ExperimentPlannerLogic.STATUS_CANCELLED) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("İptal Eden:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(task.cancelledBy!!, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Açıklama
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "GÖREV DETAYI / AÇIKLAMA",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    task.description.ifBlank { "Bu görev için ek açıklama girilmemiş." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // Bağlı Prosedürler
            if (task.attachedProcedures.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "BAĞLI PROSEDÜRLER",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold
                    )
                    task.attachedProcedures.forEach { procId ->
                        val procIdx = project.procedures.indexOfFirst { it.id == procId }
                        val proc = project.procedures.getOrNull(procIdx)
                        if (proc != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = onProcedureClick != null) {
                                        onDismiss()
                                        onProcedureClick?.invoke(procIdx)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Biotech, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(proc.ad, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                    if (onProcedureClick != null) {
                                        Text("Aç ›", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Erteleme Talebi Kartı (Bekleyen, Onaylanan veya Reddedilen)
            task.postponeRequest?.let { req ->
                val isPending = req.status == ExperimentPlannerLogic.POSTPONE_PENDING
                val isApproved = req.status == ExperimentPlannerLogic.POSTPONE_APPROVED
                val bgColor = when {
                    isPending -> Color(0xFFFFF3E0)
                    isApproved -> Color(0xFFE0F2F1)
                    else -> Color(0xFFFFEBEE)
                }
                val borderColor = when {
                    isPending -> Color(0xFFFF9800)
                    isApproved -> Color(0xFF00BFA5)
                    else -> Color(0xFFE53935)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bgColor,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            when {
                                isPending -> "⏳ Erteleme Talebi Onay Bekliyor"
                                isApproved -> "✅ Son Erteleme Talebi Onaylandı"
                                else -> "❌ Son Erteleme Talebi Reddedildi (Eski Tarihte Kaldı)"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color(0xFF212121)
                        )
                        Text(
                            "Talep Eden: ${req.requestedBy} • ${req.previousDate} → ${req.requestedDate}",
                            fontSize = 12.sp,
                            color = Color(0xFF424242)
                        )
                        if (req.reason.isNotBlank()) {
                            Text("Neden: ${req.reason}", fontSize = 12.sp, color = Color(0xFF424242))
                        }
                        Text("Onay Mercisi: ${req.approver}", fontSize = 11.sp, color = Color(0xFF616161))

                        if (isPending) {
                            if (onaylayabilirMi) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val updated = ExperimentPlannerLogic.ertelemeKarariVer(
                                                todo = task,
                                                experiment = experiment,
                                                onaylandi = true,
                                                kararVerenAd = kendiAdim,
                                                kararVerenEmail = kullaniciEmail
                                            )
                                            if (updated != null) {
                                                onUpdateTask(updated)
                                                NotificationHelper.notifyPostponementEvent(
                                                    context = context,
                                                    title = "Erteleme Talebi Onaylandı",
                                                    message = "'${task.task}' görevi ${req.requestedDate} tarihine ertelendi.",
                                                    projectId = project.id,
                                                    taskId = task.id
                                                )
                                                Toast.makeText(context, "Erteleme onaylandı (${req.requestedDate})", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Onayla", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val updated = ExperimentPlannerLogic.ertelemeKarariVer(
                                                todo = task,
                                                experiment = experiment,
                                                onaylandi = false,
                                                kararVerenAd = kendiAdim,
                                                kararVerenEmail = kullaniciEmail
                                            )
                                            if (updated != null) {
                                                onUpdateTask(updated)
                                                NotificationHelper.notifyPostponementEvent(
                                                    context = context,
                                                    title = "Erteleme Talebi Reddedildi",
                                                    message = "'${task.task}' görevi için ${req.requestedDate} erteleme talebi reddedildi. Görev eski tarihinde (${req.previousDate}) kaldı.",
                                                    projectId = project.id,
                                                    taskId = task.id
                                                )
                                                Toast.makeText(context, "Erteleme reddedildi, eski tarihte kaldı ve bildirim gönderildi.", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFC62828)),
                                        border = BorderStroke(1.dp, Color(0xFFC62828)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Reddet", fontSize = 12.sp)
                                    }
                                }
                            } else {
                                Text(
                                    "ℹ️ Bu erteleme talebini yalnızca '${req.approver}' onaylayabilir veya reddedebilir.",
                                    fontSize = 11.sp,
                                    color = Color(0xFFE65100),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Divider(color = MaterialTheme.colorScheme.outlineVariant)

            // Atanan Araştırmacı Aksiyonları (Bitti / İptal / Erteleme Talebi)
            if (atananMi) {
                Text(
                    "GÖREV AKSİYONLARI (ATANAN ARAŞTIRMACI)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!task.done) {
                        Button(
                            onClick = {
                                ExperimentPlannerLogic.goreviTamamla(task, kendiAdim, kullaniciEmail)?.let {
                                    onUpdateTask(it)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Bitti Onayla", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                ExperimentPlannerLogic.goreviYenidenAc(task, kendiAdim, kullaniciEmail)?.let {
                                    onUpdateTask(it)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Yeniden Aç", fontSize = 12.sp)
                        }
                    }

                    if (status != ExperimentPlannerLogic.STATUS_CANCELLED) {
                        OutlinedButton(
                            onClick = {
                                ExperimentPlannerLogic.goreviIptalEt(task, kendiAdim, kullaniciEmail)?.let {
                                    onUpdateTask(it)
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("İptal Et", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                ExperimentPlannerLogic.goreviYenidenAc(task, kendiAdim, kullaniciEmail)?.let {
                                    onUpdateTask(it)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Planlandıya Al", fontSize = 12.sp)
                        }
                    }
                }

                // Erteleme Talebi Oluşturma Butonu & Formu
                if (!task.done && status != ExperimentPlannerLogic.STATUS_CANCELLED) {
                    if (!showPostponeForm) {
                        FilledTonalButton(
                            onClick = { showPostponeForm = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.EventRepeat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Erteleme Talebi Oluştur (Onaycı: $onayciKim)")
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Erteleme Talebi Oluştur",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "Talep onaylanmak üzere '$onayciKim' kişisine iletilecektir.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = ertelemeTarihi,
                                    onValueChange = { ertelemeTarihi = it },
                                    label = { Text("Ertelenecek Yeni Tarih* (GG.AA.YYYY)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                // Hızlı +Gün çipleri
                                val bazTarih = ExperimentPlannerLogic.parseTarih(mevcutPlanTarihi) ?: LocalDate.now()
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val secenekler = listOf(
                                        "+1 Gün" to bazTarih.plusDays(1),
                                        "+2 Gün" to bazTarih.plusDays(2),
                                        "+3 Gün" to bazTarih.plusDays(3),
                                        "+1 Hafta" to bazTarih.plusWeeks(1)
                                    )
                                    items(secenekler) { (etiket, tarih) ->
                                        val tStr = ExperimentPlannerLogic.formatTarih(tarih)
                                        FilterChip(
                                            selected = ertelemeTarihi == tStr,
                                            onClick = { ertelemeTarihi = tStr },
                                            label = { Text("$etiket ($tStr)", fontSize = 11.sp) }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = ertelemeNedeni,
                                    onValueChange = { ertelemeNedeni = it },
                                    label = { Text("Erteleme Nedeni (Opsiyonel)") },
                                    placeholder = { Text("Örn: Numune hazırlığı uzadı / cihaz bakımda") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = { showPostponeForm = false }) {
                                        Text("Vazgeç")
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        enabled = ertelemeTarihi.isNotBlank(),
                                        onClick = {
                                            val updated = ExperimentPlannerLogic.ertelemeTalebiOlustur(
                                                todo = task,
                                                experiment = experiment,
                                                yeniTarih = ertelemeTarihi,
                                                neden = ertelemeNedeni,
                                                talepEdenAd = kendiAdim,
                                                talepEdenEmail = kullaniciEmail
                                            )
                                            if (updated != null) {
                                                onUpdateTask(updated)
                                                NotificationHelper.notifyPostponementEvent(
                                                    context = context,
                                                    title = "Yeni Görev Erteleme Talebi",
                                                    message = "${kendiAdim.ifBlank { "Araştırmacı" }}, '${task.task}' görevini ${ertelemeTarihi.trim()} tarihine ertelemek istiyor (Onaycı: $onayciKim).",
                                                    projectId = project.id,
                                                    taskId = task.id
                                                )
                                                showPostponeForm = false
                                                Toast.makeText(
                                                    context,
                                                    "Erteleme talebi '$onayciKim' onayına gönderildi.",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    ) {
                                        Text("Talebi Gönder")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Atanan araştırmacı değilse bilgilendirme
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Bu görevi yalnızca görevin atandığı araştırmacılar (${AssignNormalize.gorevGorunumu(task, kendiAdim)}) bitti/iptal olarak onaylayabilir veya erteleme talebi oluşturabilir.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
