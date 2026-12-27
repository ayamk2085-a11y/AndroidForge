package com.familyguard.app.parent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.familyguard.app.BuildConfigHelper
import com.familyguard.app.data.AppContainer
import com.familyguard.app.data.model.ActivityLogEntry
import com.familyguard.app.data.model.ChatMessage
import com.familyguard.app.data.model.ChatThread
import com.familyguard.app.data.model.ChildProfile
import com.familyguard.app.data.model.ChildStatus
import com.familyguard.app.data.model.IceSide
import com.familyguard.app.data.model.ScreenState
import com.familyguard.app.data.model.StreamSession
import com.familyguard.app.data.model.StreamStatus
import com.familyguard.app.ui.theme.Accent
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.BgSurface
import com.familyguard.app.ui.theme.Danger
import com.familyguard.app.ui.theme.GlassBorder
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.GlassPill
import com.familyguard.app.ui.theme.Success
import com.familyguard.app.ui.theme.TextPrimary
import com.familyguard.app.ui.theme.TextSecondary
import com.familyguard.app.ui.theme.Warning
import com.familyguard.app.webrtc.ScreenViewerController
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.webrtc.PeerConnection
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class DashboardTab(val label: String, val icon: ImageVector) {
    STATUS("Status", Icons.Rounded.Smartphone),
    ACTIVITY("Aktivitas", Icons.Rounded.History),
    CHAT("Chat", Icons.Rounded.ChatBubbleOutline)
}

@Composable
fun ParentDashboardScreen(
    container: AppContainer,
    familyId: String,
    onAddDevice: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val children by produceState<List<ChildProfile>>(emptyList(), familyId) {
        container.repo.observeChildren(familyId).collect { value = it }
    }
    var selectedChildId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var activeThread by remember { mutableStateOf<ChatThread?>(null) }

    LaunchedEffect(children) {
        if (selectedChildId == null || children.none { it.childId == selectedChildId }) {
            selectedChildId = children.firstOrNull()?.childId
        }
    }

    val selectedChild = children.firstOrNull { it.childId == selectedChildId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .systemBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("FamilyGuard", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                Text(
                    if (BuildConfigHelper.mockMode) "Mode Demo (tanpa Firebase)" else "Pemantauan Orang Tua",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (BuildConfigHelper.mockMode) Warning else TextSecondary
                )
            }
            Row {
                IconButton(onClick = onAddDevice) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = "Tambah perangkat", tint = Accent)
                }
                IconButton(onClick = { scope.launch { container.prefs.clear() } }) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Keluar mode", tint = TextSecondary)
                }
            }
        }

        if (children.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(children, key = { it.childId }) { child ->
                    GlassPill(
                        selected = child.childId == selectedChild?.childId,
                        modifier = Modifier.clickable {
                            selectedChildId = child.childId
                            activeThread = null
                        }
                    ) {
                        Text(
                            child.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (child.childId == selectedChild?.childId) TextPrimary else TextSecondary
                        )
                    }
                }
            }
        }

        if (selectedChild == null) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Belum ada perangkat anak terhubung",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            "Ketuk tombol di bawah untuk menampilkan QR pairing dan hubungkan HP anak.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        GlassPill(
                            selected = true,
                            modifier = Modifier.clickable(onClick = onAddDevice)
                        ) {
                            Text("Tampilkan QR Pairing", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        } else {
            val status by produceState<ChildStatus?>(null, familyId, selectedChild.childId) {
                container.repo.observeChildStatus(familyId, selectedChild.childId).collect { value = it }
            }
            val activities by produceState<List<ActivityLogEntry>>(emptyList(), familyId, selectedChild.childId) {
                container.repo.observeActivityLog(familyId, selectedChild.childId).collect { value = it }
            }
            val threads by produceState<List<ChatThread>>(emptyList(), familyId, selectedChild.childId) {
                container.repo.observeChatThreads(familyId, selectedChild.childId).collect { value = it }
            }
            val streamSession by produceState<StreamSession?>(null, familyId, selectedChild.childId) {
                container.repo.observeStream(familyId, selectedChild.childId).collect { value = it }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (DashboardTab.entries[selectedTabIndex]) {
                    DashboardTab.STATUS -> StatusTabContent(
                        container = container,
                        familyId = familyId,
                        child = selectedChild,
                        status = status,
                        streamSession = streamSession
                    )
                    DashboardTab.ACTIVITY -> ActivityTabContent(activities)
                    DashboardTab.CHAT -> {
                        val thread = activeThread
                        if (thread == null) {
                            ChatThreadsContent(
                                threads = threads,
                                onOpenThread = { activeThread = it }
                            )
                        } else {
                            ChatMessagesContent(
                                container = container,
                                familyId = familyId,
                                childId = selectedChild.childId,
                                thread = thread,
                                onBack = { activeThread = null }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DashboardTab.entries.forEachIndexed { index, tab ->
                        val selected = selectedTabIndex == index
                        GlassPill(
                            selected = selected,
                            modifier = Modifier.clickable {
                                selectedTabIndex = index
                                if (tab != DashboardTab.CHAT) activeThread = null
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) Accent else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) TextPrimary else TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusTabContent(
    container: AppContainer,
    familyId: String,
    child: ChildProfile,
    status: ChildStatus?,
    streamSession: StreamSession?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var viewerController by remember(child.childId) { mutableStateOf<ScreenViewerController?>(null) }
    var activeSessionId by remember(child.childId) { mutableStateOf<String?>(null) }
    var iceState by remember(child.childId) { mutableStateOf<PeerConnection.IceConnectionState?>(null) }
    var hasVideoFrame by remember(child.childId) { mutableStateOf(false) }
    var statusMessage by remember(child.childId) { mutableStateOf<String?>(null) }
    var candidateJob by remember(child.childId) { mutableStateOf<Job?>(null) }

    fun stopLocalViewer(notifyRemote: Boolean) {
        val sid = activeSessionId
        candidateJob?.cancel()
        candidateJob = null
        viewerController?.dispose()
        viewerController = null
        activeSessionId = null
        iceState = null
        hasVideoFrame = false

        if (notifyRemote && !sid.isNullOrBlank()) {
            scope.launch {
                container.repo.updateStream(
                    familyId,
                    child.childId,
                    StreamSession(status = StreamStatus.STOPPED, sessionId = sid)
                )
            }
        }
    }

    fun startViewerAsOfferer() {
        stopLocalViewer(notifyRemote = false)
        val newSessionId = UUID.randomUUID().toString()
        statusMessage = "Menyiapkan sesi lihat layar..."

        scope.launch {
            val resetResult = container.repo.resetStream(
                familyId,
                child.childId,
                newSessionId,
                StreamStatus.REQUESTED
            )
            if (resetResult.isFailure) {
                statusMessage = "Gagal memulai sesi: ${resetResult.exceptionOrNull()?.message}"
                return@launch
            }

            val controller = ScreenViewerController(
                context = context,
                sessionId = newSessionId,
                onLocalOffer = { offerSdp ->
                    scope.launch {
                        container.repo.updateStream(
                            familyId,
                            child.childId,
                            StreamSession(
                                status = StreamStatus.REQUESTED,
                                sessionId = newSessionId,
                                offerSdp = offerSdp
                            )
                        )
                    }
                    statusMessage = "Menunggu persetujuan di HP anak..."
                },
                onLocalAnswer = {},
                onLocalIceCandidate = { cand ->
                    scope.launch {
                        container.repo.addIceCandidate(familyId, child.childId, cand)
                    }
                },
                onConnectionStateChanged = { state ->
                    iceState = state
                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> statusMessage = "Terhubung Live"
                        PeerConnection.IceConnectionState.FAILED -> {
                            statusMessage = "Koneksi terputus (perlu server TURN jika beda jaringan)"
                            stopLocalViewer(notifyRemote = true)
                        }
                        else -> Unit
                    }
                },
                onRemoteVideoStateChanged = { active -> hasVideoFrame = active }
            )

            val started = runCatching {
                controller.startAsOfferer()
            }.onFailure { err ->
                controller.dispose()
                statusMessage = "Gagal menyiapkan WebRTC: ${err.message}"
            }.isSuccess
            if (!started) return@launch

            activeSessionId = newSessionId
            viewerController = controller

            candidateJob = scope.launch {
                container.repo.observeIceCandidates(familyId, child.childId, newSessionId).collect { list ->
                    list.filter { it.side == IceSide.CHILD }.forEach { controller.addRemoteIceCandidate(it) }
                }
            }
        }
    }

    LaunchedEffect(streamSession?.sessionId, streamSession?.status, streamSession?.answerSdp) {
        val session = streamSession ?: return@LaunchedEffect
        val sid = activeSessionId
        if (sid != null && session.sessionId == sid) {
            if (session.status == StreamStatus.STOPPED) {
                stopLocalViewer(notifyRemote = false)
                statusMessage = "Berbagi layar dihentikan"
            } else if (!session.answerSdp.isNullOrBlank()) {
                viewerController?.applyRemoteAnswer(session.answerSdp)
                statusMessage = "Menyambungkan video..."
            }
        }
    }

    DisposableEffect(child.childId) {
        onDispose { stopLocalViewer(notifyRemote = false) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                status?.appName ?: "Tidak diketahui",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                            Text(
                                status?.appPackage ?: "-",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                        val isActive = status?.screenState == ScreenState.ACTIVE
                        GlassPill(selected = isActive) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    Modifier.size(8.dp).clip(CircleShape)
                                        .background(if (isActive) Success else TextSecondary)
                                )
                                Text(
                                    if (isActive) "Aktif" else "Terkunci",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = GlassBorder)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.BatteryStd, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                            Text(
                                "Baterai ${status?.batteryPercent ?: 0}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                        Text(
                            "Update ${formatTime(status?.updatedAt)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Layar Live", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        val liveColor = when (iceState) {
                            PeerConnection.IceConnectionState.CONNECTED,
                            PeerConnection.IceConnectionState.COMPLETED -> Success
                            PeerConnection.IceConnectionState.CHECKING -> Warning
                            else -> TextSecondary
                        }
                        Text(
                            streamSession?.status?.name ?: "STOPPED",
                            style = MaterialTheme.typography.labelSmall,
                            color = liveColor
                        )
                    }

                    val controller = viewerController
                    if (controller != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(9f / 16f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(BgSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    SurfaceViewRenderer(ctx).apply {
                                        init(controller.eglContext, null)
                                        setEnableHardwareScaler(true)
                                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                                        controller.attachRenderer(this)
                                    }
                                },
                                onRelease = { renderer ->
                                    controller.detachRenderer(renderer)
                                    runCatching { renderer.release() }
                                }
                            )
                            if (!hasVideoFrame) {
                                Text(
                                    statusMessage ?: "Menunggu aliran video dari HP anak...",
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(BgSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = TextSecondary)
                                Text(
                                    statusMessage ?: "Tekan tombol di bawah untuk meminta izin berbagi layar.",
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }

                    if (controller == null) {
                        GlassPill(
                            selected = true,
                            modifier = Modifier.fillMaxWidth().clickable { startViewerAsOfferer() }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Videocam, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Minta Lihat Layar", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        GlassPill(
                            modifier = Modifier.fillMaxWidth().clickable { stopLocalViewer(notifyRemote = true) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = Danger, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Hentikan Layar Live", color = Danger, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    Text(
                        "HP anak akan menampilkan notifikasi dan dialog persetujuan resmi Android sebelum layar mulai dibagikan.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityTabContent(activities: List<ActivityLogEntry>) {
    if (activities.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Belum ada riwayat aktivitas.", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(activities, key = { it.id.ifBlank { "${it.packageName}_${it.startedAt}" } }) { entry ->
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.appName.ifBlank { entry.packageName }, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(entry.packageName, color = TextSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatTime(entry.startedAt), color = Accent, style = MaterialTheme.typography.labelLarge)
                        Text(
                            entry.endedAt?.let { formatDuration(it - entry.startedAt) } ?: "Sedang aktif",
                            color = if (entry.endedAt == null) Success else TextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatThreadsContent(
    threads: List<ChatThread>,
    onOpenThread: (ChatThread) -> Unit
) {
    if (threads.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Belum ada notifikasi chat tercatat.", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(threads, key = { it.threadId }) { thread ->
            GlassCard(
                modifier = Modifier.fillMaxWidth().clickable { onOpenThread(thread) },
                padding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0x266EA8FF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (thread.isGroup) Icons.Rounded.Group else Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(thread.contactName, color = TextPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatTime(thread.lastTimestamp), color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(thread.app, color = Accent, style = MaterialTheme.typography.labelSmall)
                        Text(thread.lastMessage, color = TextSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessagesContent(
    container: AppContainer,
    familyId: String,
    childId: String,
    thread: ChatThread,
    onBack: () -> Unit
) {
    val messages by produceState<List<ChatMessage>>(emptyList(), familyId, childId, thread.threadId) {
        container.repo.observeMessages(familyId, childId, thread.threadId).collect { value = it }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = TextPrimary)
            }
            Column {
                Text(thread.contactName, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(thread.app, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(messages, key = { it.msgId }) { msg ->
                GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(msg.sender, color = Accent, style = MaterialTheme.typography.labelLarge)
                            Text(formatTime(msg.timestamp), color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(msg.text, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private fun formatTime(timestampMs: Long?): String {
    if (timestampMs == null || timestampMs <= 0L) return "-"
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))
}

private fun formatDuration(durationMs: Long): String {
    val totalMin = (durationMs.coerceAtLeast(0L) / 60_000L)
    val hours = totalMin / 60
    val mins = totalMin % 60
    return if (hours > 0) "${hours}j ${mins}m" else "${mins.coerceAtLeast(1)}m"
}
