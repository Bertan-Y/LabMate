package com.labmate.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.logic.DarwinAi

@Composable
fun EditorToolbar(
    type: EditorToolbarType,
    accentColor: Color,
    surfaceColor: Color,
    editingEnabled: Boolean = true,
    onAction: (EditorAction) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    // AI sekmesi, kullanıcının isteğiyle "Görünüm"ün hemen öncesine konur.
    val tabs = listOf("Giriş", "Ekle", "AI", "Görünüm", "İncele")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surfaceColor)
    ) {
        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            containerColor = surfaceColor,
            contentColor = accentColor,
            edgePadding = 12.dp,
            divider = {},
            indicator = { tabPositions ->
                TabRowDefaults.Indicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                    color = accentColor
                )
            }
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    modifier = Modifier.padding(horizontal = 2.dp),
                    text = {
                        Text(
                            title,
                            fontSize = 11.sp,
                            maxLines = 1,
                            fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = surfaceColor,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (selectedTab) {
                    0 -> { // Giriş (Home)
                        if (editingEnabled) {
                            ToolbarButton(Icons.Rounded.Save, "Kaydet", accentColor) { onAction(EditorAction.Save) }
                            VerticalDivider(accentColor)
                            ToolbarButton(Icons.Rounded.FormatBold, "Bold", accentColor) { onAction(EditorAction.Bold) }
                            ToolbarButton(Icons.Rounded.FormatItalic, "Italic", accentColor) { onAction(EditorAction.Italic) }
                            if (type == EditorToolbarType.TEXT) {
                                ToolbarButton(Icons.Rounded.FormatUnderlined, "Underline", accentColor) { onAction(EditorAction.Underline) }
                            }
                            VerticalDivider(accentColor)
                            ToolbarButton(Icons.Rounded.FormatAlignLeft, "Align Left", accentColor) { onAction(EditorAction.AlignLeft) }
                            ToolbarButton(Icons.Rounded.FormatAlignCenter, "Align Center", accentColor) { onAction(EditorAction.AlignCenter) }
                            ToolbarButton(Icons.Rounded.FormatAlignRight, "Align Right", accentColor) { onAction(EditorAction.AlignRight) }
                            VerticalDivider(accentColor)
                            if (type == EditorToolbarType.TEXT) {
                                ToolbarButton(Icons.Rounded.FormatListBulleted, "Bullet List", accentColor) { onAction(EditorAction.BulletList) }
                                ToolbarButton(Icons.Rounded.FormatListNumbered, "Numbered List", accentColor) { onAction(EditorAction.NumberedList) }
                            } else {
                                ToolbarButton(Icons.Rounded.Add, "Satır Ekle", accentColor) { onAction(EditorAction.InsertRow) }
                                ToolbarButton(Icons.Rounded.Remove, "Satır Sil", accentColor) { onAction(EditorAction.DeleteRow) }
                                VerticalDivider(accentColor)
                                ToolbarButton(Icons.Rounded.PlaylistAdd, "Sütun Ekle", accentColor) { onAction(EditorAction.InsertColumn) }
                                ToolbarButton(Icons.Rounded.DeleteSweep, "Sütun Sil", accentColor) { onAction(EditorAction.DeleteColumn) }
                            }
                        } else {
                            // Salt okunur .tex: biçimlendirme araçları gizli, sekme boş kalmasın.
                            Text(
                                "Düzenleme modu kapalı — biçimlendirme için üstteki \"Düzenle\" düğmesine dokunun.",
                                fontSize = 11.sp,
                                color = accentColor.copy(alpha = 0.75f),
                                maxLines = 2
                            )
                        }
                    }
                    1 -> { // Ekle (Insert)
                        if (editingEnabled) {
                            ToolbarButton(Icons.Rounded.Image, "Resim", accentColor) { onAction(EditorAction.InsertImage) }
                            ToolbarButton(Icons.Rounded.TableChart, "Tablo", accentColor) { onAction(EditorAction.InsertTable) }
                            ToolbarButton(Icons.Rounded.AddChart, "Grafik", accentColor) { onAction(EditorAction.InsertChart) }
                            VerticalDivider(accentColor)
                            ToolbarButton(Icons.Rounded.Link, "Bağlantı", accentColor) { onAction(EditorAction.InsertLink) }
                            ToolbarButton(Icons.Rounded.Bookmark, "Atıf", accentColor) { onAction(EditorAction.InsertCitation) }
                            VerticalDivider(accentColor)
                            ToolbarButton(Icons.Rounded.Description, "Taslak", accentColor) { onAction(EditorAction.InsertTemplate) }
                            VerticalDivider(accentColor)
                        }
                        // Salt okunur .tex'te de kullanılabilir: ekleme belgeye değil,
                        // kaynakçaya/imleç şablonuna gider.
                        ToolbarButton(Icons.AutoMirrored.Rounded.MenuBook, "Zotero — Kaynakça / Alıntı", accentColor) { onAction(EditorAction.OpenZotero) }
                        ToolbarButton(Icons.Rounded.GridOn, "Formül / Matris Ekle", accentColor) { onAction(EditorAction.OpenMatrix) }
                    }
                    2 -> { // AI (Darwin) — `LatexCommandBar` ikinci satırından taşındı
                        ToolbarButton(Icons.Rounded.AutoAwesome, "Darwin AI — Akademik Rötuş", accentColor) {
                            onAction(EditorAction.OpenAi(DarwinAi.Kind.POLISH))
                        }
                        ToolbarButton(Icons.Rounded.DocumentScanner, "Darwin AI — Matematik OCR", accentColor) {
                            onAction(EditorAction.OpenAi(DarwinAi.Kind.OCR))
                        }
                        ToolbarButton(Icons.Rounded.Functions, "Darwin AI — Denklem Üret", accentColor) {
                            onAction(EditorAction.OpenAi(DarwinAi.Kind.EQUATION))
                        }
                    }
                    3 -> { // Görünüm (View)
                        ToolbarButton(Icons.Rounded.ZoomIn, "Yakınlaştır", accentColor) { onAction(EditorAction.ZoomIn) }
                        ToolbarButton(Icons.Rounded.ZoomOut, "Uzaklaştır", accentColor) { onAction(EditorAction.ZoomOut) }
                        VerticalDivider(accentColor)
                        ToolbarButton(Icons.Rounded.Straighten, "Cetvel", accentColor) { onAction(EditorAction.ToggleRuler) }
                        ToolbarButton(Icons.Rounded.Visibility, "Kılavuz Çizgileri", accentColor) { onAction(EditorAction.ToggleGrid) }
                        VerticalDivider(accentColor)
                        ToolbarButton(Icons.Rounded.SwapHoriz, "Görünüm Değiştir", accentColor) { onAction(EditorAction.ToggleViewMode) }
                        VerticalDivider(accentColor)
                        ToolbarButton(Icons.Rounded.Palette, "Görünüm Ayarları", accentColor) { onAction(EditorAction.OpenAppearance) }
                    }
                    4 -> { // İncele (Review)
                        ToolbarButton(Icons.Rounded.FindInPage, "Bul ve Değiştir", accentColor) { onAction(EditorAction.FindReplace) }
                        ToolbarButton(Icons.Rounded.History, "Geçmiş", accentColor) { onAction(EditorAction.ShowHistory) }
                        ToolbarButton(Icons.Rounded.Spellcheck, "Yazım Denetimi", accentColor) { onAction(EditorAction.SpellCheck) }
                        VerticalDivider(accentColor)
                        ToolbarButton(Icons.Rounded.Comment, "Yorum Ekle", accentColor) { onAction(EditorAction.AddComment) }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalDivider(color: Color) {
    Box(modifier = Modifier.height(24.dp).width(1.dp).background(color.copy(alpha = 0.3f)))
}

@Composable
private fun ToolbarButton(
    icon: ImageVector,
    contentDescription: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = contentDescription, tint = accentColor, modifier = Modifier.size(22.dp))
    }
}

enum class EditorToolbarType { TEXT, TABLE }

sealed class EditorAction {
    object Save : EditorAction()
    object Bold : EditorAction()
    object Italic : EditorAction()
    object Underline : EditorAction()
    data class Header(val level: Int) : EditorAction()
    data class FontSize(val size: String) : EditorAction()
    data class TextColor(val color: String) : EditorAction()
    object BulletList : EditorAction()
    object NumberedList : EditorAction()
    object AlignLeft : EditorAction()
    object AlignCenter : EditorAction()
    object AlignRight : EditorAction()
    object InsertRow : EditorAction()
    object DeleteRow : EditorAction()
    object InsertColumn : EditorAction()
    object DeleteColumn : EditorAction()
    object AutoSum : EditorAction()
    object InsertImage : EditorAction()
    object InsertCitation : EditorAction()
    object InsertTable : EditorAction()
    object InsertChart : EditorAction()
    object InsertLink : EditorAction()
    object InsertTemplate : EditorAction()
    object ZoomIn : EditorAction()
    object ZoomOut : EditorAction()
    object ToggleRuler : EditorAction()
    object ToggleGrid : EditorAction()
    object ToggleViewMode : EditorAction()
    object FindReplace : EditorAction()
    object ShowHistory : EditorAction()
    object SpellCheck : EditorAction()
    object AddComment : EditorAction()

    // Yeni aksiyonlar — 10c taşımaları (LatexCommandBar → EditorToolbar sekmeleri)
    object OpenZotero : EditorAction()
    object OpenMatrix : EditorAction()
    object OpenAppearance : EditorAction()
    data class OpenAi(val kind: DarwinAi.Kind) : EditorAction()
}
