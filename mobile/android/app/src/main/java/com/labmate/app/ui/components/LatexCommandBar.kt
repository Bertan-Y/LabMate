package com.labmate.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.logic.LATEX_COMMAND_CATEGORIES
import com.labmate.app.logic.LatexCommand
import com.labmate.app.logic.latexCommandsIn

/**
 * LaTeX komut çubuğu — masaüstünün kenar çubuğu komut listesi.
 *
 * Üst satır: kategori seçimi. Alt satır: seçili kategorinin komutları.
 *
 * 10c tekilleştirmesi: sihirbaz/kategori butonlarının tamamı `EditorToolbar`
 * sekmelerine (Ekle / AI / Görünüm / İncele) taşındı; burada yalnızca komut
 * çipleri kaldı — her özellikten bir tane.
 */
@Composable
fun LatexCommandBar(
    accentColor: Color,
    surfaceColor: Color,
    borderColor: Color,
    onInsertCommand: (LatexCommand) -> Unit
) {
    var category by remember { mutableStateOf(LATEX_COMMAND_CATEGORIES.first()) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = surfaceColor,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LATEX_COMMAND_CATEGORIES.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat, fontSize = 11.sp) },
                        modifier = Modifier.semantics { contentDescription = "Komut kategorisi: $cat" }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                latexCommandsIn(category).forEach { cmd ->
                    AssistChip(
                        onClick = { onInsertCommand(cmd) },
                        label = { Text(cmd.label, fontSize = 11.sp) },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = accentColor,
                            containerColor = accentColor.copy(alpha = 0.08f)
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
                        modifier = Modifier.semantics { contentDescription = "LaTeX komutu: ${cmd.label}" }
                    )
                }
            }
        }
    }
}
