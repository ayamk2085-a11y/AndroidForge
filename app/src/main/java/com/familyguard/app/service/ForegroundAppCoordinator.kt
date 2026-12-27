package com.familyguard.app.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.inputmethod.InputMethodManager
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.data.model.ActivityLogEntry
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.data.model.ChildStatus
import com.familyguard.app.data.model.ScreenState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Koordinator tunggal dalam satu proses agar AppUsageAccessibilityService
 * dan fallback UsageStatsManager tidak menulis log ganda.
 */
object ForegroundAppCoordinator {
    private const val TAG = "ForegroundAppCoord"
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    private val mutex = Mutex()
    private val accessibilityActive = AtomicBoolean(false)
    private val cachedBattery = AtomicInteger(-1)

    private var activePackage: String? = null
    private var activeAppName: String? = null
    private var activeLogId: String? = null
    private var activeFamilyId: String? = null
    private var activeChildId: String? = null

    @Volatile
    private var cachedIgnoredPackages: Set<String> = emptySet()
    @Volatile
    private var ignoredCacheUpdatedAt: Long = 0L
    private const val IGNORED_CACHE_TTL_MS = 60_000L

    fun setAccessibilityActive(active: Boolean) {
        accessibilityActive.set(active)
    }

    fun isAccessibilityActive(): Boolean = accessibilityActive.get()

    fun updateBatteryPercent(percent: Int) {
        if (percent in 0..100) cachedBattery.set(percent)
    }

    fun readBatteryPercent(context: Context): Int {
        val current = cachedBattery.get()
        if (current in 0..100) return current
        val bm = context.getSystemService(BatteryManager::class.java)
        val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        return if (cap in 0..100) {
            cachedBattery.set(cap)
            cap
        } else {
            0
        }
    }

    fun isScreenInteractive(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isInteractive
    }

    fun shouldIgnorePackage(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return true
        if (packageName == context.packageName || packageName == SYSTEM_UI_PACKAGE) return true
        val now = System.currentTimeMillis()
        if (now - ignoredCacheUpdatedAt > IGNORED_CACHE_TTL_MS || cachedIgnoredPackages.isEmpty()) {
            cachedIgnoredPackages = buildIgnoredPackageSet(context)
            ignoredCacheUpdatedAt = now
        }
        return packageName in cachedIgnoredPackages
    }

    fun resolveAppLabel(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
        pm.getApplicationLabel(info)?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: packageName
    }.getOrDefault(packageName)

    suspend fun onForegroundApp(
        context: Context,
        packageName: String,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (shouldIgnorePackage(context, packageName)) return
        if (!isScreenInteractive(context)) return

        val app = context.applicationContext as? FamilyGuardApp ?: return
        val prefs = app.container.prefs
        if (prefs.mode.first() != AppMode.CHILD) return
        val familyId = prefs.familyId.first()?.takeIf { it.isNotBlank() } ?: return
        val childId = prefs.childId.first()?.takeIf { it.isNotBlank() } ?: return
        val repo = app.container.repo

        mutex.withLock {
            if (activePackage == packageName && activeFamilyId == familyId && activeChildId == childId) {
                return
            }

            // Tutup log aplikasi sebelumnya jika ada
            closeActiveLocked(repo, timestampMs)

            val appName = resolveAppLabel(context, packageName)
            val newLogId = repo.appendActivity(
                familyId = familyId,
                childId = childId,
                entry = ActivityLogEntry(
                    packageName = packageName,
                    appName = appName,
                    startedAt = timestampMs,
                    endedAt = null
                )
            ).onFailure {
                Log.w(TAG, "Gagal menambah activityLog untuk $packageName", it)
            }.getOrNull()

            activePackage = packageName
            activeAppName = appName
            activeLogId = newLogId
            activeFamilyId = familyId
            activeChildId = childId

            repo.pushStatus(
                familyId = familyId,
                childId = childId,
                status = ChildStatus(
                    childId = childId,
                    appPackage = packageName,
                    appName = appName,
                    screenState = ScreenState.ACTIVE,
                    batteryPercent = readBatteryPercent(context),
                    updatedAt = timestampMs
                )
            ).onFailure {
                Log.w(TAG, "Gagal memperbarui status aktif", it)
            }
        }
    }

    suspend fun onScreenStateChanged(
        context: Context,
        screenState: ScreenState,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val app = context.applicationContext as? FamilyGuardApp ?: return
        val prefs = app.container.prefs
        if (prefs.mode.first() != AppMode.CHILD) return
        val familyId = prefs.familyId.first()?.takeIf { it.isNotBlank() } ?: return
        val childId = prefs.childId.first()?.takeIf { it.isNotBlank() } ?: return
        val repo = app.container.repo

        mutex.withLock {
            if (screenState == ScreenState.LOCKED) {
                closeActiveLocked(repo, timestampMs)
            }
            repo.pushStatus(
                familyId = familyId,
                childId = childId,
                status = ChildStatus(
                    childId = childId,
                    appPackage = if (screenState == ScreenState.LOCKED) null else activePackage,
                    appName = if (screenState == ScreenState.LOCKED) null else activeAppName,
                    screenState = screenState,
                    batteryPercent = readBatteryPercent(context),
                    updatedAt = timestampMs
                )
            ).onFailure {
                Log.w(TAG, "Gagal memperbarui status layar $screenState", it)
            }
        }
    }

    suspend fun pushBatteryHeartbeat(
        context: Context,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val app = context.applicationContext as? FamilyGuardApp ?: return
        val prefs = app.container.prefs
        if (prefs.mode.first() != AppMode.CHILD) return
        val familyId = prefs.familyId.first()?.takeIf { it.isNotBlank() } ?: return
        val childId = prefs.childId.first()?.takeIf { it.isNotBlank() } ?: return
        val repo = app.container.repo
        val screenState = if (isScreenInteractive(context)) ScreenState.ACTIVE else ScreenState.LOCKED

        mutex.withLock {
            repo.pushStatus(
                familyId = familyId,
                childId = childId,
                status = ChildStatus(
                    childId = childId,
                    appPackage = if (screenState == ScreenState.ACTIVE) activePackage else null,
                    appName = if (screenState == ScreenState.ACTIVE) activeAppName else null,
                    screenState = screenState,
                    batteryPercent = readBatteryPercent(context),
                    updatedAt = timestampMs
                )
            ).onFailure {
                Log.w(TAG, "Gagal memperbarui status baterai", it)
            }
        }
    }

    suspend fun closeCurrent(context: Context, timestampMs: Long = System.currentTimeMillis()) {
        val app = context.applicationContext as? FamilyGuardApp ?: return
        mutex.withLock {
            closeActiveLocked(app.container.repo, timestampMs)
        }
    }

    private suspend fun closeActiveLocked(
        repo: com.familyguard.app.data.repository.FamilyRepository,
        endedAt: Long
    ) {
        val fid = activeFamilyId
        val cid = activeChildId
        val logId = activeLogId
        if (!fid.isNullOrBlank() && !cid.isNullOrBlank() && !logId.isNullOrBlank()) {
            repo.closeActivity(fid, cid, logId, endedAt)
                .onFailure { Log.w(TAG, "Gagal menutup activityLog $logId", it) }
        }
        activePackage = null
        activeAppName = null
        activeLogId = null
    }

    private fun buildIgnoredPackageSet(context: Context): Set<String> {
        val ignored = mutableSetOf(context.packageName, SYSTEM_UI_PACKAGE)

        // Daftar keyboard / IME
        runCatching {
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.enabledInputMethodList?.forEach { info ->
                ignored.add(info.packageName)
            }
        }

        // Default launcher & aplikasi HOME
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val pm = context.packageManager
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolved?.activityInfo?.packageName?.let { ignored.add(it) }

            val allHomes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, 0)
            }
            allHomes.forEach { info ->
                info.activityInfo?.packageName?.let { ignored.add(it) }
            }
        }

        return ignored
    }
}
