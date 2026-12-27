package com.labmate.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.labmate.app.ui.viewmodel.LabMateViewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.labmate.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(viewModel: LabMateViewModel, onBack: () -> Unit) {
    val projects by viewModel.projects.collectAsState()
    val allLogs = projects.flatMap { it.logs }.reversed()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("LOGLAR", color = DarkAcc, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = DarkAcc)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkBg2)
            )
        },
        containerColor = DarkBg
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            items(allLogs) { log ->
                Text(log, color = DarkText, modifier = Modifier.padding(vertical = 4.dp))
                Divider(color = DarkBorder)
            }
        }
    }
}
