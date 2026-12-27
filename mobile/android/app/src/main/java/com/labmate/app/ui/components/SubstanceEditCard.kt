package com.labmate.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Experiment
import com.labmate.app.data.Project
import com.labmate.app.data.SampleMaster
import com.labmate.app.data.SubstanceType

@Composable
fun SubstanceEditCard(
    isEditMode: Boolean,
    project: Project,
    experiment: Experiment,
    amount: String,
    onAmountChange: (String) -> Unit,
    substanceName: String,
    onSubstanceNameChange: (String) -> Unit,
    selectedUnit: String,
    onSelectedUnitChange: (String) -> Unit,
    selectedAgentType: SubstanceType,
    onSelectedAgentTypeChange: (SubstanceType) -> Unit,
    onApply: (() -> Unit)? = null,
    applyLabel: String = "Uygula",
    applyHint: String? = null,
    onLinkSample: ((SampleMaster) -> Unit)? = null
) {
    var showUnitMenu by remember { mutableStateOf(false) }
    var applyTried by remember { mutableStateOf(false) }
    var showBiologicalPopup by remember { mutableStateOf(false) }
    var biologicalPopupTab by remember { mutableStateOf(0) }
    var sampleToConfirm by remember { mutableStateOf<SampleMaster?>(null) }

    AnimatedVisibility(visible = isEditMode) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Science, contentDescription = null,
                        tint = Color(0xFF7F77DD), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Madde Tipi", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val agentTypes = listOf(
                        Triple("Sıvı", Color(0xFF378ADD), SubstanceType.LIQUID),
                        Triple("Biyolojik", Color(0xFF1D9E75), SubstanceType.BIOLOGICAL),
                        Triple("Katı", Color(0xFFD85A30), SubstanceType.SOLID)
                    )
                    items(agentTypes) { (name, color, type) ->
                        val isSel = selectedAgentType == type
                        FilterChip(
                            selected = isSel,
                            onClick = { onSelectedAgentTypeChange(type) },
                            label = { Text(name, fontSize = 12.sp) },
                            leadingIcon = {
                                val icon = when(type) {
                                    SubstanceType.LIQUID -> Icons.Rounded.Opacity
                                    SubstanceType.BIOLOGICAL -> Icons.Rounded.BugReport
                                    SubstanceType.SOLID -> Icons.Rounded.FiberManualRecord
                                }
                                Icon(icon, null, modifier = Modifier.size(15.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = color,
                                selectedLabelColor = Color.White,
                                selectedLeadingIconColor = Color.White,
                                labelColor = Color(0xFF888780)
                            )
                        )
                    }
                    item {
                        OutlinedButton(
                            onClick = {},
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Özel", fontSize = 12.sp)
                        }
                    }
                }
                Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = substanceName,
                        onValueChange = onSubstanceNameChange,
                        placeholder = { Text("Madde Adı") },
                        modifier = Modifier.weight(if (selectedAgentType == SubstanceType.BIOLOGICAL) 0.5f else 1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF1D9E75),
                            focusedLabelColor = Color(0xFF1D9E75)
                        )
                    )
                    if (selectedAgentType == SubstanceType.BIOLOGICAL) {
                        Button(
                            onClick = { showBiologicalPopup = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(0.5f).height(56.dp)
                        ) {
                            Text("Örneklerden Seç", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Opacity, null,
                        tint = Color(0xFF378ADD), modifier = Modifier.size(18.dp))
                    val miktarHata = miktarDogrulamaHatasi(amount, zorunlu = true)
                        ?.takeIf { applyTried || amount.isNotBlank() }
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { girdi -> applyTried = false; onAmountChange(girdi) },
                        label = { Text("Miktar") },
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = miktarHata != null,
                        supportingText = { miktarHata?.let { hata -> Text(hata, fontSize = 11.sp) } },
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF1D9E75),
                            focusedLabelColor = Color(0xFF1D9E75)
                        )
                    )
                    SerbestBirimSecici(
                        birim = selectedUnit,
                        onBirimChange = onSelectedUnitChange,
                        modifier = Modifier.width(135.dp)
                    )
                }
                HazirBirimCipleri(
                    seciliBirim = selectedUnit,
                    onBirimSec = onSelectedUnitChange
                )

                val uygula = onApply
                if (uygula != null) {
                    Button(
                        onClick = {
                            applyTried = true
                            if (miktarDogrulamaHatasi(amount, zorunlu = true) == null) uygula()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(56.dp)
                    ) {
                        Text(applyLabel, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    if (applyHint != null) {
                        Text(applyHint, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showBiologicalPopup) {
        val linkedSamples = project.samples.filter { experiment.sampleIds.contains(it.sampleId) }
        val unlinkedSamples = project.samples.filter { !experiment.sampleIds.contains(it.sampleId) }
        val activeList = if (biologicalPopupTab == 0) linkedSamples else unlinkedSamples

        AlertDialog(
            onDismissRequest = { showBiologicalPopup = false },
            title = { Text("Biyolojik Örnek Seç", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TabRow(selectedTabIndex = biologicalPopupTab) {
                        Tab(
                            selected = biologicalPopupTab == 0,
                            onClick = { biologicalPopupTab = 0 },
                            text = { Text("Deneye Bağlılar", fontSize = 12.sp) }
                        )
                        Tab(
                            selected = biologicalPopupTab == 1,
                            onClick = { biologicalPopupTab = 1 },
                            text = { Text("Diğer Örnekler", fontSize = 12.sp) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (activeList.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Örnek bulunamadı.", color = MaterialTheme.colorScheme.tertiary, fontSize = 13.sp)
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(activeList) { sample ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (biologicalPopupTab == 1) {
                                                sampleToConfirm = sample
                                            } else {
                                                onSubstanceNameChange(sample.name)
                                                showBiologicalPopup = false
                                            }
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Text(sample.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(
                                            "Miktar: ${sample.currentAmount} ${sample.unit}",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBiologicalPopup = false }) { Text("Kapat") }
            }
        )
    }

    if (sampleToConfirm != null) {
        val sample = sampleToConfirm!!
        AlertDialog(
            onDismissRequest = { sampleToConfirm = null },
            title = { Text("Örneği Deneye Bağla", fontWeight = FontWeight.Bold) },
            text = { Text("${sample.name} bu deneye bağlansın mı?") },
            confirmButton = {
                Button(
                    onClick = {
                        onLinkSample?.invoke(sample)
                        onSubstanceNameChange(sample.name)
                        biologicalPopupTab = 0
                        showBiologicalPopup = false
                        sampleToConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Evet, Bağla")
                }
            },
            dismissButton = {
                TextButton(onClick = { sampleToConfirm = null }) { Text("İptal") }
            }
        )
    }
}
