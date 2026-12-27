package com.example.notiglass

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.notiglass.data.AppFilterEntity
import com.example.notiglass.data.NotiDatabase
import com.example.notiglass.data.NotiRepository
import com.example.notiglass.data.NotiSettings
import com.example.notiglass.data.NotificationLogEntity
import com.example.notiglass.ui.LiquidGlassBackground
import com.example.notiglass.ui.LiquidGlassNavBar
import com.example.notiglass.ui.LiquidGlassSurface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NotiGlassApp()
        }
    }
}

class NotiViewModel(context: Context) : ViewModel() {
    private val appContext = context.applicationContext
    private val repo = NotiRepository(NotiDatabase.get(appContext).dao())
    val settings = NotiSettings(appContext)

    val query = MutableStateFlow("")
    val selectedConversation = MutableStateFlow<String?>(null)

    val logs: StateFlow<List<NotificationLogEntity>> = query
        .flatMapLatest { repo.observeLogs(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversation: StateFlow<List<NotificationLogEntity>> = selectedConversation
        .flatMapLatest { key ->
            if (key == null) kotlinx.coroutines.flow.flowOf(emptyList()) else repo.observeConversation(key)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalCount: StateFlow<Int> = repo.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val filters: StateFlow<List<AppFilterEntity>> = repo.observeFilters()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setAppEnabled(pkg: String, label: String, enabled: Boolean) =
        viewModelScope.launch { repo.setAppEnabled(pkg, label, enabled) }

    fun deleteConversation(key: String) = viewModelScope.launch {
        repo.deleteConversation(key)
        selectedConversation.value = null
    }

    fun deleteApp(pkg: String) = viewModelScope.launch { repo.deleteApp(pkg) }

    fun deleteAll() = viewModelScope.launch { repo.deleteAll() }
}

class NotiViewModelFactory(private val context: Context) : androidx.lifecycle.ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = NotiViewModel(context) as T
}

@Composable
fun NotiGlassApp() {
    val context = LocalContext.current
    val vm: NotiViewModel = viewModel(factory = NotiViewModelFactory(context))
    var tab by remember { mutableIntStateOf(0) }
    val listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(context)
        .contains(context.packageName)

    LiquidGlassBackground {
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("NotiGlass", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Riwayat notifikasi lokal", color = Color.White.copy(alpha = 0.68f), fontSize = 13.sp)
                }
                StatusPill(active = listenerEnabled && vm.settings.recording)
            }
            Spacer(Modifier.height(16.dp))

            when (tab) {
                0 -> HistoryTab(vm)
                1 -> FilterTab(vm, context)
                else -> SettingsTab(vm, context, listenerEnabled)
            }
        }

        LiquidGlassNavBar(
            items = listOf(
                "Riwayat" to Icons.Rounded.History,
                "Filter App" to Icons.Rounded.Apps,
                "Pengaturan" to Icons.Rounded.Tune
            ),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .align(androidx.compose.ui.Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp)
        )
    }
}

@Composable
private fun StatusPill(active: Boolean) {
    LiquidGlassSurface(
        shape = CircleShape,
        tintColor = if (active) Color(0xFF10B981) else Color(0xFFF59E0B),
        tintAlpha = 0.16f,
        elevation = 6.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = if (active) "Pencatatan Aktif" else "Pencatatan Nonaktif",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun HistoryTab(vm: NotiViewModel) {
    val selected by vm.selectedConversation.collectAsState()
    val logs by vm.logs.collectAsState()
    val total by vm.totalCount.collectAsState()
    val conversation by vm.conversation.collectAsState()
    var search by remember { mutableStateOf("") }

    if (selected != null) {
        ConversationDetail(
            title = selected ?: "",
            messages = conversation,
            onBack = { vm.selectedConversation.value = null },
            onDelete = { vm.deleteConversation(selected ?: "") }
        )
        return
    }

    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), contentPadding = PaddingValues(18.dp)) {
        Column {
            Text("Total tercatat", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            Text("$total notifikasi", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    Spacer(Modifier.height(12.dp))
    TextField(
        value = search,
        onValueChange = {
            search = it
            vm.query.value = it
        },
        placeholder = { Text("Cari teks atau pengirim") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(12.dp))

    val grouped = logs.groupBy { it.conversationKey }
        .map { (key, items) -> key to items.first() to items.size }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 110.dp)
    ) {
        items(grouped, key = { it.first.first }) { (keyPair, count) ->
            val (key, latest) = keyPair
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth().clickable { vm.selectedConversation.value = key },
                shape = RoundedCornerShape(22.dp),
                tintAlpha = 0.08f,
                elevation = 8.dp
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "${latest.title.ifBlank { latest.appLabel }} · ${latest.appLabel}",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text("$count", color = Color(0xFFCFFAFE), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = latest.messageText,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationDetail(
    title: String,
    messages: List<NotificationLogEntity>,
    onBack: () -> Unit,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            "Kembali",
            color = Color.White,
            modifier = Modifier.clickable(onClick = onBack).padding(8.dp)
        )
        Spacer(Modifier.weight(1f))
        Icon(
            Icons.Rounded.Delete,
            contentDescription = "Hapus percakapan ini",
            tint = Color(0xFFFB7185),
            modifier = Modifier.clickable(onClick = onDelete).padding(8.dp).width(24.dp).height(24.dp)
        )
    }
    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    Spacer(Modifier.height(8.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 110.dp)) {
        items(messages, key = { it.id }) { m ->
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                tintAlpha = 0.08f,
                elevation = 4.dp
            ) {
                Column {
                    Text(m.messageText, color = Color.White, fontSize = 14.sp)
                    Text(fmt.format(Date(m.timestamp)), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun FilterTab(vm: NotiViewModel, context: Context) {
    val filters by vm.filters.collectAsState()
    val pm = context.packageManager
    val apps = remember { launcherApps(pm) }
    val enabledMap = filters.associateBy { it.appPackage }

    Text(
        "Hanya aplikasi yang Anda aktifkan di sini yang dicatat. Semua nonaktif secara default.",
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 12.sp
    )
    Spacer(Modifier.height(10.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 110.dp)) {
        items(apps, key = { it.first }) { (pkg, label) ->
            val enabled = enabledMap[pkg]?.enabled ?: false
            LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), tintAlpha = 0.08f, elevation = 4.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(label, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Switch(
                        checked = enabled,
                        onCheckedChange = { vm.setAppEnabled(pkg, label, it) }
                    )
                }
            }
        }
    }
}

private fun launcherApps(pm: PackageManager): List<Pair<String, String>> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .distinctBy { it.first }
        .sortedBy { it.second.lowercase() }
}

@Composable
private fun SettingsTab(vm: NotiViewModel, context: Context, listenerEnabled: Boolean) {
    var recording by remember { mutableStateOf(vm.settings.recording) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), tintAlpha = 0.08f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Akses notifikasi: ${if (listenerEnabled) "diberikan" else "belum diberikan"}",
                    color = Color.White, fontSize = 14.sp
                )
                Button(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                ) { Text("Buka pengaturan akses notifikasi") }
            }
        }
        LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), tintAlpha = 0.08f) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Catat notifikasi", color = Color.White, modifier = Modifier.weight(1f))
                Switch(
                    checked = recording,
                    onCheckedChange = {
                        recording = it
                        vm.settings.recording = it
                    }
                )
            }
        }
        LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), tintAlpha = 0.08f) {
            Button(
                onClick = { vm.deleteAll() },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFB7185))
            ) { Text("Hapus semua riwayat") }
        }
    }
}
