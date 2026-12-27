package com.kebumen.warmhorizon.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kebumen.warmhorizon.data.KebumenWorld
import com.kebumen.warmhorizon.engine.GameState
import java.io.File
import kotlin.math.*

private val GlassFill = Color(0x78141A1E)
private val GlassBorder = Brush.verticalGradient(listOf(Color(0x5AFFFFFF), Color(0x1CFFFFFF)))
private val AmberFill = Color(0xCFE89B3C)

@Composable
fun GameHud(
    state: GameState,
    onSnapPhoto: () -> Unit,
    onToggleAudio: () -> Unit
) {
    val contextAction = state.getContextAction()

    Box(modifier = Modifier.fillMaxSize()) {
        if (state.photoMode) {
            PhotoModeOverlay(state, onSnapPhoto)
            return@Box
        }

        // Top HUD bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassPill { Text(state.timeLabel, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                GlassPill { Text("Koin ${state.coins}", color = Color(0xFFF6D277), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                GlassPill { Text("${state.explorationPercent}%", color = Color(0xFF7CD3E6), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                GlassPill { Text("Energi ${state.energy}", color = Color(0xFF91DF88), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Audio toggle
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(GlassFill)
                        .border(1.dp, GlassBorder, CircleShape)
                        .clickable { onToggleAudio() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (state.audioEnabled) "ON" else "OFF", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }

                // Radar Minimap
                MinimapRadar(state) { state.activeModal = "map" }
            }
        }

        // Zone Toast
        if (state.toastTimer > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
            ) {
                GlassPill {
                    Text(state.toastMessage, color = Color(0xFFFFF4D6), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Bottom controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            VirtualThumbstick(
                onVector = { vx, vz ->
                    state.inputX = vx
                    state.inputZ = vz
                }
            )

            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (contextAction != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AmberFill)
                            .border(1.dp, Color(0x88FFFFFF), RoundedCornerShape(999.dp))
                            .clickable { state.triggerContextAction() }
                            .padding(horizontal = 20.dp, vertical = 9.dp)
                    ) {
                        Text(contextAction.label, color = Color(0xFF1F160A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(GlassFill)
                        .border(1.dp, GlassBorder, RoundedCornerShape(22.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DockButton("Tas") { state.activeModal = "bag" }
                    DockButton("Masak") { state.activeModal = "cook" }
                    DockButton("Warga") { state.activeModal = "npc" }
                    DockButton("Foto") { state.photoMode = true }
                }
            }
        }

        // Fishing minigame overlay
        state.fishing?.let { f ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(300.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xD8121B20))
                    .border(1.dp, GlassBorder, RoundedCornerShape(22.dp))
                    .pointerInput(f) {
                        detectTapGestures(onPress = {
                            f.holding = true
                            tryAwaitRelease()
                            f.holding = false
                        })
                    }
                    .padding(16.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Menarik ${f.fish.name}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Canvas(modifier = Modifier.fillMaxWidth().height(24.dp)) {
                        drawRoundRect(Color(0x33FFFFFF), cornerRadius = CornerRadius(12f))
                        val zoneW = size.width * 0.28f
                        drawRect(
                            Color(0xFF62C87A),
                            topLeft = Offset((f.targetCenter * size.width - zoneW / 2f).coerceIn(0f, size.width - zoneW), 0f),
                            size = Size(zoneW, size.height)
                        )
                        drawRect(Color.White, topLeft = Offset(f.indicator * size.width - 4f, -2f), size = Size(8f, size.height + 4f))
                    }
                    Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
                        drawRect(Color(0x33FFFFFF))
                        drawRect(Color(0xFFF4B956), size = Size(size.width * f.progress, size.height))
                    }
                    Text("Tahan area kotak ini untuk menarik ikan!", color = Color(0xFFCED8DB), fontSize = 11.sp)
                }
            }
        }

        // Modals
        when (state.activeModal) {
            "bag" -> ModalCard("Tas & Album Foto", { state.activeModal = null }) {
                Button(
                    onClick = { state.buySeeds() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD98734)),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Beli 5 Bibit Padi (40 Koin)", color = Color.White) }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.inventory.entries.toList()) { (k, v) ->
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(12.dp)).padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(KebumenWorld.ITEM_LABELS[k] ?: k, color = Color.White, fontSize = 13.sp)
                            Text("x$v", color = Color(0xFFF6D277), fontWeight = FontWeight.Bold)
                        }
                    }
                    items(state.photos) { p ->
                        val f = File(state.photoDir, p.fileName)
                        val bmp = remember(p.fileName) { if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null }
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(12.dp)).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (bmp != null) {
                                Image(bmp, contentDescription = p.label, modifier = Modifier.size(56.dp, 36.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                            }
                            Column {
                                Text(p.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("Hari ${p.day} • ${p.filter}", color = Color.LightGray, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
            "cook" -> ModalCard("Dapur Kuliner Kebumen", { state.activeModal = null }) {
                LazyColumn(modifier = Modifier.heightIn(max = 230.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(KebumenWorld.RECIPES) { r ->
                        val ing = r.ingredients.entries.joinToString { "${it.value} ${KebumenWorld.ITEM_LABELS[it.key] ?: it.key}" }
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(12.dp)).padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(r.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(r.description, color = Color.LightGray, fontSize = 11.sp)
                                Text("Bahan: $ing", color = Color(0xFFF6D277), fontSize = 10.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { state.cook(r) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE08C34))) {
                                Text("Masak", fontSize = 12.sp, color = Color.White)
                            }
                        }
                    }
                }
            }
            "npc" -> ModalCard("Proyek Restorasi Desa", { state.activeModal = null }) {
                LazyColumn(modifier = Modifier.heightIn(max = 230.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(KebumenWorld.PROJECTS) { p ->
                        val done = state.restoredIds.contains(p.id)
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(12.dp)).padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(p.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                val req = buildList {
                                    add("${p.coinCost} Koin")
                                    if (p.requiredItem != null) add("${p.requiredQty} ${KebumenWorld.ITEM_LABELS[p.requiredItem] ?: p.requiredItem}")
                                    if (p.requiredPhotos > 0) add("${p.requiredPhotos} Foto")
                                }.joinToString(" • ")
                                Text(if (done) "Selesai dibangun!" else req, color = if (done) Color(0xFF8BE281) else Color.LightGray, fontSize = 11.sp)
                            }
                            if (!done) {
                                Button(onClick = { state.restoreProject(p) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3FA672))) {
                                    Text("Bangun", fontSize = 12.sp, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
            "map" -> ModalCard("Fast Travel Peta Kebumen", { state.activeModal = null }) {
                LazyColumn(modifier = Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(KebumenWorld.LANDMARKS) { lm ->
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x22FFFFFF), RoundedCornerShape(12.dp)).clickable { state.teleportTo(lm) }.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(lm.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(lm.subtitle, color = Color.LightGray, fontSize = 11.sp)
                            }
                            Text("Pergi", color = Color(0xFF7CD3E6), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            "dialogue" -> state.activeDialogueNpc?.let { npc ->
                ModalCard("${npc.name} — ${npc.role}", { state.activeModal = null }) {
                    Text(state.activeDialogueText, color = Color(0xFFFFF4DC), fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { state.activeModal = null }, modifier = Modifier.align(Alignment.End)) {
                        Text("Tutup")
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoModeOverlay(state: GameState, onSnap: () -> Unit) {
    val tint = when (state.photoFilter) {
        "Golden" -> Color(0x28F6A93B)
        "Film" -> Color(0x24334C5C)
        else -> Color.Transparent
    }
    Box(Modifier.fillMaxSize().background(tint)) {
        // Rule-of-thirds frame
        Canvas(Modifier.fillMaxSize().padding(28.dp)) {
            drawRect(Color(0x88FFFFFF), style = Stroke(2f))
            drawLine(Color(0x44FFFFFF), Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height))
            drawLine(Color(0x44FFFFFF), Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height))
            drawLine(Color(0x44FFFFFF), Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f))
            drawLine(Color(0x44FFFFFF), Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f))
        }
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassPill {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Natural", "Golden", "Film").forEach { f ->
                        Text(
                            f,
                            color = if (state.photoFilter == f) Color(0xFFF6D277) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { state.photoFilter = f }.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
            Box(Modifier.width(120.dp)) {
                Slider(value = state.photoZoom, onValueChange = { state.photoZoom = it }, valueRange = 0.8f..2.2f)
            }
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(AmberFill).clickable { onSnap() }.padding(horizontal = 20.dp, vertical = 10.dp)
            ) { Text("Jepret", color = Color(0xFF1F160A), fontWeight = FontWeight.Bold) }
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(GlassFill).border(1.dp, GlassBorder, RoundedCornerShape(999.dp)).clickable { state.photoMode = false }.padding(horizontal = 16.dp, vertical = 10.dp)
            ) { Text("Keluar", color = Color.White, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun MinimapRadar(state: GameState, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(74.dp)
            .clip(CircleShape)
            .background(GlassFill)
            .border(1.2.dp, GlassBorder, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / KebumenWorld.WORLD_SIZE
            val cx = size.width / 2f
            val cy = size.height / 2f
            val path = Path()
            for (z in -60..42 step 6) {
                val px = cx + KebumenWorld.riverCenterX(z.toFloat()) * s
                val py = cy + z * s
                if (z == -60) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(path, Color(0xFF42AFC7), style = Stroke(3.5f))
            KebumenWorld.LANDMARKS.forEach { lm ->
                drawCircle(Color(0xAAF6D277), radius = 3.2f, center = Offset(cx + lm.x * s, cy + lm.z * s))
            }
            drawCircle(Color(0xFF7CD3E6), radius = 5.5f, center = Offset(cx + state.playerX * s, cy + state.playerZ * s))
        }
        Text("N", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopCenter).padding(top = 3.dp))
    }
}

@Composable
private fun VirtualThumbstick(onVector: (Float, Float) -> Unit) {
    var knobX by remember { mutableFloatStateOf(0f) }
    var knobY by remember { mutableFloatStateOf(0f) }
    val maxR = 42f

    Box(
        modifier = Modifier
            .size(98.dp)
            .clip(CircleShape)
            .background(Color(0x36FFFFFF))
            .border(1.dp, GlassBorder, CircleShape)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { knobX = 0f; knobY = 0f; onVector(0f, 0f) },
                    onDragCancel = { knobX = 0f; knobY = 0f; onVector(0f, 0f) },
                    onDrag = { change, delta ->
                        change.consume()
                        var nx = knobX + delta.x
                        var ny = knobY + delta.y
                        val dist = hypot(nx.toDouble(), ny.toDouble()).toFloat()
                        if (dist > maxR) { nx = nx / dist * maxR; ny = ny / dist * maxR }
                        knobX = nx; knobY = ny
                        onVector(nx / maxR, ny / maxR)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.offset { IntOffset(knobX.toInt(), knobY.toInt()) }
                .size(40.dp).clip(CircleShape)
                .background(Color(0xAAFFFFFF)).border(1.dp, Color.White, CircleShape)
        )
    }
}

@Composable
private fun GlassPill(content: @Composable () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(GlassFill)
            .border(1.dp, GlassBorder, RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { content() }
}

@Composable
private fun DockButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ModalCard(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0x7006090B)).clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.width(410.dp).clip(RoundedCornerShape(24.dp))
                .background(Color(0xE8161C20))
                .border(1.dp, GlassBorder, RoundedCornerShape(24.dp))
                .clickable(enabled = false) {}
                .padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("✕", color = Color.White, fontSize = 16.sp, modifier = Modifier.clickable { onClose() }.padding(4.dp))
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}
