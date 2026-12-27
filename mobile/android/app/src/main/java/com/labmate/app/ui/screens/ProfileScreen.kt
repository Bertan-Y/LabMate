package com.labmate.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.R
import com.labmate.app.logic.MAX_ENSTITU
import com.labmate.app.logic.MAX_ISIM
import com.labmate.app.logic.MAX_ORCID
import com.labmate.app.logic.ORCID_IPUCU
import com.labmate.app.logic.UNVANLAR
import com.labmate.app.logic.UNVAN_SECIM
import com.labmate.app.logic.UserProfile
import com.labmate.app.logic.isValidOrcid
import com.labmate.app.logic.orcidChecksumGecerli
import com.labmate.app.ui.viewmodel.LabMateViewModel
import kotlinx.coroutines.launch

/**
 * Faz 11 — masaüstündeki **Profil Bilgileri** formunun mobile portu
 * (`ui/views/ayarlar.html:27-56` ile aynı 4 alan).
 *
 * Kayıt `LabMateViewModel.profilKaydet` → `SettingsManager` (`labmate_settings`,
 * anahtarlar masaüstündekiyle aynı). ORCID biçimi yanlışsa yalnızca **ince uyarı**
 * gösterilir, kaydetme engellenmez (masaüstünde checksum doğrulaması yok).
 * Tek zorunlu alan **Araştırmacı Adı** (`ui/js/modals.js:105` paritesi).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    viewModel: LabMateViewModel,
    onBack: () -> Unit
) {
    val profil by viewModel.profil.collectAsState()

    var unvan by remember { mutableStateOf(profil.title) }
    var isim by remember { mutableStateOf(profil.name) }
    var orcid by remember { mutableStateOf(profil.orcid) }
    var enstitu by remember { mutableStateOf(profil.institute) }

    LaunchedEffect(profil) {
        unvan = profil.title
        isim = profil.name
        orcid = profil.orcid
        enstitu = profil.institute
    }

    LaunchedEffect(Unit) {
        viewModel.driveProfiliniCek()
    }

    var unvanAcik by remember { mutableStateOf(false) }
    var kayitDenendi by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val isimHatali = kayitDenendi && isim.isBlank()
    val orcidUyarisi = when {
        orcid.isBlank() -> null
        !isValidOrcid(orcid) -> "ORCID şu biçimde olmalı: $ORCID_IPUCU"
        !orcidChecksumGecerli(orcid) -> "ORCID doğrulama basamağı uyuşmuyor — yine de kaydedebilirsiniz"
        else -> null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Profil Bilgileri",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Rounded.ArrowBackIosNew,
                            contentDescription = stringResource(R.string.go_back, ""),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                snackbarHostState.showSnackbar("Drive'dan profil kontrol ediliyor...")
                                viewModel.driveProfiliniCek { sonuc ->
                                    scope.launch {
                                        if (sonuc != null && sonuc.name.isNotBlank()) {
                                            snackbarHostState.showSnackbar("Profil Drive'dan güncellendi: ${sonuc.name}")
                                        } else {
                                            snackbarHostState.showSnackbar("Drive'da harici profil bilgisi bulunamadı")
                                        }
                                    }
                                }
                            }
                        }
                    ) {
                        Icon(
                            Icons.Rounded.CloudSync,
                            contentDescription = "Drive'dan Profil Çek",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SettingsSectionTitle("PROFİL BİLGİLERİ")

                ExposedDropdownMenuBox(
                    expanded = unvanAcik,
                    onExpandedChange = { unvanAcik = it }
                ) {
                    OutlinedTextField(
                        value = if (unvan.isEmpty()) UNVAN_SECIM else unvan,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Unvan") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unvanAcik) },
                        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )
                    ExposedDropdownMenu(
                        expanded = unvanAcik,
                        onDismissRequest = { unvanAcik = false }
                    ) {
                        UNVANLAR.forEach { deger ->
                            DropdownMenuItem(
                                text = { Text(if (deger.isEmpty()) UNVAN_SECIM else deger) },
                                onClick = {
                                    unvan = deger
                                    unvanAcik = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = isim,
                    onValueChange = {
                        isim = it.take(MAX_ISIM)
                        kayitDenendi = true
                    },
                    label = { Text("Araştırmacı Adı") },
                    singleLine = true,
                    isError = isimHatali,
                    supportingText = if (isimHatali) {
                        { Text("İsim zorunludur") }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = orcid,
                    onValueChange = { orcid = it.take(MAX_ORCID) },
                    label = { Text("ORCID / Kurum Sicil No") },
                    placeholder = { Text(ORCID_IPUCU) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (orcidUyarisi != null) {
                    Text(
                        text = orcidUyarisi,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                OutlinedTextField(
                    value = enstitu,
                    onValueChange = { enstitu = it.take(MAX_ENSTITU) },
                    label = { Text("Üniversite / Lab Adı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        kayitDenendi = true
                        if (isim.isBlank()) return@Button
                        viewModel.profilKaydet(
                            UserProfile(
                                title = unvan,
                                name = isim.trim(),
                                orcid = orcid.trim(),
                                institute = enstitu.trim()
                            )
                        )
                        scope.launch { snackbarHostState.showSnackbar("Profil güncellendi") }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.save))
                }

                Text(
                    text = "Bu bilgiler LaTeX yazar satırında, paylaşım kimliğinde ve " +
                        "görünür adınızda kullanılır.",
                    color = MaterialTheme.colorScheme.tertiary,
                    fontSize = 12.sp
                )
            }
        }
    }
}
