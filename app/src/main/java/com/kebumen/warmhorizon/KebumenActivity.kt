package com.kebumen.warmhorizon

import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import com.google.android.filament.utils.Utils
import com.kebumen.warmhorizon.audio.GamelanSynth
import com.kebumen.warmhorizon.engine.GameState
import com.kebumen.warmhorizon.engine.WorldRenderer
import com.kebumen.warmhorizon.ui.GameHud
import kotlinx.coroutines.*
import kotlin.math.abs

class KebumenActivity : ComponentActivity() {
    private lateinit var gameState: GameState
    private lateinit var surfaceView: SurfaceView
    private lateinit var renderer: WorldRenderer
    private val synth = GamelanSynth()
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var loopJob: Job? = null
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    companion object {
        init { Utils.init() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        gameState = GameState(this).apply {
            onSfx = { synth.playSfx(it) }
        }
        synth.enabled = gameState.audioEnabled
        synth.startAmbient()

        surfaceView = SurfaceView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastTouchX = event.x
                        lastTouchY = event.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        if (abs(dx) + abs(dy) < 120f) {
                            gameState.cameraYaw -= dx * 0.006f
                            gameState.cameraPitch = (gameState.cameraPitch + dy * 0.004f).coerceIn(0.18f, 1.05f)
                        }
                        lastTouchX = event.x
                        lastTouchY = event.y
                        true
                    }
                    else -> false
                }
            }
        }

        renderer = WorldRenderer(this, surfaceView, gameState)

        val composeOverlay = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setContent {
                GameHud(
                    state = gameState,
                    onSnapPhoto = {
                        synth.playSfx("shutter")
                        renderer.capturePhoto { _, msg ->
                            runOnUiThread { gameState.showToast(msg) }
                        }
                    },
                    onToggleAudio = {
                        gameState.audioEnabled = !gameState.audioEnabled
                        synth.enabled = gameState.audioEnabled
                    }
                )
            }
        }

        val root = FrameLayout(this).apply {
            addView(surfaceView)
            addView(composeOverlay)
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        startLoop()
    }

    override fun onPause() {
        super.onPause()
        loopJob?.cancel()
        gameState.save()
    }

    private fun startLoop() {
        loopJob?.cancel()
        loopJob = scope.launch {
            var last = System.nanoTime()
            while (isActive) {
                val now = System.nanoTime()
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                last = now
                gameState.update(dt)
                renderer.renderFrame(dt)
                delay(16)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        loopJob?.cancel()
        scope.cancel()
        synth.release()
        renderer.destroy()
    }
}
