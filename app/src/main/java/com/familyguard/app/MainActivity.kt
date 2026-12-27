package com.familyguard.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.familyguard.app.data.AppContainer
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.onboarding.OnboardingScreen
import com.familyguard.app.pairing.ParentPairingScreen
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

/** Kerangka navigasi sementara. Navigasi penuh (dashboard 3 tab) dibuat di Batch 4. */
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
            AppMode.PARENT -> ParentPairingScreen(container)
            AppMode.CHILD -> ChildFlow(container)
        }
    }
}
