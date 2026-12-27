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
import com.example.iosnavmusic.music.MusicUiState

private val IosBlue = Color(0xFF007AFF)
private val IosGlassWhite = Color.White.copy(alpha = 0.90f)
private val IosFillGray = Color(0xFFF2F2F7)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosMapsMusicScreen(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    routeTitle: String,
    routeSubtitle: String,
    musicState: MusicUiState,
    useExternalApp: Boolean,
    onToggleMusicSource: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleLayer: () -> Unit,
    onMyLocation: () -> Unit,
    onOpenMusicPickerOrSettings: () -> Unit,
    mapContent: @Composable () -> Unit
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    if (isLandscape) {
        // MODE LANDSCAPE: Split-screen ala Apple CarPlay
        Box(modifier = Modifier.fillMaxSize()) {
            mapContent()

            // Kontrol peta kanan atas
            IosMapControls(
                onToggleLayer = onToggleLayer,
                onMyLocation = onMyLocation,
                modifier = Modifier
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
                color = IosGlassWhite,
                shadowElevation = 10.dp,
                border = BorderStroke(0.5.dp, Color.Black.copy(alpha = 0.08f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IosSearchBar(searchQuery, onSearchChange)
                    IosRouteCard(routeTitle, routeSubtitle)
                    IosMusicCard(
                        state = musicState,
                        useExternalApp = useExternalApp,
                        onToggleSource = onToggleMusicSource,
                        onPlayPause = onPlayPause,
                        onPrev = onPrev,
                        onNext = onNext,
                        onSeek = onSeek,
                        onCardTap = onOpenMusicPickerOrSettings
                    )
                }
            }
        }
    } else {
        // MODE PORTRAIT: Peta penuh + Mini Player mengambang + BottomSheet
        val scaffoldState = rememberBottomSheetScaffoldState()

        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetPeekHeight = 158.dp,
            sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            sheetContainerColor = Color.White.copy(alpha = 0.94f),
            sheetTonalElevation = 0.dp,
            sheetShadowElevation = 12.dp,
            sheetDragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 8.dp)
                        .size(width = 36.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF3C3C43).copy(alpha = 0.25f))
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
                        IosSearchBar(searchQuery, onSearchChange)
                    }
                    val categories = listOf("Kafe", "SPBU", "Taman", "Favorit")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(categories) { item ->
                            Surface(
                                onClick = { onSearchChange(item) },
                                shape = CircleShape,
                                color = Color.White,
                                border = BorderStroke(0.5.dp, Color(0xFFE5E5EA))
                            ) {
                                Text(
                                    text = item,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFF1C1C1E)
                                )
                            }
                        }
                    }
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        IosRouteCard(routeTitle, routeSubtitle)
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = (innerPadding.calculateBottomPadding() - 24.dp).coerceAtLeast(0.dp))
            ) {
                mapContent()

                IosMapControls(
                    onToggleLayer = onToggleLayer,
                    onMyLocation = onMyLocation,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 12.dp, end = 12.dp)
                )

                // Kartu Pemutar Musik tepat di atas Bottom Sheet
                IosMusicCard(
                    state = musicState,
                    useExternalApp = useExternalApp,
                    onToggleSource = onToggleMusicSource,
                    onPlayPause = onPlayPause,
                    onPrev = onPrev,
                    onNext = onNext,
                    onSeek = onSeek,
                    onCardTap = onOpenMusicPickerOrSettings,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun IosSearchBar(query: String, onQueryChange: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(42.dp),
        shape = CircleShape,
        color = IosFillGray
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = Color(0xFF8E8E93), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("Cari tempat...", color = Color(0xFF8E8E93), fontSize = 15.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = Color(0xFF1C1C1E)),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun IosRouteCard(title: String, subtitle: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(0.5.dp, Color(0xFFE5E5EA))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Color(0xFF1C1C1E))
                Text(subtitle, fontSize = 13.sp, color = Color(0xFF8E8E93))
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
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = IosGlassWhite,
        shadowElevation = 8.dp,
        border = BorderStroke(0.5.dp, Color.Black.copy(alpha = 0.08f))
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
                        color = Color(0xFF1C1C1E)
                    )
                    Text(
                        state.artist,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color(0xFF8E8E93)
                    )
                }
                IconButton(onClick = onPrev, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.FastRewind, "Sebelumnya", tint = Color(0xFF1C1C1E))
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play/Pause",
                        tint = Color(0xFF1C1C1E)
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.FastForward, "Berikutnya", tint = Color(0xFF1C1C1E))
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
    onToggleLayer: () -> Unit,
    onMyLocation: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = IosGlassWhite,
        shadowElevation = 6.dp,
        border = BorderStroke(0.5.dp, Color.Black.copy(alpha = 0.08f))
    ) {
        Column(modifier = Modifier.width(44.dp)) {
            IconButton(onClick = onToggleLayer) {
                Icon(Icons.Rounded.Layers, "Layer", tint = Color(0xFF1C1C1E))
            }
            HorizontalDivider(thickness = 0.5.dp, color = Color.Black.copy(alpha = 0.1f))
            IconButton(onClick = onMyLocation) {
                Icon(Icons.Rounded.MyLocation, "Lokasi saya", tint = IosBlue)
            }
        }
    }
}
