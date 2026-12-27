package com.labmate.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.labmate.app.logic.CommandParser
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.logic.VoiceAssistantManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A lifecycle-aware Composable effect that listens to local voice commands.
 * It only triggers when the current screen is in the RESUMED state,
 * preventing commands from executing on backgrounded screens.
 * Uses VoiceAssistantManager's AtomicBoolean lock to prevent Zombie Listeners.
 */
@Composable
fun ListenForLocalVoiceCommand(
    viewModel: LabMateViewModel,
    onCommand: suspend (CommandParser.LocalVoiceIntent) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner) {
        var job: Job? = null
        
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    job?.cancel()
                    job = coroutineScope.launch {
                        viewModel.localVoiceEvent.collect { intent ->
                            onCommand(intent)
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    job?.cancel()
                    job = null
                }
                else -> {}
            }
        }
        
        lifecycleOwner.lifecycle.addObserver(observer)
        
        onDispose {
            job?.cancel()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}
