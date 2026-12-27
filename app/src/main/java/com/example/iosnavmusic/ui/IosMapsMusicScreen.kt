package com.example.iosnavmusic.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iosnavmusic.ThemeMode
import com.example.iosnavmusic.map.MapLayer
import com.example.iosnavmusic.music.MusicUiState

private val IosBlue = Color(0xFF007AFF)

/** Tinggi peek bottom sheet. Kartu musik diberi offset setinggi ini agar tidak tertutup. */
private val SheetPeek = 158.dp

/** Palet warna. Mode gelap memakai liquid glass #12161C semi-transparan dengan border putih samar. */
private class Palette(
    val glass: Color,
    val glassBorder: Color,
    val card: Color,
    val sheet: Color,
    val text: Color,
    val subText: Color,
    val fill: Color,
    val chip: Color,
    val chipBorder: Color
)

private val LightPalette = Palette(
    glass = Color.White.copy(alpha = 0.90f),
    glassBorder = Color.Black.copy(alpha = 0.08f),
    card = Color.White.copy(alpha = 0.96f),
    sheet = Color.White.copy(alpha = 0.96f),
    text = Color(0xFF1C1C1E),
    subText = Color(0xFF8E8E93),
    fill = Color(0xFFF2F2F7),
    chip = Color.White,
    chipBorder = Color(0xFFE5E5EA)
)

private val DarkPalette = Palette(
    glass = Color(0xFF12161C).copy(alpha = 0.78f),
    glassBorder = Color.White.copy(alpha = 0.12f),
    card = Color(0xFF12161C).copy(alpha = 0.94f),
    sheet = Color(0xFF12161C).copy(alpha = 0.96f),
    text = Color(0xFFF2F2F7),
    subText = Color(0xFF98989F),
    fill = Color.White.copy(alpha = 0.08f),
    chip = Color(0xFF1C222B).copy(alpha = 0.92f),
    chipBorder = Color.White.copy(alpha = 0.12f)
)

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.AUTO -> "Otomatis (sistem / malam)"
    ThemeMode.LIGHT -> "Terang"
    ThemeMode.DARK -> "Gelap"
}

private val Categories = listOf("Kafe", "SPBU", "Taman", "Favorit")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosMapsMusicScreen(
    isDark: Boolean,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    onCycleThemeMode: () -> Unit,
    mapLayer: MapLayer,
    onSetMapLayer: (MapLayer) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    activeCategory: String?,
    onCategory: (String) -> Unit,
    routeTitle: String,
    routeSubtitle: String,
    musicState: MusicUiState,
    useExternalApp: Boolean,
    onToggleMusicSource: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onMyLocation: () -> Unit,
    onOpenMusicPickerOrSettings: () -> Unit,
    mapContent: @Composable () -> Unit
) {
    val p = if (isDark) DarkPalette else LightPalette
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val controls: @Composable (Modifier) -> Unit = { modifier ->
        IosMapControls(
            p = p,
            mapLayer = mapLayer,
            themeMode = themeMode,
            onSetMapLayer = onSetMapLayer,
            onSetThemeMode = onSetThemeMode,
            onCycleThemeMode = onCycleThemeMode,
            onMyLocation = onMyLocation,
            modifier = modifier
        )
    }

    if (isLandscape) {
        // MODE LANDSCAPE: Split-screen ala Apple CarPlay
        Box(modifier = Modifier.fillMaxSize()) {
            mapContent()

            controls(
                Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(12.dp)
            )

            // Sidebar kiri mengambang (aman dari punch-hole kamera)
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .safeDrawingPadding()
                    .padding(12.dp)
                    .width(320.dp),
                shape = RoundedCornerShape(24.dp),
                color = p.glass,
                tonalElevation = 0.dp,
                shadowElevation = 10.dp,
                border = BorderStroke(0.5.dp, p.glassBorder)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IosSearchBar(searchQuery, onSearchChange, p)
                    IosRouteCard(routeTitle, routeSubtitle, p)
                    IosMusicCard(
                        state = musicState,
                        useExternalApp = useExternalApp,
                        onToggleSource = onToggleMusicSource,
                        onPlayPause = onPlayPause,
                        onPrev = onPrev,
                        onNext = onNext,
                        onSeek = onSeek,
                        onCardTap = onOpenMusicPickerOrSettings,
                        p = p
                    )
                }
            }
        }
    } else {
        // MODE PORTRAIT: Peta penuh + kartu musik di atas bottom sheet + BottomSheet
        BottomSheetScaffold(
            scaffoldState = rememberBottomSheetScaffoldState(),
            sheetPeekHeight = SheetPeek,
            sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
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
                        IosSearchBar(searchQuery, onSearchChange, p)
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
                                onClick = { onCategory(item) }
                            )
                        }
                    }
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        IosRouteCard(routeTitle, routeSubtitle, p)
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

                // Kartu musik tepat di atas peek bottom sheet, dengan jarak 12dp.
                IosMusicCard(
                    state = musicState,
                    useExternalApp = useExternalApp,
                    onToggleSource = onToggleMusicSource,
                    onPlayPause = onPlayPause,
                    onPrev = onPrev,
                    onNext = onNext,
                    onSeek = onSeek,
                    onCardTap = onOpenMusicPickerOrSettings,
                    p = p,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = SheetPeek + 12.dp)
                )
            }
        }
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
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(IosBlue),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun IosRouteCard(title: String, subtitle: String, p: Palette) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = p.card,
        border = BorderStroke(0.5.dp, p.glassBorder)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 13.sp, color = p.subText)
            }
            Icon(Icons.Rounded.TurnRight, contentDescription = "Arah", tint = IosBlue)
        }
    }
}

@Composable
private fun IosMusicCard(
    state: MusicUiState,
    useExternalApp: Boolean,
    onToggleSource: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCardTap: () -> Unit,
    p: Palette,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = p.card,
        shadowElevation = 8.dp,
        border = BorderStroke(0.5.dp, p.glassBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onCardTap() }
            ) {
                if (state.albumArt != null) {
                    Image(
                        bitmap = state.albumArt.asImageBitmap(),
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
                IconButton(onClick = onPrev, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.FastRewind, "Sebelumnya", tint = p.text)
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play/Pause",
                        tint = p.text
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.FastForward, "Berikutnya", tint = p.text)
                }
            }

            if (state.durationMs > 0L) {
                Slider(
                    value = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction -> onSeek((fraction * state.durationMs).toLong()) },
                    colors = SliderDefaults.colors(thumbColor = IosBlue, activeTrackColor = IosBlue),
                    modifier = Modifier.height(24.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = !useExternalApp,
                    onClick = { onToggleSource(false) },
                    label = { Text("MP3 / URL", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = useExternalApp,
                    onClick = { onToggleSource(true) },
                    label = { Text("Spotify / YTM", fontSize = 11.sp) }
                )
            }
        }
    }
}

@Composable
private fun IosMapControls(
    p: Palette,
    mapLayer: MapLayer,
    themeMode: ThemeMode,
    onSetMapLayer: (MapLayer) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onCycleThemeMode: () -> Unit,
    onMyLocation: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = p.glass,
        shadowElevation = 6.dp,
        border = BorderStroke(0.5.dp, p.glassBorder)
    ) {
        Column(modifier = Modifier.width(44.dp)) {
            // Menu Layers: pilihan style peta dan tema.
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
                                onSetMapLayer(layer)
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
                                onSetThemeMode(mode)
                                menuOpen = false
                            }
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.glassBorder)
            // Siklus tema cepat: Otomatis -> Terang -> Gelap.
            IconButton(onClick = onCycleThemeMode) {
                Icon(
                    if (themeMode == ThemeMode.DARK) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                    "Tema",
                    tint = p.text
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.glassBorder)
            IconButton(onClick = onMyLocation) {
                Icon(Icons.Rounded.MyLocation, "Lokasi saya", tint = IosBlue)
            }
        }
    }
}
