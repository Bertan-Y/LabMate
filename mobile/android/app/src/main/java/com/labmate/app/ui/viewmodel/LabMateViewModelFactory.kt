package com.labmate.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import android.app.Application
import com.labmate.app.data.LabMateRepository
import com.labmate.app.logic.DriveManager
import com.labmate.app.logic.KeySyncManager

class LabMateViewModelFactory(
    private val application: Application,
    private val repository: LabMateRepository,
    private val driveManager: DriveManager,
    private val keySyncManager: KeySyncManager
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LabMateViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LabMateViewModel(application, repository, driveManager, keySyncManager) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
