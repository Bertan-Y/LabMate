package com.labmate.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Görünüm paneli — masaüstü `latex/editor.html` `openAppearanceModal`
 * (`:1195-1258`) ve `setTheme` (`:1564-1593`) karşılığı.
 *
 * Masaüstünde tema `localStorage("labmate-editor-theme")` içinde kalıcıdır;
 * yazı boyutu ve göz koruma (amber) yalnız oturum içidir. Android tarafında
 * **üçü de** `labmate_settings` SharedPreferences'ına yazılır (kalıcılık
 * iyileştirmesi — raporda "kasıtlı fark" olarak belirtilir).
 */
@Composable
fun LatexAppearancePanel(
    themeId: String,
    fontSize: Int,
    amber: Int,
    accentColor: Color,
    textColor: Color,
    textSecondaryColor: Color,
    onThemeChange: (String) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onAmberChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Görünüm Ayarları", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionTitle("Tema", accentColor)
                LATEX_PREVIEW_THEMES.forEach { theme ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onThemeChange(theme.id) }
                            .semantics { contentDescription = "Tema: ${theme.label}" }
                    ) {
                        RadioButton(selected = themeId == theme.id, onClick = { onThemeChange(theme.id) })
                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .then(Modifier)
                        ) {
                            Text(theme.label, fontSize = 13.sp, color = textColor)
                        }
                    }
                }

                SectionTitle("Editör Yazı Boyu (${fontSize}sp)", accentColor)
                Slider(
                    value = fontSize.toFloat(),
                    onValueChange = { onFontSizeChange(it.toInt()) },
                    valueRange = 12f..24f,
                    steps = 11,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Editör yazı boyutu: $fontSize" }
                )

                SectionTitle("Göz Koruma — Amber Filtre (%$amber)", accentColor)
                Slider(
                    value = amber.toFloat(),
                    onValueChange = { onAmberChange(it.toInt()) },
                    valueRange = 0f..100f,
                    steps = 19,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Amber filtre yoğunluğu: $amber" }
                )
                Text(
                    "Amber filtre, mavi ışığı azaltmak için ekranın üzerine sıcak bir katman bindirir. " +
                        "0 = kapalı.",
                    fontSize = 11.sp,
                    color = textSecondaryColor
                )

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = {
                        onThemeChange("cyber")
                        onFontSizeChange(14)
                        onAmberChange(0)
                    }) { Text("Varsayılana Dön") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat", color = accentColor) } }
    )
}

@Composable
private fun SectionTitle(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
}

/**
 * Göz koruma katmanı. Tıklama **yutar** (pointerInput yok → altındaki
 * içerik etkileşime açık kalır), yalnız görsel olarak renklendirir.
 */
@Composable
fun AmberOverlay(amber: Int, modifier: Modifier = Modifier) {
    if (amber <= 0) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFFFB000).copy(alpha = (amber / 100f) * 0.22f))
    )
}
