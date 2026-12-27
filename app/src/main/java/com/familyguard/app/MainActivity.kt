package com.familyguard.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.familyguard.app.data.AppContainer
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.onboarding.OnboardingScreen
import com.familyguard.app.pairing.ParentPairingScreen
import com.familyguard.app.parent.ParentDashboardScreen
import com.familyguard.app.setup.ChildFlow
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.FamilyGuardTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FamilyGuardApp).container
        setContent {
            FamilyGuardTheme {
                AppRoot(container)
            }
        }
    }
}

private sealed interface ModeState {
    data object Loading : ModeState
    data class Loaded(val mode: AppMode?) : ModeState
}

private data class ParentPrefsState(val loaded: Boolean, val familyId: String?)

@Composable
private fun AppRoot(container: AppContainer) {
    val modeState by produceState<ModeState>(initialValue = ModeState.Loading, container) {
        container.prefs.mode.collect { value = ModeState.Loaded(it) }
    }
    val scope = rememberCoroutineScope()

    when (val state = modeState) {
        ModeState.Loading -> Box(Modifier.fillMaxSize().background(BgDeep))
        is ModeState.Loaded -> when (state.mode) {
            null -> OnboardingScreen(onSelect = { mode ->
                scope.launch { container.prefs.setMode(mode) }
            })
            AppMode.PARENT -> {
                val parentState by produceState(
                    initialValue = ParentPrefsState(loaded = false, familyId = null),
                    container
                ) {
                    container.prefs.familyId.collect { value = ParentPrefsState(loaded = true, familyId = it) }
                }
                // Simpan keputusan awal sekali saat prefs selesai dimuat agar saveLink() tidak langsung menutup layar QR
                var showPairing by rememberSaveable { mutableStateOf<Boolean?>(null) }
                LaunchedEffect(parentState.loaded) {
                    if (parentState.loaded && showPairing == null) {
                        showPairing = parentState.familyId.isNullOrBlank()
                    }
                }

                when {
                    !parentState.loaded || showPairing == null -> Box(Modifier.fillMaxSize().background(BgDeep))
                    showPairing == true || parentState.familyId.isNullOrBlank() -> ParentPairingScreen(
                        container = container,
                        onOpenDashboard = { showPairing = false }
                    )
                    else -> ParentDashboardScreen(
                        container = container,
                        familyId = parentState.familyId!!,
                        onAddDevice = { showPairing = true }
                    )
                }
            }
            AppMode.CHILD -> ChildFlow(container)
        }
    }
}
