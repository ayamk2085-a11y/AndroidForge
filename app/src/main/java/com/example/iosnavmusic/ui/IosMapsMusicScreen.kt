package com.example.iosnavmusic.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.awaitPointerEvent
import androidx.compose.ui.input.pointer.awaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.iosnavmusic.KeepOn
import com.example.iosnavmusic.MapViewModel
import com.example.iosnavmusic.ThemeMode
import com.example.iosnavmusic.map.MapLayer
import com.example.iosnavmusic.music.MusicUiState
import kotlin.math.roundToInt

private val IosBlue = Color(0xFF007AFF)
private val IosRed = Color(0xFFFF453A)

/** Tinggi peek bottom sheet. Kartu musik diberi offset setinggi ini agar tidak tertutup. */
private val SheetPeek = 158.dp

private val Categories = listOf("Kafe", "SPBU", "Taman", "Favorit")

/**
 * Palet Liquid Glass.
 * Light: permukaan putih alpha 0.86, border hitam 0.08.
 * Dark: permukaan #12161C alpha 0.86 (atau hitam murni AMOLED), border putih 0.14.
 * Tuner mengubah alpha permukaan dan kekuatan border.
 */
private class Palette(
    val glass: Color,
    val card: Color,
    val sheet: Color,
    val border: Color,
    val text: Color,
    val subText: Color,
    val fill: Color,
    val chip: Color,
    val chipBorder: Color
)

private fun paletteFor(isDark: Boolean, amoled: Boolean, glassAlpha: Float, borderStrength: Float): Palette =
    if (!isDark) {
        Palette(
            glass = Color.White.copy(alpha = glassAlpha),
            card = Color.White.copy(alpha = maxOf(glassAlpha, 0.92f)),
            sheet = Color.White.copy(alpha = maxOf(glassAlpha, 0.94f)),
            border = Color.Black.copy(alpha = 0.08f * borderStrength),
            text = Color(0xFF1C1C1E),
            subText = Color(0xFF8E8E93),
            fill = Color(0xFFF2F2F7),
            chip = Color.White,
            chipBorder = Color(0xFFE5E5EA)
        )
    } else {
        val base = if (amoled) Color.Black else Color(0xFF12161C)
        Palette(
            glass = base.copy(alpha = glassAlpha),
            card = base.copy(alpha = maxOf(glassAlpha, 0.92f)),
            sheet = base.copy(alpha = maxOf(glassAlpha, 0.94f)),
            border = Color.White.copy(alpha = 0.14f * borderStrength),
            text = Color(0xFFF2F2F7),
            subText = Color(0xFF98989F),
            fill = Color.White.copy(alpha = 0.08f),
            chip = base.copy(alpha = 0.92f),
            chipBorder = Color.White.copy(alpha = 0.12f)
        )
    }

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.AUTO -> "Otomatis (sistem / malam)"
    ThemeMode.LIGHT -> "Terang"
    ThemeMode.DARK -> "Gelap"
}

private fun KeepOn.label(): String = when (this) {
    KeepOn.AUTO -> "Auto"
    KeepOn.ON -> "ON"
    KeepOn.OFF -> "OFF"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosMapsMusicScreen(
    vm: MapViewModel,
    isDark: Boolean,
    onMyLocation: () -> Unit,
    onOpenMusicPickerOrSettings: () -> Unit,
    mapContent: @Composable () -> Unit
) {
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val activeCategory by vm.activeCategory.collectAsStateWithLifecycle()
    val routeTitle by vm.routeTitle.collectAsStateWithLifecycle()
    val routeSubtitle by vm.routeSubtitle.collectAsStateWithLifecycle()
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val mapLayer by vm.mapLayer.collectAsStateWithLifecycle()
    val glassAlpha by vm.glassAlpha.collectAsStateWithLifecycle()
    val borderStrength by vm.borderStrength.collectAsStateWithLifecycle()
    val cornerRadius by vm.cornerRadius.collectAsStateWithLifecycle()
    val amoled by vm.amoled.collectAsStateWithLifecycle()
    val gloveLocked by vm.gloveLocked.collectAsStateWithLifecycle()
    var showTuner by rememberSaveable { mutableStateOf(false) }

    val p = paletteFor(isDark, amoled, glassAlpha, borderStrength)
    val radius: Dp = cornerRadius.dp
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val controls: @Composable (Modifier) -> Unit = { modifier ->
        IosMapControls(
            vm = vm,
            p = p,
            mapLayer = mapLayer,
            themeMode = themeMode,
            onMyLocation = onMyLocation,
            onOpenTuner = { showTuner = true },
            modifier = modifier
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLandscape) {
            // MODE LANDSCAPE: Split-screen ala Apple CarPlay
            mapContent()

            controls(
                Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(12.dp)
            )

            SpeedHud(
                vm = vm,
                p = p,
                radius = radius,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .safeDrawingPadding()
                    .padding(12.dp)
            )

            // Panel kiri mengambang (aman dari punch-hole kamera)
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .safeDrawingPadding()
                    .padding(12.dp)
                    .width(320.dp),
                shape = RoundedCornerShape(radius),
                color = p.glass,
                tonalElevation = 0.dp,
                shadowElevation = 10.dp,
                border = BorderStroke(0.5.dp, p.border)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IosSearchBar(searchQuery, vm::onQueryChange, p)
                    IosRouteCard(routeTitle, routeSubtitle, p, radius)
                    IosMusicCard(
                        vm = vm,
                        p = p,
                        radius = radius,
                        onCardTap = onOpenMusicPickerOrSettings
                    )
                }
            }
        } else {
            // MODE PORTRAIT: Peta penuh + kartu musik di atas bottom sheet
            BottomSheetScaffold(
                scaffoldState = rememberBottomSheetScaffoldState(),
                sheetPeekHeight = SheetPeek,
                sheetShape = RoundedCornerShape(topStart = radius, topEnd = radius),
                sheetContainerColor = p.sheet,
                sheetTonalElevation = 0.dp,
                sheetShadowElevation = 12.dp,
                sheetDragHandle = {
                    Box(
                        modifier = Modifier
                            .padding(top = 10.dp, bottom = 8.dp)
                            .size(width = 36.dp, height = 5.dp)
                            .clip(CircleShape)
                            .background(p.subText.copy(alpha = 0.6f))
                    )
                },
                sheetContent = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            IosSearchBar(searchQuery, vm::onQueryChange, p)
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(Categories) { item ->
                                CategoryChip(
                                    label = item,
                                    selected = activeCategory == item,
                                    p = p,
                                    onClick = { vm.onCategory(item) }
                                )
                            }
                        }
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            IosRouteCard(routeTitle, routeSubtitle, p, radius)
                        }
                    }
                }
            ) { _ ->
                // Body tidak dipadding: peta mengisi seluruh layar, sheet menutupi bagian bawahnya.
                Box(modifier = Modifier.fillMaxSize()) {
                    mapContent()

                    controls(
                        Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 12.dp, end = 12.dp)
                    )

                    SpeedHud(
                        vm = vm,
                        p = p,
                        radius = radius,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(start = 12.dp, top = 12.dp)
                    )

                    // Kartu musik tepat di atas peek bottom sheet, jarak 12dp.
                    IosMusicCard(
                        vm = vm,
                        p = p,
                        radius = radius,
                        onCardTap = onOpenMusicPickerOrSettings,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = SheetPeek + 12.dp)
                    )
                }
            }
        }

        if (gloveLocked) {
            GloveGuardOverlay(p = p, onUnlock = { vm.toggleGlove() })
        }
    }

    if (showTuner) {
        TunerSheet(vm = vm, onDismiss = { showTuner = false })
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, p: Palette, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) IosBlue else p.chip,
        border = BorderStroke(0.5.dp, if (selected) IosBlue else p.chipBorder)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) Color.White else p.text
        )
    }
}

@Composable
private fun IosSearchBar(query: String, onQueryChange: (String) -> Unit, p: Palette) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(42.dp),
        shape = CircleShape,
        color = p.fill
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = p.subText, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("Cari tempat...", color = p.subText, fontSize = 15.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = p.text),
                    cursorBrush = SolidColor(IosBlue),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun IosRouteCard(title: String, subtitle: String, p: Palette, radius: Dp) {
    Surface(
        shape = RoundedCornerShape(radius.coerceAtMost(16.dp)),
        color = p.card,
        border = BorderStroke(0.5.dp, p.border)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(subtitle, fontSize = 13.sp, color = p.subText)
            }
            Icon(Icons.Rounded.TurnRight, contentDescription = "Arah", tint = IosBlue)
        }
    }
}

/** HUD kecepatan + batas. Tap chip batas untuk ganti 40/60/80/100, tahan HUD untuk telemetri. */
@Composable
private fun SpeedHud(vm: MapViewModel, p: Palette, radius: Dp, modifier: Modifier = Modifier) {
    val speed by vm.speedKmh.collectAsStateWithLifecycle()
    val limit by vm.speedLimit.collectAsStateWithLifecycle()
    val telemetry by vm.telemetryOn.collectAsStateWithLifecycle()
    val over = speed > limit

    Surface(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures(onLongPress = { vm.toggleTelemetry() })
        },
        shape = RoundedCornerShape(radius.coerceAtMost(20.dp)),
        color = p.glass,
        shadowElevation = 6.dp,
        border = BorderStroke(0.5.dp, p.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "${speed.roundToInt()}",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (over) IosRed else p.text
                )
                Spacer(Modifier.width(4.dp))
                Text("km/h", fontSize = 12.sp, color = p.subText, modifier = Modifier.padding(bottom = 4.dp))
            }
            Surface(
                onClick = { vm.cycleSpeedLimit() },
                shape = CircleShape,
                color = if (over) IosRed else p.chip,
                border = BorderStroke(0.5.dp, if (over) IosRed else p.chipBorder)
            ) {
                Text(
                    "Batas $limit",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (over) Color.White else p.text
                )
            }
            if (telemetry) {
                Spacer(Modifier.height(6.dp))
                TelemetryLines(vm = vm, p = p)
            }
        }
    }
}

@Composable
private fun TelemetryLines(vm: MapViewModel, p: Palette) {
    val accuracy by vm.accuracyM.collectAsStateWithLifecycle()
    val bearing by vm.bearingDeg.collectAsStateWithLifecycle()
    val style by vm.activeStyle.collectAsStateWithLifecycle()
    val token by vm.tokenPresent.collectAsStateWithLifecycle()
    val osrm by vm.lastOsrmMs.collectAsStateWithLifecycle()
    val tracking by vm.tracking.collectAsStateWithLifecycle()

    Column {
        Text("GPS ±${accuracy.roundToInt()} m • ${if (tracking) "lacak aktif" else "lacak mati"}", fontSize = 11.sp, color = p.subText)
        Text("Bearing ${bearing?.roundToInt()?.let { "$it°" } ?: "—"}", fontSize = 11.sp, color = p.subText)
        Text("Token ${if (token) "ada" else "kosong"} • Style ${style.substringAfterLast('/')}", fontSize = 11.sp, color = p.subText)
        Text("OSRM ${osrm?.let { "$it ms" } ?: "—"}", fontSize = 11.sp, color = p.subText)
    }
}

@Composable
private fun IosMusicCard(
    vm: MapViewModel,
    p: Palette,
    radius: Dp,
    onCardTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by vm.musicState.collectAsStateWithLifecycle()
    val useExternal by vm.useExternalApp.collectAsStateWithLifecycle()
    val abA by vm.abA.collectAsStateWithLifecycle()
    val abB by vm.abB.collectAsStateWithLifecycle()
    val abLoopOn by vm.abLoopOn.collectAsStateWithLifecycle()
    val speed by vm.playbackSpeed.collectAsStateWithLifecycle()
    val ducked by vm.ducked.collectAsStateWithLifecycle()
    val duckLevel by vm.duckLevel.collectAsStateWithLifecycle()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(radius.coerceAtMost(20.dp)),
        color = p.card,
        shadowElevation = 8.dp,
        border = BorderStroke(0.5.dp, p.border)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clickable { onCardTap() }
                    // Double-tap kiri/kanan: mundur / maju 10 detik.
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { offset ->
                            vm.skip(if (offset.x < size.width / 2f) -10_000L else 10_000L)
                        })
                    }
            ) {
                if (state.albumArt != null) {
                    Image(
                        bitmap = state.albumArt!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.linearGradient(listOf(Color(0xFFFF9A8B), Color(0xFF5A67D8)))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Color.White)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        state.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = p.text
                    )
                    Text(
                        state.artist,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = p.subText
                    )
                }
                IconButton(onClick = { vm.previous() }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.FastRewind, "Sebelumnya", tint = p.text)
                }
                IconButton(onClick = { vm.togglePlayPause() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play/Pause",
                        tint = p.text
                    )
                }
                IconButton(onClick = { vm.next() }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.FastForward, "Berikutnya", tint = p.text)
                }
            }

            if (state.durationMs > 0L) {
                Slider(
                    value = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction -> vm.seekTo((fraction * state.durationMs).toLong()) },
                    colors = SliderDefaults.colors(thumbColor = IosBlue, activeTrackColor = IosBlue),
                    modifier = Modifier.height(24.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !useExternal,
                    onClick = { vm.setUseExternal(false) },
                    label = { Text("MP3 / URL", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = useExternal,
                    onClick = { vm.setUseExternal(true) },
                    label = { Text("Spotify / YTM", fontSize = 11.sp) }
                )
            }

            // Kontrol lanjutan hanya untuk file MP3/URL lokal.
            if (!useExternal) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MiniChip(label = "A", selected = abA != null, p = p) { vm.setLoopA() }
                    MiniChip(label = "B", selected = abB != null, p = p) { vm.setLoopB() }
                    MiniChip(label = "Loop", selected = abLoopOn, p = p) { vm.toggleLoop() }
                    MiniChip(label = "${speed}×", selected = speed != 1f, p = p) { vm.cyclePlaybackSpeed() }
                    MiniChip(label = "Duck ${(duckLevel * 100).roundToInt()}%", selected = ducked, p = p) {
                        vm.toggleDuck()
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniChip(label: String, selected: Boolean, p: Palette, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) IosBlue else p.chip,
        border = BorderStroke(0.5.dp, if (selected) IosBlue else p.chipBorder)
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) Color.White else p.text
        )
    }
}

@Composable
private fun IosMapControls(
    vm: MapViewModel,
    p: Palette,
    mapLayer: MapLayer,
    themeMode: ThemeMode,
    onMyLocation: () -> Unit,
    onOpenTuner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val breadcrumbsOn by vm.breadcrumbsOn.collectAsStateWithLifecycle()
    val telemetryOn by vm.telemetryOn.collectAsStateWithLifecycle()
    var menuOpen by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = p.glass,
        shadowElevation = 6.dp,
        border = BorderStroke(0.5.dp, p.border)
    ) {
        Column(modifier = Modifier.width(48.dp)) {
            // Menu Layers: style peta, tema, jejak, dan telemetri.
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.Layers, "Layer", tint = p.text)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Peta", fontWeight = FontWeight.SemiBold) },
                        onClick = {},
                        enabled = false
                    )
                    MapLayer.entries.forEach { layer ->
                        DropdownMenuItem(
                            text = { Text(layer.label) },
                            leadingIcon = {
                                if (layer == mapLayer) Icon(Icons.Rounded.Check, null, tint = IosBlue)
                            },
                            onClick = {
                                vm.setMapLayer(layer)
                                menuOpen = false
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Tema", fontWeight = FontWeight.SemiBold) },
                        onClick = {},
                        enabled = false
                    )
                    ThemeMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label()) },
                            leadingIcon = {
                                if (mode == themeMode) Icon(Icons.Rounded.Check, null, tint = IosBlue)
                            },
                            onClick = {
                                vm.setThemeMode(mode)
                                menuOpen = false
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(if (breadcrumbsOn) "Jejak rute: Aktif" else "Jejak rute: Nonaktif") },
                        leadingIcon = {
                            if (breadcrumbsOn) Icon(Icons.Rounded.Check, null, tint = IosBlue)
                        },
                        onClick = {
                            vm.toggleBreadcrumbs()
                            menuOpen = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Reset jejak") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        onClick = {
                            vm.resetBreadcrumbs()
                            menuOpen = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (telemetryOn) "Telemetri HUD: ON" else "Telemetri HUD: OFF") },
                        leadingIcon = {
                            if (telemetryOn) Icon(Icons.Rounded.Check, null, tint = IosBlue)
                        },
                        onClick = {
                            vm.toggleTelemetry()
                            menuOpen = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Liquid Glass Tuner…") },
                        onClick = {
                            menuOpen = false
                            onOpenTuner()
                        }
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.border)
            // Tap: siklus tema cepat. Tahan: buka Liquid Glass Tuner.
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { vm.cycleThemeMode() },
                            onLongPress = { onOpenTuner() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (themeMode == ThemeMode.DARK) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                    "Tema",
                    tint = p.text
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.border)
            IconButton(onClick = onMyLocation) {
                Icon(Icons.Rounded.MyLocation, "Lokasi saya", tint = IosBlue)
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.border)
            IconButton(onClick = { openStreetView(context, vm.activePoint()) }) {
                Icon(Icons.Rounded.Explore, "Street View", tint = p.text)
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.border)
            IconButton(onClick = { copyCoords(context, vm.activePoint()) }) {
                Icon(Icons.Rounded.ContentCopy, "Salin koordinat", tint = p.text)
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.border)
            IconButton(onClick = { shareCoords(context, vm.activePoint()) }) {
                Icon(Icons.Rounded.Share, "Bagikan koordinat", tint = p.text)
            }
        }
    }
}

/** Lock sentuhan sementara (Glove Guard). Semua sentuhan diblokir sampai ditahan 1 detik. */
@Composable
private fun GloveGuardOverlay(p: Palette, onUnlock: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = p.card,
            border = BorderStroke(0.5.dp, p.border),
            modifier = Modifier.pointerInput(Unit) {
                detectTapGestures(onLongPress = { onUnlock() })
            }
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.Lock, null, tint = p.text)
                Spacer(Modifier.height(8.dp))
                Text("Glove Guard aktif", color = p.text, fontWeight = FontWeight.SemiBold)
                Text("Tahan 1 detik untuk membuka", color = p.subText, fontSize = 13.sp)
            }
        }
    }
}

/** Liquid Glass Tuner: alpha, border, sudut, AMOLED, Keep Screen On, ducking, dan diagnostik. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TunerSheet(vm: MapViewModel, onDismiss: () -> Unit) {
    val glassAlpha by vm.glassAlpha.collectAsStateWithLifecycle()
    val borderStrength by vm.borderStrength.collectAsStateWithLifecycle()
    val cornerRadius by vm.cornerRadius.collectAsStateWithLifecycle()
    val amoled by vm.amoled.collectAsStateWithLifecycle()
    val keepOn by vm.keepOnMode.collectAsStateWithLifecycle()
    val duckLevel by vm.duckLevel.collectAsStateWithLifecycle()
    val p = paletteFor(isDark = true, amoled = false, glassAlpha = 0.86f, borderStrength = 1f)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Liquid Glass Tuner", style = MaterialTheme.typography.titleMedium)

            Text("Alpha permukaan ${"%.2f".format(glassAlpha)}", style = MaterialTheme.typography.labelLarge)
            Slider(value = glassAlpha, onValueChange = { vm.setGlassAlpha(it) }, valueRange = 0.5f..1f)

            Text("Kekuatan border ${"%.0f".format(borderStrength * 100)}%", style = MaterialTheme.typography.labelLarge)
            Slider(value = borderStrength, onValueChange = { vm.setBorderStrength(it) }, valueRange = 0f..1f)

            Text("Sudut ${cornerRadius.roundToInt()} dp", style = MaterialTheme.typography.labelLarge)
            Slider(value = cornerRadius, onValueChange = { vm.setCornerRadius(it) }, valueRange = 12f..32f)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("AMOLED Pure Black (mode gelap)", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = amoled, onCheckedChange = { vm.setAmoled(it) })
            }

            Text("Layar tetap menyala", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KeepOn.entries.forEach { mode ->
                    FilterChip(
                        selected = keepOn == mode,
                        onClick = { vm.setKeepOnMode(mode) },
                        label = { Text(mode.label()) }
                    )
                }
            }

            Text("Level duck ${(duckLevel * 100).roundToInt()}% (MP3/URL lokal)", style = MaterialTheme.typography.labelLarge)
            Slider(value = duckLevel, onValueChange = { vm.setDuckLevel(it) }, valueRange = 0.25f..0.5f)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Diagnostik", style = MaterialTheme.typography.titleSmall)
            TelemetryLines(vm = vm, p = p)
        }
    }
}
