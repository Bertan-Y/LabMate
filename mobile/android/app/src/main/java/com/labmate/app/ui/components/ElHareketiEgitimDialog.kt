package com.labmate.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.labmate.app.logic.gesture.ElHareketi
import com.labmate.app.logic.gesture.ElHareketiYoneticisi
import kotlinx.coroutines.delay

@Composable
fun ElHareketiEgitimDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val gestManager = remember { ElHareketiYoneticisi(context, coroutineScope) }
    var mevcutAdim by remember { mutableStateOf(0) } // 0: Tanıtım, 1: Sağa, 2: Sola, 3: Yukarı, 4: Aşağı, 5: Sabit El, 6: Tamamlandı
    var sonAlgilananHareket by remember { mutableStateOf<ElHareketi?>(null) }
    var basariGoster by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        gestManager.baslat(lifecycleOwner)
        onDispose {
            gestManager.durdur()
        }
    }

    LaunchedEffect(Unit) {
        gestManager.hareketAkisi.collect { hareket ->
            sonAlgilananHareket = hareket
            val beklenen = when (mevcutAdim) {
                1 -> ElHareketi.SAG
                2 -> ElHareketi.SOL
                3 -> ElHareketi.YUKARI
                4 -> ElHareketi.ASAGI
                5 -> ElHareketi.SABIT_EL
                else -> null
            }

            if (beklenen != null && hareket == beklenen) {
                basariGoster = true
                delay(700)
                basariGoster = false
                mevcutAdim++
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Üst Başlık & İlerleme
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "🖐 Eller Serbest El Hareketi",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat")
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (mevcutAdim in 1..5) {
                    LinearProgressIndicator(
                        progress = mevcutAdim / 5f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = Color(0xFF00BFA5),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Dinamik İçerik
                when (mevcutAdim) {
                    0 -> {
                        // Giriş Tanıtımı
                        Icon(
                            Icons.Rounded.FrontHand,
                            contentDescription = null,
                            modifier = Modifier.size(72.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Eldivenli Laboratuvar Modu",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Kimyasal veya biyolojik eldivenlerinizi çıkarmadan, ön kameraya elinizi sallayarak protokol adımlarını ilerletebilir, sayaç başlatabilir veya onaylayabilirsiniz.\n\nSıfır internet ve sıfır sunucu ile çalışır.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Button(
                            onClick = { mevcutAdim = 1 },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Text("Eğitime Başla (1 Dk)", fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Rounded.ArrowForward, contentDescription = null)
                        }
                    }
                    1 -> EgitimAdimi(
                        ikon = Icons.Rounded.ArrowForward,
                        baslik = "1. Adım: Sağa Doğru Kaydırın",
                        aciklama = "Elinizi kameranın önünde soldan sağa doğru süpürün.\n\n👉 Bu hareket protokolde SONRAKİ ADIMA geçer.",
                        basarili = basariGoster
                    )
                    2 -> EgitimAdimi(
                        ikon = Icons.Rounded.ArrowBack,
                        baslik = "2. Adım: Sola Doğru Kaydırın",
                        aciklama = "Elinizi kameranın önünde sağdan sola doğru süpürün.\n\n👈 Bu hareket protokolde ÖNCEKİ ADIMA döner / geri sarar.",
                        basarili = basariGoster
                    )
                    3 -> EgitimAdimi(
                        ikon = Icons.Rounded.ArrowUpward,
                        baslik = "3. Adım: Yukarı Doğru Kaydırın",
                        aciklama = "Elinizi aşağıdan yukarıya doğru süpürün.\n\n👆 Bu hareket ONAY VERME, sayacı başlatma ve silme onaylarında 'Evet' anlamına gelir.",
                        basarili = basariGoster
                    )
                    4 -> EgitimAdimi(
                        ikon = Icons.Rounded.ArrowDownward,
                        baslik = "4. Adım: Aşağı Doğru Kaydırın",
                        aciklama = "Elinizi yukarıdan aşağıya doğru süpürün.\n\n👇 Bu hareket REDDETME, vazgeçme ve uyarılarda 'Hayır/İptal' anlamına gelir.",
                        basarili = basariGoster
                    )
                    5 -> EgitimAdimi(
                        ikon = Icons.Rounded.PanTool,
                        baslik = "5. Adım: Avuç İçi Sabit Tutun",
                        aciklama = "Elinizi kameranın önünde 1 saniye sabit tutun.\n\n✋ Bu hareket sayacı DURAKLATIR veya DEVAM ETTİRİR.",
                        basarili = basariGoster
                    )
                    else -> {
                        // Tamamlandı
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(72.dp),
                            tint = Color(0xFF00BFA5)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Tebrikler! Kalibrasyon Tamam",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "El hareketleriniz başarıyla kalibre edildi. Artık protokol ekranında veya deney sırasında ellerinizi serbestçe kullanabilirsiniz.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00BFA5)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Text("Hazırım, Laboratuvara Dön", fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }

                if (mevcutAdim in 1..5) {
                    Spacer(modifier = Modifier.height(16.dp))
                    TextButton(onClick = onDismiss) {
                        Text("Eğitimi Atla", color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
}

@Composable
private fun EgitimAdimi(
    ikon: ImageVector,
    baslik: String,
    aciklama: String,
    basarili: Boolean
) {
    val scale by animateFloatAsState(targetValue = if (basarili) 1.25f else 1.0f, label = "scale")

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .scale(scale)
                .background(
                    color = if (basarili) Color(0xFF00BFA5).copy(alpha = 0.2f) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    shape = CircleShape
                )
                .padding(16.dp)
        ) {
            Icon(
                if (basarili) Icons.Rounded.Check else ikon,
                contentDescription = null,
                modifier = Modifier.size(54.dp),
                tint = if (basarili) Color(0xFF00BFA5) else MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = if (basarili) "Harika! Algılandı 🎉" else baslik,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (basarili) Color(0xFF00BFA5) else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = aciklama,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center
        )
    }
}
