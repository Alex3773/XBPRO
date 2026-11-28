package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.R
import com.example.data.model.*
import com.example.data.remote.FirestoreErrorHandler
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Filter
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import com.example.util.HbkNotificationHelper
import com.example.util.SoundEffectsHelper
import com.example.util.ImagePersistenceHelper

data class MaintenanceModeData(
    val isActive: Boolean = false,
    val message: String = "Приложение временно недоступно.",
    val time: String = "Скоро вернёмся",
    val reason: String = "Плановое техническое обслуживание сервера",
    val startedAtEpochMs: Long = 0L,
    val endsAtEpochMs: Long = 0L,
    val autoDisable: Boolean = true,
    val updatedAtEpochMs: Long = 0L,
    val updatedBy: String = ""
) {
    fun hasTimedCountdown(): Boolean = endsAtEpochMs > 0L

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        isActive && autoDisable && endsAtEpochMs > 0L && nowMs >= endsAtEpochMs

    fun isCurrentlyBlocking(nowMs: Long = System.currentTimeMillis()): Boolean =
        isActive && !isExpired(nowMs)

    fun remainingMs(nowMs: Long = System.currentTimeMillis()): Long =
        if (endsAtEpochMs > 0L) (endsAtEpochMs - nowMs).coerceAtLeast(0L) else 0L

    fun progressFraction(nowMs: Long = System.currentTimeMillis()): Float {
        if (endsAtEpochMs <= 0L || startedAtEpochMs <= 0L || endsAtEpochMs <= startedAtEpochMs) return 0f
        val total = (endsAtEpochMs - startedAtEpochMs).toFloat()
        val elapsed = (nowMs - startedAtEpochMs).coerceIn(0L, endsAtEpochMs - startedAtEpochMs).toFloat()
        return (elapsed / total).coerceIn(0f, 1f)
    }
}

data class InAppBannerData(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val message: String,
    val author: String = "Администрация",
    val time: String = "сейчас",
    val targetScreen: String? = null,
    val targetId: String? = null,
    val isSuccessToast: Boolean = false
)

object HbkRepository {

    const val DEVELOPER_EMAIL = "sasha.evanof.2009@gmail.com"
    const val ADMIN_EMAIL_2 = "larybusiness77@gmail.com"
    private const val LEGACY_GENERAL_CHAT_ID = "college_general"
    private const val CURRENT_ACCOUNTS_EPOCH = 2L

    val ADMIN_EMAILS = setOf(
        DEVELOPER_EMAIL.lowercase(),
        ADMIN_EMAIL_2.lowercase()
    )

    private var appContext: Context? = null
    private var sharedPrefs: SharedPreferences? = null
    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    @Volatile private var lastBootstrappedAuthUid: String? = null
    private var ownUserListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var privateAccountListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var sectionsAccessListener: com.google.firebase.firestore.ListenerRegistration? = null
    private val alertedNotificationIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile private var hasReceivedInitialNotifSnapshot: Boolean = false
    private val chatMessagesListeners = java.util.concurrent.ConcurrentHashMap<String, com.google.firebase.firestore.ListenerRegistration>()
    private var listenedOwnUserId: String? = null
    @Volatile private var hasConfirmedRemoteUserDoc: Boolean = false
    @Volatile private var hasInitializedSession: Boolean = false
    @Volatile private var lastMaintenanceRefreshMs: Long = 0L
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val storageIoScope = CoroutineScope(Dispatchers.IO.limitedParallelism(1))
    private val repoInstanceId = java.util.UUID.randomUUID().toString()
    private val userWriteSeq = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val syncedUserWriteSeq = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun isRobolectricEnvironment(): Boolean =
        android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
            android.os.Build.HARDWARE.equals("robolectric", ignoreCase = true)

    private fun sanitizeFirestoreDocId(rawId: String, prefix: String = "doc"): String {
        val cleaned = rawId.trim().replace(Regex("[^a-zA-Z0-9_\\-.]"), "_").take(120)
        return cleaned.ifBlank { "${prefix}_${UUID.randomUUID().toString().take(8)}" }
    }

    private fun stableGroupScheduleDocId(groupName: String): String {
        val norm = normalizeGroupName(groupName).lowercase()
        val ascii = norm
            .replace("группа", "group")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
        val hash = norm.hashCode().toUInt().toString(16)
        return if (ascii.isNotBlank()) "sched_${ascii}_$hash" else "sched_$hash"
    }
    private val auditTimestampFormatter = object : ThreadLocal<java.text.SimpleDateFormat>() {
        override fun initialValue(): java.text.SimpleDateFormat =
            java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.getDefault())
    }

    private val _activeInAppBanner = MutableStateFlow<InAppBannerData?>(null)
    val activeInAppBanner: StateFlow<InAppBannerData?> = _activeInAppBanner.asStateFlow()

    private val _pendingRoleGrantNotice = MutableStateFlow<RoleGrantNotice?>(null)
    val pendingRoleGrantNotice: StateFlow<RoleGrantNotice?> = _pendingRoleGrantNotice.asStateFlow()
    private val seenRoleGrantIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun hasSeenRoleGrant(grantId: String): Boolean {
        if (grantId.isBlank()) return true
        if (seenRoleGrantIds.contains(grantId)) return true
        val persisted = sharedPrefs?.getStringSet("seen_role_grant_ids", emptySet()) ?: emptySet()
        return persisted.contains(grantId)
    }

    private fun markRoleGrantSeen(grantId: String) {
        if (grantId.isBlank()) return
        seenRoleGrantIds.add(grantId)
        val prefs = sharedPrefs ?: return
        val updated = HashSet(prefs.getStringSet("seen_role_grant_ids", emptySet()) ?: emptySet())
        updated.add(grantId)
        prefs.edit().putStringSet("seen_role_grant_ids", updated).apply()
    }

    private fun maybeTriggerRoleGrantNotice(notice: RoleGrantNotice?) {
        if (notice == null || notice.id.isBlank()) return
        if (hasSeenRoleGrant(notice.id)) return
        _pendingRoleGrantNotice.value = notice
    }

    fun dismissRoleGrantNotice() {
        val current = _pendingRoleGrantNotice.value
        if (current != null && current.id.isNotBlank()) {
            markRoleGrantSeen(current.id)
        }
        _pendingRoleGrantNotice.value = null
    }

    /**
     * QA preview trigger: opens the centered role-granted popup dialog for the requested role
     * without mutating any persistent user data or writing to Firestore.
     */
    fun previewRoleGrantNotice(role: UserRole) {
        val cur = _userProfile.value
        if (!cur.userRole.canUseQaTools && !cur.isDeveloper && !cur.isAdmin) return
        val previewRole = if (role == UserRole.USER) UserRole.TESTER else role
        _pendingRoleGrantNotice.value = RoleGrantNotice(
            id = "qa_preview_${previewRole.code}_${System.currentTimeMillis()}",
            roleCode = previewRole.code,
            roleTitle = previewRole.title,
            roleLevel = previewRole.level,
            grantedBy = "${cur.name.ifBlank { "QA Тестировщик" }} (QA тест)",
            grantedAtEpochMs = System.currentTimeMillis()
        )
    }

    private val _maintenanceMode = MutableStateFlow(MaintenanceModeData())
    val maintenanceMode: StateFlow<MaintenanceModeData> = _maintenanceMode.asStateFlow()

    private val _lockedSections = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val lockedSections: StateFlow<Map<String, Boolean>> = _lockedSections.asStateFlow()

    fun setSectionLocked(sectionKey: String, isLocked: Boolean) {
        if (!isCurrentUserOwnerDeveloper()) {
            Log.w("HbkRepository", "Unauthorized attempt to change section lock by ${_userProfile.value.email}")
            return
        }
        val current = _lockedSections.value.toMutableMap()
        current[sectionKey] = isLocked
        _lockedSections.value = current
        sharedPrefs?.edit()?.apply {
            putBoolean("section_locked_$sectionKey", isLocked)
            apply()
        }
        val ctx = appContext
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("system").document("sections_access")
                        .set(mapOf(sectionKey to isLocked), SetOptions.merge())
                        .await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "system/sections_access", e, "HbkRepository")
                }
            }
        }
    }

    fun isSectionLocked(sectionKey: String): Boolean {
        return _lockedSections.value[sectionKey] == true
    }

    @Volatile private var hasRemoteUsersSnapshot: Boolean = false
    @Volatile private var hasRemotePollsSnapshot: Boolean = false
    @Volatile private var hasRemoteSubstitutionsSnapshot: Boolean = false
    @Volatile private var hasRemoteGroupChatsSnapshot: Boolean = false
    @Volatile private var hasRemoteGroupsSnapshot: Boolean = false
    @Volatile private var hasRemoteTagsSnapshot: Boolean = false
    private val persistedReadNotificationIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val persistedDismissedNotificationIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun listenToSectionsAccess(context: Context) {
        if (FirestoreProvider.currentAuthUser(context) == null) return
        try {
            sectionsAccessListener?.remove()
            val db = FirestoreProvider.getDb(context)
            sectionsAccessListener = db.collection("system").document("sections_access")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "system/sections_access", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val data = snapshot.data ?: return@addSnapshotListener
                        val current = _lockedSections.value.toMutableMap()
                        val prefsEdit = sharedPrefs?.edit()
                        for ((k, v) in data) {
                            if (v is Boolean) {
                                current[k] = v
                                prefsEdit?.putBoolean("section_locked_$k", v)
                            }
                        }
                        prefsEdit?.apply()
                        _lockedSections.value = current
                    }
                }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "system/sections_access", e, "HbkRepository")
        }
    }

    private var newYearConfigListener: ListenerRegistration? = null

    private val _newYearConfig = MutableStateFlow(NewYearConfigData())
    private val _newYearPersonalPreview = MutableStateFlow(false)
    private val _newYearSnowUserEnabled = MutableStateFlow(true)
    private val _newYearCalendarTick = MutableStateFlow(java.time.LocalDate.now())

    fun isNewYearWidgetsActive(date: java.time.LocalDate = java.time.LocalDate.now()): Boolean {
        val canPreview = isCurrentUserOwnerDeveloper()
        if (canPreview && _newYearPersonalPreview.value) return true
        return when (_newYearConfig.value.modeEnum) {
            NewYearGlobalMode.FORCE_ON -> true
            NewYearGlobalMode.FORCE_OFF -> false
            NewYearGlobalMode.AUTO -> NewYearSeasonHelper.isWithinCalendarWindow(date)
        }
    }

    private fun syncNewYearLauncherIconAndWidgets(refreshWidgets: Boolean = true) {
        val ctx = appContext ?: return
        val active = isNewYearWidgetsActive(_newYearCalendarTick.value)
        com.example.util.NewYearIconCoordinator.syncLauncherIcon(
            context = ctx,
            isNewYearActive = active
        )
        if (refreshWidgets) {
            notifyWidgetsChanged()
        }
    }

    fun refreshNewYearCalendarTick() {
        val today = java.time.LocalDate.now()
        val changed = _newYearCalendarTick.value != today
        if (changed) {
            _newYearCalendarTick.value = today
        }
        syncNewYearLauncherIconAndWidgets(refreshWidgets = changed)
    }

    fun setNewYearPersonalPreview(enabled: Boolean) {
        if (!isCurrentUserOwnerDeveloper()) return
        _newYearPersonalPreview.value = enabled
        sharedPrefs?.edit()?.putBoolean("new_year_personal_preview", enabled)?.apply()
        syncNewYearLauncherIconAndWidgets(refreshWidgets = true)
    }

    fun setNewYearSnowUserEnabled(enabled: Boolean) {
        _newYearSnowUserEnabled.value = enabled
        sharedPrefs?.edit()?.putBoolean("new_year_snow_user_enabled", enabled)?.apply()
    }

    fun setNewYearGlobalMode(
        mode: NewYearGlobalMode,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val profile = _userProfile.value
        if (!isCurrentUserOwnerDeveloper()) {
            onError("Изменять глобальный режим может только разработчик")
            return
        }
        val ctx = appContext
        val authUser = ctx?.let { FirestoreProvider.currentAuthUser(it) }
        val authUid = authUser?.uid ?: profile.id
        val actorName = profile.name.ifBlank { "Администратор" }.take(120)
        val nowMs = System.currentTimeMillis()
        val optimistic = NewYearConfigData(
            mode = mode.code,
            updatedByUid = authUid,
            updatedByName = actorName,
            updatedAtEpochMs = nowMs
        )
        _newYearConfig.value = optimistic
        sharedPrefs?.edit()?.apply {
            putString("new_year_global_mode", mode.code)
            putString("new_year_updated_by_uid", authUid)
            putString("new_year_updated_by_name", actorName)
            putLong("new_year_updated_at", nowMs)
            apply()
        }
        syncNewYearLauncherIconAndWidgets(refreshWidgets = true)
        logAdminAction(
            "Новогоднее обновление",
            "Глобальный режим переключён на: ${mode.title}"
        )
        if (ctx == null || authUser == null) {
            onSuccess()
            return
        }
        storageIoScope.launch {
            try {
                val db = FirestoreProvider.getDb(ctx)
                val payload = mapOf(
                    "mode" to mode.code,
                    "updatedByUid" to authUid,
                    "updatedByName" to actorName,
                    "updatedAtEpochMs" to nowMs
                )
                db.collection("system").document("new_year_config")
                    .set(payload)
                    .await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "system/new_year_config", e, "HbkRepository")
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Не удалось сохранить режим в облаке")
                }
            }
        }
    }

    fun listenToNewYearConfig(context: Context) {
        if (FirestoreProvider.currentAuthUser(context) == null) return
        try {
            newYearConfigListener?.remove()
            val db = FirestoreProvider.getDb(context)
            newYearConfigListener = db.collection("system").document("new_year_config")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "system/new_year_config", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val mode = NewYearGlobalMode.fromCode(snapshot.getString("mode")).code
                        val updatedByUid = snapshot.getString("updatedByUid") ?: ""
                        val updatedByName = snapshot.getString("updatedByName") ?: ""
                        val updatedAt = (snapshot.get("updatedAtEpochMs") as? Number)?.toLong() ?: 0L
                        val parsed = NewYearConfigData(
                            mode = mode,
                            updatedByUid = updatedByUid,
                            updatedByName = updatedByName,
                            updatedAtEpochMs = updatedAt
                        )
                        _newYearConfig.value = parsed
                        sharedPrefs?.edit()?.apply {
                            putString("new_year_global_mode", parsed.mode)
                            putString("new_year_updated_by_uid", parsed.updatedByUid)
                            putString("new_year_updated_by_name", parsed.updatedByName)
                            putLong("new_year_updated_at", parsed.updatedAtEpochMs)
                            apply()
                        }
                        syncNewYearLauncherIconAndWidgets(refreshWidgets = true)
                    }
                }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "system/new_year_config", e, "HbkRepository")
        }
    }

    fun isCurrentUserOwnerDeveloper(): Boolean {
        val prof = _userProfile.value
        val curEmail = prof.email.trim().lowercase()
        val authEmail = FirestoreProvider.currentAuthUser(appContext)?.email?.trim()?.lowercase().orEmpty()
        return prof.userRole == UserRole.OWNER ||
                prof.isDeveloper ||
                curEmail == DEVELOPER_EMAIL.lowercase() ||
                authEmail == DEVELOPER_EMAIL.lowercase()
    }

    fun isUserAdminOrDev(): Boolean {
        val prof = _userProfile.value
        val curEmail = prof.email.trim().lowercase()
        val authEmail = FirestoreProvider.currentAuthUser(appContext)?.email?.trim()?.lowercase().orEmpty()
        return prof.isAdmin || prof.isDeveloper || prof.userRole.hasAdminPanelAccess ||
                prof.role.contains("Владелец", ignoreCase = true) ||
                prof.role.contains("Администратор", ignoreCase = true) ||
                prof.role.contains("Модератор", ignoreCase = true) ||
                prof.role.contains("Разработчик", ignoreCase = true) ||
                curEmail == DEVELOPER_EMAIL.lowercase() ||
                curEmail == ADMIN_EMAIL_2.lowercase() ||
                authEmail == DEVELOPER_EMAIL.lowercase() ||
                authEmail == ADMIN_EMAIL_2.lowercase()
    }

    private fun formatMaintenanceEndClock(epochMs: Long): String {
        if (epochMs <= 0L) return "До завершения работ"
        return try {
            val zone = java.time.ZoneId.systemDefault()
            val ldt = java.time.Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime()
            "до ${ldt.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        } catch (_: Exception) {
            "По таймеру"
        }
    }

    private fun saveMaintenanceToPrefs(data: MaintenanceModeData) {
        sharedPrefs?.edit()?.apply {
            putBoolean("maintenance_active", data.isActive)
            putString("maintenance_message", data.message)
            putString("maintenance_time", data.time)
            putString("maintenance_reason", data.reason)
            putLong("maintenance_started_at", data.startedAtEpochMs)
            putLong("maintenance_ends_at", data.endsAtEpochMs)
            putBoolean("maintenance_auto_disable", data.autoDisable)
            putLong("maintenance_updated_at", data.updatedAtEpochMs)
            putString("maintenance_updated_by", data.updatedBy)
            apply()
        }
    }

    fun updateMaintenanceMode(
        isActive: Boolean,
        message: String,
        time: String,
        reason: String = _maintenanceMode.value.reason,
        startedAtEpochMs: Long = if (isActive) (_maintenanceMode.value.startedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()) else 0L,
        endsAtEpochMs: Long = if (isActive) _maintenanceMode.value.endsAtEpochMs else 0L,
        autoDisable: Boolean = _maintenanceMode.value.autoDisable
    ) {
        if (!isCurrentUserOwnerDeveloper()) {
            Log.w("HbkRepository", "Unauthorized attempt to toggle maintenance mode by ${_userProfile.value.email}")
            return
        }
        val now = System.currentTimeMillis()
        val normalizedStart = if (isActive) (startedAtEpochMs.takeIf { it > 0L } ?: now) else 0L
        val normalizedEnd = if (isActive) endsAtEpochMs.coerceAtLeast(0L) else 0L
        val actor = _userProfile.value.email.ifBlank { _userProfile.value.name.ifBlank { "owner" } }
        val newData = MaintenanceModeData(
            isActive = isActive,
            message = message.ifBlank { "Приложение временно недоступно." },
            time = time.ifBlank { if (normalizedEnd > 0L) formatMaintenanceEndClock(normalizedEnd) else "Скоро вернёмся" },
            reason = reason.ifBlank { "Плановое техническое обслуживание сервера" },
            startedAtEpochMs = normalizedStart,
            endsAtEpochMs = normalizedEnd,
            autoDisable = autoDisable,
            updatedAtEpochMs = now,
            updatedBy = actor
        )
        _maintenanceMode.value = newData
        saveMaintenanceToPrefs(newData)

        val logTitle = if (isActive) "Включён/обновлён техперерыв" else "Отключён техперерыв"
        val logDetail = if (isActive) {
            "${newData.reason} • ${newData.time}"
        } else {
            "Доступ восстановлен"
        }
        logAdminAction(logTitle, logDetail)

        val ctx = appContext
        if (ctx != null) {
            CoroutineScope(Dispatchers.IO).launch {
                var success = false
                var attempts = 0
                while (!success && attempts < 3) {
                    attempts++
                    try {
                        val db = FirestoreProvider.getDb(ctx)
                        val maintenanceData = mapOf(
                            "isActive" to newData.isActive,
                            "message" to newData.message,
                            "time" to newData.time,
                            "reason" to newData.reason,
                            "startedAtEpochMs" to newData.startedAtEpochMs,
                            "endsAtEpochMs" to newData.endsAtEpochMs,
                            "autoDisable" to newData.autoDisable,
                            "updatedAt" to newData.updatedAtEpochMs,
                            "updatedBy" to newData.updatedBy
                        )
                        db.collection("system").document("maintenance")
                            .set(maintenanceData, SetOptions.merge())
                            .await()
                        success = true
                    } catch (e: Exception) {
                        FirestoreErrorHandler.handle(OperationType.WRITE, "system/maintenance", e, "HbkRepository")
                        if (attempts < 3) {
                            kotlinx.coroutines.delay(800L)
                        }
                    }
                }
            }
        }
    }

    fun quickStartMaintenance(
        durationMinutes: Int,
        reason: String = "Плановое техническое обслуживание сервера",
        message: String = "Проводятся плановые технические работы. Скоро вернёмся!"
    ) {
        if (!isCurrentUserOwnerDeveloper()) {
            Log.w("HbkRepository", "Unauthorized quickStartMaintenance attempt by ${_userProfile.value.email}")
            return
        }
        val now = System.currentTimeMillis()
        val endsAt = if (durationMinutes > 0) now + durationMinutes * 60_000L else 0L
        val timeLabel = if (durationMinutes > 0) {
            "${formatMaintenanceEndClock(endsAt)} ($durationMinutes мин)"
        } else {
            "До завершения работ"
        }
        updateMaintenanceMode(
            isActive = true,
            message = message,
            time = timeLabel,
            reason = reason,
            startedAtEpochMs = now,
            endsAtEpochMs = endsAt,
            autoDisable = durationMinutes > 0
        )
    }

    fun extendMaintenance(extraMinutes: Int) {
        if (!isCurrentUserOwnerDeveloper()) {
            Log.w("HbkRepository", "Unauthorized extendMaintenance attempt by ${_userProfile.value.email}")
            return
        }
        if (extraMinutes <= 0) return
        val cur = _maintenanceMode.value
        val now = System.currentTimeMillis()
        val base = maxOf(now, cur.endsAtEpochMs.takeIf { it > 0L } ?: now)
        val newEnd = base + extraMinutes * 60_000L
        val started = cur.startedAtEpochMs.takeIf { it > 0L } ?: now
        val newTime = "${formatMaintenanceEndClock(newEnd)} (+$extraMinutes мин)"
        updateMaintenanceMode(
            isActive = true,
            message = cur.message,
            time = newTime,
            reason = cur.reason,
            startedAtEpochMs = started,
            endsAtEpochMs = newEnd,
            autoDisable = true
        )
    }

    fun stopMaintenance(isAuto: Boolean = false) {
        if (!isAuto && !isCurrentUserOwnerDeveloper()) {
            Log.w("HbkRepository", "Unauthorized stopMaintenance attempt by ${_userProfile.value.email}")
            return
        }
        val cur = _maintenanceMode.value
        if (!cur.isActive) return
        val now = System.currentTimeMillis()
        val actor = if (isAuto) "auto_timer" else _userProfile.value.email.ifBlank { "owner" }
        val newData = cur.copy(
            isActive = false,
            startedAtEpochMs = 0L,
            endsAtEpochMs = 0L,
            updatedAtEpochMs = now,
            updatedBy = actor
        )
        _maintenanceMode.value = newData
        saveMaintenanceToPrefs(newData)
        logAdminAction(
            action = if (isAuto) "Автоотключение техперерыва по таймеру" else "Техперерыв завершён вручную",
            detail = cur.reason.ifBlank { "Штатный режим восстановлен" }
        )

        val ctx = appContext
        if (ctx != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    val payload = mapOf(
                        "isActive" to false,
                        "startedAtEpochMs" to 0L,
                        "endsAtEpochMs" to 0L,
                        "updatedAt" to now,
                        "updatedBy" to actor
                    )
                    db.collection("system").document("maintenance")
                        .set(payload, SetOptions.merge())
                        .await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "system/maintenance", e, "HbkRepository")
                }
            }
        }
    }

    fun checkAndAutoDisableExpiredMaintenance() {
        val cur = _maintenanceMode.value
        val now = System.currentTimeMillis()
        if (cur.isExpired(now) && isCurrentUserOwnerDeveloper()) {
            stopMaintenance(isAuto = true)
        }
    }

    private fun parseMaintenanceSnapshot(doc: com.google.firebase.firestore.DocumentSnapshot): MaintenanceModeData {
        val isActive = doc.getBoolean("isActive") ?: false
        val message = doc.getString("message") ?: "Приложение временно недоступно."
        val time = doc.getString("time") ?: "Скоро вернёмся"
        val reason = doc.getString("reason") ?: "Плановое техническое обслуживание сервера"
        val startedAt = doc.getLong("startedAtEpochMs") ?: 0L
        val endsAt = doc.getLong("endsAtEpochMs") ?: 0L
        val autoDisable = doc.getBoolean("autoDisable") ?: true
        val updatedAt = doc.getLong("updatedAt") ?: 0L
        val updatedBy = doc.getString("updatedBy") ?: ""
        return MaintenanceModeData(
            isActive = isActive,
            message = message,
            time = time,
            reason = reason,
            startedAtEpochMs = startedAt,
            endsAtEpochMs = endsAt,
            autoDisable = autoDisable,
            updatedAtEpochMs = updatedAt,
            updatedBy = updatedBy
        )
    }

    private var maintenanceListener: com.google.firebase.firestore.ListenerRegistration? = null
    private val firestoreDataListeners = mutableListOf<com.google.firebase.firestore.ListenerRegistration>()

    fun listenToMaintenanceMode(context: Context) {
        if (FirestoreProvider.currentAuthUser(context) == null) return
        try {
            maintenanceListener?.remove()
            val db = FirestoreProvider.getDb(context)
            maintenanceListener = db.collection("system").document("maintenance")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "system/maintenance", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val parsed = parseMaintenanceSnapshot(snapshot)
                        if (parsed != _maintenanceMode.value) {
                            _maintenanceMode.value = parsed
                            saveMaintenanceToPrefs(parsed)
                        }
                        checkAndAutoDisableExpiredMaintenance()
                    }
                }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "system/maintenance", e, "HbkRepository")
        }
    }

    @Volatile
    private var isRefreshingMaintenance = false

    fun refreshMaintenanceMode(force: Boolean = false) {
        val context = appContext ?: return
        val now = System.currentTimeMillis()
        if (!force && (now - lastMaintenanceRefreshMs) < 10_000L) return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        isRefreshingMaintenance = true
        lastMaintenanceRefreshMs = now
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val doc = db.collection("system").document("maintenance").get().await()
                if (doc.exists()) {
                    val parsed = parseMaintenanceSnapshot(doc)
                    if (parsed != _maintenanceMode.value) {
                        _maintenanceMode.value = parsed
                        saveMaintenanceToPrefs(parsed)
                    }
                    checkAndAutoDisableExpiredMaintenance()
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.GET, "system/maintenance", e, "HbkRepository")
            } finally {
                isRefreshingMaintenance = false
            }
        }
    }

    fun showInAppBanner(
        title: String,
        message: String,
        author: String = "Администрация",
        time: String = "сейчас",
        targetScreen: String? = null,
        targetId: String? = null,
        isSuccessToast: Boolean = false
    ) {
        _activeInAppBanner.value = InAppBannerData(
            title = title,
            message = message,
            author = author,
            time = time,
            targetScreen = targetScreen,
            targetId = targetId,
            isSuccessToast = isSuccessToast
        )
    }

    fun dismissInAppBanner() {
        _activeInAppBanner.value = null
    }

    private val _tagsList = MutableStateFlow<List<UserTag>>(
        listOf(
            UserTag("t_dev", "Разработчик", "#FFD700", "Создатель приложения ХБ", listOf("ALL", "ADMIN", "TAGS")),
            UserTag("t_admin", "Администратор", "#00FF66", "Управление колледжем", listOf("ADMIN", "SUBSTITUTIONS")),
            UserTag("t_mod", "Модератор", "#00E5FF", "Модерация чата", listOf("MODERATE_CHAT")),
            UserTag("t_vip", "VIP", "#BF00FF", "Особый статус студента", listOf("VIP_ACCESS")),
            UserTag("t_regular", "Постоянный", "#FF9100", "Активный участник сообщества", emptyList()),
            UserTag("t_verified", "Проверенный", "#38EF7D", "Подтверждённый студент колледжа", emptyList())
        )
    )
    val tagsList: StateFlow<List<UserTag>> = _tagsList.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _currentGroup = MutableStateFlow("Группа 9")
    val currentGroup: StateFlow<String> = _currentGroup.asStateFlow()

    fun getTodayDayOfWeek(): DayOfWeekEnum {
        return try {
            when (java.time.LocalDate.now().dayOfWeek) {
                java.time.DayOfWeek.MONDAY -> DayOfWeekEnum.MON
                java.time.DayOfWeek.TUESDAY -> DayOfWeekEnum.TUE
                java.time.DayOfWeek.WEDNESDAY -> DayOfWeekEnum.WED
                java.time.DayOfWeek.THURSDAY -> DayOfWeekEnum.THU
                java.time.DayOfWeek.FRIDAY -> DayOfWeekEnum.FRI
                else -> DayOfWeekEnum.MON
            }
        } catch (_: Exception) {
            DayOfWeekEnum.MON
        }
    }

    private val _selectedDay = MutableStateFlow(getTodayDayOfWeek())
    val selectedDay: StateFlow<DayOfWeekEnum> = _selectedDay.asStateFlow()

    fun syncDayOfWeekWithToday() {
        _selectedDay.value = getTodayDayOfWeek()
    }

    // All college groups across 1st, 2nd, and 3rd Courses
    private val _groups = MutableStateFlow<List<CollegeGroup>>(CollegeSchedulesData.defaultGroups)
    val groups: StateFlow<List<CollegeGroup>> = _groups.asStateFlow()

    private fun createLesson(num: Int, subject: String, room: String, course: Int = 2): Lesson =
        CollegeSchedulesData.createLesson(num, subject, room, course)


    fun normalizeGroupName(name: String): String =
        name.replace("№", "").replace("\\s+".toRegex(), " ").trim()

    fun getCourseForGroup(groupName: String): Int {
        val norm = normalizeGroupName(groupName)
        return _groups.value.find { normalizeGroupName(it.name) == norm }?.course
            ?: CollegeSchedulesData.defaultGroups.find { normalizeGroupName(it.name) == norm }?.course
            ?: 2
    }

    fun hasActiveSubstitutionsFor(groupName: String, day: DayOfWeekEnum): Boolean {
        val norm = normalizeGroupName(groupName)
        return _substitutions.value.any {
            normalizeGroupName(it.group) == norm && it.day == day && !it.isExpired
        }
    }

    fun notifyWidgetsChanged() {
        val ctx = appContext ?: return
        try {
            com.example.widget.WidgetUpdateCoordinator.refreshAllWidgets(ctx)
        } catch (_: Throwable) {
        }
    }

    // Base schedules for each group across all 5 weekdays (delegated to CollegeSchedulesData)
    private val baseGroupSchedules: Map<String, Map<DayOfWeekEnum, List<Lesson>>> = CollegeSchedulesData.baseSchedules


    private val customGroupSchedules = mutableMapOf<String, MutableMap<DayOfWeekEnum, MutableList<Lesson>>>()

    private val _schedules = MutableStateFlow<Map<DayOfWeekEnum, List<Lesson>>>(emptyMap())
    val schedules: StateFlow<Map<DayOfWeekEnum, List<Lesson>>> = _schedules.asStateFlow()

    private val _scheduleRevision = MutableStateFlow(0)
    val scheduleRevision: StateFlow<Int> = _scheduleRevision.asStateFlow()

    private val _substitutions = MutableStateFlow<List<Substitution>>(emptyList())
    val substitutions: StateFlow<List<Substitution>> = _substitutions.asStateFlow()

    private val _notifications = MutableStateFlow<List<AppNotification>>(emptyList())
    val notifications: StateFlow<List<AppNotification>> = _notifications.asStateFlow()

    private val _userProfile = MutableStateFlow(
        UserProfile(
            username = "",
            name = "",
            group = "Группа 9",
            telegram = "",
            email = "",
            role = "Гость",
            isAdmin = false,
            isDeveloper = false,
            isAuthenticated = false,
            avatarId = ""
        )
    )
    val userProfile: StateFlow<UserProfile> = _userProfile.asStateFlow()

    private val _typingUsers = MutableStateFlow<List<TypingStatus>>(emptyList())
    val typingUsers: StateFlow<List<TypingStatus>> = _typingUsers.asStateFlow()

    private val _friendsList = MutableStateFlow<List<String>>(emptyList())
    val friendsList: StateFlow<List<String>> = _friendsList.asStateFlow()

    private val _blackList = MutableStateFlow<List<String>>(emptyList())
    val blackList: StateFlow<List<String>> = _blackList.asStateFlow()

    private val _polls = MutableStateFlow<List<AppPoll>>(emptyList())
    val polls: StateFlow<List<AppPoll>> = _polls.asStateFlow()

    private val _chatAccessRequests = MutableStateFlow<List<ChatAccessRequest>>(emptyList())
    val chatAccessRequests: StateFlow<List<ChatAccessRequest>> = _chatAccessRequests.asStateFlow()

    private val _userReports = MutableStateFlow<List<UserReport>>(emptyList())
    val userReports: StateFlow<List<UserReport>> = _userReports.asStateFlow()

    private val _supportTickets = MutableStateFlow<List<SupportTicket>>(emptyList())
    val supportTickets: StateFlow<List<SupportTicket>> = _supportTickets.asStateFlow()

    private val _studentPass = MutableStateFlow<StudentPassRecord?>(null)
    val studentPass: StateFlow<StudentPassRecord?> = _studentPass.asStateFlow()

    private val _selectedPassCardDesign = MutableStateFlow(PassCardDesign.CYBER_NEON)
    val selectedPassCardDesign: StateFlow<PassCardDesign> = _selectedPassCardDesign.asStateFlow()

    private val _appThemeMode = MutableStateFlow(com.example.ui.theme.AppThemeMode.MONOCHROME)
    val appThemeMode: StateFlow<com.example.ui.theme.AppThemeMode> = _appThemeMode.asStateFlow()

    val newYearState: StateFlow<NewYearSeasonState> = combine(
        _newYearConfig,
        _newYearPersonalPreview,
        _newYearSnowUserEnabled,
        _userProfile,
        _newYearCalendarTick
    ) { config, personalPreview, snowEnabled, profile, today ->
        val authEmail = FirestoreProvider.currentAuthUser(appContext)?.email?.trim().orEmpty()
        val isOwnerDev = profile.userRole == UserRole.OWNER ||
            profile.isDeveloper ||
            profile.email.trim().equals(DEVELOPER_EMAIL, ignoreCase = true) ||
            authEmail.equals(DEVELOPER_EMAIL, ignoreCase = true)
        NewYearSeasonState(
            globalMode = config.modeEnum,
            isPersonalPreviewEnabled = isOwnerDev && personalPreview,
            canUsePersonalPreview = isOwnerDev,
            canManageGlobalMode = isOwnerDev,
            isSnowEffectsUserEnabled = snowEnabled,
            isWithinCalendarWindow = NewYearSeasonHelper.isWithinCalendarWindow(today),
            updatedByName = config.updatedByName,
            updatedAtEpochMs = config.updatedAtEpochMs
        )
    }.stateIn(
        storageIoScope,
        SharingStarted.Eagerly,
        NewYearSeasonState(isWithinCalendarWindow = NewYearSeasonHelper.isWithinCalendarWindow())
    )

    val effectivePassCardDesign: StateFlow<PassCardDesign> = combine(
        _selectedPassCardDesign,
        newYearState
    ) { design, nyState ->
        if (design.isSeasonalNewYear && !nyState.isActiveForCurrentUser) {
            PassCardDesign.CYBER_NEON
        } else {
            design
        }
    }.stateIn(storageIoScope, SharingStarted.Eagerly, PassCardDesign.CYBER_NEON)

    val effectiveAppThemeMode: StateFlow<com.example.ui.theme.AppThemeMode> = combine(
        _appThemeMode,
        newYearState
    ) { mode, nyState ->
        if (mode.isSeasonalNewYear && !nyState.isActiveForCurrentUser) {
            com.example.ui.theme.AppThemeMode.MIDNIGHT_BLUE
        } else {
            mode
        }
    }.stateIn(storageIoScope, SharingStarted.Eagerly, com.example.ui.theme.AppThemeMode.MONOCHROME)

    private val _uiCustomization = MutableStateFlow(com.example.ui.theme.AppUiCustomization())
    val uiCustomization: StateFlow<com.example.ui.theme.AppUiCustomization> = _uiCustomization.asStateFlow()

    private val _hidePastLessons = MutableStateFlow(false)
    val hidePastLessons: StateFlow<Boolean> = _hidePastLessons.asStateFlow()

    private val _vibrateOnBell = MutableStateFlow(true)
    val vibrateOnBell: StateFlow<Boolean> = _vibrateOnBell.asStateFlow()

    private val _nfcVibrationEnabled = MutableStateFlow(true)
    val nfcVibrationEnabled: StateFlow<Boolean> = _nfcVibrationEnabled.asStateFlow()

    private val _nfcVibrationLevel = MutableStateFlow("Средняя")
    val nfcVibrationLevel: StateFlow<String> = _nfcVibrationLevel.asStateFlow()

    private val _nfcSoundEnabled = MutableStateFlow(true)
    val nfcSoundEnabled: StateFlow<Boolean> = _nfcSoundEnabled.asStateFlow()

    private val _nfcAutoOpenOnLaunch = MutableStateFlow(false)
    val nfcAutoOpenOnLaunch: StateFlow<Boolean> = _nfcAutoOpenOnLaunch.asStateFlow()

    private val _quickTileEnabled = MutableStateFlow(true)
    val quickTileEnabled: StateFlow<Boolean> = _quickTileEnabled.asStateFlow()

    private val _lessonReminderMinutes = MutableStateFlow(5)
    val lessonReminderMinutes: StateFlow<Int> = _lessonReminderMinutes.asStateFlow()

    private val _autoSilentDuringClasses = MutableStateFlow(false)
    val autoSilentDuringClasses: StateFlow<Boolean> = _autoSilentDuringClasses.asStateFlow()

    private val _scheduleFontSize = MutableStateFlow("Обычный")
    val scheduleFontSize: StateFlow<String> = _scheduleFontSize.asStateFlow()

    private val _defaultHomeScreen = MutableStateFlow("Расписание")
    val defaultHomeScreen: StateFlow<String> = _defaultHomeScreen.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _isOtherSessionActive = MutableStateFlow(true)
    val isOtherSessionActive: StateFlow<Boolean> = _isOtherSessionActive.asStateFlow()

    fun terminateOtherSessions() {
        _isOtherSessionActive.value = false
        sharedPrefs?.edit()?.putBoolean("other_session_active", false)?.apply()
        logAdminAction("Завершение сеансов", "Все другие активные сеансы были завершены пользователем")
    }

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
        com.example.util.RadioManager.onAppForegroundChanged(inForeground)
    }

    // Real users only - mock test users removed
    private val _usersList = MutableStateFlow<List<AppUser>>(emptyList())
    val usersList: StateFlow<List<AppUser>> = _usersList.asStateFlow()
    val usersById: StateFlow<Map<String, AppUser>> = _usersList
        .map { list -> list.associateBy { it.id } }
        .stateIn(storageIoScope, SharingStarted.Eagerly, emptyMap())

    private val _administrators = MutableStateFlow<List<String>>(
        listOf(
            "$DEVELOPER_EMAIL (Владелец • Разработчик 👑)",
            "$ADMIN_EMAIL_2 (Главный администратор 🛡️)"
        )
    )
    val administrators: StateFlow<List<String>> = _administrators.asStateFlow()

    private val _adminLogs = MutableStateFlow<List<AdminLogItem>>(emptyList())
    val adminLogs: StateFlow<List<AdminLogItem>> = _adminLogs.asStateFlow()

    init {
        recalculateSchedules()
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val prefs = context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
        sharedPrefs = prefs
        if (hasInitializedSession && prefs.contains("stat_app_visits")) {
            registerAuthStateListenerIfNeeded(appCtx)
            if (firestoreDataListeners.isEmpty() && FirestoreProvider.currentAuthUser(appCtx) != null) {
                loadFirestoreData()
            }
            AppNewsRepository.refreshListener()
            TeacherRepository.refreshListener()
            ClassroomRepository.refreshListener()
            return
        }
        if (!prefs.contains("stat_app_visits")) {
            detachAllFirestoreListeners()
            lastBootstrappedAuthUid = null
            userWriteSeq.clear()
            syncedUserWriteSeq.clear()
            seenRoleGrantIds.clear()
            _pendingRoleGrantNotice.value = null
            hasRemoteUsersSnapshot = false
            hasRemoteGroupsSnapshot = false
            hasRemoteTagsSnapshot = false
            _usersList.value = emptyList()
        } else {
            val savedSeen = prefs.getStringSet("seen_role_grant_ids", emptySet()) ?: emptySet()
            seenRoleGrantIds.addAll(savedSeen)
        }
        hasInitializedSession = true
        com.example.util.ImageCacheHelper.init(appCtx)
        HbkNotificationHelper.createNotificationChannels(appCtx)
        loadFromStorage()

        // Track app visits and active days for user stats
        val currentVisits = prefs.getInt("stat_app_visits", 0)
        val updatedVisits = currentVisits + 1
        prefs.edit().putInt("stat_app_visits", updatedVisits).apply()

        val todayStr = try { java.time.LocalDate.now().toString() } catch (_: Exception) { "2026-10-31" }
        val activeDaysSet = prefs.getStringSet("stat_active_days", emptySet())?.toMutableSet() ?: mutableSetOf()
        activeDaysSet.add(todayStr)
        prefs.edit().putStringSet("stat_active_days", activeDaysSet).apply()

        val updatedStats = _userProfile.value.userStats.copy(
            appVisits = updatedVisits,
            activeDays = activeDaysSet.size,
            viewedNews = com.example.data.repository.AppNewsRepository.readNewsIds.value.size,
            lastActiveEpochMs = System.currentTimeMillis()
        )
        _userProfile.value = _userProfile.value.copy(userStats = updatedStats)

        recalculateSchedules()
        syncNewYearLauncherIconAndWidgets(refreshWidgets = false)
        TeacherRepository.init(appCtx)
        ClassroomRepository.init(appCtx)
        registerAuthStateListenerIfNeeded(appCtx)
        val existingAuthUser = FirestoreProvider.currentAuthUser(appCtx)
        if (existingAuthUser != null) {
            bootstrapAuthenticatedSession(existingAuthUser, forceReattach = true)
        }

        // Permanent cleanup of legacy General College Chat messages and Firestore data
        val filteredChats = _chatMessages.value.filter { it.recipientId != LEGACY_GENERAL_CHAT_ID && it.senderId != LEGACY_GENERAL_CHAT_ID }
        if (filteredChats.size != _chatMessages.value.size) {
            _chatMessages.value = filteredChats
        }
        if (existingAuthUser != null) {
            appContext?.let { ctx ->
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = FirestoreProvider.getDb(ctx)
                        db.collection("chats").document(LEGACY_GENERAL_CHAT_ID).delete().await()
                    } catch (_: Exception) {}
                }
            }
        }
    }

    private fun detachAllFirestoreListeners() {
        firestoreDataListeners.forEach {
            try { it.remove() } catch (_: Exception) {}
        }
        firestoreDataListeners.clear()
        try { ownUserListener?.remove() } catch (_: Exception) {}
        ownUserListener = null
        listenedOwnUserId = null
        try { privateAccountListener?.remove() } catch (_: Exception) {}
        privateAccountListener = null
        try { maintenanceListener?.remove() } catch (_: Exception) {}
        maintenanceListener = null
        try { sectionsAccessListener?.remove() } catch (_: Exception) {}
        sectionsAccessListener = null
        try { newYearConfigListener?.remove() } catch (_: Exception) {}
        newYearConfigListener = null
        chatMessagesListeners.values.forEach {
            try { it.remove() } catch (_: Exception) {}
        }
        chatMessagesListeners.clear()
        AppNewsRepository.detachListeners()
        TeacherRepository.detachListeners()
        ClassroomRepository.detachListeners()
    }

    private fun registerAuthStateListenerIfNeeded(appCtx: Context) {
        if (isRobolectricEnvironment() || !FirestoreProvider.isFirebaseAvailable(appCtx)) return
        if (authStateListener != null) return
        try {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                val user = auth.currentUser
                if (user != null) {
                    bootstrapAuthenticatedSession(user, forceReattach = firestoreDataListeners.isEmpty())
                } else {
                    lastBootstrappedAuthUid = null
                    detachAllFirestoreListeners()
                    if (_userProfile.value.isAuthenticated) {
                        _userProfile.value = _userProfile.value.copy(isAuthenticated = false)
                        sharedPrefs?.edit()?.putBoolean("user_is_authenticated", false)?.apply()
                    }
                }
            }
            FirebaseAuth.getInstance().addAuthStateListener(listener)
            authStateListener = listener
        } catch (e: Exception) {
            Log.w("HbkRepository", "Unable to register Firebase AuthStateListener: ${e.message}")
        }
    }

    private fun bootstrapAuthenticatedSession(
        fbUser: com.google.firebase.auth.FirebaseUser,
        forceReattach: Boolean = false
    ) {
        val ctx = appContext ?: return
        if (!FirestoreProvider.isFirebaseAvailable(ctx)) return
        val uid = fbUser.uid.takeIf { it.isNotBlank() } ?: return
        if (!forceReattach && lastBootstrappedAuthUid == uid && firestoreDataListeners.isNotEmpty()) {
            return
        }
        lastBootstrappedAuthUid = uid

        val email = fbUser.email?.trim().orEmpty().ifBlank { _userProfile.value.email }
        val lowerEmail = email.lowercase()
        val isDev = lowerEmail == DEVELOPER_EMAIL.lowercase()
        val isPresetSuperAdmin = lowerEmail == ADMIN_EMAIL_2.lowercase()

        val prefs = sharedPrefs
        if (prefs != null && prefs.getLong("epoch2_recovery_v1", 0L) < 1L) {
            prefs.edit().putLong("epoch2_recovery_v1", 1L).apply()
            if (prefs.getBoolean("user_is_deleted", false)) {
                prefs.edit().putBoolean("user_is_deleted", false).apply()
            }
        }

        val cur = _userProfile.value
        val nextRole = when {
            isDev -> "Владелец • Разработчик"
            isPresetSuperAdmin && cur.userRole.level < UserRole.SUPER_ADMIN.level -> "Главный администратор"
            cur.role.isNotBlank() && cur.role != "Гость" -> cur.role
            else -> "Ученик • ${cur.group}"
        }
        val nextRoleEnum = UserRole.fromString(nextRole)
        val nextIsAdmin = isDev || isPresetSuperAdmin || cur.isAdmin || nextRoleEnum.isAdmin
        val recoveredDeleted = if (isDev) false else (prefs?.getBoolean("user_is_deleted", false) == true && cur.isDeleted)

        val updatedCur = cur.copy(
            id = uid,
            email = email,
            role = nextRole,
            isAdmin = nextIsAdmin,
            isDeveloper = isDev || cur.isDeveloper,
            isAuthenticated = true,
            isDeleted = recoveredDeleted,
            isProfileCompleted = if (isDev) true else cur.isProfileCompleted,
            chatAccessGranted = isDev || nextIsAdmin || nextRoleEnum.hasAdminPanelAccess || cur.chatAccessGranted,
            chatAccessStatus = if (isDev || nextIsAdmin || nextRoleEnum.hasAdminPanelAccess) "approved" else cur.chatAccessStatus
        )
        if (updatedCur != cur) {
            _userProfile.value = updatedCur
            prefs?.edit()
                ?.putString("user_id", uid)
                ?.putString("user_email", email)
                ?.putBoolean("user_is_authenticated", true)
                ?.putBoolean("user_is_admin", nextIsAdmin)
                ?.putBoolean("user_is_developer", isDev || cur.isDeveloper)
                ?.apply()
            saveUserProfileToStorage()
        }

        storageIoScope.launch {
            try {
                val db = FirestoreProvider.getDb(ctx)
                if (isDev || isPresetSuperAdmin) {
                    try {
                        db.collection("admins").document(uid).set(
                            mapOf(
                                "uid" to uid,
                                "email" to email,
                                "role" to (if (isDev) "OWNER" else "SUPER_ADMIN"),
                                "grantedAtMs" to System.currentTimeMillis()
                            ),
                            SetOptions.merge()
                        ).await()
                    } catch (e: Exception) {
                        FirestoreErrorHandler.handle(OperationType.WRITE, "admins/$uid", e, "HbkRepository")
                    }
                }

                val remoteSnap = try {
                    db.collection("users").document(uid).get().await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.GET, "users/$uid", e, "HbkRepository")
                    null
                }

                if (remoteSnap != null && remoteSnap.exists()) {
                    hasConfirmedRemoteUserDoc = true
                    val data = remoteSnap.data ?: emptyMap()
                    val remoteDeleted = data["isDeleted"] as? Boolean ?: false
                    val remoteRoleCode = (data["userRoleCode"] as? String).orEmpty()
                    val remoteRoleStr = (data["role"] as? String).orEmpty()
                    val remoteRoleEnum = UserRole.fromString(remoteRoleCode.ifBlank { remoteRoleStr })
                    val remoteIsAdmin = isDev || isPresetSuperAdmin ||
                        (data["isAdmin"] as? Boolean == true) ||
                        remoteRoleEnum.isAdmin

                    if (remoteDeleted && !isDev) {
                        withContext(Dispatchers.Main) {
                            _userProfile.value = _userProfile.value.copy(isDeleted = true)
                            prefs?.edit()?.putBoolean("user_is_deleted", true)?.apply()
                            saveUserProfileToStorage()
                        }
                        return@launch
                    } else {
                        val latest = _userProfile.value
                        val resolvedRole = when {
                            isDev -> "Владелец • Разработчик"
                            remoteRoleStr.isNotBlank() && UserRole.fromString(remoteRoleStr) != UserRole.USER -> remoteRoleStr
                            isPresetSuperAdmin -> "Главный администратор"
                            remoteRoleStr.isNotBlank() -> remoteRoleStr
                            else -> latest.role
                        }
                        val reconciled = latest.copy(
                            role = resolvedRole,
                            isAdmin = remoteIsAdmin,
                            isDeleted = false,
                            chatAccessGranted = isDev || remoteIsAdmin || remoteRoleEnum.hasAdminPanelAccess || (data["chatAccessGranted"] as? Boolean ?: latest.chatAccessGranted),
                            chatAccessStatus = if (isDev || remoteIsAdmin || remoteRoleEnum.hasAdminPanelAccess) "approved" else ((data["chatAccessStatus"] as? String) ?: latest.chatAccessStatus)
                        )
                        if (reconciled != latest) {
                            withContext(Dispatchers.Main) {
                                _userProfile.value = reconciled
                                prefs?.edit()?.putBoolean("user_is_deleted", false)?.apply()
                                saveUserProfileToStorage()
                            }
                        }
                    }
                } else if (remoteSnap != null && !remoteSnap.exists()) {
                    // Self-heal missing /users/{uid} document after legacy wipe or incomplete registration
                    val latest = _userProfile.value
                    val shouldSelfHeal = isDev || isPresetSuperAdmin || latest.isProfileCompleted ||
                        (prefs?.getBoolean("profile_completed", false) == true)
                    if (shouldSelfHeal) {
                        withContext(Dispatchers.Main) {
                            _userProfile.value = _userProfile.value.copy(isDeleted = false)
                            prefs?.edit()?.putBoolean("user_is_deleted", false)?.apply()
                        }
                        syncUserProfileToFirestoreBlocking(_userProfile.value)
                    }
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.GET, "users/$uid", e, "HbkRepository")
            }

            withContext(Dispatchers.Main) {
                loadFirestoreData(forceReattach = true)
                AppNewsRepository.refreshListener(force = true)
                TeacherRepository.refreshListener(force = true)
                ClassroomRepository.refreshListener(force = true)
            }
        }
    }

    /**
     * Lightweight initialization for background desktop AppWidgetProviders.
     * Restores persisted theme, group, custom schedule edits, and substitutions
     * without incrementing app visit counters.
     */
    fun ensureInitializedForWidgets(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        if (sharedPrefs == null) {
            sharedPrefs = context.applicationContext.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
            loadFromStorage(asyncHeavyCaches = false)
        } else {
            loadSubstitutionsFromStorage()
        }
        syncDayOfWeekWithToday()
        recalculateSchedules(notifyWidgets = false)
    }

    private fun saveUserProfileToStorage() {
        val prefs = sharedPrefs?.edit() ?: return
        val profile = _userProfile.value
        prefs.putString("user_id", profile.id)
        prefs.putString("user_name", profile.name)
        prefs.putString("user_email", profile.email)
        prefs.putString("user_group", profile.group)
        prefs.putString("user_role", profile.role)
        prefs.putBoolean("user_is_admin", profile.isAdmin || profile.userRole.isAdmin)
        prefs.putBoolean("user_is_developer", profile.isDeveloper || profile.email.equals(DEVELOPER_EMAIL, ignoreCase = true))
        prefs.putString("user_telegram", profile.telegram)
        prefs.putString("user_steam", profile.steam)
        prefs.putString("user_vk", profile.vk)
        prefs.putString("user_tiktok", profile.tiktok)
        prefs.putString("user_username", profile.username)
        prefs.putString("user_bio", profile.description)
        prefs.putString("user_status", profile.statusText)
        prefs.putString("user_banner_uri", profile.bannerUri)
        prefs.putString("user_banner_preset", profile.bannerPreset)
        prefs.putString("user_banner_appear_effect", profile.bannerAppearEffect)
        prefs.putBoolean("user_is_live_banner", profile.isLiveBanner)
        prefs.putBoolean("user_is_live_avatar", profile.isLiveAvatar)
        prefs.putString("user_avatar", profile.avatarId)
        prefs.putString("user_avatar_effect", profile.avatarEffect)
        prefs.putString("user_avatar_appear_effect", profile.avatarAppearEffect)
        prefs.putString("user_avatar_frame", profile.avatarFrame)
        prefs.putString("user_avatar_shape", profile.avatarShape)
        prefs.putString("user_profile_effect", profile.profileEffect)
        prefs.putString("user_profile_border_effect", profile.profileBorderEffect)
        prefs.putString("user_about_glow_effect", profile.aboutGlowEffect)
        prefs.putBoolean("user_profile_effect_enabled", profile.isProfileEffectEnabled)
        prefs.putBoolean("user_avatar_effect_enabled", profile.isAvatarEffectEnabled)
        prefs.putFloat("user_effect_intensity", profile.effectIntensity)
        prefs.putString("user_profile_badge", profile.profileBadge)
        prefs.putString("user_profile_background", profile.profileBackground)
        prefs.putString("user_active_effects", profile.activeEffects.joinToString(","))
        prefs.putBoolean("user_power_save", profile.isPowerSaveMode)
        prefs.putBoolean("user_chat_access", profile.chatAccessGranted)
        prefs.putString("user_chat_access_status", profile.chatAccessStatus)
        prefs.putBoolean("user_is_blocked", profile.isBlocked)
        if (!profile.blockReason.isNullOrBlank()) {
            prefs.putString("user_block_reason", profile.blockReason)
        } else {
            prefs.remove("user_block_reason")
        }
        if (!profile.blockExpiresAt.isNullOrBlank()) {
            prefs.putString("user_block_expires_at", profile.blockExpiresAt)
        } else {
            prefs.remove("user_block_expires_at")
        }
        val expiresEpoch = profile.blockExpiresEpochMs
        if (expiresEpoch != null && expiresEpoch > 0L) {
            prefs.putLong("user_block_expires_epoch_ms", expiresEpoch)
        } else {
            prefs.remove("user_block_expires_epoch_ms")
        }
        prefs.putString("user_profile_music_title", profile.profileMusic?.title ?: "")
        prefs.putString("user_profile_music_artist", profile.profileMusic?.artist ?: "")
        prefs.putString("user_profile_music_url", profile.profileMusic?.audioUrl ?: "")
        prefs.apply()
    }

    private fun loadFromStorage(asyncHeavyCaches: Boolean = true) {
        val prefs = sharedPrefs ?: return

        persistedReadNotificationIds.clear()
        persistedReadNotificationIds.addAll(prefs.getStringSet("read_notification_ids", emptySet()) ?: emptySet())
        persistedDismissedNotificationIds.clear()
        persistedDismissedNotificationIds.addAll(prefs.getStringSet("dismissed_notification_ids", emptySet()) ?: emptySet())

        val savedTheme = prefs.getString("app_theme_mode", "BLACK_SILVER") ?: "BLACK_SILVER"
        _appThemeMode.value = com.example.ui.theme.AppThemeMode.fromString(savedTheme)
        _uiCustomization.value = com.example.ui.theme.AppUiCustomization(
            accentOverride = com.example.ui.theme.AppAccentOverride.THEME_DEFAULT,
            cornerStyle = com.example.ui.theme.UiCornerStyle.fromId(prefs.getString("ui_corner_style", "classic")),
            borderStyle = com.example.ui.theme.UiBorderStyle.CRISP,
            navBarStyle = com.example.ui.theme.UiNavBarStyle.FLOATING_CAPSULE,
            fontStyle = com.example.ui.theme.UiFontStyle.SYSTEM,
            scheduleDensity = com.example.ui.theme.ScheduleDensityMode.fromId(prefs.getString("ui_schedule_density", "standard"))
        )
        _hidePastLessons.value = prefs.getBoolean("hide_past_lessons", false)
        _vibrateOnBell.value = prefs.getBoolean("vibrate_on_bell", true)
        _nfcVibrationEnabled.value = prefs.getBoolean("nfc_vibration_enabled", true)
        _nfcVibrationLevel.value = prefs.getString("nfc_vibration_level", "Средняя") ?: "Средняя"
        _nfcSoundEnabled.value = prefs.getBoolean("nfc_sound_enabled", true)
        _nfcAutoOpenOnLaunch.value = prefs.getBoolean("nfc_auto_open_launch", false)
        _quickTileEnabled.value = prefs.getBoolean("quick_tile_enabled", true)
        _lessonReminderMinutes.value = prefs.getInt("lesson_reminder_minutes", 5)
        _autoSilentDuringClasses.value = prefs.getBoolean("auto_silent_during_classes", false)
        _scheduleFontSize.value = prefs.getString("schedule_font_size", "Обычный") ?: "Обычный"
        _defaultHomeScreen.value = prefs.getString("default_home_screen", "Расписание") ?: "Расписание"
        _isOtherSessionActive.value = prefs.getBoolean("other_session_active", true)

        val maintenanceActive = prefs.getBoolean("maintenance_active", false)
        val maintenanceMessage = prefs.getString("maintenance_message", "Приложение временно недоступно.") ?: "Приложение временно недоступно."
        val maintenanceTime = prefs.getString("maintenance_time", "Скоро вернёмся") ?: "Скоро вернёмся"
        val maintenanceReason = prefs.getString("maintenance_reason", "Плановое техническое обслуживание сервера") ?: "Плановое техническое обслуживание сервера"
        val maintenanceStartedAt = prefs.getLong("maintenance_started_at", 0L)
        val maintenanceEndsAt = prefs.getLong("maintenance_ends_at", 0L)
        val maintenanceAutoDisable = prefs.getBoolean("maintenance_auto_disable", true)
        val maintenanceUpdatedAt = prefs.getLong("maintenance_updated_at", 0L)
        val maintenanceUpdatedBy = prefs.getString("maintenance_updated_by", "") ?: ""
        _maintenanceMode.value = MaintenanceModeData(
            isActive = maintenanceActive,
            message = maintenanceMessage,
            time = maintenanceTime,
            reason = maintenanceReason,
            startedAtEpochMs = maintenanceStartedAt,
            endsAtEpochMs = maintenanceEndsAt,
            autoDisable = maintenanceAutoDisable,
            updatedAtEpochMs = maintenanceUpdatedAt,
            updatedBy = maintenanceUpdatedBy
        )

        val sections = listOf("schedule", "groups", "news", "substitutions", "polls")
        val lockedMap = mutableMapOf<String, Boolean>()
        for (sec in sections) {
            lockedMap[sec] = prefs.getBoolean("section_locked_$sec", false)
        }
        _lockedSections.value = lockedMap

        _newYearConfig.value = NewYearConfigData(
            mode = NewYearGlobalMode.fromCode(prefs.getString("new_year_global_mode", "AUTO")).code,
            updatedByUid = prefs.getString("new_year_updated_by_uid", "") ?: "",
            updatedByName = prefs.getString("new_year_updated_by_name", "") ?: "",
            updatedAtEpochMs = prefs.getLong("new_year_updated_at", 0L)
        )
        _newYearPersonalPreview.value = prefs.getBoolean("new_year_personal_preview", false)
        _newYearSnowUserEnabled.value = prefs.getBoolean("new_year_snow_user_enabled", true)
        _newYearCalendarTick.value = java.time.LocalDate.now()

        val savedPassUserId = prefs.getString("user_id", "") ?: ""
        val savedLocalDesignCode = savedPassUserId.takeIf { it.isNotBlank() }?.let {
            prefs.getString("student_pass_design_$it", null)
        } ?: prefs.getString("cached_pass_design", null)
        if (!savedLocalDesignCode.isNullOrBlank()) {
            _selectedPassCardDesign.value = PassCardDesign.fromCode(savedLocalDesignCode)
        }

        val cachedPassStatus = prefs.getString("cached_pass_status", null)
        if (!cachedPassStatus.isNullOrBlank() && cachedPassStatus != StudentPassStatus.NOT_LINKED.code) {
            val cachedRecord = StudentPassRecord(
                userId = savedPassUserId,
                fullName = prefs.getString("cached_pass_fullname", "") ?: "",
                groupName = prefs.getString("cached_pass_group", "") ?: "",
                officialPassNumber = prefs.getString("cached_pass_number", "") ?: "",
                cardUid = prefs.getString("cached_pass_uid", "") ?: "",
                cardDesignId = PassCardDesign.fromCode(prefs.getString("cached_pass_design", savedLocalDesignCode)).code,
                status = cachedPassStatus,
                turnstileIntegrationReady = prefs.getBoolean("cached_pass_ready", false),
                providerId = prefs.getString("cached_pass_provider", UNCONNECTED_TURNSTILE_PROVIDER_ID) ?: UNCONNECTED_TURNSTILE_PROVIDER_ID,
                credentialRefId = prefs.getString("cached_pass_cred_ref", "") ?: ""
            )
            _studentPass.value = cachedRecord
            _selectedPassCardDesign.value = cachedRecord.designEnum
        }

        val rawIsAuth = prefs.getBoolean("user_is_authenticated", false)
        val savedEmail = prefs.getString("user_email", null)
        val hasStaleLocalSessionWithoutFirebaseAuth = !isRobolectricEnvironment() &&
            FirestoreProvider.isFirebaseAvailable(appContext) &&
            FirestoreProvider.currentAuthUser(appContext) == null
        val isAuth = if (rawIsAuth && hasStaleLocalSessionWithoutFirebaseAuth) {
            prefs.edit().putBoolean("user_is_authenticated", false).apply()
            false
        } else {
            rawIsAuth
        }

        if (isAuth && !savedEmail.isNullOrBlank()) {
            val savedId = prefs.getString("user_id", null)?.takeIf { it.isNotBlank() } ?: "local_user"
            val savedName = prefs.getString("user_name", "Пользователь Google") ?: "Пользователь Google"
            val savedGroup = prefs.getString("current_group", null)?.takeIf { it.isNotBlank() }
                ?: prefs.getString("user_group", "Группа 9")?.takeIf { it.isNotBlank() }
                ?: "Группа 9"
            val savedTg = prefs.getString("user_telegram", "") ?: ""
            val savedAvatar = prefs.getString("user_avatar", "")?.takeIf { it != "default_user" } ?: ""
            val isDev = savedEmail.equals(DEVELOPER_EMAIL, ignoreCase = true)
            val isPresetSuperAdmin = savedEmail.equals(ADMIN_EMAIL_2, ignoreCase = true)
            val savedRoleStr = prefs.getString("user_role", "") ?: ""
            val savedIsAdmin = prefs.getBoolean("user_is_admin", false)
            val resolvedRoleStr = when {
                isDev -> "Владелец • Разработчик"
                savedRoleStr.isNotBlank() && UserRole.fromString(savedRoleStr) != UserRole.USER -> savedRoleStr
                isPresetSuperAdmin -> "Главный администратор"
                savedIsAdmin -> "Администратор • $savedGroup"
                savedRoleStr.isNotBlank() -> savedRoleStr
                else -> "Ученик • $savedGroup"
            }
            val resolvedRoleEnum = UserRole.fromString(resolvedRoleStr)
            val isAdmin = isDev || isPresetSuperAdmin || savedIsAdmin || resolvedRoleEnum.isAdmin

            val rawIsBlocked = prefs.getBoolean("user_is_blocked", false)
            val rawBlockReason = prefs.getString("user_block_reason", null)?.takeIf { it.isNotBlank() }
            val rawBlockExpiresAt = prefs.getString("user_block_expires_at", null)?.takeIf { it.isNotBlank() }
            val rawBlockExpiresEpochMs = if (prefs.contains("user_block_expires_epoch_ms")) {
                prefs.getLong("user_block_expires_epoch_ms", 0L).takeIf { it > 0L }
            } else null
            val isBlocked = resolveEffectiveBlockState(rawIsBlocked, rawBlockExpiresEpochMs)
            val blockReason = if (isBlocked) rawBlockReason else null
            val blockExpiresAt = if (isBlocked) rawBlockExpiresAt else null
            val blockExpiresEpochMs = if (isBlocked) rawBlockExpiresEpochMs else null
            if (rawIsBlocked && !isBlocked) {
                prefs.edit()
                    .putBoolean("user_is_blocked", false)
                    .remove("user_block_reason")
                    .remove("user_block_expires_at")
                    .remove("user_block_expires_epoch_ms")
                    .apply()
            }

            val savedBannerUri = prefs.getString("user_banner_uri", null).takeIf { !it.isNullOrBlank() }
            val savedBannerPreset = prefs.getString("user_banner_preset", "none")?.takeIf { it != "banner_purple_neon" } ?: "none"
            val bannerAppearEffect = prefs.getString("user_banner_appear_effect", "none") ?: "none"
            val isLiveBanner = prefs.getBoolean("user_is_live_banner", false)
            val isLiveAvatar = prefs.getBoolean("user_is_live_avatar", false)
            val avatarEffect = prefs.getString("user_avatar_effect", "none") ?: "none"
            val avatarAppearEffect = prefs.getString("user_avatar_appear_effect", "none") ?: "none"
            val avatarFrame = prefs.getString("user_avatar_frame", "none") ?: "none"
            val avatarShape = prefs.getString("user_avatar_shape", "circle") ?: "circle"
            val profileEffect = prefs.getString("user_profile_effect", "none") ?: "none"
            val profileBorderEffect = prefs.getString("user_profile_border_effect", "none") ?: "none"
            val aboutGlowEffect = prefs.getString("user_about_glow_effect", "none") ?: "none"
            val isProfileEffectEnabled = prefs.getBoolean("user_profile_effect_enabled", false)
            val isAvatarEffectEnabled = prefs.getBoolean("user_avatar_effect_enabled", false)
            val effectIntensity = prefs.getFloat("user_effect_intensity", 1.0f)
            val needsEpochRecovery = !isRobolectricEnvironment() && prefs.getLong("epoch2_recovery_v1", 0L) < 1L
            val isDeleted = if (isDev || needsEpochRecovery) false else prefs.getBoolean("user_is_deleted", false)
            val isProfileCompleted = if (isDev) true else prefs.getBoolean("profile_completed", false)
            val firstName = prefs.getString("user_first_name", "") ?: ""
            val lastName = prefs.getString("user_last_name", "") ?: ""
            val savedUsername = prefs.getString("user_username", "") ?: ""
            val savedBio = prefs.getString("user_bio", "") ?: ""
            val profileBadge = prefs.getString("user_profile_badge", "none") ?: "none"
            val profileBackground = prefs.getString("user_profile_background", "none") ?: "none"
            val activeEffectsStr = prefs.getString("user_active_effects", "") ?: ""
            val activeEffectsList = activeEffectsStr.split(",").filter { it.isNotBlank() }
            val isPowerSave = prefs.getBoolean("user_power_save", false)
            val savedChatAccess = if (isDev || isAdmin || resolvedRoleEnum.hasAdminPanelAccess) true else prefs.getBoolean("user_chat_access", false)
            val savedChatAccessStatus = if (isDev || isAdmin || resolvedRoleEnum.hasAdminPanelAccess) "approved" else (prefs.getString("user_chat_access_status", "none") ?: "none")

            val rawSavedStatus = prefs.getString("user_status", "") ?: ""
            val savedStatus = if (rawSavedStatus == "На занятиях") "В сети" else rawSavedStatus
            val savedSteam = prefs.getString("user_steam", "") ?: ""
            val savedVk = prefs.getString("user_vk", "") ?: ""
            val savedTiktok = prefs.getString("user_tiktok", "") ?: ""

            val savedMusicTitle = prefs.getString("user_profile_music_title", "") ?: ""
            val savedMusicArtist = prefs.getString("user_profile_music_artist", "") ?: ""
            val savedMusicUrl = prefs.getString("user_profile_music_url", "") ?: ""
            val savedMusic = if (savedMusicTitle.isNotBlank() || savedMusicUrl.isNotBlank()) {
                ProfileMusic(
                    id = "music_$savedId",
                    userId = savedId,
                    title = savedMusicTitle,
                    artist = savedMusicArtist,
                    audioUrl = savedMusicUrl
                )
            } else null

            _userProfile.value = UserProfile(
                id = savedId,
                username = savedUsername,
                name = savedName,
                group = savedGroup,
                telegram = savedTg,
                email = savedEmail,
                statusText = savedStatus,
                steam = savedSteam,
                vk = savedVk,
                tiktok = savedTiktok,
                role = resolvedRoleStr,
                isAdmin = isAdmin,
                isDeveloper = isDev,
                isAuthenticated = true,
                avatarId = savedAvatar,
                isBlocked = isBlocked,
                blockReason = blockReason,
                blockExpiresAt = blockExpiresAt,
                blockExpiresEpochMs = blockExpiresEpochMs,
                bannerUri = savedBannerUri,
                bannerPreset = savedBannerPreset,
                bannerAppearEffect = bannerAppearEffect,
                isLiveBanner = isLiveBanner,
                isLiveAvatar = isLiveAvatar,
                avatarEffect = avatarEffect,
                avatarAppearEffect = avatarAppearEffect,
                avatarFrame = avatarFrame,
                avatarShape = avatarShape,
                profileEffect = profileEffect,
                profileBorderEffect = profileBorderEffect,
                aboutGlowEffect = aboutGlowEffect,
                isProfileEffectEnabled = isProfileEffectEnabled,
                isAvatarEffectEnabled = isAvatarEffectEnabled,
                effectIntensity = effectIntensity,
                description = savedBio,
                isDeleted = isDeleted,
                isProfileCompleted = isProfileCompleted,
                firstName = firstName,
                lastName = lastName,
                profileBadge = profileBadge,
                profileBackground = profileBackground,
                profileMusic = savedMusic,
                activeEffects = activeEffectsList,
                isPowerSaveMode = isPowerSave,
                chatAccessGranted = savedChatAccess,
                chatAccessStatus = savedChatAccessStatus
            )
            _currentGroup.value = savedGroup
            _groups.value = _groups.value.map { it.copy(isCurrent = it.name == savedGroup) }
        } else {
            val savedBannerUri = prefs.getString("user_banner_uri", null).takeIf { !it.isNullOrBlank() }
            val savedBannerPreset = prefs.getString("user_banner_preset", "none")?.takeIf { it != "banner_purple_neon" } ?: "none"
            val bannerAppearEffect = prefs.getString("user_banner_appear_effect", "none") ?: "none"
            val isLiveBanner = prefs.getBoolean("user_is_live_banner", false)
            val isLiveAvatar = prefs.getBoolean("user_is_live_avatar", false)
            val avatarEffect = prefs.getString("user_avatar_effect", "none") ?: "none"
            val avatarAppearEffect = prefs.getString("user_avatar_appear_effect", "none") ?: "none"
            val avatarFrame = prefs.getString("user_avatar_frame", "none") ?: "none"
            val avatarShape = prefs.getString("user_avatar_shape", "circle") ?: "circle"
            val profileEffect = prefs.getString("user_profile_effect", "none") ?: "none"
            val profileBorderEffect = prefs.getString("user_profile_border_effect", "none") ?: "none"
            val aboutGlowEffect = prefs.getString("user_about_glow_effect", "none") ?: "none"
            val isProfileEffectEnabled = prefs.getBoolean("user_profile_effect_enabled", false)
            val isAvatarEffectEnabled = prefs.getBoolean("user_avatar_effect_enabled", false)
            val effectIntensity = prefs.getFloat("user_effect_intensity", 1.0f)
            val isDeleted = prefs.getBoolean("user_is_deleted", false)

            val savedAvatarId = prefs.getString("user_avatar", "")?.takeIf { it != "default_user" } ?: ""
            val savedCurrentGroup = prefs.getString("current_group", null)?.takeIf { it.isNotBlank() }
                ?: prefs.getString("user_group", null)?.takeIf { it.isNotBlank() }
                ?: "Группа 9"

            _userProfile.value = UserProfile(
                username = "",
                name = "",
                group = savedCurrentGroup,
                telegram = "",
                email = "",
                role = "Гость",
                isAdmin = false,
                isDeveloper = false,
                isAuthenticated = false,
                avatarId = savedAvatarId,
                bannerUri = savedBannerUri,
                bannerPreset = savedBannerPreset,
                bannerAppearEffect = bannerAppearEffect,
                isLiveBanner = isLiveBanner,
                isLiveAvatar = isLiveAvatar,
                avatarEffect = avatarEffect,
                avatarAppearEffect = avatarAppearEffect,
                avatarFrame = avatarFrame,
                avatarShape = avatarShape,
                profileEffect = profileEffect,
                profileBorderEffect = profileBorderEffect,
                aboutGlowEffect = aboutGlowEffect,
                isProfileEffectEnabled = isProfileEffectEnabled,
                isAvatarEffectEnabled = isAvatarEffectEnabled,
                effectIntensity = effectIntensity,
                isDeleted = isDeleted,
                isProfileCompleted = false
            )
            _currentGroup.value = savedCurrentGroup
            _groups.value = _groups.value.map { it.copy(isCurrent = it.name == savedCurrentGroup) }
        }

        if (asyncHeavyCaches) {
            storageIoScope.launch {
                loadHeavyCachesFromPrefs(prefs)
                withContext(Dispatchers.Main) {
                    recalculateSchedules(notifyWidgets = false)
                }
            }
        } else {
            loadHeavyCachesFromPrefs(prefs)
        }
        syncNewYearLauncherIconAndWidgets(refreshWidgets = false)
    }

    private fun loadHeavyCachesFromPrefs(prefs: SharedPreferences) {
        loadCustomGroupsFromStorage(prefs)
        loadScheduleOverridesFromStorage()
        if (!hasRemoteSubstitutionsSnapshot) {
            loadSubstitutionsFromStorage()
        }
        if (!hasRemotePollsSnapshot) {
            loadPollsFromStorage()
        }

        val savedUsersJson = prefs.getString("registered_users_json", null)
        if (!savedUsersJson.isNullOrBlank() && !hasRemoteUsersSnapshot) {
            try {
                val array = JSONArray(savedUsersJson)
                val loadedList = mutableListOf<AppUser>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val tagsArr = obj.optJSONArray("tags")
                    val tagsList = mutableListOf<String>()
                    if (tagsArr != null) {
                        for (t in 0 until tagsArr.length()) {
                            tagsList.add(tagsArr.getString(t))
                        }
                    }
                    val blockHistoryArr = obj.optJSONArray("blockHistory")
                    val blockHist = mutableListOf<BlockHistoryItem>()
                    if (blockHistoryArr != null) {
                        for (b in 0 until blockHistoryArr.length()) {
                            val itemObj = blockHistoryArr.optJSONObject(b)
                            if (itemObj != null) {
                                blockHist.add(
                                    BlockHistoryItem(
                                        reason = itemObj.optString("reason", ""),
                                        duration = itemObj.optString("duration", ""),
                                        date = itemObj.optString("date", ""),
                                        admin = itemObj.optString("admin", "")
                                    )
                                )
                            } else {
                                val str = blockHistoryArr.optString(b, "")
                                if (str.isNotBlank()) blockHist.add(BlockHistoryItem(reason = str))
                            }
                        }
                    }
                    loadedList.add(
                        AppUser(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            username = obj.optString("username", ""),
                            name = obj.optString("name", "Пользователь"),
                            group = obj.optString("group", "Группа 9"),
                            telegram = obj.optString("telegram", ""),
                            email = obj.optString("email", ""),
                            isBlocked = obj.optBoolean("isBlocked", false),
                            blockReason = obj.optString("blockReason", null).takeIf { it != "null" && it.isNotBlank() },
                            blockExpiresAt = obj.optString("blockExpiresAt", null).takeIf { it != "null" && it.isNotBlank() },
                            blockExpiresEpochMs = obj.optLong("blockExpiresEpochMs", 0L).takeIf { it > 0L },
                            role = obj.optString("role", "Ученик"),
                            avatarId = obj.optString("avatarId", "").takeIf { it != "default_user" } ?: "",
                            bannerUri = obj.optString("bannerUri", null).takeIf { it != "null" && it.isNotBlank() },
                            bannerPreset = obj.optString("bannerPreset", "none").takeIf { it != "banner_purple_neon" } ?: "none",
                            bannerAppearEffect = obj.optString("bannerAppearEffect", "none"),
                            avatarEffect = obj.optString("avatarEffect", "none"),
                            avatarAppearEffect = obj.optString("avatarAppearEffect", "none"),
                            avatarFrame = obj.optString("avatarFrame", "none"),
                            avatarShape = obj.optString("avatarShape", "circle"),
                            profileEffect = obj.optString("profileEffect", "none"),
                            aboutGlowEffect = obj.optString("aboutGlowEffect", "none"),
                            description = obj.optString("description", "").takeIf { it != "null" } ?: "",
                            tags = tagsList,
                            registeredAt = obj.optString("registeredAt", "22.10.2026"),
                            confirmationStatus = obj.optString("confirmationStatus", "CONFIRMED"),
                            lastActiveEpochMs = obj.optLong("lastActiveEpochMs", 0L),
                            blockHistory = blockHist,
                            lastRoleGrantId = obj.optString("lastRoleGrantId", ""),
                            lastRoleGrantCode = obj.optString("lastRoleGrantCode", ""),
                            lastRoleGrantTitle = obj.optString("lastRoleGrantTitle", ""),
                            lastRoleGrantLevel = obj.optInt("lastRoleGrantLevel", 0),
                            lastRoleGrantedBy = obj.optString("lastRoleGrantedBy", ""),
                            lastRoleGrantedAtEpochMs = obj.optLong("lastRoleGrantedAtEpochMs", 0L)
                        )
                    )
                }
                if (loadedList.isNotEmpty() && !hasRemoteUsersSnapshot) {
                    _usersList.value = loadedList
                }
            } catch (_: Exception) {
            }
        }

        loadChatMessagesFromStorage()
        if (!hasRemoteGroupChatsSnapshot) {
            loadGroupChatsFromStorage()
        }
    }

    fun setAppThemeMode(mode: com.example.ui.theme.AppThemeMode) {
        _appThemeMode.value = mode
        sharedPrefs?.edit()?.putString("app_theme_mode", mode.name)?.apply()
        notifyWidgetsChanged()
    }

    fun setAccentOverride(accent: com.example.ui.theme.AppAccentOverride) {
        val forced = com.example.ui.theme.AppAccentOverride.THEME_DEFAULT
        _uiCustomization.value = _uiCustomization.value.copy(accentOverride = forced)
        sharedPrefs?.edit()?.putString("ui_accent_override", forced.id)?.apply()
    }

    fun setCornerStyle(corner: com.example.ui.theme.UiCornerStyle) {
        _uiCustomization.value = _uiCustomization.value.copy(cornerStyle = corner)
        sharedPrefs?.edit()?.putString("ui_corner_style", corner.id)?.apply()
    }

    fun setBorderStyle(border: com.example.ui.theme.UiBorderStyle) {
        val forced = com.example.ui.theme.UiBorderStyle.CRISP
        _uiCustomization.value = _uiCustomization.value.copy(borderStyle = forced)
        sharedPrefs?.edit()?.putString("ui_border_style", forced.id)?.apply()
    }

    fun setNavBarStyle(nav: com.example.ui.theme.UiNavBarStyle) {
        val forced = com.example.ui.theme.UiNavBarStyle.FLOATING_CAPSULE
        _uiCustomization.value = _uiCustomization.value.copy(navBarStyle = forced)
        sharedPrefs?.edit()?.putString("ui_nav_bar_style", forced.id)?.apply()
    }

    fun setFontStyle(font: com.example.ui.theme.UiFontStyle) {
        val forced = com.example.ui.theme.UiFontStyle.SYSTEM
        _uiCustomization.value = _uiCustomization.value.copy(fontStyle = forced)
        sharedPrefs?.edit()?.putString("ui_font_style", forced.id)?.apply()
    }

    fun setScheduleDensity(density: com.example.ui.theme.ScheduleDensityMode) {
        _uiCustomization.value = _uiCustomization.value.copy(scheduleDensity = density)
        sharedPrefs?.edit()?.putString("ui_schedule_density", density.id)?.apply()
    }

    fun resetUiCustomization() {
        val defaults = com.example.ui.theme.AppUiCustomization(
            navBarStyle = com.example.ui.theme.UiNavBarStyle.FLOATING_CAPSULE
        )
        _uiCustomization.value = defaults
        _scheduleFontSize.value = "Обычный"
        sharedPrefs?.edit()?.apply {
            putString("ui_accent_override", defaults.accentOverride.id)
            putString("ui_corner_style", defaults.cornerStyle.id)
            putString("ui_border_style", defaults.borderStyle.id)
            putString("ui_nav_bar_style", defaults.navBarStyle.id)
            putString("ui_font_style", defaults.fontStyle.id)
            putString("ui_schedule_density", defaults.scheduleDensity.id)
            putString("schedule_font_size", "Обычный")
            apply()
        }
    }

    fun setHidePastLessons(hide: Boolean) {
        _hidePastLessons.value = hide
        sharedPrefs?.edit()?.putBoolean("hide_past_lessons", hide)?.apply()
    }

    fun setVibrateOnBell(vibrate: Boolean) {
        _vibrateOnBell.value = vibrate
        sharedPrefs?.edit()?.putBoolean("vibrate_on_bell", vibrate)?.apply()
    }

    fun setNfcVibrationEnabled(enabled: Boolean) {
        _nfcVibrationEnabled.value = enabled
        sharedPrefs?.edit()?.putBoolean("nfc_vibration_enabled", enabled)?.apply()
    }

    fun setNfcVibrationLevel(level: String) {
        _nfcVibrationLevel.value = level
        sharedPrefs?.edit()?.putString("nfc_vibration_level", level)?.apply()
    }

    fun setNfcSoundEnabled(enabled: Boolean) {
        _nfcSoundEnabled.value = enabled
        sharedPrefs?.edit()?.putBoolean("nfc_sound_enabled", enabled)?.apply()
    }

    fun setNfcAutoOpenOnLaunch(enabled: Boolean) {
        _nfcAutoOpenOnLaunch.value = enabled
        sharedPrefs?.edit()?.putBoolean("nfc_auto_open_launch", enabled)?.apply()
    }

    fun setQuickTileEnabled(enabled: Boolean) {
        _quickTileEnabled.value = enabled
        sharedPrefs?.edit()?.putBoolean("quick_tile_enabled", enabled)?.apply()
    }

    fun setLessonReminderMinutes(minutes: Int) {
        _lessonReminderMinutes.value = minutes
        sharedPrefs?.edit()?.putInt("lesson_reminder_minutes", minutes)?.apply()
    }

    fun setAutoSilentDuringClasses(enabled: Boolean) {
        _autoSilentDuringClasses.value = enabled
        sharedPrefs?.edit()?.putBoolean("auto_silent_during_classes", enabled)?.apply()
    }

    fun setScheduleFontSize(size: String) {
        _scheduleFontSize.value = size
        sharedPrefs?.edit()?.putString("schedule_font_size", size)?.apply()
    }

    fun setDefaultHomeScreen(screen: String) {
        _defaultHomeScreen.value = screen
        sharedPrefs?.edit()?.putString("default_home_screen", screen)?.apply()
    }



    private fun saveUsersToStorage() {
        val prefs = sharedPrefs ?: return
        val snapshot = _usersList.value.toList()
        storageIoScope.launch {
            try {
                val array = JSONArray()
                for (u in snapshot) {
                    val obj = JSONObject().apply {
                        put("id", u.id)
                        put("name", u.name)
                        put("group", u.group)
                        put("telegram", u.telegram)
                        put("email", u.email)
                        put("isBlocked", u.isBlocked)
                        put("blockReason", u.blockReason ?: "")
                        put("blockExpiresAt", u.blockExpiresAt ?: "")
                        if (u.blockExpiresEpochMs != null) put("blockExpiresEpochMs", u.blockExpiresEpochMs)
                        put("role", u.role)
                        put("avatarId", u.avatarId)
                        put("bannerUri", u.bannerUri ?: "")
                        put("bannerPreset", u.bannerPreset)
                        put("bannerAppearEffect", u.bannerAppearEffect)
                        put("avatarEffect", u.avatarEffect)
                        put("avatarAppearEffect", u.avatarAppearEffect)
                        put("avatarFrame", u.avatarFrame)
                        put("avatarShape", u.avatarShape)
                        put("profileEffect", u.profileEffect)
                        put("aboutGlowEffect", u.aboutGlowEffect)
                        put("description", u.description ?: "")
                        val tagsArr = JSONArray()
                        u.tags.forEach { tagsArr.put(it) }
                        put("tags", tagsArr)
                        put("registeredAt", u.registeredAt)
                        put("confirmationStatus", u.confirmationStatus)
                        put("lastActiveEpochMs", u.lastActiveEpochMs)
                        val histArr = JSONArray()
                        u.blockHistory.forEach { item ->
                            val itemObj = JSONObject().apply {
                                put("reason", item.reason)
                                put("duration", item.duration)
                                put("date", item.date)
                                put("admin", item.admin)
                            }
                            histArr.put(itemObj)
                        }
                        put("blockHistory", histArr)
                        put("lastRoleGrantId", u.lastRoleGrantId)
                        put("lastRoleGrantCode", u.lastRoleGrantCode)
                        put("lastRoleGrantTitle", u.lastRoleGrantTitle)
                        put("lastRoleGrantLevel", u.lastRoleGrantLevel)
                        put("lastRoleGrantedBy", u.lastRoleGrantedBy)
                        put("lastRoleGrantedAtEpochMs", u.lastRoleGrantedAtEpochMs)
                    }
                    array.put(obj)
                }
                prefs.edit().putString("registered_users_json", array.toString()).apply()
            } catch (_: Exception) {
            }
        }
    }

    fun parseLessonNumbers(numbersText: String): List<Int> {
        val digits = Regex("\\d+").findAll(numbersText).mapNotNull { it.value.toIntOrNull() }.toList()
        return if (digits.isNotEmpty()) digits else listOf(1)
    }

    // Recalculates and merges active substitutions into the schedule for the current group
    fun recalculateSchedules(notifyWidgets: Boolean = true) {
        val group = _currentGroup.value
        val normGroup = normalizeGroupName(group)
        val customMap = customGroupSchedules[group] ?: customGroupSchedules[normGroup]
        val base: Map<DayOfWeekEnum, List<Lesson>> = if (customMap != null) {
            customMap.mapValues { it.value.toList() }
        } else {
            baseGroupSchedules[group] ?: baseGroupSchedules[normGroup] ?: baseGroupSchedules["Группа 9"] ?: emptyMap()
        }
        val activeSubs = _substitutions.value.filter { 
            normalizeGroupName(it.group) == normGroup && !it.isExpired
        }

        val merged = base.mapValues { (day, lessons) ->
            val daySubs = activeSubs.filter { it.day == day }
            if (daySubs.isEmpty()) {
                lessons
            } else {
                lessons.map { lesson ->
                    val matchingSub = daySubs.find { it.lessonNumbers.contains(lesson.number) }
                    if (matchingSub != null) {
                        when (matchingSub.type) {
                            SubstitutionType.CANCELLATION -> {
                                lesson.copy(
                                    subject = "Отмена (${lesson.subject})",
                                    room = "—",
                                    teacher = "",
                                    status = LessonStatus.FREE,
                                    note = "Урок отменён (№ ${matchingSub.lessonNumbersText})"
                                )
                            }
                            else -> {
                                val repSubj = matchingSub.replacementSubject.ifBlank { matchingSub.title }
                                lesson.copy(
                                    subject = repSubj,
                                    room = matchingSub.room.ifBlank { lesson.room },
                                    teacher = matchingSub.teacher.ifBlank { lesson.teacher },
                                    status = LessonStatus.UPCOMING,
                                    note = "Замена (было: ${lesson.subject})"
                                )
                            }
                        }
                    } else {
                        lesson
                    }
                }
            }
        }
        _schedules.value = merged
        if (notifyWidgets) {
            notifyWidgetsChanged()
        }
    }

    private fun syncProfileCustomizationToFirestore() {
        val currentProfile = _userProfile.value
        val uid = (if (currentProfile.id.isNotBlank() && currentProfile.id != "local_user") currentProfile.id else null)
            ?: (sharedPrefs?.getString("user_id", null)?.takeIf { it.isNotBlank() })
            ?: (if (currentProfile.email.isNotBlank()) _usersList.value.find { it.email.equals(currentProfile.email, ignoreCase = true) }?.id else null)
            ?: if (currentProfile.id.isNotBlank()) currentProfile.id else null

        if (!uid.isNullOrBlank()) {
            try {
                syncUserProfileToFirestore(currentProfile)
            } catch (_: Exception) {}

            // Reflect changes in local _usersList
            val curList = _usersList.value
            val matchIdx = curList.indexOfFirst { it.id == uid || (currentProfile.email.isNotBlank() && it.email.equals(currentProfile.email, ignoreCase = true)) }
            if (matchIdx >= 0) {
                val existing = curList[matchIdx]
                val updated = existing.copy(
                    avatarId = currentProfile.avatarId,
                    bannerUri = currentProfile.bannerUri,
                    bannerPreset = currentProfile.bannerPreset,
                    bannerAppearEffect = currentProfile.bannerAppearEffect,
                    avatarEffect = currentProfile.avatarEffect,
                    avatarAppearEffect = currentProfile.avatarAppearEffect,
                    avatarFrame = currentProfile.avatarFrame,
                    avatarShape = currentProfile.avatarShape,
                    profileEffect = currentProfile.profileEffect,
                    profileBorderEffect = currentProfile.profileBorderEffect,
                    aboutGlowEffect = currentProfile.aboutGlowEffect,
                    profileBadge = currentProfile.profileBadge,
                    profileBackground = currentProfile.profileBackground,
                    statusText = currentProfile.statusText
                )
                _usersList.value = curList.toMutableList().also { it[matchIdx] = updated }
                saveUsersToStorage()
            } else if (currentProfile.name.isNotBlank()) {
                val newUser = AppUser(
                    id = uid,
                    name = currentProfile.name,
                    group = currentProfile.group,
                    telegram = currentProfile.telegram,
                    email = currentProfile.email,
                    role = currentProfile.role,
                    avatarId = currentProfile.avatarId,
                    bannerUri = currentProfile.bannerUri,
                    bannerPreset = currentProfile.bannerPreset,
                    bannerAppearEffect = currentProfile.bannerAppearEffect,
                    avatarEffect = currentProfile.avatarEffect,
                    avatarAppearEffect = currentProfile.avatarAppearEffect,
                    avatarFrame = currentProfile.avatarFrame,
                    avatarShape = currentProfile.avatarShape,
                    profileEffect = currentProfile.profileEffect,
                    profileBorderEffect = currentProfile.profileBorderEffect,
                    aboutGlowEffect = currentProfile.aboutGlowEffect,
                    confirmationStatus = currentProfile.confirmationStatus,
                    lastActiveEpochMs = System.currentTimeMillis()
                )
                _usersList.value = curList + newUser
                saveUsersToStorage()
            }
        }
    }

    @Volatile
    private var lastPresenceSyncMs: Long = 0L

    private fun resolveUserPresenceUid(profile: UserProfile): String? {
        val lowerEmail = profile.email.trim().lowercase()
        val isDev = lowerEmail == DEVELOPER_EMAIL.lowercase()
        val stableFallbackId = if (isDev) {
            "usr_developer_sasha"
        } else if (lowerEmail.isNotBlank()) {
            "usr_" + Math.abs(lowerEmail.hashCode()).toString()
        } else {
            null
        }
        return (if (profile.id.isNotBlank() && profile.id != "local_user") profile.id else null)
            ?: (sharedPrefs?.getString("user_id", null)?.takeIf { it.isNotBlank() })
            ?: (if (profile.email.isNotBlank()) _usersList.value.find { it.email.equals(profile.email, ignoreCase = true) }?.id else null)
            ?: stableFallbackId
    }

    fun touchUserActivity(forceSync: Boolean = false) {
        val now = System.currentTimeMillis()
        val curProfile = _userProfile.value
        _userProfile.value = curProfile.copy(lastActiveEpochMs = now, isOnline = true)
        val uid = resolveUserPresenceUid(curProfile)
        if (!uid.isNullOrBlank()) {
            val curList = _usersList.value
            val idx = curList.indexOfFirst { it.id == uid || (curProfile.email.isNotBlank() && it.email.equals(curProfile.email, ignoreCase = true)) }
            if (idx >= 0) {
                _usersList.value = curList.toMutableList().also { it[idx] = it[idx].copy(lastActiveEpochMs = now, isOnline = true) }
            }
            if (curProfile.isAuthenticated && (forceSync || now - lastPresenceSyncMs >= 45_000L)) {
                lastPresenceSyncMs = now
                val ctx = appContext
                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val db = FirestoreProvider.getDb(ctx)
                            db.collection("users").document(uid)
                                .set(
                                    mapOf("lastActiveEpochMs" to now, "isOnline" to true),
                                    SetOptions.merge()
                                )
                                .await()
                        } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    fun markUserOffline() {
        lastPresenceSyncMs = 0L
        val now = System.currentTimeMillis()
        val curProfile = _userProfile.value
        val preservedLastSeen = curProfile.lastActiveEpochMs.takeIf { it > 0L } ?: now
        val uid = resolveUserPresenceUid(curProfile)
        _userProfile.value = curProfile.copy(lastActiveEpochMs = preservedLastSeen, isOnline = false)
        if (!uid.isNullOrBlank()) {
            val curList = _usersList.value
            val idx = curList.indexOfFirst { it.id == uid || (curProfile.email.isNotBlank() && it.email.equals(curProfile.email, ignoreCase = true)) }
            if (idx >= 0) {
                _usersList.value = curList.toMutableList().also {
                    val itemLastSeen = it[idx].lastActiveEpochMs.takeIf { ts -> ts > 0L } ?: preservedLastSeen
                    it[idx] = it[idx].copy(lastActiveEpochMs = itemLastSeen, isOnline = false)
                }
            }
            if (curProfile.isAuthenticated) {
                val ctx = appContext
                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val db = FirestoreProvider.getDb(ctx)
                            db.collection("users").document(uid)
                                .set(
                                    mapOf("lastActiveEpochMs" to preservedLastSeen, "isOnline" to false),
                                    SetOptions.merge()
                                )
                                .await()
                        } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    fun updateAvatar(avatarId: String) {
        _userProfile.value = _userProfile.value.copy(avatarId = avatarId)
        sharedPrefs?.edit()?.putString("user_avatar", avatarId)?.apply()
        syncProfileCustomizationToFirestore()
        logAdminAction("Смена аватара", "Выбран аватар: $avatarId")
    }

    fun updateBanner(uri: String?, preset: String = "custom") {
        _userProfile.value = _userProfile.value.copy(bannerUri = uri, bannerPreset = preset)
        sharedPrefs?.edit()?.apply {
            putString("user_banner_uri", uri ?: "")
            putString("user_banner_preset", preset)
            apply()
        }
        syncProfileCustomizationToFirestore()
        logAdminAction("Обновление баннера", if (uri != null) "Пользовательский баннер" else "Пресет: $preset")
    }

    fun setLiveBannerEnabled(enabled: Boolean) {
        _userProfile.value = _userProfile.value.copy(isLiveBanner = enabled)
        sharedPrefs?.edit()?.putBoolean("user_is_live_banner", enabled)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setLiveAvatarEnabled(enabled: Boolean) {
        _userProfile.value = _userProfile.value.copy(isLiveAvatar = enabled)
        sharedPrefs?.edit()?.putBoolean("user_is_live_avatar", enabled)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setAvatarEffect(effect: String) {
        _userProfile.value = _userProfile.value.copy(avatarEffect = effect)
        sharedPrefs?.edit()?.putString("user_avatar_effect", effect)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setBannerAppearEffect(effect: String) {
        _userProfile.value = _userProfile.value.copy(bannerAppearEffect = effect)
        sharedPrefs?.edit()?.putString("user_banner_appear_effect", effect)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setAvatarAppearEffect(effect: String) {
        _userProfile.value = _userProfile.value.copy(avatarAppearEffect = effect)
        sharedPrefs?.edit()?.putString("user_avatar_appear_effect", effect)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setAboutGlowEffect(effect: String) {
        _userProfile.value = _userProfile.value.copy(aboutGlowEffect = effect)
        sharedPrefs?.edit()?.putString("user_about_glow_effect", effect)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setAvatarFrame(
        frame: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val oldFrame = cur.avatarFrame

        // 1. Validation against catalog (supports expanded catalog + seasonal + legacy aliases)
        if (!com.example.ui.components.ProfileCustomizationCatalog.isValidAvatarFrame(frame)) {
            onError("Выбранная рамка недоступна в каталоге")
            return
        }

        // Apply locally
        _userProfile.value = cur.copy(avatarFrame = frame)
        sharedPrefs?.edit()?.putString("user_avatar_frame", frame)?.apply()

        val uid = (if (cur.id.isNotBlank() && cur.id != "local_user") cur.id else null)
            ?: (sharedPrefs?.getString("user_id", null)?.takeIf { it.isNotBlank() })
            ?: (if (cur.email.isNotBlank()) _usersList.value.find { it.email.equals(cur.email, ignoreCase = true) }?.id else null)

        val context = appContext
        if (context == null || uid.isNullOrBlank() || FirestoreProvider.currentAuthUser(context) == null) {
            onSuccess()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("users").document(uid)
                    .set(mapOf("avatarFrame" to frame), SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    _usersList.value = _usersList.value.map {
                        if (it.id == uid) it.copy(avatarFrame = frame) else it
                    }
                    saveUsersToStorage()
                    onSuccess()
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/$uid", e, "HbkRepository")
                withContext(Dispatchers.Main) {
                    _userProfile.value = _userProfile.value.copy(avatarFrame = oldFrame)
                    sharedPrefs?.edit()?.putString("user_avatar_frame", oldFrame)?.apply()
                    onError("Ошибка сохранения рамки на сервере: ${e.localizedMessage ?: "Сетевая ошибка"}")
                }
            }
        }
    }

    fun setAvatarShape(shape: String) {
        val safeShape = if (com.example.ui.components.ProfileCustomizationCatalog.isValidAvatarShape(shape)) {
            shape
        } else {
            "circle"
        }
        _userProfile.value = _userProfile.value.copy(avatarShape = safeShape)
        sharedPrefs?.edit()?.putString("user_avatar_shape", safeShape)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setProfileEffect(effect: String) {
        _userProfile.value = _userProfile.value.copy(profileEffect = effect)
        sharedPrefs?.edit()?.putString("user_profile_effect", effect)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setProfileBorderEffect(borderEffect: String) {
        _userProfile.value = _userProfile.value.copy(profileBorderEffect = borderEffect)
        sharedPrefs?.edit()?.putString("user_profile_border_effect", borderEffect)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setProfileEffectEnabled(enabled: Boolean) {
        _userProfile.value = _userProfile.value.copy(isProfileEffectEnabled = enabled)
        sharedPrefs?.edit()?.putBoolean("user_profile_effect_enabled", enabled)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setAvatarEffectEnabled(enabled: Boolean) {
        _userProfile.value = _userProfile.value.copy(isAvatarEffectEnabled = enabled)
        sharedPrefs?.edit()?.putBoolean("user_avatar_effect_enabled", enabled)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setEffectIntensity(intensity: Float) {
        _userProfile.value = _userProfile.value.copy(effectIntensity = intensity)
        sharedPrefs?.edit()?.putFloat("user_effect_intensity", intensity)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun resetProfileCustomization() {
        // Preserve personal identity, avatar, and banner on reset — reset only decorative HUD overlays.
        _userProfile.value = _userProfile.value.copy(
            bannerAppearEffect = "none",
            isLiveBanner = true,
            isLiveAvatar = true,
            avatarEffect = "none",
            avatarAppearEffect = "none",
            avatarFrame = "none",
            avatarShape = "circle",
            profileEffect = "none",
            profileBorderEffect = "none",
            aboutGlowEffect = "none",
            isProfileEffectEnabled = true,
            isAvatarEffectEnabled = true,
            effectIntensity = 1.0f
        )
        sharedPrefs?.edit()?.apply {
            putString("user_banner_appear_effect", "none")
            putBoolean("user_is_live_banner", true)
            putBoolean("user_is_live_avatar", true)
            putString("user_avatar_effect", "none")
            putString("user_avatar_appear_effect", "none")
            putString("user_avatar_frame", "none")
            putString("user_avatar_shape", "circle")
            putString("user_profile_effect", "none")
            putString("user_profile_border_effect", "none")
            putString("user_about_glow_effect", "none")
            putBoolean("user_profile_effect_enabled", true)
            putBoolean("user_avatar_effect_enabled", true)
            putFloat("user_effect_intensity", 1.0f)
            apply()
        }
        syncProfileCustomizationToFirestore()
    }

    fun setProfileBadge(badge: String) {
        _userProfile.value = _userProfile.value.copy(profileBadge = badge)
        sharedPrefs?.edit()?.putString("user_profile_badge", badge)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setProfileCheckmark(checkmark: String) {
        _userProfile.value = _userProfile.value.copy(profileCheckmark = checkmark)
        sharedPrefs?.edit()?.putString("user_profile_checkmark", checkmark)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setProfileBackground(bg: String) {
        _userProfile.value = _userProfile.value.copy(profileBackground = bg)
        sharedPrefs?.edit()?.putString("user_profile_background", bg)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun toggleActiveEffect(effect: String) {
        val current = _userProfile.value.activeEffects.toMutableList()
        if (current.contains(effect)) {
            current.remove(effect)
        } else {
            current.add(effect)
        }
        _userProfile.value = _userProfile.value.copy(activeEffects = current)
        sharedPrefs?.edit()?.putString("user_active_effects", current.joinToString(","))?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun setPowerSaveMode(enabled: Boolean) {
        _userProfile.value = _userProfile.value.copy(isPowerSaveMode = enabled)
        sharedPrefs?.edit()?.putBoolean("user_power_save", enabled)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun updateProfileDescription(desc: String) {
        _userProfile.value = _userProfile.value.copy(description = desc)
        sharedPrefs?.edit()?.putString("user_bio", desc)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun updateDisplayName(name: String) {
        val trimmed = name.trim()
        _userProfile.value = _userProfile.value.copy(name = trimmed)
        sharedPrefs?.edit()?.putString("user_name", trimmed)?.apply()
        syncProfileCustomizationToFirestore()
    }

    fun updateFullProfile(name: String, username: String, group: String, statusText: String, description: String) {
        val trimmedName = name.trim()
        val cleanUsername = username.trim().removePrefix("@")
        val trimmedDesc = description.trim().take(300)
        val finalGroup = if (group.isNotBlank()) group else _userProfile.value.group
        val finalStatus = statusText.trim()

        _userProfile.value = _userProfile.value.copy(
            name = if (trimmedName.isNotBlank()) trimmedName else _userProfile.value.name,
            username = if (cleanUsername.isNotBlank()) cleanUsername else _userProfile.value.username,
            group = finalGroup,
            statusText = finalStatus,
            description = trimmedDesc
        )
        saveUserProfileToStorage()
        val currentUserId = _userProfile.value.id
        _usersList.value = _usersList.value.map {
            if (it.id == currentUserId || (it.email.isNotBlank() && it.email.equals(_userProfile.value.email, ignoreCase = true))) {
                it.copy(
                    name = _userProfile.value.name,
                    username = _userProfile.value.username,
                    group = _userProfile.value.group,
                    description = trimmedDesc,
                    statusText = finalStatus
                )
            } else it
        }
        saveUsersToStorage()
        syncUserProfileToFirestore(_userProfile.value)
    }

    // STRICT AUTH GUARD: Manual profile updates CANNOT self-elevate to admin or developer,
    // while preserving already-granted staff/owner roles
    fun saveUserProfile(name: String, group: String, telegram: String, email: String) {
        val lowerEmail = email.trim().lowercase()
        val current = _userProfile.value

        val existingUser = _usersList.value.find {
            it.email.equals(email, ignoreCase = true) ||
                (current.id.isNotBlank() && current.id != "local_user" && it.id == current.id)
        }
        val isDev = lowerEmail == DEVELOPER_EMAIL.lowercase() || (current.isDeveloper && current.email.equals(email, ignoreCase = true))
        val isPresetSuperAdmin = lowerEmail == ADMIN_EMAIL_2.lowercase()
        val preservedRole = when {
            isDev -> "Владелец • Разработчик"
            existingUser != null && existingUser.userRole != UserRole.USER -> existingUser.role
            current.email.equals(email, ignoreCase = true) && current.userRole != UserRole.USER -> current.role
            isPresetSuperAdmin -> "Главный администратор"
            else -> "Ученик • $group"
        }
        val preservedEnum = UserRole.fromString(preservedRole)
        val isAdmin = isDev || isPresetSuperAdmin || preservedEnum.isAdmin
        val formattedTg = if (telegram.startsWith("@") || telegram.isBlank()) telegram else "@$telegram"

        val matchingUsers = _usersList.value.filter {
            it.email.equals(email, ignoreCase = true) ||
                (current.id.isNotBlank() && current.id != "local_user" && it.id == current.id)
        }
        val blockedMatch = matchingUsers.firstOrNull { resolveEffectiveBlockState(it.isBlocked, it.blockExpiresEpochMs) }
        val isBlocked = blockedMatch != null
        val blockReason = blockedMatch?.blockReason
        val blockExpiresAt = blockedMatch?.blockExpiresAt
        val blockExpiresEpochMs = blockedMatch?.blockExpiresEpochMs

        _userProfile.value = current.copy(
            name = name,
            group = group,
            telegram = formattedTg,
            email = email,
            role = preservedRole,
            isAdmin = isAdmin,
            isDeveloper = isDev,
            isAuthenticated = true,
            isBlocked = isBlocked,
            blockReason = blockReason,
            blockExpiresAt = blockExpiresAt,
            blockExpiresEpochMs = blockExpiresEpochMs
        )
        _currentGroup.value = group
        _groups.value = _groups.value.map { it.copy(isCurrent = it.name == group) }
        recalculateSchedules()

        val userId = existingUser?.id ?: (if (current.id.isNotBlank() && current.id != "local_user") current.id else "u_${UUID.randomUUID().toString().take(6)}")

        // Sync to usersList
        if (existingUser != null) {
            _usersList.value = _usersList.value.map {
                if (it.id == existingUser.id) {
                    it.copy(name = name, group = group, telegram = formattedTg, email = email, role = preservedRole, isAdmin = isAdmin)
                } else it
            }
        } else {
            val newUser = AppUser(
                id = userId,
                name = name,
                group = group,
                telegram = formattedTg,
                email = email,
                isBlocked = isBlocked,
                blockReason = blockReason,
                blockExpiresAt = blockExpiresAt,
                blockExpiresEpochMs = blockExpiresEpochMs,
                role = preservedRole,
                isAdmin = isAdmin
            )
            _usersList.value = _usersList.value + newUser
        }
        saveUsersToStorage()

        sharedPrefs?.edit()?.apply {
            putString("user_name", name)
            putString("user_group", group)
            putString("user_telegram", formattedTg)
            putString("user_email", email)
            putString("user_role", preservedRole)
            putBoolean("user_is_admin", isAdmin)
            putBoolean("user_is_developer", isDev)
            putBoolean("user_is_blocked", isBlocked)
            if (!blockReason.isNullOrBlank()) putString("user_block_reason", blockReason) else remove("user_block_reason")
            if (!blockExpiresAt.isNullOrBlank()) putString("user_block_expires_at", blockExpiresAt) else remove("user_block_expires_at")
            if (blockExpiresEpochMs != null && blockExpiresEpochMs > 0L) putLong("user_block_expires_epoch_ms", blockExpiresEpochMs) else remove("user_block_expires_epoch_ms")
            apply()
        }

        logAdminAction("Обновлён профиль", "$name ($group, $formattedTg, $email)")
        syncUserProfileToFirestore(_userProfile.value)
    }

    // Integration for Google Sign-In
    fun handleUserAuth(email: String, displayName: String = "Пользователь Google", uid: String? = null) {
        signInWithGoogle(email, displayName, uid)
    }

    // Google Sign-In: Assigns Owner+Developer to DEVELOPER_EMAIL, SuperAdmin to ADMIN_EMAIL_2,
    // and preserves any granted admin/moderator roles from usersList/storage.
    fun signInWithGoogle(email: String, displayName: String = "Пользователь Google", uid: String? = null) {
        val lowerEmail = email.trim().lowercase()
        val existingUser = _usersList.value.find {
            it.email.equals(email, ignoreCase = true) || (uid != null && it.id == uid)
        }
        val isDev = lowerEmail == DEVELOPER_EMAIL.lowercase()
        val isPresetSuperAdmin = lowerEmail == ADMIN_EMAIL_2.lowercase()
        val group = existingUser?.group?.takeIf { it.isNotBlank() } ?: _currentGroup.value
        val existingGrantedRole = existingUser?.userRole ?: UserRole.USER
        val formattedRole = when {
            isDev -> "Владелец • Разработчик"
            existingGrantedRole != UserRole.USER -> existingUser!!.role.ifBlank { existingGrantedRole.title }
            isPresetSuperAdmin -> "Главный администратор"
            else -> "Ученик • $group"
        }
        val resolvedRoleEnum = UserRole.fromString(formattedRole)
        val isAdmin = isDev || isPresetSuperAdmin || (existingUser?.isAdmin == true) || resolvedRoleEnum.isAdmin

        val matchingCandidates = _usersList.value.filter {
            it.email.equals(email, ignoreCase = true) || (uid != null && it.id == uid)
        }
        val blockedCandidate = matchingCandidates.firstOrNull { resolveEffectiveBlockState(it.isBlocked, it.blockExpiresEpochMs) }
        val isBlocked = blockedCandidate != null
        val blockReason = blockedCandidate?.blockReason
        val blockExpiresAt = blockedCandidate?.blockExpiresAt
        val blockExpiresEpochMs = blockedCandidate?.blockExpiresEpochMs

        val savedEmail = sharedPrefs?.getString("user_email", null)?.trim()
        val isSameSavedAccount = savedEmail != null && savedEmail.equals(email.trim(), ignoreCase = true)

        val savedDeleted = if (isDev) false else if (isSameSavedAccount) (sharedPrefs?.getBoolean("user_is_deleted", false) ?: false) else false
        val isUserDeleted = if (isDev) false else ((existingUser?.isDeleted == true) || savedDeleted)

        // Strictly check if user actually has a valid, non-deleted profile
        val isUserActuallyRegistered = !isUserDeleted && existingUser != null && existingUser.isProfileCompleted && existingUser.name.isNotBlank() && existingUser.name != "Пользователь Google"

        val initialProfileCompleted = when {
            isDev -> true
            isUserActuallyRegistered -> true
            else -> false
        }

        val savedLocalName = if (isSameSavedAccount) {
            sharedPrefs?.getString("user_name", null)?.takeIf { it.isNotBlank() && it != "Пользователь Google" }
                ?: _userProfile.value.name.takeIf { it.isNotBlank() && it != "Пользователь Google" }
        } else null

        val resolvedName = when {
            isDev -> existingUser?.name?.takeIf { it.isNotBlank() && it != "Пользователь Google" }
                ?: savedLocalName
                ?: displayName.takeIf { it.isNotBlank() && it != "Пользователь Google" }
                ?: "Александр"
            isPresetSuperAdmin -> existingUser?.name?.takeIf { it.isNotBlank() && it != "Пользователь Google" }
                ?: savedLocalName
                ?: "Администратор Lary"
            isUserActuallyRegistered -> existingUser!!.name
            savedLocalName != null -> savedLocalName
            displayName.isNotBlank() && displayName != "Пользователь Google" -> displayName
            else -> ""
        }

        val authUid = FirestoreProvider.currentAuthUser(appContext)?.uid?.takeIf { it.isNotBlank() }
        val effectiveUid = authUid ?: uid

        val stableFallbackId = if (isDev) "usr_developer_sasha" else ("usr_" + Math.abs(lowerEmail.hashCode()).toString())
        val savedUserId = if (isSameSavedAccount) sharedPrefs?.getString("user_id", null)?.takeIf { it.isNotBlank() } else null
        val resolvedId = effectiveUid ?: existingUser?.id ?: savedUserId ?: stableFallbackId

        val initialUsername = existingUser?.username?.takeIf { it.isNotBlank() }
            ?: (if (isSameSavedAccount) sharedPrefs?.getString("user_username", null)?.takeIf { it.isNotBlank() } else null)
            ?: (if (isSameSavedAccount) _userProfile.value.username.takeIf { it.isNotBlank() && it != "@user" } else null)
            ?: if (isDev) "@sasha_hbk" else "@${lowerEmail.substringBefore("@")}"

        _userProfile.value = _userProfile.value.copy(
            id = resolvedId,
            username = initialUsername,
            name = resolvedName,
            group = group,
            email = email,
            role = formattedRole,
            isAdmin = isAdmin,
            isDeveloper = isDev,
            avatarId = run {
                val existingAvatar = if (isUserActuallyRegistered) existingUser?.avatarId?.takeIf { it.isNotBlank() && it != "default_user" && !it.startsWith("content://") } else null
                val prefsAvatar = if (isSameSavedAccount) sharedPrefs?.getString("user_avatar", "")?.takeIf { it.isNotBlank() && it != "default_user" && !it.startsWith("content://") } else null
                existingAvatar ?: prefsAvatar ?: ""
            },
            bannerUri = run {
                val existingBanner = if (isUserActuallyRegistered) existingUser?.bannerUri?.takeIf { it.isNotBlank() && !it.startsWith("content://") } else null
                val prefsBanner = if (isSameSavedAccount) sharedPrefs?.getString("user_banner_uri", null)?.takeIf { it.isNotBlank() && !it.startsWith("content://") } else null
                existingBanner ?: prefsBanner
            },
            bannerPreset = if (isUserActuallyRegistered) (existingUser?.bannerPreset?.takeIf { it != "banner_purple_neon" } ?: "none") else "none",
            bannerAppearEffect = if (isUserActuallyRegistered) (existingUser?.bannerAppearEffect ?: "none") else "none",
            avatarEffect = if (isUserActuallyRegistered) (existingUser?.avatarEffect ?: "none") else "none",
            avatarAppearEffect = if (isUserActuallyRegistered) (existingUser?.avatarAppearEffect ?: "none") else "none",
            avatarFrame = if (isUserActuallyRegistered) (existingUser?.avatarFrame ?: "none") else "none",
            avatarShape = if (isUserActuallyRegistered) (existingUser?.avatarShape ?: "circle") else "circle",
            profileEffect = if (isUserActuallyRegistered) (existingUser?.profileEffect ?: "none") else "none",
            aboutGlowEffect = if (isUserActuallyRegistered) (existingUser?.aboutGlowEffect ?: "none") else "none",
            profileBadge = if (isUserActuallyRegistered) (existingUser?.profileBadge ?: "none") else "none",
            profileBackground = if (isUserActuallyRegistered) (existingUser?.profileBackground ?: "none") else "none",
            isPremium = if (isUserActuallyRegistered) (existingUser?.isPremium ?: false) else false,
            premiumExpiresAt = if (isUserActuallyRegistered) (existingUser?.premiumExpiresAt ?: 0L) else 0L,
            premiumId = if (isUserActuallyRegistered) (existingUser?.premiumId ?: "") else "",
            chatAccessGranted = isDev || isAdmin || resolvedRoleEnum.hasAdminPanelAccess || (existingUser?.chatAccessGranted == true),
            chatAccessStatus = if (isDev || isAdmin || resolvedRoleEnum.hasAdminPanelAccess) "approved" else (existingUser?.chatAccessStatus ?: "none"),
            isAuthenticated = true,
            isBlocked = isBlocked,
            blockReason = blockReason,
            blockExpiresAt = blockExpiresAt,
            blockExpiresEpochMs = blockExpiresEpochMs,
            isDeleted = isUserDeleted,
            isProfileCompleted = initialProfileCompleted,
            firstName = if (isUserActuallyRegistered) (existingUser?.firstName ?: "") else "",
            lastName = if (isUserActuallyRegistered) (existingUser?.lastName ?: "") else "",
            description = if (isUserActuallyRegistered) (existingUser?.description ?: "") else "",
            tags = if (isUserActuallyRegistered) (existingUser?.tags ?: emptyList()) else emptyList(),
            confirmationStatus = if (isUserActuallyRegistered) (existingUser?.confirmationStatus ?: "CONFIRMED") else "CONFIRMED",
            lastActiveEpochMs = System.currentTimeMillis(),
            isOnline = true
        )

        val nowLoginMs = _userProfile.value.lastActiveEpochMs
        val existingIndex = _usersList.value.indexOfFirst {
            it.email.equals(email, ignoreCase = true) || (uid != null && it.id == uid)
        }
        if (existingIndex >= 0) {
            _usersList.value = _usersList.value.mapIndexed { idx, u ->
                if (idx == existingIndex) u.copy(
                    id = resolvedId,
                    username = initialUsername,
                    name = resolvedName.ifBlank { u.name },
                    group = group,
                    role = formattedRole,
                    isAdmin = isAdmin,
                    isBlocked = isBlocked,
                    blockReason = blockReason,
                    blockExpiresAt = blockExpiresAt,
                    blockExpiresEpochMs = blockExpiresEpochMs,
                    isDeleted = isUserDeleted,
                    lastActiveEpochMs = nowLoginMs,
                    isOnline = true
                ) else u
            }
        } else if (!isUserDeleted) {
            _usersList.value = _usersList.value + AppUser(
                id = resolvedId,
                username = initialUsername,
                name = resolvedName.ifBlank { displayName.ifBlank { email.substringBefore("@") } },
                group = group,
                telegram = "@google_user",
                email = email,
                isBlocked = isBlocked,
                blockReason = blockReason,
                blockExpiresAt = blockExpiresAt,
                blockExpiresEpochMs = blockExpiresEpochMs,
                role = formattedRole,
                isAdmin = isAdmin,
                isDeleted = false,
                isProfileCompleted = initialProfileCompleted,
                firstName = _userProfile.value.firstName,
                lastName = _userProfile.value.lastName,
                lastActiveEpochMs = nowLoginMs,
                isOnline = true
            )
        }
        saveUsersToStorage()
        maybeTriggerRoleGrantNotice(existingUser?.toRoleGrantNoticeOrNull())

        if ((isAdmin || resolvedRoleEnum.hasAdminPanelAccess) && !_administrators.value.any { it.contains(email, ignoreCase = true) }) {
            val suffix = if (isDev) "(Владелец • Разработчик 👑)" else "(${resolvedRoleEnum.title} 🛡️)"
            _administrators.value = listOf("$email $suffix") + _administrators.value
        }

        sharedPrefs?.edit()?.apply {
            putString("user_id", resolvedId)
            putString("user_name", resolvedName)
            putString("user_email", email)
            putString("user_group", group)
            putString("user_role", formattedRole)
            putString("user_username", initialUsername)
            putBoolean("user_is_admin", isAdmin)
            putBoolean("user_is_developer", isDev)
            putBoolean("user_is_authenticated", true)
            putBoolean("profile_completed", initialProfileCompleted)
            putBoolean("user_is_deleted", isUserDeleted)
            putLong("epoch2_recovery_v1", 1L)
            putBoolean("user_is_blocked", isBlocked)
            if (!blockReason.isNullOrBlank()) putString("user_block_reason", blockReason) else remove("user_block_reason")
            if (!blockExpiresAt.isNullOrBlank()) putString("user_block_expires_at", blockExpiresAt) else remove("user_block_expires_at")
            if (blockExpiresEpochMs != null && blockExpiresEpochMs > 0L) putLong("user_block_expires_epoch_ms", blockExpiresEpochMs) else remove("user_block_expires_epoch_ms")
            putLong("session_created_at_ms", System.currentTimeMillis())
            putLong("last_handled_wipe_epoch", CURRENT_ACCOUNTS_EPOCH)
            putString("user_avatar", _userProfile.value.avatarId)
            putString("user_banner_preset", _userProfile.value.bannerPreset)
            if (_userProfile.value.bannerUri != null) {
                putString("user_banner_uri", _userProfile.value.bannerUri)
            } else {
                remove("user_banner_uri")
            }
            apply()
        }

        hasConfirmedRemoteUserDoc = false
        val fbUser = FirestoreProvider.currentAuthUser(appContext)
        if (fbUser != null) {
            bootstrapAuthenticatedSession(fbUser, forceReattach = true)
        } else {
            if (initialProfileCompleted) {
                syncUserProfileToFirestore(_userProfile.value)
            }
            listenToOwnUserDocument(resolvedId)
            appContext?.let { ctx ->
                listenToMaintenanceMode(ctx)
                listenToSectionsAccess(ctx)
            }
            loadFirestoreData(forceReattach = true)
        }

        logAdminAction("Вход через Google", "$resolvedName ($email, $formattedRole)")
    }

    fun completeStudentRegistration(firstName: String, lastName: String, group: String) {
        val fName = firstName.trim()
        val lName = lastName.trim()
        val fullName = "$fName $lName".trim()
        val current = _userProfile.value
        val preservedRole = when {
            current.isDeveloper || current.email.equals(DEVELOPER_EMAIL, ignoreCase = true) -> "Владелец • Разработчик"
            current.userRole != UserRole.USER -> current.role
            else -> "Ученик • $group"
        }
        val updated = current.copy(
            name = fullName,
            firstName = fName,
            lastName = lName,
            group = group,
            role = preservedRole,
            isProfileCompleted = true
        )
        _userProfile.value = updated
        _currentGroup.value = group
        _groups.value = _groups.value.map { it.copy(isCurrent = it.name == group) }
        saveUsersToStorage()

        sharedPrefs?.edit()?.apply {
            putString("user_name", fullName)
            putString("user_first_name", fName)
            putString("user_last_name", lName)
            putString("user_group", group)
            putString("current_group", group)
            putString("user_role", preservedRole)
            putString("selected_group", group)
            putBoolean("profile_completed", true)
            putLong("session_created_at_ms", System.currentTimeMillis())
            putLong("last_handled_wipe_epoch", CURRENT_ACCOUNTS_EPOCH)
            apply()
        }

        _usersList.value = _usersList.value.map {
            if (it.id == updated.id || (updated.email.isNotBlank() && it.email.equals(updated.email, ignoreCase = true))) {
                it.copy(name = fullName, firstName = fName, lastName = lName, group = group, role = preservedRole, isAdmin = updated.isAdmin)
            } else it
        }

        recalculateSchedules()
        syncUserProfileToFirestore(_userProfile.value)
        listenToOwnUserDocument(updated.id)

        logAdminAction("Регистрация студента", "$fullName ($group)")
    }

    fun deleteUserAccountByDeveloper(
        userId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val current = _userProfile.value
        val curRole = current.userRole
        val targetUser = _usersList.value.find { it.id == userId }
        if (targetUser == null) {
            onError("Пользователь не найден")
            return
        }

        // Protection: Owner & Developer cannot be deleted
        if (targetUser.userRole == UserRole.OWNER || targetUser.email.equals(DEVELOPER_EMAIL, ignoreCase = true)) {
            onError("Нельзя удалить аккаунт Владельца")
            return
        }

        // Protection: Cannot delete equal/higher roles
        if (!curRole.canDeleteUsers || !curRole.canModifyTarget(targetUser.userRole)) {
            onError("Недостаточно прав для удаления данного аккаунта (${targetUser.userRole.title})")
            return
        }

        val targetName = targetUser.name.ifBlank { userId }

        _usersList.value = _usersList.value.filter { it.id != userId }
        saveUsersToStorage()

        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    db.collection("users").document(userId).delete().await()
                    val reqDocs = db.collection("chat_access_requests").whereEqualTo("userId", userId).get().await()
                    for (doc in reqDocs.documents) {
                        doc.reference.delete().await()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "users/$userId", e, "HbkRepository")
                }
            }
        }

        if (current.id == userId) {
            sharedPrefs?.edit()?.apply {
                clear()
                putBoolean("user_is_deleted", true)
                putBoolean("user_is_authenticated", false)
                putBoolean("profile_completed", false)
                apply()
            }
            _userProfile.value = UserProfile(
                id = "local_user",
                isAuthenticated = false,
                isProfileCompleted = false,
                isDeleted = true
            )
        }

        recordAuditLog(
            targetUserId = targetUser.id,
            targetUserName = targetUser.name,
            targetUserUsername = targetUser.username,
            action = "Удаление аккаунта",
            oldValue = "Активен",
            newValue = "Удален"
        )

        onSuccess()
    }

    fun resetAndCreateNewAccount() {
        hasConfirmedRemoteUserDoc = false
        detachAllFirestoreListeners()
        try {
            if (!isRobolectricEnvironment() && FirestoreProvider.isFirebaseAvailable(appContext)) {
                com.google.firebase.auth.FirebaseAuth.getInstance().signOut()
            }
        } catch (_: Exception) {}

        sharedPrefs?.edit()?.apply {
            remove("user_is_authenticated")
            remove("user_is_deleted")
            remove("profile_completed")
            remove("user_name")
            remove("user_first_name")
            remove("user_last_name")
            remove("user_email")
            remove("user_id")
            putBoolean("user_is_authenticated", false)
            putBoolean("user_is_deleted", false)
            putBoolean("profile_completed", false)
            putLong("session_created_at_ms", System.currentTimeMillis())
            putLong("last_handled_wipe_epoch", CURRENT_ACCOUNTS_EPOCH)
            apply()
        }

        _userProfile.value = UserProfile(
            id = "local_user",
            name = "",
            group = "Группа 9",
            telegram = "",
            email = "",
            role = "Гость",
            isAdmin = false,
            isDeveloper = false,
            isAuthenticated = false,
            isDeleted = false,
            isProfileCompleted = false
        )
        logAdminAction("Сброс аккаунта", "Пользователь сбросил удаленный аккаунт для новой регистрации")
    }

    fun createPoll(
        title: String,
        question: String,
        options: List<String>,
        isMandatory: Boolean,
        expiresAtEpochMs: Long? = null,
        targetAudience: String = "ALL"
    ) {
        val pollId = "poll_${System.currentTimeMillis()}"
        val initialVotes = options.indices.associate { it.toString() to 0 }
        val newPoll = AppPoll(
            id = pollId,
            title = title.trim(),
            question = question.trim(),
            options = options.map { it.trim() }.filter { it.isNotBlank() },
            votes = initialVotes,
            votedUserIds = emptyList(),
            isMandatory = isMandatory,
            isActive = true,
            createdAtEpochMs = System.currentTimeMillis(),
            author = "Администрация",
            expiresAtEpochMs = expiresAtEpochMs,
            targetAudience = targetAudience
        )
        _polls.value = listOf(newPoll) + _polls.value.filter { it.id != pollId }
        savePollsToStorage()

        // Sync to Firestore
        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val dataMap = hashMapOf<String, Any?>(
                        "id" to newPoll.id,
                        "title" to newPoll.title,
                        "question" to newPoll.question,
                        "options" to newPoll.options,
                        "votes" to newPoll.votes,
                        "votedUserIds" to newPoll.votedUserIds,
                        "isMandatory" to newPoll.isMandatory,
                        "isActive" to newPoll.isActive,
                        "createdAtEpochMs" to newPoll.createdAtEpochMs,
                        "author" to newPoll.author,
                        "expiresAtEpochMs" to newPoll.expiresAtEpochMs,
                        "targetAudience" to newPoll.targetAudience
                    )
                    db.collection("polls").document(pollId).set(dataMap).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "polls/$pollId", e, "HbkRepository")
                }
            }
        }

        // Notify all users about the new poll
        val notifTitle = "📊 Новый опрос: ${newPoll.title}"
        val notifMsg = if (newPoll.question.isNotBlank()) newPoll.question else "Откройте приложение, чтобы проголосовать"
        sendBroadcastNotification(notifTitle, notifMsg)

        logAdminAction("Создан опрос", "${if (isMandatory) "⚠️ Обязательный" else "Обычный"}: ${newPoll.title}")
    }

    fun voteInPoll(pollId: String, optionIndex: Int) {
        val curUser = _userProfile.value
        val authUid = FirestoreProvider.currentAuthUser(appContext)?.uid?.takeIf { it.isNotBlank() }
            ?: curUser.id.takeIf { it.isNotBlank() && it != "local_user" }
            ?: return

        val currentPoll = _polls.value.find { it.id == pollId } ?: return
        if (currentPoll.votedUserIds.contains(authUid) || hasUserVoted(currentPoll)) return

        val optionKey = optionIndex.toString()
        val currentCount = currentPoll.votes[optionKey] ?: 0
        val updatedVotes = currentPoll.votes.toMutableMap()
        updatedVotes[optionKey] = currentCount + 1
        val updatedVotedUsers = (currentPoll.votedUserIds + authUid).distinct()

        val updatedPoll = currentPoll.copy(
            votes = updatedVotes,
            votedUserIds = updatedVotedUsers
        )
        _polls.value = _polls.value.map { if (it.id == pollId) updatedPoll else it }

        sharedPrefs?.edit()?.putBoolean("poll_voted_$pollId", true)?.apply()
        savePollsToStorage()

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("polls").document(pollId).update(
                    mapOf(
                        "votes.$optionKey" to FieldValue.increment(1),
                        "votedUserIds" to FieldValue.arrayUnion(authUid)
                    )
                ).await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "polls/$pollId", e, "HbkRepository")
            }
        }
    }

    fun togglePollActive(pollId: String, isActive: Boolean) {
        _polls.value = _polls.value.map {
            if (it.id == pollId) it.copy(isActive = isActive) else it
        }
        savePollsToStorage()
        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    db.collection("polls").document(pollId).update("isActive", isActive).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "polls/$pollId", e, "HbkRepository")
                }
            }
        }
    }

    fun deletePoll(pollId: String) {
        _polls.value = _polls.value.filter { it.id != pollId }
        savePollsToStorage()
        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    db.collection("polls").document(pollId).delete().await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "polls/$pollId", e, "HbkRepository")
                }
            }
        }
        logAdminAction("Удален опрос", "ID: $pollId")
    }

    fun hasUserVoted(poll: AppPoll): Boolean {
        val uid = _userProfile.value.id.trim()
        val email = _userProfile.value.email.trim()
        val votedSet = poll.votedUserIds.map { it.trim().lowercase() }.toSet()

        if (uid.isNotBlank() && (poll.votedUserIds.contains(uid) || votedSet.contains(uid.lowercase()))) return true
        if (email.isNotBlank() && (poll.votedUserIds.contains(email) || votedSet.contains(email.lowercase()))) return true
        if (sharedPrefs?.getBoolean("poll_voted_${poll.id}", false) == true) return true
        return false
    }

    private fun savePollsToStorage() {
        val prefs = sharedPrefs ?: return
        val snapshot = _polls.value.toList()
        storageIoScope.launch {
            try {
                val jsonArray = org.json.JSONArray()
                for (poll in snapshot) {
                    val obj = org.json.JSONObject()
                    obj.put("id", poll.id)
                    obj.put("title", poll.title)
                    obj.put("question", poll.question)
                    obj.put("isMandatory", poll.isMandatory)
                    obj.put("isActive", poll.isActive)
                    obj.put("createdAtEpochMs", poll.createdAtEpochMs)
                    obj.put("author", poll.author)

                    val optionsArr = org.json.JSONArray()
                    poll.options.forEach { optionsArr.put(it) }
                    obj.put("options", optionsArr)

                    val votedArr = org.json.JSONArray()
                    poll.votedUserIds.forEach { votedArr.put(it) }
                    obj.put("votedUserIds", votedArr)

                    val votesObj = org.json.JSONObject()
                    poll.votes.forEach { (k, v) -> votesObj.put(k, v) }
                    obj.put("votes", votesObj)

                    jsonArray.put(obj)
                }
                prefs.edit().putString("cached_polls_json", jsonArray.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    private fun loadPollsFromStorage() {
        val prefs = sharedPrefs ?: return
        val jsonStr = prefs.getString("cached_polls_json", null) ?: return
        try {
            val jsonArray = org.json.JSONArray(jsonStr)
            val list = mutableListOf<AppPoll>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.optString("id")
                if (id.isBlank()) continue
                val title = obj.optString("title")
                val question = obj.optString("question")
                val isMandatory = obj.optBoolean("isMandatory", false)
                val isActive = obj.optBoolean("isActive", true)
                val createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis())
                val author = obj.optString("author", "Администрация")

                val optionsList = mutableListOf<String>()
                val optArr = obj.optJSONArray("options")
                if (optArr != null) {
                    for (j in 0 until optArr.length()) {
                        optionsList.add(optArr.getString(j))
                    }
                }

                val votedList = mutableListOf<String>()
                val votedArr = obj.optJSONArray("votedUserIds")
                if (votedArr != null) {
                    for (j in 0 until votedArr.length()) {
                        votedList.add(votedArr.getString(j))
                    }
                }

                val votesMap = mutableMapOf<String, Int>()
                val votesObj = obj.optJSONObject("votes")
                if (votesObj != null) {
                    val keys = votesObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        votesMap[key] = votesObj.optInt(key, 0)
                    }
                }

                list.add(
                    AppPoll(
                        id = id,
                        title = title,
                        question = question,
                        options = optionsList,
                        votes = votesMap,
                        votedUserIds = votedList,
                        isMandatory = isMandatory,
                        isActive = isActive,
                        createdAtEpochMs = createdAtEpochMs,
                        author = author
                    )
                )
            }
            if (list.isNotEmpty()) {
                _polls.value = list.sortedByDescending { it.createdAtEpochMs }
            }
        } catch (_: Exception) {}
    }

    fun updateUserProfileSocials(
        description: String,
        telegram: String,
        steam: String = "",
        vk: String = "",
        tiktok: String = ""
    ) {
        val formattedTg = if (telegram.startsWith("@") || telegram.isBlank()) telegram else "@$telegram"
        val trimmedDesc = description.take(300)
        _userProfile.value = _userProfile.value.copy(
            description = trimmedDesc,
            telegram = formattedTg,
            steam = steam.trim(),
            vk = vk.trim(),
            tiktok = tiktok.trim()
        )
        syncUserProfileToFirestore(_userProfile.value)
        saveUserProfileToStorage()
        val currentUserId = _userProfile.value.id
        _usersList.value = _usersList.value.map {
            if (it.id == currentUserId || it.email.equals(_userProfile.value.email, ignoreCase = true)) {
                it.copy(
                    description = trimmedDesc,
                    telegram = formattedTg,
                    steam = steam.trim(),
                    vk = vk.trim(),
                    tiktok = tiktok.trim()
                )
            } else it
        }
        saveUsersToStorage()
        logAdminAction("Обновление профиля", "Социальные сети обновлены")
    }

    fun updateUserProfileBioAndTg(description: String, telegram: String) {
        updateUserProfileSocials(description, telegram, _userProfile.value.steam, _userProfile.value.vk, _userProfile.value.tiktok)
    }

    fun updateUserConfirmation(userId: String, newStatus: String) {
        _usersList.value = _usersList.value.map {
            if (it.id == userId) it.copy(confirmationStatus = newStatus) else it
        }
        if (_userProfile.value.id == userId) {
            _userProfile.value = _userProfile.value.copy(confirmationStatus = newStatus)
        }
        saveUsersToStorage()
        syncUserFieldsToFirestore(userId, mapOf("confirmationStatus" to newStatus))
        logAdminAction("Статус подтверждения", "Пользователь $userId -> $newStatus")
    }

    private fun syncUserFieldsToFirestore(userId: String, fields: Map<String, Any>) {
        val context = appContext ?: return
        if (userId.isBlank() || userId == "local_user") return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        storageIoScope.launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("users").document(userId).set(fields, SetOptions.merge()).await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/$userId", e, "HbkRepository")
            }
        }
    }

    fun updateUserRole(
        userId: String,
        newRoleTitleOrCode: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == userId }
        if (target == null) {
            onError("Пользователь не найден")
            return
        }

        val targetRole = target.userRole
        val newRole = UserRole.fromString(newRoleTitleOrCode)
        val isTargetingSelf = target.id == cur.id || (cur.email.isNotBlank() && target.email.equals(cur.email, ignoreCase = true))

        // 1. Owner Protection
        if (target.email.equals(DEVELOPER_EMAIL, ignoreCase = true) || (targetRole == UserRole.OWNER && curRole != UserRole.OWNER)) {
            onError("Нельзя изменять полномочия Владельца")
            return
        }
        if (isTargetingSelf) {
            onError("Нельзя изменять собственную роль")
            return
        }

        // 2. Enforce RBAC assignment rules per level
        if (!curRole.canManageRoles) {
            onError("Недостаточно прав для изменения ролей (требуется Администратор+)")
            return
        }
        if (!curRole.canAssignRole(targetRole, newRole, isSelf = isTargetingSelf)) {
            onError("Ваш уровень доступа (${curRole.title}) не позволяет назначить роль «${newRole.title}» для «${targetRole.title}»")
            return
        }

        val groupSuffix = target.group.ifBlank { "Группа 9" }
        val updatedRoleString = when (newRole) {
            UserRole.OWNER -> if (target.email.equals(DEVELOPER_EMAIL, ignoreCase = true)) "Владелец • Разработчик" else "Владелец"
            UserRole.SUPER_ADMIN -> "Главный администратор"
            UserRole.ADMIN -> "Администратор • $groupSuffix"
            UserRole.MODERATOR -> "Модератор • $groupSuffix"
            UserRole.JUNIOR_MODERATOR -> "Младший модератор • $groupSuffix"
            UserRole.TESTER -> "Тестировщик • $groupSuffix"
            else -> "Ученик • $groupSuffix"
        }
        val isTargetAdmin = newRole.isAdmin
        val grantStaffChat = newRole.hasAdminPanelAccess
        val granterDisplayName = cur.name.ifBlank {
            cur.username.takeIf { it.isNotBlank() }?.let { "@$it" }
                ?: cur.email.ifBlank { "Администратор" }
        }
        val grantId = if (newRole != UserRole.USER) {
            "grant_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}"
        } else {
            ""
        }
        val grantTimestampMs = if (newRole != UserRole.USER) System.currentTimeMillis() else 0L

        _usersList.value = _usersList.value.map {
            if (it.id == userId) {
                it.copy(
                    role = updatedRoleString,
                    isAdmin = isTargetAdmin,
                    chatAccessGranted = if (grantStaffChat) true else it.chatAccessGranted,
                    chatAccessStatus = if (grantStaffChat) "approved" else it.chatAccessStatus,
                    lastRoleGrantId = grantId,
                    lastRoleGrantCode = if (newRole != UserRole.USER) newRole.code else "",
                    lastRoleGrantTitle = if (newRole != UserRole.USER) newRole.title else "",
                    lastRoleGrantLevel = if (newRole != UserRole.USER) newRole.level else 0,
                    lastRoleGrantedBy = if (newRole != UserRole.USER) granterDisplayName else "",
                    lastRoleGrantedAtEpochMs = grantTimestampMs
                )
            } else it
        }
        if (isTargetingSelf) {
            _userProfile.value = _userProfile.value.copy(
                role = updatedRoleString,
                isAdmin = isTargetAdmin,
                chatAccessGranted = if (grantStaffChat) true else _userProfile.value.chatAccessGranted,
                chatAccessStatus = if (grantStaffChat) "approved" else _userProfile.value.chatAccessStatus
            )
            saveUserProfileToStorage()
            syncUserProfileToFirestore(_userProfile.value)
        }
        if (newRole.hasAdminPanelAccess && target.email.isNotBlank() && !_administrators.value.any { it.contains(target.email, ignoreCase = true) }) {
            _administrators.value = listOf("${target.email} (${newRole.title} 🛡️)") + _administrators.value
        }
        saveUsersToStorage()
        _usersList.value.find { it.id == userId }?.let { updatedTarget ->
            syncUserToFirestore(updatedTarget)
            val ctx = appContext
            if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null && isUserAdminOrDev()) {
                val safeAdminId = sanitizeFirestoreDocId(updatedTarget.id, "admin")
                storageIoScope.launch {
                    try {
                        val db = FirestoreProvider.getDb(ctx)
                        if (newRole == UserRole.USER) {
                            db.collection("admins").document(safeAdminId).delete().await()
                        } else {
                            db.collection("admins").document(safeAdminId).set(
                                mapOf(
                                    "uid" to safeAdminId,
                                    "email" to updatedTarget.email.take(160),
                                    "role" to newRole.code,
                                    "grantedAtMs" to System.currentTimeMillis()
                                ),
                                SetOptions.merge()
                            ).await()
                        }
                    } catch (e: Exception) {
                        FirestoreErrorHandler.handle(OperationType.WRITE, "admins/$safeAdminId", e, "HbkRepository")
                    }
                }
            }
        }

        recordAuditLog(
            targetUserId = target.id,
            targetUserName = target.name,
            targetUserUsername = target.username,
            action = "Смена роли",
            oldValue = targetRole.title,
            newValue = newRole.title
        )

        onSuccess()
    }

    private fun resolveEffectiveBlockState(
        isBlockedFlag: Boolean,
        expiresEpochMs: Long?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isBlockedFlag) return false
        if (expiresEpochMs == null || expiresEpochMs <= 0L) return true
        return nowMs < expiresEpochMs
    }

    private fun parseBlockDurationEpochMs(duration: String, nowMs: Long = System.currentTimeMillis()): Long? {
        val norm = duration.trim().lowercase()
        if (norm.isBlank() ||
            norm.contains("постоян") ||
            norm.contains("навсег") ||
            norm.contains("бессроч") ||
            norm.contains("perm")
        ) {
            return null
        }
        return when (norm) {
            "1 час" -> nowMs + 3600 * 1000L
            "24 часа" -> nowMs + 24 * 3600 * 1000L
            "3 дня" -> nowMs + 3 * 24 * 3600 * 1000L
            "7 дней" -> nowMs + 7 * 24 * 3600 * 1000L
            "30 дней" -> nowMs + 30L * 24 * 3600 * 1000L
            else -> {
                val match = Regex("(\\d+)\\s*(мин|час|дн|день|дня|сут|нед|мес)").find(norm)
                val count = match?.groupValues?.getOrNull(1)?.toLongOrNull()
                val unit = match?.groupValues?.getOrNull(2).orEmpty()
                if (count != null && count > 0L) {
                    when {
                        unit.startsWith("мин") -> nowMs + count * 60 * 1000L
                        unit.startsWith("час") -> nowMs + count * 3600 * 1000L
                        unit.startsWith("д") || unit.startsWith("сут") -> nowMs + count * 24L * 3600 * 1000L
                        unit.startsWith("нед") -> nowMs + count * 7L * 24 * 3600 * 1000L
                        unit.startsWith("мес") -> nowMs + count * 30L * 24 * 3600 * 1000L
                        else -> null
                    }
                } else {
                    null
                }
            }
        }
    }

    private fun syncUserBlockStatusToFirestore(user: AppUser) {
        val context = appContext ?: return
        if (user.id.isBlank() || user.id == "local_user") return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        storageIoScope.launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val historyMaps = user.blockHistory.map { item ->
                    hashMapOf(
                        "reason" to item.reason,
                        "duration" to item.duration,
                        "date" to item.date,
                        "admin" to item.admin
                    )
                }
                val blockMap = hashMapOf<String, Any>(
                    "isBlocked" to user.isBlocked,
                    "blockReason" to (user.blockReason ?: ""),
                    "blockExpiresAt" to (user.blockExpiresAt ?: ""),
                    "blockExpiresEpochMs" to (user.blockExpiresEpochMs ?: 0L),
                    "blockHistory" to historyMaps
                )
                db.collection("users").document(user.id)
                    .set(blockMap, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/${user.id}", e, "HbkRepository")
            }
        }
    }

    fun blockUser(userId: String, reason: String) {
        blockUserDetailed(userId, reason, "Постоянная блокировка")
    }

    fun blockUserDetailed(
        userId: String,
        reason: String,
        duration: String,
        adminComment: String? = null,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == userId }
        if (target == null) {
            onError("Пользователь не найден")
            return
        }

        // Owner Protection
        if (target.userRole == UserRole.OWNER || target.email.equals(DEVELOPER_EMAIL, ignoreCase = true)) {
            onError("Нельзя заблокировать Владельца")
            return
        }

        val targetEmail = target.email.trim()
        val isTargetingSelf = target.id == cur.id ||
            (cur.email.isNotBlank() && targetEmail.isNotBlank() && cur.email.equals(targetEmail, ignoreCase = true))
        if (isTargetingSelf) {
            onError("Нельзя заблокировать собственный аккаунт")
            return
        }

        if (!curRole.canBanUsers || !curRole.canModifyTarget(target.userRole)) {
            onError("Ваш уровень (${curRole.title}) не может заблокировать пользователя с ролью «${target.userRole.title}»")
            return
        }

        val cleanReason = reason.trim().ifBlank { "Нарушение правил сообщества" }
        val cleanDuration = duration.trim().ifBlank { "Постоянная блокировка" }
        val now = System.currentTimeMillis()
        val expiresEpochMs: Long? = parseBlockDurationEpochMs(cleanDuration, now)
        val expiresAtText = if (expiresEpochMs != null) {
            val d = java.time.Instant.ofEpochMilli(expiresEpochMs).atZone(java.time.ZoneId.systemDefault())
            d.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        } else {
            "Навсегда"
        }

        val logEntry = BlockHistoryItem(
            reason = cleanReason,
            duration = cleanDuration,
            date = java.time.LocalDate.now().toString(),
            admin = cur.name.ifBlank { curRole.title }
        )

        val isSameTargetAccount: (AppUser) -> Boolean = { u ->
            u.id == userId || (targetEmail.isNotBlank() && u.email.equals(targetEmail, ignoreCase = true))
        }

        _usersList.value = _usersList.value.map { u ->
            if (isSameTargetAccount(u)) {
                u.copy(
                    isBlocked = true,
                    blockReason = cleanReason,
                    blockExpiresAt = expiresAtText,
                    blockExpiresEpochMs = expiresEpochMs,
                    blockHistory = u.blockHistory + logEntry
                )
            } else u
        }

        if (_userProfile.value.id == userId ||
            (targetEmail.isNotBlank() && _userProfile.value.email.equals(targetEmail, ignoreCase = true))
        ) {
            _userProfile.value = _userProfile.value.copy(
                isBlocked = true,
                blockReason = cleanReason,
                blockExpiresAt = expiresAtText,
                blockExpiresEpochMs = expiresEpochMs
            )
            saveUserProfileToStorage()
        }

        saveUsersToStorage()
        _usersList.value.filter(isSameTargetAccount).forEach { matched ->
            syncUserBlockStatusToFirestore(matched)
        }

        recordAuditLog(
            targetUserId = target.id,
            targetUserName = target.name,
            targetUserUsername = target.username,
            action = "Блокировка аккаунта",
            oldValue = "Активен",
            newValue = "Заблокирован ($cleanDuration)",
            reason = cleanReason
        )

        onSuccess()
    }

    fun unblockUser(
        userId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == userId }
        if (target == null) {
            onError("Пользователь не найден")
            return
        }

        if (!curRole.canBanUsers || !curRole.canModifyTarget(target.userRole)) {
            onError("Недостаточно прав для разблокировки")
            return
        }

        val targetEmail = target.email.trim()
        val isSameTargetAccount: (AppUser) -> Boolean = { u ->
            u.id == userId || (targetEmail.isNotBlank() && u.email.equals(targetEmail, ignoreCase = true))
        }

        _usersList.value = _usersList.value.map {
            if (isSameTargetAccount(it)) {
                it.copy(
                    isBlocked = false,
                    blockReason = null,
                    blockExpiresAt = null,
                    blockExpiresEpochMs = null
                )
            } else it
        }

        if (_userProfile.value.id == userId ||
            (targetEmail.isNotBlank() && _userProfile.value.email.equals(targetEmail, ignoreCase = true))
        ) {
            _userProfile.value = _userProfile.value.copy(
                isBlocked = false,
                blockReason = null,
                blockExpiresAt = null,
                blockExpiresEpochMs = null
            )
            saveUserProfileToStorage()
        }

        saveUsersToStorage()
        _usersList.value.filter(isSameTargetAccount).forEach { matched ->
            syncUserBlockStatusToFirestore(matched)
        }

        recordAuditLog(
            targetUserId = target.id,
            targetUserName = target.name,
            targetUserUsername = target.username,
            action = "Разблокировка аккаунта",
            oldValue = "Заблокирован",
            newValue = "Активен"
        )

        onSuccess()
    }

    fun createUserReport(
        targetUserId: String,
        targetUserName: String,
        targetUserUsername: String,
        reason: String,
        evidenceDetails: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val ctx = appContext
        val authUid = ctx?.let { FirestoreProvider.currentAuthUser(it)?.uid }?.takeIf { it.isNotBlank() } ?: cur.id
        val safeTargetId = targetUserId.trim().ifBlank { "unknown" }
        val cleanReason = reason.trim().ifBlank { "Жалоба на нарушение" }.take(400)
        val cleanEvidence = evidenceDetails.trim().take(2000)
        val reportId = "rep_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val nowMs = System.currentTimeMillis()
        val report = UserReport(
            id = reportId,
            authorId = authUid,
            authorName = cur.name.ifBlank { "Пользователь" },
            authorUsername = cur.username,
            targetUserId = safeTargetId,
            targetUserName = targetUserName,
            targetUserUsername = targetUserUsername,
            reason = cleanReason,
            evidenceDetails = cleanEvidence,
            status = "pending",
            adminDecision = null,
            timestampEpochMs = nowMs
        )
        _userReports.value = listOf(report) + _userReports.value
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    val payload = hashMapOf<String, Any?>(
                        "id" to report.id,
                        "authorId" to report.authorId,
                        "authorName" to report.authorName.take(120),
                        "authorUsername" to report.authorUsername.take(64),
                        "targetUserId" to report.targetUserId.take(128),
                        "targetUserName" to report.targetUserName.take(120),
                        "targetUserUsername" to report.targetUserUsername.take(64),
                        "reason" to report.reason,
                        "evidenceDetails" to report.evidenceDetails,
                        "status" to "pending",
                        "adminDecision" to null,
                        "timestampEpochMs" to report.timestampEpochMs
                    )
                    db.collection("user_reports").document(report.id).set(payload).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "user_reports/${report.id}", e, "HbkRepository")
                }
            }
        }
        onSuccess()
    }

    fun resolveUserReport(
        reportId: String,
        adminDecision: String,
        targetUserId: String? = null,
        shouldBlock: Boolean = false,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val curRole = _userProfile.value.userRole
        if (!curRole.canViewReports) {
            onError("Недостаточно прав для модерации жалоб")
            return
        }
        if (shouldBlock && !curRole.canResolveReportsWithBan) {
            onError("Младший модератор не может выдавать блокировки по жалобам")
            return
        }
        val cleanDecision = adminDecision.trim().take(1000)
        _userReports.value = _userReports.value.map {
            if (it.id == reportId) it.copy(status = "resolved", adminDecision = cleanDecision) else it
        }
        val ctx = appContext
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("user_reports").document(reportId).update(
                        mapOf(
                            "status" to "resolved",
                            "adminDecision" to cleanDecision
                        )
                    ).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "user_reports/$reportId", e, "HbkRepository")
                }
            }
        }
        if (targetUserId != null && shouldBlock) {
            blockUserDetailed(targetUserId, "По жалобе: $cleanDecision", "30 дней")
        }
        recordAuditLog(
            targetUserId = targetUserId ?: "",
            targetUserName = "",
            targetUserUsername = "",
            action = "Модерация жалобы",
            oldValue = "На рассмотрении",
            newValue = "Решено ($cleanDecision)",
            reason = cleanDecision
        )
        onSuccess()
    }

    fun dismissUserReport(
        reportId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!_userProfile.value.userRole.canViewReports) {
            onError("Недостаточно прав для отклонения жалоб")
            return
        }
        _userReports.value = _userReports.value.map {
            if (it.id == reportId) it.copy(status = "dismissed", adminDecision = "Жалоба отклонена") else it
        }
        val ctx = appContext
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("user_reports").document(reportId).update(
                        mapOf(
                            "status" to "dismissed",
                            "adminDecision" to "Жалоба отклонена"
                        )
                    ).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "user_reports/$reportId", e, "HbkRepository")
                }
            }
        }
        onSuccess()
    }

    fun deleteUserAccount(
        targetUserId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        if (!curRole.canDeleteUsers && !cur.isDeveloper) {
            onError("Недостаточно прав для удаления пользователей (требуется Администратор+)")
            return
        }
        val target = _usersList.value.find { it.id == targetUserId }
        if (target != null && (target.userRole == UserRole.OWNER || target.email.equals(DEVELOPER_EMAIL, ignoreCase = true))) {
            onError("Нельзя удалить аккаунт Владельца")
            return
        }
        if (target != null && !curRole.canModifyTarget(target.userRole)) {
            onError("Недостаточно прав для удаления пользователя с ролью «${target.userRole.title}»")
            return
        }
        _usersList.value = _usersList.value.filter { it.id != targetUserId }
        saveUsersToStorage()

        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    db.collection("users").document(targetUserId).set(
                        mapOf("isDeleted" to true),
                        SetOptions.merge()
                    ).await()
                    db.collection("users").document(targetUserId).delete().await()
                    val reqDocs = db.collection("chat_access_requests").whereEqualTo("userId", targetUserId).get().await()
                    for (doc in reqDocs.documents) {
                        doc.reference.delete().await()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "users/$targetUserId", e, "HbkRepository")
                }
            }
        }

        if (cur.id == targetUserId) {
            sharedPrefs?.edit()?.apply {
                clear()
                putBoolean("user_is_deleted", true)
                putBoolean("user_is_authenticated", false)
                putBoolean("profile_completed", false)
                apply()
            }
            _userProfile.value = UserProfile(
                id = "local_user",
                isAuthenticated = false,
                isProfileCompleted = false,
                isDeleted = true
            )
        }

        recordAuditLog(
            targetUserId = targetUserId,
            targetUserName = target?.name ?: "",
            targetUserUsername = target?.username ?: "",
            action = "Удаление аккаунта",
            oldValue = "Существует",
            newValue = "Удалён навсегда",
            reason = "Удалено (${curRole.title})"
        )
        onSuccess()
    }

    fun resetTargetUserAvatar(targetUserId: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == targetUserId }
        if (!curRole.canManageUsers) {
            onError("Недостаточно прав")
            return
        }
        if (target != null && target.id != cur.id && !curRole.canModifyTarget(target.userRole)) {
            onError("Недостаточно прав для изменения профиля «${target.userRole.title}»")
            return
        }
        _usersList.value = _usersList.value.map {
            if (it.id == targetUserId) it.copy(avatarId = "") else it
        }
        saveUsersToStorage()
        target?.copy(avatarId = "")?.let { syncUserToFirestore(it) }
        recordAuditLog(targetUserId = targetUserId, targetUserName = "", targetUserUsername = "", action = "Сброс аватара", oldValue = "", newValue = "Без аватара", reason = "Административный сброс")
        onSuccess()
    }

    fun resetTargetUserBanner(targetUserId: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == targetUserId }
        if (!curRole.canManageUsers) {
            onError("Недостаточно прав")
            return
        }
        if (target != null && target.id != cur.id && !curRole.canModifyTarget(target.userRole)) {
            onError("Недостаточно прав для изменения профиля «${target.userRole.title}»")
            return
        }
        _usersList.value = _usersList.value.map {
            if (it.id == targetUserId) it.copy(bannerUri = null, bannerPreset = "none") else it
        }
        saveUsersToStorage()
        target?.copy(bannerUri = null, bannerPreset = "none")?.let { syncUserToFirestore(it) }
        recordAuditLog(targetUserId = targetUserId, targetUserName = "", targetUserUsername = "", action = "Сброс баннера", oldValue = "", newValue = "Без баннера", reason = "Административный сброс")
        onSuccess()
    }

    fun setTargetUserFrame(targetUserId: String, frame: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == targetUserId }
        if (!curRole.canEditUserDetails) {
            onError("Недостаточно прав для изменения рамки (требуется Администратор+)")
            return
        }
        if (target != null && target.id != cur.id && !curRole.canModifyTarget(target.userRole)) {
            onError("Недостаточно прав для изменения профиля «${target.userRole.title}»")
            return
        }
        _usersList.value = _usersList.value.map {
            if (it.id == targetUserId) it.copy(avatarFrame = frame) else it
        }
        saveUsersToStorage()
        target?.copy(avatarFrame = frame)?.let { syncUserToFirestore(it) }
        recordAuditLog(targetUserId = targetUserId, targetUserName = "", targetUserUsername = "", action = "Изменение рамки", oldValue = "", newValue = frame, reason = "Изменено администратором")
        onSuccess()
    }

    fun updateTargetUserProfileDetails(
        targetUserId: String,
        name: String,
        surname: String,
        username: String,
        group: String,
        description: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == targetUserId }
        if (!curRole.canEditUserDetails) {
            onError("Недостаточно прав для редактирования данных (требуется Администратор+)")
            return
        }
        if (target != null && target.id != cur.id && !curRole.canModifyTarget(target.userRole)) {
            onError("Недостаточно прав для редактирования профиля «${target.userRole.title}»")
            return
        }
        val cleanUser = username.trim().removePrefix("@")
        _usersList.value = _usersList.value.map { u ->
            if (u.id == targetUserId) {
                u.copy(
                    name = name.trim(),
                    firstName = name.trim(),
                    lastName = surname.trim(),
                    username = cleanUser,
                    group = if (group.isNotBlank()) group else u.group,
                    description = description.trim()
                )
            } else u
        }
        saveUsersToStorage()
        _usersList.value.find { it.id == targetUserId }?.let { syncUserToFirestore(it) }
        recordAuditLog(targetUserId = targetUserId, targetUserName = name, targetUserUsername = cleanUser, action = "Редактирование профиля", oldValue = "", newValue = "$name $surname (@$cleanUser)", reason = "Администратор изменил данные")
        onSuccess()
    }

    fun setUserTag(
        userId: String,
        newTag: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        val target = _usersList.value.find { it.id == userId }
        if (target == null) {
            onError("Пользователь не найден")
            return
        }

        if (!curRole.isAdmin || (target.id != cur.id && !curRole.canModifyTarget(target.userRole))) {
            onError("Недостаточно прав для изменения тегов")
            return
        }

        val cleanTag = newTag.trim().uppercase()
        val oldTag = target.primaryTag
        val newTagsList = listOf(cleanTag)

        _usersList.value = _usersList.value.map { u ->
            if (u.id == userId) u.copy(tags = newTagsList) else u
        }

        if (_userProfile.value.id == userId) {
            _userProfile.value = _userProfile.value.copy(tags = newTagsList)
        }

        saveUsersToStorage()
        syncUserFieldsToFirestore(userId, mapOf("tags" to newTagsList))

        recordAuditLog(
            targetUserId = target.id,
            targetUserName = target.name,
            targetUserUsername = target.username,
            action = "Смена тега",
            oldValue = oldTag,
            newValue = cleanTag
        )

        onSuccess()
    }

    // Tag management
    fun createOrUpdateTag(tag: UserTag) {
        val safeId = sanitizeFirestoreDocId(tag.id, "tag")
        val safeTag = tag.copy(
            id = safeId,
            name = tag.name.trim().ifBlank { "Тег" }.take(64),
            colorHex = tag.colorHex.trim().ifBlank { "#CCFF00" }.take(16),
            description = tag.description.take(300),
            privileges = tag.privileges.take(20)
        )
        val list = _tagsList.value.toMutableList()
        val idx = list.indexOfFirst { it.id == tag.id || it.id == safeId || it.name.equals(safeTag.name, ignoreCase = true) }
        if (idx >= 0) {
            list[idx] = safeTag
        } else {
            list.add(safeTag)
        }
        _tagsList.value = list
        val ctx = appContext
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null && isUserAdminOrDev()) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("user_tags").document(safeId).set(
                        mapOf(
                            "id" to safeTag.id,
                            "name" to safeTag.name,
                            "colorHex" to safeTag.colorHex,
                            "description" to safeTag.description,
                            "privileges" to safeTag.privileges,
                            "isActive" to safeTag.isActive
                        )
                    ).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "user_tags/$safeId", e, "HbkRepository")
                }
            }
        }
        logAdminAction("Создан/изменён тег", "${safeTag.name} (${safeTag.colorHex})")
    }

    fun deleteTag(tagId: String) {
        val safeId = sanitizeFirestoreDocId(tagId, "tag")
        _tagsList.value = _tagsList.value.filter { it.id != tagId && it.id != safeId }
        val ctx = appContext
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null && isUserAdminOrDev()) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("user_tags").document(safeId).delete().await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "user_tags/$safeId", e, "HbkRepository")
                }
            }
        }
    }

    fun assignTagToUser(userId: String, tagName: String) {
        var updatedTags: List<String>? = null
        _usersList.value = _usersList.value.map { u ->
            if (u.id == userId) {
                val newTags = if (u.tags.contains(tagName)) u.tags else u.tags + tagName
                updatedTags = newTags
                u.copy(tags = newTags)
            } else u
        }
        if (_userProfile.value.id == userId) {
            val cur = _userProfile.value
            val newTags = if (cur.tags.contains(tagName)) cur.tags else cur.tags + tagName
            updatedTags = newTags
            _userProfile.value = cur.copy(tags = newTags)
        }
        saveUsersToStorage()
        updatedTags?.let { syncUserFieldsToFirestore(userId, mapOf("tags" to it)) }
        logAdminAction("Назначен тег", "Пользователь $userId -> $tagName")
    }

    fun removeTagFromUser(userId: String, tagName: String) {
        var updatedTags: List<String>? = null
        _usersList.value = _usersList.value.map { u ->
            if (u.id == userId) {
                val filtered = u.tags.filter { it != tagName }
                updatedTags = filtered
                u.copy(tags = filtered)
            } else u
        }
        if (_userProfile.value.id == userId) {
            val cur = _userProfile.value
            val filtered = cur.tags.filter { it != tagName }
            updatedTags = filtered
            _userProfile.value = cur.copy(tags = filtered)
        }
        saveUsersToStorage()
        updatedTags?.let { syncUserFieldsToFirestore(userId, mapOf("tags" to it)) }
        logAdminAction("Удалён тег", "Пользователь $userId: удалён $tagName")
    }

    // Mass Notifications broadcast by admin
    fun sendBroadcastNotification(
        title: String,
        message: String,
        category: NotificationCategory = NotificationCategory.ALL,
        mediaUri: String? = null,
        author: String = "Администрация"
    ) {
        val newNotif = AppNotification(
            id = UUID.randomUUID().toString(),
            category = category,
            title = title,
            message = message,
            time = "Сегодня, ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}",
            isRead = false,
            iconType = when (category) {
                NotificationCategory.IMPORTANT -> "alert"
                NotificationCategory.SUBSTITUTIONS -> "sync"
                else -> "bell"
            },
            mediaUri = mediaUri,
            author = author
        )
        _notifications.value = listOf(newNotif) + _notifications.value
        alertedNotificationIds.add(newNotif.id)

        showInAppBanner(title, message, author)
        appContext?.let { ctx ->
            HbkNotificationHelper.showSystemNotification(
                context = ctx,
                title = "📢 $title",
                message = message,
                category = category,
                targetScreen = "notifications",
                targetId = newNotif.id,
                playForegroundChime = true
            )
            if (FirestoreProvider.currentAuthUser(ctx) != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = FirestoreProvider.getDb(ctx)
                        val data = hashMapOf<String, Any?>(
                            "id" to newNotif.id,
                            "title" to title.take(160),
                            "message" to message.take(2000),
                            "category" to category.name,
                            "time" to newNotif.time,
                            "targetGroup" to "ALL",
                            "targetUserId" to "ALL",
                            "author" to author,
                            "iconType" to newNotif.iconType,
                            "mediaUri" to mediaUri,
                            "targetScreen" to "notifications",
                            "isRead" to false,
                            "createdAtEpochMs" to System.currentTimeMillis()
                        )
                        db.collection("notifications").document(newNotif.id).set(data).await()
                    } catch (e: Exception) {
                        FirestoreErrorHandler.handle(OperationType.WRITE, "notifications/${newNotif.id}", e, "HbkRepository")
                    }
                }
            }
        }

        logAdminAction("Массовая рассылка", "$title (${category.label})")
    }

    // Chat system
    fun sendChatMessage(
        recipientId: String,
        text: String,
        mediaUri: String? = null,
        mediaType: String? = null,
        is24hEphemeral: Boolean = false,
        replyToId: String? = null,
        replyToSender: String? = null,
        replyToText: String? = null,
        voiceDurationSeconds: Int? = null
    ) {
        val cur = _userProfile.value
        if (cur.isBlocked || cur.confirmationStatus.equals("REJECTED", ignoreCase = true)) {
            return
        }

        val now = System.currentTimeMillis()
        val expiresEpochMs = if (is24hEphemeral) now + 24 * 3600 * 1000L else null
        val msgId = UUID.randomUUID().toString()
        val effectiveUid = appContext?.let { FirestoreProvider.currentAuthUser(it)?.uid }?.takeIf { it.isNotBlank() } ?: cur.id

        val initialMsg = ChatMessage(
            id = msgId,
            senderId = effectiveUid,
            senderName = cur.name.ifBlank { "Пользователь" },
            senderAvatar = cur.avatarId,
            senderGroup = cur.group,
            recipientId = recipientId,
            text = text,
            mediaUri = mediaUri,
            mediaType = mediaType,
            voiceDurationSeconds = voiceDurationSeconds,
            is24hEphemeral = is24hEphemeral,
            expiresAtEpochMs = expiresEpochMs,
            timestampEpochMs = now,
            isRead = false,
            isDelivered = false,
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToText = replyToText
        )

        // Optimistically show message immediately in chat list
        _chatMessages.value = _chatMessages.value + initialMsg
        saveChatMessagesToStorage()

        CoroutineScope(Dispatchers.IO).launch {
            val isGroup = recipientId.startsWith("grp_") || recipientId.startsWith("group_") || _groupChats.value.any { it.id == recipientId }
            val chatId = resolveChatIdForParticipants(effectiveUid, recipientId)

            val finalMediaUri = if (!mediaUri.isNullOrBlank()) {
                if (mediaUri.startsWith("http://") || mediaUri.startsWith("https://")) {
                    mediaUri
                } else if (appContext != null) {
                    try {
                        val parsedUri = android.net.Uri.parse(mediaUri)
                        com.example.util.FirebaseStorageManager.uploadChatPhoto(
                            context = appContext!!,
                            chatId = chatId,
                            messageId = msgId,
                            uri = parsedUri,
                            senderId = effectiveUid
                        )
                    } catch (e: Exception) {
                        Log.e("HbkRepository", "Firebase Cloud Storage upload failed, falling back to persistent cache: ${e.message}")
                        try {
                            com.example.util.ImagePersistenceHelper.processAndPersistImageUri(appContext!!, mediaUri, maxDimension = 900, quality = 85)
                        } catch (_: Exception) {
                            mediaUri
                        }
                    }
                } else {
                    mediaUri
                }
            } else {
                null
            }

            withContext(Dispatchers.Main) {
                _chatMessages.value = _chatMessages.value.map {
                    if (it.id == msgId) it.copy(mediaUri = finalMediaUri, isDelivered = true) else it
                }
                saveChatMessagesToStorage()
            }

            // Sync to Firestore if available
            appContext?.let { ctx ->
                if (FirestoreProvider.currentAuthUser(ctx) == null) return@let
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    val summary = when (mediaType) {
                        "voice" -> "🎤 Голосовое сообщение"
                        "image" -> "📷 Фотография"
                        "gif" -> "GIF-анимация"
                        else -> text.take(400)
                    }
                    val participants = if (isGroup) {
                        (_groupChats.value.find { it.id == recipientId }?.memberIds ?: listOf(effectiveUid))
                            .filter { it.isNotBlank() }
                            .distinct()
                            .take(200)
                    } else {
                        listOf(effectiveUid, recipientId).filter { it.isNotBlank() }.distinct()
                    }
                    db.collection("chats").document(chatId).set(
                        mapOf(
                            "participantIds" to participants,
                            "isGroup" to isGroup,
                            "lastMessageText" to summary.take(400),
                            "updatedAtEpochMs" to now
                        ),
                        SetOptions.merge()
                    ).await()

                    val docMap = mutableMapOf<String, Any?>(
                        "id" to msgId,
                        "senderId" to initialMsg.senderId,
                        "senderName" to initialMsg.senderName,
                        "senderAvatar" to initialMsg.senderAvatar,
                        "senderGroup" to initialMsg.senderGroup,
                        "recipientId" to initialMsg.recipientId,
                        "text" to initialMsg.text.take(4000),
                        "mediaUri" to (finalMediaUri ?: ""),
                        "mediaType" to (initialMsg.mediaType ?: ""),
                        "voiceDurationSeconds" to initialMsg.voiceDurationSeconds,
                        "is24hEphemeral" to initialMsg.is24hEphemeral,
                        "expiresAtEpochMs" to initialMsg.expiresAtEpochMs,
                        "timestampEpochMs" to initialMsg.timestampEpochMs,
                        "isRead" to false,
                        "isDelivered" to true,
                        "replyToId" to initialMsg.replyToId,
                        "replyToSender" to initialMsg.replyToSender,
                        "replyToText" to initialMsg.replyToText
                    )
                    db.collection("chats").document(chatId).collection("messages").document(msgId).set(docMap).await()

                    if (isGroup) {
                        db.collection("group_chats").document(recipientId).set(
                            mapOf(
                                "lastMessageText" to summary.take(60),
                                "lastMessageTimeEpochMs" to now
                            ),
                            SetOptions.merge()
                        ).await()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "chats/$chatId/messages/$msgId", e, "HbkRepository")
                }
            }
        }
    }

    private fun resolveChatIdForParticipants(idA: String, idB: String): String {
        val isGroup = idB.startsWith("grp_") || idB.startsWith("group_") || _groupChats.value.any { it.id == idB }
        return if (isGroup) {
            idB
        } else {
            val sortedIds = listOf(idA, idB).sorted()
            "${sortedIds[0]}_${sortedIds[1]}"
        }
    }

    private fun resolveChatIdForMessage(msg: ChatMessage, myId: String): String {
        val rec = msg.recipientId
        if (rec.startsWith("grp_") || rec.startsWith("group_") || _groupChats.value.any { it.id == rec }) {
            return rec
        }
        val otherId = if (msg.senderId == myId) msg.recipientId else msg.senderId
        val sortedIds = listOf(myId, otherId).sorted()
        return "${sortedIds[0]}_${sortedIds[1]}"
    }

    fun deleteChatMessage(messageId: String, recipientId: String) {
        val cur = _userProfile.value
        val msg = _chatMessages.value.find { it.id == messageId } ?: return
        val myId = FirestoreProvider.currentAuthUser(appContext)?.uid ?: cur.id
        val isOwnMessage = msg.senderId == cur.id || msg.senderId == myId || (cur.email.isNotBlank() && msg.senderId.equals(cur.email, ignoreCase = true))
        val canDelete = isOwnMessage || cur.isAdmin || cur.isDeveloper
        if (!canDelete) return

        _chatMessages.value = _chatMessages.value.filter { it.id != messageId }
        saveChatMessagesToStorage()

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        val chatId = resolveChatIdForParticipants(myId, recipientId)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("chats").document(chatId).collection("messages").document(messageId).delete().await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "chats/$chatId/messages/$messageId", e, "HbkRepository")
            }
        }
    }

    fun setTyping(isTyping: Boolean, recipientId: String) {
        val cur = _userProfile.value
        if (isTyping) {
            val status = TypingStatus(userId = cur.id, userName = cur.name, recipientId = recipientId)
            _typingUsers.value = _typingUsers.value.filter { it.userId != cur.id } + status
        } else {
            _typingUsers.value = _typingUsers.value.filter { it.userId != cur.id }
        }
    }

    fun toggleReaction(messageId: String, emoji: String) {
        val myId = FirestoreProvider.currentAuthUser(appContext)?.uid ?: _userProfile.value.id
        val targetMsg = _chatMessages.value.find { it.id == messageId } ?: return
        val currentReactions = targetMsg.reactions.toMutableMap()
        val usersList = (currentReactions[emoji] ?: emptyList()).toMutableList()
        if (usersList.contains(myId)) {
            usersList.remove(myId)
        } else {
            usersList.add(myId)
        }
        if (usersList.isEmpty()) {
            currentReactions.remove(emoji)
        } else {
            currentReactions[emoji] = usersList
        }

        _chatMessages.value = _chatMessages.value.map { msg ->
            if (msg.id == messageId) msg.copy(reactions = currentReactions) else msg
        }
        saveChatMessagesToStorage()

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        val chatId = resolveChatIdForMessage(targetMsg, myId)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("chats").document(chatId).collection("messages").document(messageId)
                    .update("reactions", currentReactions)
                    .await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "chats/$chatId/messages/$messageId", e, "HbkRepository")
            }
        }
    }

    fun deleteDirectChat(otherUserId: String) {
        val cur = _userProfile.value
        val curId = FirestoreProvider.currentAuthUser(appContext)?.uid ?: cur.id
        _chatMessages.value = _chatMessages.value.filterNot {
            (it.senderId == curId && it.recipientId == otherUserId) ||
            (it.senderId == otherUserId && it.recipientId == curId) ||
            (it.senderId == cur.id && it.recipientId == otherUserId) ||
            (it.senderId == otherUserId && it.recipientId == cur.id)
        }
        saveChatMessagesToStorage()

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        val chatId = resolveChatIdForParticipants(curId, otherUserId)
        val isAdmin = isUserAdminOrDev()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val msgCol = db.collection("chats").document(chatId).collection("messages")
                val snap = if (isAdmin) {
                    msgCol.get().await()
                } else {
                    msgCol.whereEqualTo("senderId", curId).get().await()
                }
                for (chunk in snap.documents.chunked(400)) {
                    val batch = db.batch()
                    for (doc in chunk) batch.delete(doc.reference)
                    batch.commit().await()
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "chats/$chatId/messages", e, "HbkRepository")
            }
        }
    }

    fun editChatMessage(messageId: String, newText: String) {
        val trimmed = newText.trim()
        if (trimmed.isBlank()) return
        val cur = _userProfile.value
        val myId = FirestoreProvider.currentAuthUser(appContext)?.uid ?: cur.id
        val targetMsg = _chatMessages.value.find { it.id == messageId } ?: return
        val canEdit = targetMsg.senderId == cur.id || targetMsg.senderId == myId || cur.isAdmin || cur.isDeveloper
        if (!canEdit) return

        _chatMessages.value = _chatMessages.value.map { msg ->
            if (msg.id == messageId) msg.copy(text = trimmed) else msg
        }
        saveChatMessagesToStorage()

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        val chatId = resolveChatIdForMessage(targetMsg, myId)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("chats").document(chatId).collection("messages").document(messageId)
                    .update(
                        mapOf(
                            "text" to trimmed.take(4000),
                            "editedAtEpochMs" to System.currentTimeMillis()
                        )
                    ).await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "chats/$chatId/messages/$messageId", e, "HbkRepository")
            }
        }
    }

    fun addFriend(userId: String) {
        if (!_friendsList.value.contains(userId)) {
            _friendsList.value = _friendsList.value + userId
        }
    }

    fun addToBlacklist(userId: String) {
        if (userId.isBlank()) return
        if (!_blackList.value.contains(userId)) {
            _blackList.value = _blackList.value + userId
            syncPrivateAccountToFirestore()
        }
    }

    fun removeFromBlacklist(userId: String) {
        if (_blackList.value.contains(userId)) {
            _blackList.value = _blackList.value - userId
            syncPrivateAccountToFirestore()
        }
    }

    private fun saveChatMessagesToStorage() {
        val prefs = sharedPrefs ?: return
        val listToSave = _chatMessages.value.takeLast(300).toList()
        storageIoScope.launch {
            try {
                val jsonArray = JSONArray()
                for (msg in listToSave) {
                    val obj = JSONObject().apply {
                        put("id", msg.id)
                        put("senderId", msg.senderId)
                        put("senderName", msg.senderName)
                        put("senderAvatar", msg.senderAvatar)
                        put("senderGroup", msg.senderGroup)
                        put("recipientId", msg.recipientId)
                        put("text", msg.text)
                        put("mediaUri", msg.mediaUri ?: "")
                        put("mediaType", msg.mediaType ?: "")
                        put("is24hEphemeral", msg.is24hEphemeral)
                        msg.expiresAtEpochMs?.let { put("expiresAtEpochMs", it) }
                        put("timestampEpochMs", msg.timestampEpochMs)
                        put("isRead", msg.isRead)
                    }
                    jsonArray.put(obj)
                }
                prefs.edit().putString("cached_chat_messages", jsonArray.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    private fun loadChatMessagesFromStorage() {
        val prefs = sharedPrefs ?: return
        val raw = prefs.getString("cached_chat_messages", null) ?: return
        try {
            val array = JSONArray(raw)
            val list = mutableListOf<ChatMessage>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val isEphemeral = obj.optBoolean("is24hEphemeral", false)
                val expiresAt = if (obj.has("expiresAtEpochMs")) obj.getLong("expiresAtEpochMs") else null
                if (isEphemeral && expiresAt != null && System.currentTimeMillis() > expiresAt) {
                    continue
                }
                list.add(
                    ChatMessage(
                        id = obj.getString("id"),
                        senderId = obj.getString("senderId"),
                        senderName = obj.optString("senderName", "Собеседник"),
                        senderAvatar = obj.optString("senderAvatar", "").takeIf { it != "default_user" } ?: "",
                        senderGroup = obj.optString("senderGroup", ""),
                        recipientId = obj.getString("recipientId"),
                        text = obj.optString("text", ""),
                        mediaUri = obj.optString("mediaUri").takeIf { it.isNotBlank() },
                        mediaType = obj.optString("mediaType").takeIf { it.isNotBlank() },
                        is24hEphemeral = isEphemeral,
                        expiresAtEpochMs = expiresAt,
                        timestampEpochMs = obj.optLong("timestampEpochMs", System.currentTimeMillis()),
                        isRead = obj.optBoolean("isRead", false)
                    )
                )
            }
            if (list.isNotEmpty()) {
                val currentMap = _chatMessages.value.associateBy { it.id }.toMutableMap()
                for (msg in list) {
                    currentMap[msg.id] = msg
                }
                _chatMessages.value = currentMap.values.sortedBy { it.timestampEpochMs }
            }
        } catch (_: Exception) {}
    }

    fun listenToChatMessages(otherUserId: String) {
        val context = appContext ?: return
        val authUser = FirestoreProvider.currentAuthUser(context) ?: return
        val myId = authUser.uid
        val chatId = resolveChatIdForParticipants(myId, otherUserId)
        try {
            val db = FirestoreProvider.getDb(context)
            chatMessagesListeners.remove(chatId)?.remove()
            chatMessagesListeners[chatId] = db.collection("chats").document(chatId).collection("messages")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "chats/$chatId/messages", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot == null) return@addSnapshotListener
                    val list = snapshot.documents.mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        val isEphemeral = data["is24hEphemeral"] as? Boolean ?: false
                        val expiresAt = (data["expiresAtEpochMs"] as? Number)?.toLong()
                        if (isEphemeral && expiresAt != null && System.currentTimeMillis() > expiresAt) {
                            return@mapNotNull null
                        }
                        @Suppress("UNCHECKED_CAST")
                        val parsedReactions = (data["reactions"] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
                            val key = k as? String ?: return@mapNotNull null
                            val users = (v as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                            if (users.isNotEmpty()) key to users else null
                        }?.toMap() ?: emptyMap()

                        ChatMessage(
                            id = doc.id,
                            senderId = data["senderId"] as? String ?: "",
                            senderName = data["senderName"] as? String ?: "Собеседник",
                            senderAvatar = (data["senderAvatar"] as? String)?.takeIf { it != "default_user" } ?: "",
                            senderGroup = data["senderGroup"] as? String ?: "",
                            recipientId = data["recipientId"] as? String ?: "",
                            text = data["text"] as? String ?: "",
                            mediaUri = data["mediaUri"] as? String,
                            mediaType = data["mediaType"] as? String,
                            voiceDurationSeconds = (data["voiceDurationSeconds"] as? Number)?.toInt(),
                            is24hEphemeral = isEphemeral,
                            expiresAtEpochMs = expiresAt,
                            timestampEpochMs = (data["timestampEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                            isRead = data["isRead"] as? Boolean ?: false,
                            replyToId = data["replyToId"] as? String,
                            replyToSender = data["replyToSender"] as? String,
                            replyToText = data["replyToText"] as? String,
                            reactions = parsedReactions
                        )
                    }
                    if (list.isNotEmpty()) {
                        val currentMap = _chatMessages.value.associateBy { it.id }.toMutableMap()
                        for (msg in list) {
                            currentMap[msg.id] = msg
                        }
                        _chatMessages.value = currentMap.values.sortedBy { it.timestampEpochMs }
                        saveChatMessagesToStorage()
                    }
                }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "chats/$chatId/messages", e, "HbkRepository")
        }
    }

    fun preloadUserChats() {
        loadChatMessagesFromStorage()
    }

    fun signOut() {
        markUserOffline()
        lastBootstrappedAuthUid = null
        hasConfirmedRemoteUserDoc = false
        _pendingRoleGrantNotice.value = null
        _studentPass.value = null
        _selectedPassCardDesign.value = PassCardDesign.CYBER_NEON
        hasRemoteUsersSnapshot = false
        hasRemotePollsSnapshot = false
        hasRemoteSubstitutionsSnapshot = false
        hasRemoteGroupChatsSnapshot = false
        hasRemoteGroupsSnapshot = false
        hasRemoteTagsSnapshot = false
        hasReceivedInitialNotifSnapshot = false
        detachAllFirestoreListeners()
        _notifications.value = emptyList()
        _friendRequests.value = emptyList()
        _friendships.value = emptyList()
        _groupChats.value = emptyList()
        _supportTickets.value = emptyList()
        _userReports.value = emptyList()
        _blackList.value = emptyList()
        persistedReadNotificationIds.clear()
        persistedDismissedNotificationIds.clear()
        alertedNotificationIds.clear()
        seenRoleGrantIds.clear()
        sharedPrefs?.edit()?.apply {
            putBoolean("user_is_authenticated", false)
            putString("user_email", "")
            putString("user_name", "")
            putString("user_avatar", "")
            putString("user_banner_preset", "none")
            remove("user_id")
            remove("user_role")
            remove("user_is_admin")
            remove("user_is_developer")
            remove("user_username")
            remove("user_first_name")
            remove("user_last_name")
            remove("user_group")
            remove("user_bio")
            remove("user_status")
            remove("user_telegram")
            remove("user_steam")
            remove("user_vk")
            remove("user_tiktok")
            remove("user_banner_uri")
            remove("user_banner_appear_effect")
            remove("user_is_live_banner")
            remove("user_is_live_avatar")
            remove("user_avatar_shape")
            remove("user_avatar_frame")
            remove("user_avatar_effect")
            remove("user_avatar_appear_effect")
            remove("user_profile_effect")
            remove("user_profile_border_effect")
            remove("user_about_glow_effect")
            remove("user_profile_effect_enabled")
            remove("user_avatar_effect_enabled")
            remove("user_effect_intensity")
            remove("user_profile_badge")
            remove("user_profile_background")
            remove("user_active_effects")
            remove("user_power_save")
            remove("user_chat_access")
            remove("user_chat_access_status")
            remove("user_is_deleted")
            remove("user_profile_music_title")
            remove("user_profile_music_artist")
            remove("user_profile_music_url")
            remove("read_notification_ids")
            remove("dismissed_notification_ids")
            remove("seen_role_grant_ids")
            remove("cached_pass_status")
            remove("cached_pass_fullname")
            remove("cached_pass_group")
            remove("cached_pass_number")
            remove("cached_pass_uid")
            remove("cached_pass_design")
            remove("cached_pass_ready")
            remove("cached_pass_provider")
            remove("cached_pass_cred_ref")
            putBoolean("profile_completed", false)
            putBoolean("user_is_blocked", false)
            remove("user_block_reason")
            remove("user_block_expires_at")
            remove("user_block_expires_epoch_ms")
            apply()
        }
        _userProfile.value = UserProfile(
            name = "",
            group = _currentGroup.value,
            telegram = "",
            email = "",
            role = "Гость",
            isAdmin = false,
            isDeveloper = false,
            isAuthenticated = false,
            isBlocked = false,
            blockReason = null,
            blockExpiresAt = null,
            blockExpiresEpochMs = null,
            avatarId = "",
            bannerPreset = "none",
            bannerUri = null
        )
        logAdminAction("Выход из аккаунта", "Пользователь вышел из системы")
    }


    fun selectGroup(groupName: String) {
        _currentGroup.value = groupName
        _groups.value = _groups.value.map {
            it.copy(isCurrent = it.name == groupName)
        }
        val current = _userProfile.value
        val preservedRole = when {
            current.isDeveloper || current.email.equals(DEVELOPER_EMAIL, ignoreCase = true) -> "Владелец • Разработчик"
            current.userRole == UserRole.OWNER || current.userRole == UserRole.SUPER_ADMIN -> current.role
            current.userRole == UserRole.ADMIN || current.isAdmin -> "Администратор • $groupName"
            current.userRole == UserRole.MODERATOR -> "Модератор • $groupName"
            current.userRole == UserRole.JUNIOR_MODERATOR -> "Младший модератор • $groupName"
            !current.isAuthenticated -> current.role
            else -> "Ученик • $groupName"
        }
        _userProfile.value = current.copy(
            group = groupName,
            role = preservedRole
        )
        sharedPrefs?.edit()?.apply {
            putString("current_group", groupName)
            putString("user_group", groupName)
            putString("user_role", preservedRole)
            apply()
        }
        recalculateSchedules()
    }

    fun setSelectedDay(day: DayOfWeekEnum) {
        _selectedDay.value = day
    }

    private fun saveCustomGroupsToStorage() {
        val prefs = sharedPrefs ?: return
        val defaultNorms = CollegeSchedulesData.defaultGroups.map { normalizeGroupName(it.name).lowercase() }.toSet()
        val customOnly = _groups.value.filter { normalizeGroupName(it.name).lowercase() !in defaultNorms }
        val jsonArray = JSONArray()
        customOnly.forEach { g ->
            jsonArray.put(
                org.json.JSONObject().apply {
                    put("id", g.id)
                    put("name", g.name)
                    put("lessonCount", g.lessonCount)
                    put("finishTime", g.finishTime)
                    put("isUnderDevelopment", g.isUnderDevelopment)
                }
            )
        }
        prefs.edit().putString("custom_groups_v1", jsonArray.toString()).apply()
    }

    private fun loadCustomGroupsFromStorage(prefs: SharedPreferences) {
        val raw = prefs.getString("custom_groups_v1", null) ?: return
        if (raw.isBlank()) return
        try {
            val array = JSONArray(raw)
            val existingNorms = _groups.value.map { normalizeGroupName(it.name).lowercase() }.toMutableSet()
            val added = mutableListOf<CollegeGroup>()
            val activeNorm = normalizeGroupName(_currentGroup.value)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val gName = obj.optString("name", "").trim()
                if (gName.isBlank()) continue
                val norm = normalizeGroupName(gName).lowercase()
                if (existingNorms.add(norm)) {
                    added.add(
                        CollegeGroup(
                            id = obj.optString("id", "g_${UUID.randomUUID().toString().take(6)}"),
                            name = gName,
                            lessonCount = obj.optInt("lessonCount", 8),
                            finishTime = obj.optString("finishTime", "16:10"),
                            isCurrent = normalizeGroupName(gName) == activeNorm,
                            isUnderDevelopment = obj.optBoolean("isUnderDevelopment", false)
                        )
                    )
                }
            }
            if (added.isNotEmpty()) {
                _groups.value = _groups.value + added
            }
        } catch (_: Exception) {
        }
    }

    fun addGroup(name: String, lessonCount: Int = 8, finishTime: String = "16:10", isUnderDevelopment: Boolean = false) {
        val cleanName = name.replace("\\s+".toRegex(), " ").trim().take(64)
        if (cleanName.isBlank()) return
        val norm = normalizeGroupName(cleanName).lowercase()
        if (_groups.value.any { normalizeGroupName(it.name).lowercase() == norm }) return
        val groupId = sanitizeFirestoreDocId("g_${UUID.randomUUID().toString().take(6)}", "grp")
        val courseNum = getCourseForGroup(cleanName).coerceIn(1, 6)
        val newGroup = CollegeGroup(
            id = groupId,
            name = cleanName,
            lessonCount = lessonCount.coerceIn(1, 12),
            finishTime = finishTime.take(16),
            isCurrent = false,
            isUnderDevelopment = isUnderDevelopment,
            course = courseNum
        )
        _groups.value = _groups.value + newGroup
        saveCustomGroupsToStorage()
        val ctx = appContext
        if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null && isUserAdminOrDev()) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("college_groups").document(newGroup.id).set(
                        mapOf(
                            "id" to newGroup.id,
                            "name" to newGroup.name,
                            "lessonCount" to newGroup.lessonCount,
                            "finishTime" to newGroup.finishTime,
                            "isUnderDevelopment" to newGroup.isUnderDevelopment,
                            "course" to newGroup.course
                        )
                    ).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "college_groups/${newGroup.id}", e, "HbkRepository")
                }
            }
        }
        logAdminAction("Создана группа", "$cleanName (${newGroup.lessonCount} уроков)")
    }

    // Structured substitution by lesson number/range (e.g. "1-2" or "3") with Cloud Sync
    fun addSubstitutionByLesson(
        type: SubstitutionType,
        group: String,
        day: DayOfWeekEnum,
        lessonNumbersText: String,
        replacementSubject: String,
        room: String,
        teacher: String,
        isToday: Boolean = true,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val numbers = parseLessonNumbers(lessonNumbersText)
        val timeStr = when {
            numbers.containsAll(listOf(1, 2)) -> "09:00 – 10:40"
            numbers.containsAll(listOf(3, 4)) -> "10:50 – 12:30"
            numbers.containsAll(listOf(5, 6)) -> "12:40 – 14:20"
            numbers.containsAll(listOf(7, 8)) -> "14:30 – 16:10"
            numbers.contains(1) -> "09:00 – 09:45"
            numbers.contains(2) -> "09:55 – 10:40"
            numbers.contains(3) -> "10:50 – 11:35"
            numbers.contains(4) -> "11:45 – 12:30"
            numbers.contains(5) -> "12:40 – 13:25"
            numbers.contains(6) -> "13:35 – 14:20"
            numbers.contains(7) -> "14:30 – 15:15"
            numbers.contains(8) -> "15:25 – 16:10"
            else -> "09:00 – 10:40"
        }
        val displayTitle = if (type == SubstitutionType.CANCELLATION) {
            "Отмена уроков $lessonNumbersText ($group)"
        } else {
            "$replacementSubject (Урок $lessonNumbersText)"
        }

        val subId = UUID.randomUUID().toString()
        val todayEpoch = java.time.LocalDate.now().toEpochDay()
        val newSub = Substitution(
            id = subId,
            type = type,
            title = displayTitle,
            time = timeStr,
            room = room,
            date = if (isToday) "Сегодня" else "Завтра",
            isToday = isToday,
            group = group,
            day = day,
            lessonNumbersText = lessonNumbersText,
            lessonNumbers = numbers,
            replacementSubject = replacementSubject,
            teacher = teacher,
            activeDateEpochDay = todayEpoch
        )
        _substitutions.value = listOf(newSub) + _substitutions.value.filter { it.id != subId }
        saveSubstitutionsToStorage()
        recalculateSchedules()
        logAdminAction("Добавлена замена ($group)", "$replacementSubject ($lessonNumbersText урок, Каб. $room)")

        val notifTitle = "🔄 Замена для $group"
        val notifMessage = if (type == SubstitutionType.CANCELLATION) {
            "Отмена уроков: $lessonNumbersText"
        } else {
            "Урок $lessonNumbersText: $replacementSubject (Каб. $room)"
        }
        showInAppBanner(notifTitle, notifMessage, "Замены ХБ")
        appContext?.let { ctx ->
            HbkNotificationHelper.showSystemNotification(
                context = ctx,
                title = notifTitle,
                message = notifMessage,
                category = NotificationCategory.SUBSTITUTIONS,
                targetScreen = "substitutions",
                targetId = subId,
                playForegroundChime = true
            )
        }

        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val subDoc = mapOf(
                        "id" to newSub.id,
                        "type" to newSub.type.name,
                        "title" to newSub.title,
                        "time" to newSub.time,
                        "room" to newSub.room,
                        "date" to newSub.date,
                        "isToday" to newSub.isToday,
                        "group" to newSub.group,
                        "day" to newSub.day.name,
                        "lessonNumbersText" to newSub.lessonNumbersText,
                        "lessonNumbers" to newSub.lessonNumbers,
                        "replacementSubject" to newSub.replacementSubject,
                        "teacher" to newSub.teacher,
                        "activeDateEpochDay" to newSub.activeDateEpochDay,
                        "createdAtEpochMs" to System.currentTimeMillis()
                    )
                    db.collection("substitutions").document(newSub.id).set(subDoc).await()
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "substitutions/${newSub.id}", e, "HbkRepository")
                    withContext(Dispatchers.Main) {
                        onError(e.localizedMessage ?: "Ошибка сохранения на сервере")
                    }
                }
            }
        } else {
            onSuccess()
        }
    }

    fun addSubstitution(type: SubstitutionType, title: String, time: String, room: String, isToday: Boolean, group: String = "Группа 9", onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        addSubstitutionByLesson(
            type = type,
            group = group,
            day = DayOfWeekEnum.MON,
            lessonNumbersText = "1-2",
            replacementSubject = title,
            room = room,
            teacher = "",
            isToday = isToday,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    fun deleteSubstitution(id: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val sub = _substitutions.value.find { it.id == id }
        _substitutions.value = _substitutions.value.filter { it.id != id }
        saveSubstitutionsToStorage()
        recalculateSchedules()
        if (sub != null) {
            logAdminAction("Удалена замена", "${sub.title} (${sub.group})")
        }
        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    db.collection("substitutions").document(id).delete().await()
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "substitutions/$id", e, "HbkRepository")
                    withContext(Dispatchers.Main) {
                        onError(e.localizedMessage ?: "Ошибка удаления на сервере")
                    }
                }
            }
        } else {
            onSuccess()
        }
    }

    fun updateSubstitution(
        id: String,
        type: SubstitutionType,
        group: String,
        day: DayOfWeekEnum,
        lessonNumbersText: String,
        replacementSubject: String,
        room: String,
        teacher: String,
        isToday: Boolean = true,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val numbers = parseLessonNumbers(lessonNumbersText)
        val timeStr = when {
            numbers.containsAll(listOf(1, 2)) -> "09:00 – 10:40"
            numbers.containsAll(listOf(3, 4)) -> "10:50 – 12:30"
            numbers.containsAll(listOf(5, 6)) -> "12:40 – 14:20"
            numbers.containsAll(listOf(7, 8)) -> "14:30 – 16:10"
            numbers.contains(1) -> "09:00 – 09:45"
            numbers.contains(2) -> "09:55 – 10:40"
            numbers.contains(3) -> "10:50 – 11:35"
            numbers.contains(4) -> "11:45 – 12:30"
            numbers.contains(5) -> "12:40 – 13:25"
            numbers.contains(6) -> "13:35 – 14:20"
            numbers.contains(7) -> "14:30 – 15:15"
            numbers.contains(8) -> "15:25 – 16:10"
            else -> "09:00 – 10:40"
        }
        val displayTitle = if (type == SubstitutionType.CANCELLATION) {
            "Отмена уроков $lessonNumbersText ($group)"
        } else {
            "$replacementSubject (Урок $lessonNumbersText)"
        }

        val todayEpoch = java.time.LocalDate.now().toEpochDay()
        val updatedSub = Substitution(
            id = id,
            type = type,
            title = displayTitle,
            time = timeStr,
            room = room,
            date = if (isToday) "Сегодня" else "Завтра",
            isToday = isToday,
            group = group,
            day = day,
            lessonNumbersText = lessonNumbersText,
            lessonNumbers = numbers,
            replacementSubject = replacementSubject,
            teacher = teacher,
            activeDateEpochDay = todayEpoch
        )
        _substitutions.value = _substitutions.value.map { if (it.id == id) updatedSub else it }
        saveSubstitutionsToStorage()
        recalculateSchedules()
        logAdminAction("Обновлена замена ($group)", "$replacementSubject ($lessonNumbersText урок, Каб. $room)")

        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val subDoc = mapOf(
                        "id" to updatedSub.id,
                        "type" to updatedSub.type.name,
                        "title" to updatedSub.title,
                        "time" to updatedSub.time,
                        "room" to updatedSub.room,
                        "date" to updatedSub.date,
                        "isToday" to updatedSub.isToday,
                        "group" to updatedSub.group,
                        "day" to updatedSub.day.name,
                        "lessonNumbersText" to updatedSub.lessonNumbersText,
                        "lessonNumbers" to updatedSub.lessonNumbers,
                        "replacementSubject" to updatedSub.replacementSubject,
                        "teacher" to updatedSub.teacher,
                        "activeDateEpochDay" to updatedSub.activeDateEpochDay,
                        "updatedAtEpochMs" to System.currentTimeMillis()
                    )
                    db.collection("substitutions").document(id).set(subDoc).await()
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "substitutions/$id", e, "HbkRepository")
                    withContext(Dispatchers.Main) {
                        onError(e.localizedMessage ?: "Ошибка обновления на сервере")
                    }
                }
            }
        } else {
            onSuccess()
        }
    }

    fun clearAllSubstitutions(onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        _substitutions.value = emptyList()
        saveSubstitutionsToStorage()
        recalculateSchedules()
        logAdminAction("Очищены замены", "Раздел замен очищен, уроки вернулись к базовому расписанию")
        val context = appContext
        if (context != null && FirestoreProvider.currentAuthUser(context) != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val snapshot = db.collection("substitutions").get().await()
                    val batch = db.batch()
                    for (doc in snapshot.documents) {
                        batch.delete(doc.reference)
                    }
                    batch.commit().await()
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "substitutions", e, "HbkRepository")
                    withContext(Dispatchers.Main) {
                        onError(e.localizedMessage ?: "Ошибка очистки на сервере")
                    }
                }
            }
        } else {
            onSuccess()
        }
    }

    private fun syncPrivateAccountToFirestore(uidOverride: String? = null) {
        val ctx = appContext ?: return
        val authUser = FirestoreProvider.currentAuthUser(ctx) ?: return
        val targetUid = authUser.uid.ifBlank { uidOverride ?: _userProfile.value.id }
        if (targetUid.isBlank() || targetUid == "local_user") return

        val readSnapshot = persistedReadNotificationIds.toList().takeLast(300)
        val dismissedSnapshot = persistedDismissedNotificationIds.toList().takeLast(300)
        val blackListSnapshot = _blackList.value.distinct().take(500)
        val settings = _notificationSettings.value
        val emailSnapshot = _userProfile.value.email.ifBlank { authUser.email.orEmpty() }.take(160)

        storageIoScope.launch {
            try {
                val db = FirestoreProvider.getDb(ctx)
                db.collection("users").document(targetUid)
                    .collection("private").document("account")
                    .set(
                        mapOf(
                            "email" to emailSnapshot,
                            "blackList" to blackListSnapshot,
                            "notificationSettings" to mapOf(
                                "pushEnabled" to settings.pushEnabled,
                                "newsEnabled" to settings.newsEnabled,
                                "scheduleEnabled" to settings.scheduleEnabled,
                                "substitutionsEnabled" to settings.substitutionsEnabled,
                                "pollsEnabled" to settings.pollsEnabled,
                                "systemEnabled" to settings.systemEnabled,
                                "premiumEnabled" to settings.premiumEnabled,
                                "chatEventsEnabled" to settings.chatEventsEnabled
                            ),
                            "readNotificationIds" to readSnapshot,
                            "dismissedNotificationIds" to dismissedSnapshot,
                            "updatedAtEpochMs" to System.currentTimeMillis()
                        ),
                        SetOptions.merge()
                    ).await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/$targetUid/private/account", e, "HbkRepository")
            }
        }
    }

    private fun persistNotificationTrackingToPrefsAndCloud() {
        val readSnapshot = persistedReadNotificationIds.toList().takeLast(300)
        val dismissedSnapshot = persistedDismissedNotificationIds.toList().takeLast(300)
        sharedPrefs?.edit()
            ?.putStringSet("read_notification_ids", readSnapshot.toSet())
            ?.putStringSet("dismissed_notification_ids", dismissedSnapshot.toSet())
            ?.apply()
        syncPrivateAccountToFirestore()
    }

    fun deleteNotification(id: String) {
        persistedDismissedNotificationIds.add(id)
        _notifications.value = _notifications.value.filter { it.id != id }
        persistNotificationTrackingToPrefsAndCloud()

        val context = appContext
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        val isAdmin = isUserAdminOrDev()
        if (context != null && !authUid.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val docRef = db.collection("notifications").document(id)
                    if (isAdmin) {
                        docRef.delete().await()
                    } else {
                        val snap = docRef.get().await()
                        if (snap.exists() && snap.getString("targetUserId") == authUid) {
                            docRef.delete().await()
                        }
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "notifications/$id", e, "HbkRepository")
                }
            }
        }
        logAdminAction("Удалено уведомление", "ID: $id")
    }

    fun clearAllNotifications() {
        val currentItems = _notifications.value
        currentItems.forEach { persistedDismissedNotificationIds.add(it.id) }
        _notifications.value = emptyList()
        persistNotificationTrackingToPrefsAndCloud()

        val context = appContext
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        if (context != null && !authUid.isNullOrBlank() && currentItems.isNotEmpty()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val ownDocs = db.collection("notifications")
                        .whereEqualTo("targetUserId", authUid)
                        .get()
                        .await()
                    for (doc in ownDocs.documents) {
                        doc.reference.delete().await()
                    }
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.DELETE, "notifications", e, "HbkRepository")
                }
            }
        }
        logAdminAction("Очищены уведомления", "Удалено уведомлений: ${currentItems.size}")
    }

    fun toggleAdminMode() {
        val current = _userProfile.value
        if (current.isDeveloper) return

        val newStatus = !current.isAdmin
        _userProfile.value = current.copy(
            isAdmin = newStatus,
            role = if (newStatus) "Администратор • ${current.group}" else "Ученик • ${current.group}"
        )
        sharedPrefs?.edit()?.putBoolean("user_is_admin", newStatus)?.apply()
    }

    fun addAdministrator(identity: String) {
        val trimmed = identity.trim()
        if (trimmed.isNotBlank()) {
            if (!_administrators.value.contains(trimmed)) {
                _administrators.value = _administrators.value + trimmed
            }
            val target = _usersList.value.find { 
                it.email.equals(trimmed, ignoreCase = true) || 
                it.username.removePrefix("@").equals(trimmed.removePrefix("@"), ignoreCase = true) || 
                it.id == trimmed || 
                it.name.equals(trimmed, ignoreCase = true) 
            }
            if (target != null) {
                updateUserRole(target.id, UserRole.ADMIN.code)
            }
            logAdminAction("Назначен администратор", trimmed)
        }
    }

    fun markNotificationRead(id: String) {
        persistedReadNotificationIds.add(id)
        _notifications.value = _notifications.value.map {
            if (it.id == id) it.copy(isRead = true) else it
        }
        persistNotificationTrackingToPrefsAndCloud()

        val context = appContext
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        val isAdmin = isUserAdminOrDev()
        if (context != null && !authUid.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val docRef = db.collection("notifications").document(id)
                    if (isAdmin) {
                        docRef.update("isRead", true).await()
                    } else {
                        val snap = docRef.get().await()
                        if (snap.exists() && snap.getString("targetUserId") == authUid) {
                            docRef.update("isRead", true).await()
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun markAllNotificationsRead() {
        val currentItems = _notifications.value
        currentItems.forEach { persistedReadNotificationIds.add(it.id) }
        _notifications.value = currentItems.map { it.copy(isRead = true) }
        persistNotificationTrackingToPrefsAndCloud()

        val context = appContext
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        if (context != null && !authUid.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirestoreProvider.getDb(context)
                    val ownDocs = db.collection("notifications")
                        .whereEqualTo("targetUserId", authUid)
                        .get()
                        .await()
                    for (doc in ownDocs.documents) {
                        doc.reference.update("isRead", true).await()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun getScheduleFor(group: String, day: DayOfWeekEnum): List<Lesson> {
        val norm = normalizeGroupName(group)
        val custom = customGroupSchedules[group] ?: customGroupSchedules[norm]
        val rawList = if (custom != null && custom.containsKey(day)) {
            custom[day]?.toList().orEmpty()
        } else {
            baseGroupSchedules[group]?.get(day) ?: baseGroupSchedules[norm]?.get(day) ?: baseGroupSchedules["Группа 9"]?.get(day) ?: emptyList()
        }
        return rawList.filter { it.subject != "—" && it.subject.isNotBlank() }
    }

    private fun syncCustomGroupScheduleToFirestore(group: String, norm: String, groupMap: Map<DayOfWeekEnum, MutableList<Lesson>>) {
        val ctx = appContext
        val authUser = ctx?.let { FirestoreProvider.currentAuthUser(it) }
        if (ctx != null && authUser != null && isCurrentUserOwnerDeveloper()) {
            val daysSnapshot = groupMap.mapValues { (_, lessons) ->
                lessons.map { l ->
                    mapOf(
                        "number" to l.number,
                        "timeStart" to l.timeStart,
                        "timeEnd" to l.timeEnd,
                        "subject" to l.subject,
                        "room" to l.room,
                        "teacher" to l.teacher,
                        "status" to l.status.name,
                        "note" to (l.note ?: "")
                    )
                }
            }.mapKeys { (dayEnum, _) -> dayEnum.name }
            val docId = stableGroupScheduleDocId(norm)
            val nowMs = System.currentTimeMillis()
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("group_schedules").document(docId).set(
                        mapOf(
                            "groupName" to norm.take(64),
                            "days" to daysSnapshot,
                            "updatedByUid" to authUser.uid,
                            "updatedAtEpochMs" to nowMs
                        )
                    ).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "group_schedules/$docId", e, "HbkRepository")
                }
            }
        }
    }

    fun updateLessonForGroup(
        group: String,
        day: DayOfWeekEnum,
        lessonNumber: Int,
        subject: String,
        room: String,
        teacher: String,
        timeStart: String? = null,
        timeEnd: String? = null,
        note: String? = null
    ) {
        if (!isCurrentUserOwnerDeveloper()) return
        val norm = normalizeGroupName(group)
        val groupMap = customGroupSchedules.getOrPut(norm) {
            val base = baseGroupSchedules[group] ?: baseGroupSchedules[norm] ?: baseGroupSchedules["Группа 9"] ?: emptyMap()
            base.mapValues { entry -> entry.value.map { it.copy() }.toMutableList() }.toMutableMap()
        }
        val dayList = groupMap.getOrPut(day) { mutableListOf() }
        val idx = dayList.indexOfFirst { it.number == lessonNumber }
        val cleanSubject = subject.trim().ifBlank { "—" }
        val cleanRoom = room.trim()
        val cleanTeacher = teacher.trim()
        val cleanNote = note?.trim()?.takeIf { it.isNotBlank() }
        val isFree = cleanSubject == "—" || cleanSubject.equals("ОБЕД", ignoreCase = true)
        val status = if (isFree) LessonStatus.FREE else LessonStatus.UPCOMING
        if (idx >= 0) {
            val prev = dayList[idx]
            dayList[idx] = prev.copy(
                timeStart = timeStart?.trim()?.takeIf { it.isNotBlank() } ?: prev.timeStart,
                timeEnd = timeEnd?.trim()?.takeIf { it.isNotBlank() } ?: prev.timeEnd,
                subject = cleanSubject,
                room = cleanRoom,
                teacher = cleanTeacher,
                status = status,
                note = if (note != null) cleanNote else prev.note
            )
        } else {
            val baseNew = createLesson(lessonNumber, cleanSubject, cleanRoom, getCourseForGroup(group))
            val newL = baseNew.copy(
                timeStart = timeStart?.trim()?.takeIf { it.isNotBlank() } ?: baseNew.timeStart,
                timeEnd = timeEnd?.trim()?.takeIf { it.isNotBlank() } ?: baseNew.timeEnd,
                teacher = cleanTeacher,
                status = status,
                note = cleanNote
            )
            dayList.add(newL)
            dayList.sortBy { it.number }
        }
        customGroupSchedules[group] = groupMap
        customGroupSchedules[norm] = groupMap
        saveScheduleOverridesToStorage()
        _scheduleRevision.value += 1

        if (normalizeGroupName(_currentGroup.value) == norm) {
            recalculateSchedules()
        } else {
            notifyWidgetsChanged()
        }

        syncCustomGroupScheduleToFirestore(group, norm, groupMap)
        logAdminAction("Изменено расписание: $group", "${day.fullName}, урок $lessonNumber: $cleanSubject ($cleanRoom)")
    }

    fun deleteLessonForGroup(group: String, day: DayOfWeekEnum, lessonNumber: Int) {
        if (!isCurrentUserOwnerDeveloper()) return
        val norm = normalizeGroupName(group)
        val groupMap = customGroupSchedules.getOrPut(norm) {
            val base = baseGroupSchedules[group] ?: baseGroupSchedules[norm] ?: baseGroupSchedules["Группа 9"] ?: emptyMap()
            base.mapValues { entry -> entry.value.map { it.copy() }.toMutableList() }.toMutableMap()
        }
        val dayList = groupMap.getOrPut(day) { mutableListOf() }
        dayList.removeAll { it.number == lessonNumber }
        customGroupSchedules[group] = groupMap
        customGroupSchedules[norm] = groupMap
        saveScheduleOverridesToStorage()
        _scheduleRevision.value += 1

        if (normalizeGroupName(_currentGroup.value) == norm) {
            recalculateSchedules()
        } else {
            notifyWidgetsChanged()
        }

        syncCustomGroupScheduleToFirestore(group, norm, groupMap)
        logAdminAction("Удалён урок из расписания: $group", "${day.fullName}, урок $lessonNumber")
    }

    fun updateLesson(day: DayOfWeekEnum, lessonNumber: Int, subject: String, room: String, teacher: String) {
        updateLessonForGroup(_currentGroup.value, day, lessonNumber, subject, room, teacher)
    }

    private fun saveScheduleOverridesToStorage() {
        val prefs = sharedPrefs ?: return
        val snapshot = customGroupSchedules.mapValues { (_, daysMap) ->
            daysMap.mapValues { (_, lessons) -> lessons.toList() }
        }
        storageIoScope.launch {
            try {
                val rootObj = JSONObject()
                snapshot.forEach { (grp, daysMap) ->
                    val daysObj = JSONObject()
                    daysMap.forEach { (day, lessons) ->
                        val arr = JSONArray()
                        lessons.forEach { l ->
                            val lObj = JSONObject().apply {
                                put("number", l.number)
                                put("timeStart", l.timeStart)
                                put("timeEnd", l.timeEnd)
                                put("subject", l.subject)
                                put("room", l.room)
                                put("teacher", l.teacher)
                                put("status", l.status.name)
                                put("note", l.note ?: "")
                            }
                            arr.put(lObj)
                        }
                        daysObj.put(day.name, arr)
                    }
                    rootObj.put(grp, daysObj)
                }
                prefs.edit().putString("schedule_overrides_v2", rootObj.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    fun loadScheduleOverridesFromStorage() {
        val prefs = sharedPrefs ?: return
        val jsonStr = prefs.getString("schedule_overrides_v2", null) ?: return
        try {
            val rootObj = JSONObject(jsonStr)
            val keys = rootObj.keys()
            while (keys.hasNext()) {
                val grp = keys.next()
                val daysObj = rootObj.getJSONObject(grp)
                val daysMap = mutableMapOf<DayOfWeekEnum, MutableList<Lesson>>()
                val dayKeys = daysObj.keys()
                while (dayKeys.hasNext()) {
                    val dayName = dayKeys.next()
                    val dayEnum = try { DayOfWeekEnum.valueOf(dayName) } catch (_: Exception) { null }
                    if (dayEnum != null) {
                        val arr = daysObj.getJSONArray(dayName)
                        val lessonList = mutableListOf<Lesson>()
                        for (i in 0 until arr.length()) {
                            val lObj = arr.getJSONObject(i)
                            lessonList.add(
                                Lesson(
                                    number = lObj.optInt("number", i + 1),
                                    timeStart = lObj.optString("timeStart", "09:00"),
                                    timeEnd = lObj.optString("timeEnd", "09:45"),
                                    subject = lObj.optString("subject", "—"),
                                    room = lObj.optString("room", "—"),
                                    teacher = lObj.optString("teacher", ""),
                                    status = try { LessonStatus.valueOf(lObj.optString("status", LessonStatus.UPCOMING.name)) } catch (_: Exception) { LessonStatus.UPCOMING },
                                    note = lObj.optString("note", null).takeIf { it != "null" && it?.isNotBlank() == true }
                                )
                            )
                        }
                        daysMap[dayEnum] = lessonList
                    }
                }
                customGroupSchedules[grp] = daysMap
            }
        } catch (_: Exception) {}
    }

    private fun saveSubstitutionsToStorage() {
        val prefs = sharedPrefs ?: return
        val snapshot = _substitutions.value.toList()
        storageIoScope.launch {
            try {
                val array = JSONArray()
                snapshot.forEach { sub ->
                    val obj = JSONObject().apply {
                        put("id", sub.id)
                        put("type", sub.type.name)
                        put("title", sub.title)
                        put("time", sub.time)
                        put("room", sub.room)
                        put("date", sub.date)
                        put("isToday", sub.isToday)
                        put("group", sub.group)
                        put("day", sub.day.name)
                        put("lessonNumbersText", sub.lessonNumbersText)
                        val numsArr = JSONArray()
                        sub.lessonNumbers.forEach { numsArr.put(it) }
                        put("lessonNumbers", numsArr)
                        put("replacementSubject", sub.replacementSubject)
                        put("teacher", sub.teacher)
                        put("activeDateEpochDay", sub.activeDateEpochDay)
                    }
                    array.put(obj)
                }
                prefs.edit().putString("saved_substitutions_json", array.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    private fun loadSubstitutionsFromStorage() {
        val prefs = sharedPrefs ?: return
        val jsonStr = prefs.getString("saved_substitutions_json", null) ?: return
        try {
            val array = JSONArray(jsonStr)
            val loaded = mutableListOf<Substitution>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val numsArr = obj.optJSONArray("lessonNumbers")
                val nums = mutableListOf<Int>()
                if (numsArr != null) {
                    for (j in 0 until numsArr.length()) {
                        nums.add(numsArr.optInt(j, 1))
                    }
                }
                loaded.add(
                    Substitution(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        type = try { SubstitutionType.valueOf(obj.optString("type", "SUBSTITUTION")) } catch (_: Exception) { SubstitutionType.SUBSTITUTION },
                        title = obj.optString("title", ""),
                        time = obj.optString("time", ""),
                        room = obj.optString("room", ""),
                        date = obj.optString("date", "Сегодня"),
                        isToday = obj.optBoolean("isToday", true),
                        group = obj.optString("group", "Группа 9"),
                        day = try { DayOfWeekEnum.valueOf(obj.optString("day", "MON")) } catch (_: Exception) { DayOfWeekEnum.MON },
                        lessonNumbersText = obj.optString("lessonNumbersText", "1"),
                        lessonNumbers = if (nums.isNotEmpty()) nums else listOf(1),
                        replacementSubject = obj.optString("replacementSubject", ""),
                        teacher = obj.optString("teacher", ""),
                        activeDateEpochDay = obj.optLong("activeDateEpochDay", 0L)
                    )
                )
            }
            _substitutions.value = loaded
        } catch (_: Exception) {}
    }

    fun recordAuditLog(
        targetUserId: String = "",
        targetUserName: String = "",
        targetUserUsername: String = "",
        action: String,
        oldValue: String = "",
        newValue: String = "",
        reason: String = ""
    ) {
        val cur = _userProfile.value
        val now = System.currentTimeMillis()
        val timeFormatted = java.time.Instant.ofEpochMilli(now)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))

        val newLog = AdminLogItem(
            id = UUID.randomUUID().toString(),
            actorId = cur.id,
            actorName = cur.name.ifBlank { "Администратор" },
            actorRole = cur.userRole.title,
            targetUserId = targetUserId,
            targetUserName = targetUserName,
            targetUserUsername = targetUserUsername.removePrefix("@"),
            action = action,
            oldValue = oldValue,
            newValue = newValue,
            reason = reason,
            timestampEpochMs = now,
            time = timeFormatted
        )

        _adminLogs.value = listOf(newLog) + _adminLogs.value.filter { it.id != newLog.id }

        val ctx = appContext
        val authUser = ctx?.let { FirestoreProvider.currentAuthUser(it) }
        if (ctx != null && authUser != null && (cur.userRole.canAccessAdminPanel || cur.isDeveloper || cur.isAdmin)) {
            storageIoScope.launch {
                try {
                    val db = FirestoreProvider.getDb(ctx)
                    db.collection("audit_logs").document(newLog.id).set(
                        mapOf(
                            "id" to newLog.id,
                            "actorId" to authUser.uid,
                            "actorName" to newLog.actorName.take(120),
                            "actorRole" to newLog.actorRole.take(80),
                            "targetUserId" to newLog.targetUserId.take(128),
                            "targetUserName" to newLog.targetUserName.take(120),
                            "targetUserUsername" to newLog.targetUserUsername.take(64),
                            "action" to newLog.action.ifBlank { "Действие" }.take(160),
                            "oldValue" to newLog.oldValue.take(1000),
                            "newValue" to newLog.newValue.take(1000),
                            "reason" to newLog.reason.take(1000),
                            "timestampEpochMs" to newLog.timestampEpochMs,
                            "time" to newLog.time
                        )
                    ).await()
                } catch (e: Exception) {
                    FirestoreErrorHandler.handle(OperationType.WRITE, "audit_logs/${newLog.id}", e, "HbkRepository")
                }
            }
        }
    }

    fun logAdminAction(action: String, detail: String) {
        recordAuditLog(action = action, newValue = detail)
    }

    fun updateUsername(newUsername: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val clean = newUsername.trim().removePrefix("@").trim()
        if (!clean.matches(Regex("^[a-zA-Z0-9_]{3,20}$"))) {
            onError("Имя пользователя должно содержать от 3 до 20 латинских букв, цифр или подчёркиваний без пробелов")
            return
        }

        val myId = _userProfile.value.id
        val isTakenLocally = _usersList.value.any { it.username.equals(clean, ignoreCase = true) && it.id != myId }
        if (isTakenLocally) {
            onError("Имя @$clean уже занято другим пользователем")
            return
        }

        _userProfile.value = _userProfile.value.copy(username = clean)
        sharedPrefs?.edit()?.putString("user_username", clean)?.apply()
        syncUserProfileToFirestore(_userProfile.value)
        onSuccess()
    }

    fun setStatsPublic(isPublic: Boolean) {
        _userProfile.value = _userProfile.value.copy(isStatsPublic = isPublic)
    }

    private val _friendRequests = MutableStateFlow<List<FriendRequest>>(emptyList())
    val friendRequests: StateFlow<List<FriendRequest>> = _friendRequests.asStateFlow()

    private val _friendships = MutableStateFlow<List<Friendship>>(emptyList())
    val friendships: StateFlow<List<Friendship>> = _friendships.asStateFlow()

    private val _giftCertificates = MutableStateFlow<List<GiftCertificate>>(emptyList())
    val giftCertificates: StateFlow<List<GiftCertificate>> = _giftCertificates.asStateFlow()

    private val _groupChats = MutableStateFlow<List<GroupChat>>(emptyList())
    val groupChats: StateFlow<List<GroupChat>> = _groupChats.asStateFlow()

    private val _notificationSettings = MutableStateFlow(UserNotificationSettings())
    val notificationSettings: StateFlow<UserNotificationSettings> = _notificationSettings.asStateFlow()

    fun updateNotificationSettings(newSettings: UserNotificationSettings) {
        _notificationSettings.value = newSettings
        sharedPrefs?.edit()?.apply {
            putBoolean("push_enabled", newSettings.pushEnabled)
            putBoolean("news_enabled", newSettings.newsEnabled)
            putBoolean("schedule_enabled", newSettings.scheduleEnabled)
            putBoolean("subs_enabled", newSettings.substitutionsEnabled)
            putBoolean("polls_enabled", newSettings.pollsEnabled)
            putBoolean("system_enabled", newSettings.systemEnabled)
            putBoolean("premium_enabled", newSettings.premiumEnabled)
            putBoolean("chats_enabled", newSettings.chatEventsEnabled)
            apply()
        }
        syncPrivateAccountToFirestore()
    }

    private fun listenToOwnUserDocument(myId: String) {
        val context = appContext ?: return
        if (myId.isBlank() || myId == "local_user") return
        val authUser = FirestoreProvider.currentAuthUser(context) ?: return
        if (listenedOwnUserId == myId && ownUserListener != null) return
        try {
            ownUserListener?.remove()
            listenedOwnUserId = myId
            val db = FirestoreProvider.getDb(context)
            ownUserListener = db.collection("users").document(myId).addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "users/$myId", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                if (snapshot.exists()) {
                    hasConfirmedRemoteUserDoc = true
                    val cur = _userProfile.value
                    val isOwnerAccount = cur.isDeveloper ||
                        cur.email.equals(DEVELOPER_EMAIL, ignoreCase = true) ||
                        authUser.email.equals(DEVELOPER_EMAIL, ignoreCase = true)
                    val isDel = !isOwnerAccount && snapshot.getBoolean("isDeleted") == true
                    val remoteBlockedFlag = snapshot.getBoolean("isBlocked") == true
                    val remoteReason = snapshot.getString("blockReason")?.takeIf { it.isNotBlank() }
                    val remoteExpiresAt = snapshot.getString("blockExpiresAt")?.takeIf { it.isNotBlank() }
                    val remoteExpiresEpochMs = (snapshot.get("blockExpiresEpochMs") as? Number)?.toLong()?.takeIf { it > 0L }
                    val effectiveBlocked = resolveEffectiveBlockState(remoteBlockedFlag, remoteExpiresEpochMs)

                    val snapRoleCode = snapshot.getString("userRoleCode")?.trim().orEmpty()
                    val snapRoleStr = snapshot.getString("role")?.trim().orEmpty()
                    val resolvedRoleEnum = UserRole.fromString(snapRoleCode.ifBlank { snapRoleStr })
                    val remoteIsAdmin = isOwnerAccount ||
                        snapshot.getBoolean("isAdmin") == true ||
                        resolvedRoleEnum.isAdmin
                    val nextRole = when {
                        isOwnerAccount -> "Владелец • Разработчик"
                        snapRoleStr.isNotBlank() -> snapRoleStr
                        resolvedRoleEnum != UserRole.USER -> resolvedRoleEnum.title
                        else -> cur.role
                    }
                    val remoteChatAccess = isOwnerAccount ||
                        remoteIsAdmin ||
                        resolvedRoleEnum.hasAdminPanelAccess ||
                        (snapshot.getBoolean("chatAccessGranted") == true)
                    val remoteChatStatus = if (isOwnerAccount || remoteIsAdmin || resolvedRoleEnum.hasAdminPanelAccess) {
                        "approved"
                    } else {
                        snapshot.getString("chatAccessStatus")?.takeIf { it.isNotBlank() } ?: cur.chatAccessStatus
                    }

                    val updatedDeleted = if (isDel && cur.isAuthenticated) true else cur.isDeleted
                    val nextReason = if (effectiveBlocked) remoteReason else null
                    val nextExpiresAt = if (effectiveBlocked) remoteExpiresAt else null
                    val nextExpiresEpoch = if (effectiveBlocked) remoteExpiresEpochMs else null

                    val privilegeChanged = remoteIsAdmin != cur.isAdmin ||
                        resolvedRoleEnum != cur.userRole ||
                        nextRole != cur.role

                    if (updatedDeleted != cur.isDeleted ||
                        effectiveBlocked != cur.isBlocked ||
                        nextReason != cur.blockReason ||
                        nextExpiresAt != cur.blockExpiresAt ||
                        nextExpiresEpoch != cur.blockExpiresEpochMs ||
                        privilegeChanged ||
                        remoteChatAccess != cur.chatAccessGranted ||
                        remoteChatStatus != cur.chatAccessStatus
                    ) {
                        _userProfile.value = cur.copy(
                            role = nextRole,
                            isAdmin = remoteIsAdmin,
                            isDeleted = updatedDeleted,
                            isBlocked = effectiveBlocked,
                            blockReason = nextReason,
                            blockExpiresAt = nextExpiresAt,
                            blockExpiresEpochMs = nextExpiresEpoch,
                            chatAccessGranted = remoteChatAccess,
                            chatAccessStatus = remoteChatStatus
                        )
                        sharedPrefs?.edit()?.apply {
                            putBoolean("user_is_deleted", updatedDeleted)
                            putBoolean("user_is_admin", remoteIsAdmin)
                            putString("user_role", nextRole)
                            apply()
                        }
                        saveUserProfileToStorage()
                        if (privilegeChanged) {
                            loadFirestoreData(forceReattach = true)
                            AppNewsRepository.refreshListener(force = true)
                            TeacherRepository.refreshListener(force = true)
                        }
                    }

                    val snapGrantId = snapshot.getString("lastRoleGrantId")?.trim().orEmpty()
                    val snapGrantCode = snapshot.getString("lastRoleGrantCode")?.trim().orEmpty()
                    val snapGrantRole = UserRole.fromString(snapGrantCode.ifBlank { snapRoleStr })
                    if (snapGrantId.isNotBlank() && snapGrantRole != UserRole.USER) {
                        maybeTriggerRoleGrantNotice(
                            RoleGrantNotice(
                                id = snapGrantId,
                                roleCode = snapGrantRole.code,
                                roleTitle = snapshot.getString("lastRoleGrantTitle")?.takeIf { it.isNotBlank() } ?: snapGrantRole.title,
                                roleLevel = (snapshot.get("lastRoleGrantLevel") as? Number)?.toInt()?.takeIf { it > 0 } ?: snapGrantRole.level,
                                grantedBy = snapshot.getString("lastRoleGrantedBy")?.takeIf { it.isNotBlank() } ?: "Администратор",
                                grantedAtEpochMs = (snapshot.get("lastRoleGrantedAtEpochMs") as? Number)?.toLong() ?: 0L
                            )
                        )
                    } else if (snapRoleStr.isNotBlank() && UserRole.fromString(snapRoleStr) == UserRole.USER && !cur.isDeveloper) {
                        _pendingRoleGrantNotice.value = null
                    }
                } else if (hasConfirmedRemoteUserDoc && _userProfile.value.isAuthenticated &&
                    !_userProfile.value.isDeveloper && !snapshot.metadata.isFromCache
                ) {
                    _userProfile.value = _userProfile.value.copy(isDeleted = true)
                    sharedPrefs?.edit()?.putBoolean("user_is_deleted", true)?.apply()
                    saveUserProfileToStorage()
                }
            }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "users/$myId", e, "HbkRepository")
        }
    }

    fun purgeAllAccountsFromDatabase(
        includeOwnAccount: Boolean = true,
        onSuccess: (Int) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val curRole = cur.userRole
        if (!curRole.isAdmin && !cur.isDeveloper) {
            onError("Недостаточно прав для полной очистки базы пользователей")
            return
        }
        val context = appContext ?: run {
            onError("Контекст недоступен")
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val epochSnap = try { db.collection("system").document("accounts_epoch").get().await() } catch (_: Exception) { null }
                val nextEpoch = ((epochSnap?.getLong("epoch") ?: CURRENT_ACCOUNTS_EPOCH) + 1L).coerceAtLeast(CURRENT_ACCOUNTS_EPOCH)
                val deletedCount = performFullFirestoreAccountWipe(db = db, includeOwnAccount = includeOwnAccount, epochToWrite = nextEpoch)
                withContext(Dispatchers.Main) {
                    onSuccess(deletedCount)
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "users", e, "HbkRepository")
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Ошибка очистки базы данных")
                }
            }
        }
    }

    private suspend fun performFullFirestoreAccountWipe(
        db: com.google.firebase.firestore.FirebaseFirestore,
        includeOwnAccount: Boolean,
        epochToWrite: Long
    ): Int {
        val now = System.currentTimeMillis()
        val myId = _userProfile.value.id

        db.collection("system").document("accounts_epoch").set(
            mapOf(
                "epoch" to epochToWrite,
                "manualPurge" to true,
                "wipedAtMs" to now,
                "wipedBy" to (_userProfile.value.email.ifBlank { DEVELOPER_EMAIL })
            ),
            SetOptions.merge()
        ).await()

        val usersSnap = db.collection("users").get().await()
        val docsToDelete = usersSnap.documents.filter { doc ->
            includeOwnAccount || doc.id != myId
        }

        for (chunk in docsToDelete.chunked(400)) {
            val batch = db.batch()
            for (doc in chunk) {
                batch.set(doc.reference, mapOf("isDeleted" to true), SetOptions.merge())
            }
            try { batch.commit().await() } catch (_: Exception) {}
        }

        for (doc in docsToDelete) {
            try {
                doc.reference.collection("private").document("account").delete().await()
            } catch (_: Exception) {}
        }

        for (chunk in docsToDelete.chunked(400)) {
            val batch = db.batch()
            for (doc in chunk) {
                batch.delete(doc.reference)
            }
            batch.commit().await()
        }

        for (colName in listOf("friends", "friend_requests", "chat_access_requests", "user_reports")) {
            try {
                val snap = db.collection(colName).get().await()
                for (chunk in snap.documents.chunked(400)) {
                    val batch = db.batch()
                    for (doc in chunk) batch.delete(doc.reference)
                    batch.commit().await()
                }
            } catch (_: Exception) {}
        }

        withContext(Dispatchers.Main) {
            if (includeOwnAccount) {
                _usersList.value = emptyList()
                hasConfirmedRemoteUserDoc = false
            } else {
                _usersList.value = _usersList.value.filter { it.id == myId }
            }
            _friendsList.value = emptyList()
            _friendships.value = emptyList()
            _friendRequests.value = emptyList()
            _chatAccessRequests.value = emptyList()
            _userReports.value = emptyList()
            saveUsersToStorage()

            if (includeOwnAccount) {
                sharedPrefs?.edit()?.apply {
                    remove("registered_users_json")
                    putLong("accounts_epoch_completed", epochToWrite)
                    putLong("last_handled_wipe_epoch", epochToWrite)
                    putBoolean("user_is_deleted", true)
                    putBoolean("user_is_authenticated", false)
                    putBoolean("profile_completed", false)
                    apply()
                }
                _userProfile.value = UserProfile(
                    id = "local_user",
                    isAuthenticated = false,
                    isProfileCompleted = false,
                    isDeleted = true
                )
            } else {
                sharedPrefs?.edit()?.apply {
                    putLong("accounts_epoch_completed", epochToWrite)
                    putLong("last_handled_wipe_epoch", epochToWrite)
                    apply()
                }
            }
        }
        return docsToDelete.size
    }

    private fun attachQueryWithPermissionFallback(
        pathLabel: String,
        usePrimary: Boolean,
        primaryQuery: Query,
        fallbackQuery: Query,
        onSnapshot: (com.google.firebase.firestore.QuerySnapshot) -> Unit
    ) {
        val activeQuery = if (usePrimary) primaryQuery else fallbackQuery
        var reg: ListenerRegistration? = null
        reg = activeQuery.addSnapshotListener { snapshot, error ->
            if (error != null) {
                if (usePrimary && FirestoreErrorHandler.isPermissionDenied(error)) {
                    try { reg?.remove() } catch (_: Exception) {}
                    reg?.let { firestoreDataListeners.remove(it) }
                    Log.w("HbkRepository", "Staff query denied on $pathLabel, falling back to user-scoped query")
                    attachQueryWithPermissionFallback(
                        pathLabel = pathLabel,
                        usePrimary = false,
                        primaryQuery = primaryQuery,
                        fallbackQuery = fallbackQuery,
                        onSnapshot = onSnapshot
                    )
                } else {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, pathLabel, error, "HbkRepository")
                }
                return@addSnapshotListener
            }
            if (snapshot != null) {
                onSnapshot(snapshot)
            }
        }
        firestoreDataListeners += reg
    }

    fun loadFirestoreData(forceReattach: Boolean = false) {
        val context = appContext ?: return
        val authUser = FirestoreProvider.currentAuthUser(context) ?: return
        if (!forceReattach && firestoreDataListeners.isNotEmpty()) return
        try {
            firestoreDataListeners.forEach {
                try { it.remove() } catch (_: Exception) {}
            }
            firestoreDataListeners.clear()
            try { privateAccountListener?.remove() } catch (_: Exception) {}
            privateAccountListener = null

            val db = FirestoreProvider.getDb(context)
            val authUid = authUser.uid
            val isAdminOrDev = isUserAdminOrDev()
            val isModOrAbove = isAdminOrDev || _userProfile.value.userRole.isModerator
            val isQaOrStaff = isAdminOrDev || _userProfile.value.userRole.canUseQaTools || _userProfile.value.userRole.hasAdminPanelAccess

            listenToMaintenanceMode(context)
            listenToSectionsAccess(context)
            listenToNewYearConfig(context)
            refreshNewYearCalendarTick()
            AppNewsRepository.refreshListener()
            TeacherRepository.refreshListener()
            ClassroomRepository.refreshListener()

            val myId = authUid.ifBlank { _userProfile.value.id }
            if (myId.isNotBlank() && myId != "local_user") {
                listenToOwnUserDocument(myId)
            }

            // Watch remote manual purge notifications only (never wipe automatically on epoch bump)
            firestoreDataListeners += db.collection("system").document("accounts_epoch").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "system/accounts_epoch", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot != null && snapshot.exists()) {
                    val isManualPurge = snapshot.getBoolean("manualPurge") == true
                    val remoteEpoch = snapshot.getLong("epoch") ?: 0L
                    val wipedAtMs = snapshot.getLong("wipedAtMs") ?: 0L
                    val prefs = sharedPrefs
                    val isOwner = _userProfile.value.isDeveloper ||
                        _userProfile.value.email.equals(DEVELOPER_EMAIL, ignoreCase = true) ||
                        authUser.email.equals(DEVELOPER_EMAIL, ignoreCase = true)
                    if (prefs != null && isManualPurge && !isOwner && remoteEpoch >= CURRENT_ACCOUNTS_EPOCH) {
                        val lastHandled = prefs.getLong("last_handled_wipe_epoch", 0L)
                        val sessionCreated = prefs.getLong("session_created_at_ms", 0L)
                        if (_userProfile.value.isAuthenticated &&
                            lastHandled < remoteEpoch &&
                            wipedAtMs > sessionCreated
                        ) {
                            prefs.edit()
                                .putLong("last_handled_wipe_epoch", remoteEpoch)
                                .putBoolean("user_is_deleted", true)
                                .apply()
                            _userProfile.value = _userProfile.value.copy(isDeleted = true)
                            saveUserProfileToStorage()
                        }
                    }
                }
            }

            firestoreDataListeners += db.collection("substitutions").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "substitutions", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    hasRemoteSubstitutionsSnapshot = true
                    val list = snapshot.documents.mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        Substitution(
                            id = doc.id,
                            type = try { SubstitutionType.valueOf(data["type"] as? String ?: "SUBSTITUTION") } catch (_: Exception) { SubstitutionType.SUBSTITUTION },
                            title = data["title"] as? String ?: "",
                            time = data["time"] as? String ?: "",
                            room = data["room"] as? String ?: "",
                            date = data["date"] as? String ?: "Сегодня",
                            isToday = data["isToday"] as? Boolean ?: true,
                            group = data["group"] as? String ?: "Группа 9",
                            day = try { DayOfWeekEnum.valueOf(data["day"] as? String ?: "MON") } catch (_: Exception) { DayOfWeekEnum.MON },
                            lessonNumbersText = data["lessonNumbersText"] as? String ?: "1",
                            lessonNumbers = @Suppress("UNCHECKED_CAST") ((data["lessonNumbers"] as? List<*>)?.filterIsInstance<Number>()?.map { it.toInt() } ?: listOf(1)),
                            replacementSubject = data["replacementSubject"] as? String ?: "",
                            teacher = data["teacher"] as? String ?: "",
                            activeDateEpochDay = (data["activeDateEpochDay"] as? Number)?.toLong() ?: 0L
                        )
                    }
                    _substitutions.value = list
                    saveSubstitutionsToStorage()
                    recalculateSchedules()
                }
            }

            var ownRemoteMusic: ProfileMusic? = null
            firestoreDataListeners += db.collection("users").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "users", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    hasRemoteUsersSnapshot = true
                    val list = snapshot.documents.mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        val rawRole = (data["role"] as? String).orEmpty().ifBlank {
                            (data["userRoleCode"] as? String)?.let { UserRole.fromString(it).title } ?: "Ученик"
                        }
                        val rawIsAdmin = data["isAdmin"] as? Boolean ?: false
                        val parsedBlockExpiresEpochMs = (data["blockExpiresEpochMs"] as? Number)?.toLong()?.takeIf { it > 0L }
                        val rawIsBlocked = data["isBlocked"] as? Boolean ?: false
                        val effectiveBlocked = resolveEffectiveBlockState(rawIsBlocked, parsedBlockExpiresEpochMs)
                        @Suppress("UNCHECKED_CAST")
                        val parsedBlockHistory = (data["blockHistory"] as? List<*>)?.mapNotNull { entry ->
                            val map = entry as? Map<*, *> ?: return@mapNotNull null
                            BlockHistoryItem(
                                reason = map["reason"] as? String ?: "",
                                duration = map["duration"] as? String ?: "",
                                date = map["date"] as? String ?: "",
                                admin = map["admin"] as? String ?: ""
                            )
                        } ?: emptyList()

                        val musicTitle = (data["profileMusicTitle"] as? String).orEmpty()
                        val musicArtist = (data["profileMusicArtist"] as? String).orEmpty()
                        val musicUrl = (data["profileMusicUrl"] as? String).orEmpty()
                        val parsedMusic = if (musicTitle.isNotBlank() || musicUrl.isNotBlank()) {
                            ProfileMusic(
                                id = "music_${doc.id}",
                                userId = doc.id,
                                title = musicTitle,
                                artist = musicArtist,
                                audioUrl = musicUrl
                            )
                        } else null

                        if (doc.id == authUid) {
                            ownRemoteMusic = parsedMusic
                            val remoteReadIds = (data["readNotificationIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
                            val remoteDismissedIds = (data["dismissedNotificationIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
                            var trackingChanged = false
                            if (remoteReadIds.isNotEmpty()) {
                                if (persistedReadNotificationIds.addAll(remoteReadIds)) trackingChanged = true
                            }
                            if (remoteDismissedIds.isNotEmpty()) {
                                if (persistedDismissedNotificationIds.addAll(remoteDismissedIds)) trackingChanged = true
                            }
                            if (trackingChanged || remoteReadIds.isNotEmpty() || remoteDismissedIds.isNotEmpty()) {
                                sharedPrefs?.edit()
                                    ?.putStringSet("read_notification_ids", persistedReadNotificationIds.toList().takeLast(300).toSet())
                                    ?.putStringSet("dismissed_notification_ids", persistedDismissedNotificationIds.toList().takeLast(300).toSet())
                                    ?.apply()
                                val currentNotifs = _notifications.value
                                if (currentNotifs.isNotEmpty()) {
                                    _notifications.value = currentNotifs
                                        .filterNot { persistedDismissedNotificationIds.contains(it.id) }
                                        .map { notif ->
                                            if (!notif.isRead && persistedReadNotificationIds.contains(notif.id)) {
                                                notif.copy(isRead = true)
                                            } else {
                                                notif
                                            }
                                        }
                                }
                            }
                        }

                        val resolvedEmail = (data["email"] as? String).orEmpty().ifBlank {
                            if (doc.id == authUid) authUser.email.orEmpty() else ""
                        }
                        AppUser(
                            id = doc.id,
                            username = data["username"] as? String ?: "",
                            name = data["name"] as? String ?: "",
                            group = data["group"] as? String ?: "Группа 9",
                            telegram = data["telegram"] as? String ?: "",
                            email = resolvedEmail,
                            isBlocked = effectiveBlocked,
                            blockReason = if (effectiveBlocked) (data["blockReason"] as? String)?.takeIf { it.isNotBlank() } else null,
                            blockExpiresAt = if (effectiveBlocked) (data["blockExpiresAt"] as? String)?.takeIf { it.isNotBlank() } else null,
                            blockExpiresEpochMs = if (effectiveBlocked) parsedBlockExpiresEpochMs else null,
                            blockHistory = parsedBlockHistory,
                            role = rawRole,
                            isAdmin = rawIsAdmin || UserRole.fromString(rawRole).isAdmin,
                            avatarId = (data["avatarId"] as? String)?.takeIf { it.isNotBlank() && it != "default_user" } ?: "",
                            bannerUri = (data["bannerUri"] as? String)?.takeIf { it.isNotBlank() },
                            bannerPreset = (data["bannerPreset"] as? String)?.takeIf { it.isNotBlank() && it != "banner_purple_neon" } ?: "none",
                            bannerAppearEffect = data["bannerAppearEffect"] as? String ?: "none",
                            avatarEffect = data["avatarEffect"] as? String ?: "none",
                            avatarAppearEffect = data["avatarAppearEffect"] as? String ?: "none",
                            avatarFrame = data["avatarFrame"] as? String ?: "none",
                            avatarShape = data["avatarShape"] as? String ?: "circle",
                            profileEffect = data["profileEffect"] as? String ?: "none",
                            profileBorderEffect = data["profileBorderEffect"] as? String ?: "none",
                            aboutGlowEffect = data["aboutGlowEffect"] as? String ?: "none",
                            profileBadge = data["profileBadge"] as? String ?: "none",
                            profileBackground = data["profileBackground"] as? String ?: "none",
                            profileMusic = parsedMusic,
                            description = data["description"] as? String ?: "",
                            statusText = (data["statusText"] as? String ?: "").let { if (it == "На занятиях") "В сети" else it },
                            steam = data["steam"] as? String ?: "",
                            vk = data["vk"] as? String ?: "",
                            tiktok = data["tiktok"] as? String ?: "",
                            tags = (data["tags"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                            confirmationStatus = data["confirmationStatus"] as? String ?: "CONFIRMED",
                            lastActiveEpochMs = (data["lastActiveEpochMs"] as? Number)?.toLong() ?: 0L,
                            isPremium = data["isPremium"] as? Boolean ?: false,
                            premiumExpiresAt = (data["premiumExpiresAt"] as? Number)?.toLong() ?: 0L,
                            premiumId = data["premiumId"] as? String ?: "",
                            premiumActivatedAtEpochMs = (data["premiumActivatedAtEpochMs"] as? Number)?.toLong() ?: 0L,
                            selectedTheme = data["selectedTheme"] as? String ?: "black_chrome",
                            showcaseItems = @Suppress("UNCHECKED_CAST") ((data["showcaseItems"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()),
                            profileViewsCount = (data["profileViewsCount"] as? Number)?.toInt() ?: 0,
                            chatAccessGranted = data["chatAccessGranted"] as? Boolean ?: false,
                            chatAccessStatus = data["chatAccessStatus"] as? String ?: "none",
                            isOnline = data["isOnline"] as? Boolean,
                            lastRoleGrantId = data["lastRoleGrantId"] as? String ?: "",
                            lastRoleGrantCode = data["lastRoleGrantCode"] as? String ?: "",
                            lastRoleGrantTitle = data["lastRoleGrantTitle"] as? String ?: "",
                            lastRoleGrantLevel = (data["lastRoleGrantLevel"] as? Number)?.toInt() ?: 0,
                            lastRoleGrantedBy = data["lastRoleGrantedBy"] as? String ?: "",
                            lastRoleGrantedAtEpochMs = (data["lastRoleGrantedAtEpochMs"] as? Number)?.toLong() ?: 0L
                        ).let { remoteUser ->
                            val latestSeq = userWriteSeq[doc.id]?.get() ?: 0L
                            val syncedSeq = syncedUserWriteSeq[doc.id] ?: 0L
                            val remoteInstanceId = data["clientInstanceId"] as? String
                            val remoteWriteSeq = (data["clientWriteSeq"] as? Number)?.toLong() ?: 0L
                            val isStaleFromSelf = latestSeq > 0L &&
                                remoteInstanceId == repoInstanceId &&
                                remoteWriteSeq < latestSeq
                            if (latestSeq > syncedSeq || isStaleFromSelf) {
                                _usersList.value.find { it.id == doc.id } ?: remoteUser
                            } else {
                                remoteUser
                            }
                        }
                    }
                    if (snapshot.isEmpty && snapshot.metadata.isFromCache && _usersList.value.isNotEmpty()) {
                        return@addSnapshotListener
                    }
                    val remoteIds = list.mapTo(HashSet(list.size)) { it.id }
                    val mergedList = if (snapshot.metadata.isFromCache) {
                        val localOnly = _usersList.value.filter { it.id !in remoteIds && !it.isDeleted }
                        list + localOnly
                    } else {
                        val pendingLocalOnly = _usersList.value.filter { localUser ->
                            localUser.id !in remoteIds &&
                                !localUser.isDeleted &&
                                (userWriteSeq[localUser.id]?.get() ?: 0L) > (syncedUserWriteSeq[localUser.id] ?: 0L)
                        }
                        list + pendingLocalOnly
                    }
                    if (mergedList != _usersList.value) {
                        _usersList.value = mergedList
                        saveUsersToStorage()
                    }
                    if (mergedList.isNotEmpty()) {
                        val curEmail = _userProfile.value.email.ifBlank { sharedPrefs?.getString("user_email", "") ?: "" }.trim().lowercase()
                        val curId = authUid.ifBlank { _userProfile.value.id.ifBlank { sharedPrefs?.getString("user_id", "") ?: "" } }
                        val candidates = mergedList.filter {
                            it.id == curId || (curEmail.isNotBlank() && it.email.trim().lowercase() == curEmail)
                        }
                        val matchedUser = candidates.maxByOrNull {
                            (it.userRole.level * 10) + (if (it.id == curId) 1 else 0)
                        }
                        if (matchedUser != null) {
                            val authEmail = authUser.email?.trim().orEmpty()
                            val effectiveMatchedEmail = matchedUser.email.trim().ifBlank {
                                if (matchedUser.id == authUid) authEmail else ""
                            }
                            val isDev = effectiveMatchedEmail.equals(DEVELOPER_EMAIL, ignoreCase = true) ||
                                matchedUser.userRole == UserRole.OWNER
                            val isPresetSuperAdmin = effectiveMatchedEmail.equals(ADMIN_EMAIL_2, ignoreCase = true)
                            val matchedRole = matchedUser.userRole
                            val resolvedRole = when {
                                isDev -> "Владелец • Разработчик"
                                matchedRole != UserRole.USER -> matchedUser.role.ifBlank { matchedRole.title }
                                isPresetSuperAdmin -> "Главный администратор"
                                else -> matchedUser.role.ifBlank { _userProfile.value.role }
                            }
                            val resolvedRoleEnum = UserRole.fromString(resolvedRole)
                            val isMatchedAdmin = isDev || isPresetSuperAdmin || matchedUser.isAdmin || resolvedRoleEnum.isAdmin
                            val isChatAllowed = isDev || isMatchedAdmin || resolvedRoleEnum.hasAdminPanelAccess || matchedUser.chatAccessGranted
                            val blockedCandidate = candidates.firstOrNull {
                                resolveEffectiveBlockState(it.isBlocked, it.blockExpiresEpochMs)
                            }
                            val resolvedBlocked = blockedCandidate != null
                            val nextProfile = _userProfile.value.copy(
                                id = matchedUser.id,
                                username = if (matchedUser.username.isNotBlank()) matchedUser.username else _userProfile.value.username,
                                name = if (matchedUser.name.isNotBlank()) matchedUser.name else _userProfile.value.name,
                                email = if (effectiveMatchedEmail.isNotBlank()) effectiveMatchedEmail else _userProfile.value.email,
                                group = if (matchedUser.group.isNotBlank()) matchedUser.group else _userProfile.value.group,
                                role = resolvedRole,
                                isAdmin = isMatchedAdmin,
                                isDeveloper = isDev,
                                isBlocked = resolvedBlocked,
                                blockReason = if (resolvedBlocked) blockedCandidate?.blockReason else null,
                                blockExpiresAt = if (resolvedBlocked) blockedCandidate?.blockExpiresAt else null,
                                blockExpiresEpochMs = if (resolvedBlocked) blockedCandidate?.blockExpiresEpochMs else null,
                                avatarId = run {
                                    val remoteAvatar = matchedUser.avatarId.takeIf { it.isNotBlank() && !it.startsWith("content://") }
                                    val localAvatar = _userProfile.value.avatarId.takeIf { it.isNotBlank() && !it.startsWith("content://") }
                                    if (localAvatar != null && localAvatar.startsWith("file://") && remoteAvatar == null) localAvatar else (remoteAvatar ?: localAvatar ?: "")
                                },
                                bannerUri = run {
                                    val remoteBanner = matchedUser.bannerUri?.takeIf { it.isNotBlank() && !it.startsWith("content://") }
                                    val localBanner = _userProfile.value.bannerUri?.takeIf { it.isNotBlank() && !it.startsWith("content://") }
                                    if (localBanner != null && localBanner.startsWith("file://") && remoteBanner == null) localBanner else (remoteBanner ?: localBanner)
                                },
                                bannerPreset = if (matchedUser.bannerPreset.isNotBlank()) matchedUser.bannerPreset else _userProfile.value.bannerPreset,
                                bannerAppearEffect = if (matchedUser.bannerAppearEffect.isNotBlank()) matchedUser.bannerAppearEffect else _userProfile.value.bannerAppearEffect,
                                avatarEffect = if (matchedUser.avatarEffect.isNotBlank()) matchedUser.avatarEffect else _userProfile.value.avatarEffect,
                                avatarAppearEffect = if (matchedUser.avatarAppearEffect.isNotBlank()) matchedUser.avatarAppearEffect else _userProfile.value.avatarAppearEffect,
                                avatarFrame = if (matchedUser.avatarFrame.isNotBlank()) matchedUser.avatarFrame else _userProfile.value.avatarFrame,
                                avatarShape = if (matchedUser.avatarShape.isNotBlank()) matchedUser.avatarShape else _userProfile.value.avatarShape,
                                profileEffect = if (matchedUser.profileEffect.isNotBlank()) matchedUser.profileEffect else _userProfile.value.profileEffect,
                                profileBorderEffect = if (matchedUser.profileBorderEffect.isNotBlank()) matchedUser.profileBorderEffect else _userProfile.value.profileBorderEffect,
                                aboutGlowEffect = if (matchedUser.aboutGlowEffect.isNotBlank()) matchedUser.aboutGlowEffect else _userProfile.value.aboutGlowEffect,
                                profileBadge = if (matchedUser.profileBadge.isNotBlank()) matchedUser.profileBadge else _userProfile.value.profileBadge,
                                profileBackground = if (matchedUser.profileBackground.isNotBlank()) matchedUser.profileBackground else _userProfile.value.profileBackground,
                                profileMusic = ownRemoteMusic ?: matchedUser.profileMusic ?: _userProfile.value.profileMusic,
                                description = if (matchedUser.description.isNotBlank()) matchedUser.description else _userProfile.value.description,
                                statusText = if (matchedUser.statusText.isNotBlank()) {
                                    if (matchedUser.statusText == "На занятиях") "В сети" else matchedUser.statusText
                                } else {
                                    _userProfile.value.statusText.let { if (it == "На занятиях") "В сети" else it }
                                },
                                telegram = if (matchedUser.telegram.isNotBlank()) matchedUser.telegram else _userProfile.value.telegram,
                                steam = if (matchedUser.steam.isNotBlank()) matchedUser.steam else _userProfile.value.steam,
                                vk = if (matchedUser.vk.isNotBlank()) matchedUser.vk else _userProfile.value.vk,
                                tiktok = if (matchedUser.tiktok.isNotBlank()) matchedUser.tiktok else _userProfile.value.tiktok,
                                tags = matchedUser.tags,
                                confirmationStatus = matchedUser.confirmationStatus,
                                isPremium = matchedUser.isPremium,
                                premiumExpiresAt = matchedUser.premiumExpiresAt,
                                premiumId = matchedUser.premiumId,
                                premiumActivatedAtEpochMs = matchedUser.premiumActivatedAtEpochMs,
                                selectedTheme = matchedUser.selectedTheme,
                                showcaseItems = matchedUser.showcaseItems,
                                profileViewsCount = matchedUser.profileViewsCount,
                                chatAccessGranted = isChatAllowed,
                                chatAccessStatus = if (isChatAllowed) "approved" else matchedUser.chatAccessStatus
                            )
                            if (nextProfile != _userProfile.value) {
                                _userProfile.value = nextProfile
                                saveUserProfileToStorage()
                            }
                            if (matchedUser.userRole == UserRole.USER) {
                                _pendingRoleGrantNotice.value = null
                            } else {
                                maybeTriggerRoleGrantNotice(matchedUser.toRoleGrantNoticeOrNull())
                            }
                        }
                    }
                }
            }

            attachQueryWithPermissionFallback(
                pathLabel = "friend_requests",
                usePrimary = isAdminOrDev,
                primaryQuery = db.collection("friend_requests"),
                fallbackQuery = db.collection("friend_requests").where(
                    Filter.or(
                        Filter.equalTo("senderId", authUid),
                        Filter.equalTo("receiverId", authUid)
                    )
                )
            ) { snapshot ->
                _friendRequests.value = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    FriendRequest(
                        id = doc.id,
                        senderId = data["senderId"] as? String ?: "",
                        senderName = data["senderName"] as? String ?: "",
                        senderAvatar = data["senderAvatar"] as? String ?: "",
                        senderGroup = data["senderGroup"] as? String ?: "",
                        receiverId = data["receiverId"] as? String ?: "",
                        status = data["status"] as? String ?: "pending",
                        createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                }
            }

            attachQueryWithPermissionFallback(
                pathLabel = "friends",
                usePrimary = isAdminOrDev,
                primaryQuery = db.collection("friends"),
                fallbackQuery = db.collection("friends").where(
                    Filter.or(
                        Filter.equalTo("userId1", authUid),
                        Filter.equalTo("userId2", authUid)
                    )
                )
            ) { snapshot ->
                _friendships.value = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    Friendship(
                        id = doc.id,
                        userId1 = data["userId1"] as? String ?: "",
                        userId2 = data["userId2"] as? String ?: "",
                        createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                }
            }

            if (isAdminOrDev) {
                firestoreDataListeners += db.collection("gift_certificates").addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "gift_certificates", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        _giftCertificates.value = snapshot.documents.mapNotNull { doc ->
                            val data = doc.data ?: return@mapNotNull null
                            GiftCertificate(
                                id = doc.id,
                                code = data["code"] as? String ?: "",
                                durationDays = (data["durationDays"] as? Number)?.toInt() ?: 30,
                                isRedeemed = data["isRedeemed"] as? Boolean ?: false,
                                redeemedBy = data["redeemedBy"] as? String
                            )
                        }
                    }
                }
            }

            attachQueryWithPermissionFallback(
                pathLabel = "notifications",
                usePrimary = isAdminOrDev,
                primaryQuery = db.collection("notifications")
                    .orderBy("createdAtEpochMs", Query.Direction.DESCENDING)
                    .limit(50),
                fallbackQuery = db.collection("notifications")
                    .whereIn("targetUserId", listOf("ALL", authUid))
            ) { snapshot ->
                val currentProf = _userProfile.value
                val nowMs = System.currentTimeMillis()
                val mapped = snapshot.documents.mapNotNull { doc ->
                    if (persistedDismissedNotificationIds.contains(doc.id)) return@mapNotNull null
                    val data = doc.data ?: return@mapNotNull null
                    val catStr = data["category"] as? String ?: "ALL"
                    val category = try { NotificationCategory.valueOf(catStr) } catch (_: Exception) { NotificationCategory.ALL }
                    val targetGroup = data["targetGroup"] as? String ?: "ALL"
                    val targetUserId = data["targetUserId"] as? String ?: "ALL"
                    val isForCurrentUser = (targetGroup == "ALL" || targetGroup == currentProf.group) &&
                        (targetUserId == "ALL" || targetUserId == authUid || targetUserId == currentProf.id)
                    if (!isForCurrentUser) return@mapNotNull null
                    val remoteRead = data["isRead"] as? Boolean ?: false
                    AppNotification(
                        id = doc.id,
                        category = category,
                        title = data["title"] as? String ?: "",
                        message = data["message"] as? String ?: "",
                        time = data["time"] as? String ?: "сейчас",
                        isRead = remoteRead || persistedReadNotificationIds.contains(doc.id),
                        iconType = data["iconType"] as? String ?: "bell",
                        mediaUri = data["mediaUri"] as? String,
                        author = data["author"] as? String ?: "Администрация",
                        targetScreen = data["targetScreen"] as? String,
                        targetId = data["targetId"] as? String,
                        createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: nowMs
                    )
                }.sortedByDescending { it.createdAtEpochMs }.take(50)

                if (hasReceivedInitialNotifSnapshot) {
                    snapshot.documentChanges
                        .filter { it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED }
                        .forEach { change ->
                            val notif = mapped.find { it.id == change.document.id } ?: return@forEach
                            val isRecent = (nowMs - notif.createdAtEpochMs) <= 5 * 60_000L
                            if (isRecent && !notif.isRead && alertedNotificationIds.add(notif.id)) {
                                showInAppBanner(notif.title, notif.message, notif.author)
                                HbkNotificationHelper.showSystemNotification(
                                    context = context,
                                    title = notif.title,
                                    message = notif.message,
                                    category = notif.category,
                                    targetScreen = notif.targetScreen,
                                    targetId = notif.targetId,
                                    playForegroundChime = true
                                )
                            }
                        }
                } else {
                    mapped.forEach { alertedNotificationIds.add(it.id) }
                    hasReceivedInitialNotifSnapshot = true
                }
                _notifications.value = mapped
            }

            // Group chats listener
            attachQueryWithPermissionFallback(
                pathLabel = "group_chats",
                usePrimary = isAdminOrDev,
                primaryQuery = db.collection("group_chats"),
                fallbackQuery = db.collection("group_chats").whereArrayContains("memberIds", authUid)
            ) { snapshot ->
                hasRemoteGroupChatsSnapshot = true
                val groups = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val adminList = (data["adminIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    val memberList = (data["memberIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    GroupChat(
                        id = doc.id,
                        name = data["name"] as? String ?: "",
                        description = data["description"] as? String ?: "",
                        avatarUrl = data["avatarUrl"] as? String ?: "",
                        ownerId = data["ownerId"] as? String ?: "",
                        adminIds = adminList,
                        memberIds = memberList,
                        createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        lastMessageText = data["lastMessageText"] as? String ?: "",
                        lastMessageTimeEpochMs = (data["lastMessageTimeEpochMs"] as? Number)?.toLong() ?: 0L,
                        isPrivate = data["isPrivate"] as? Boolean ?: true,
                        chatBackgroundUrl = data["chatBackgroundUrl"] as? String ?: "",
                        pinnedMessageId = data["pinnedMessageId"] as? String,
                        pinnedMessageText = data["pinnedMessageText"] as? String,
                        allowMemberMessages = data["allowMemberMessages"] as? Boolean ?: true,
                        allowMemberMedia = data["allowMemberMedia"] as? Boolean ?: true
                    )
                }
                _groupChats.value = groups
                saveGroupChatsToStorage()
            }

            // Chat access requests listener for staff & users
            attachQueryWithPermissionFallback(
                pathLabel = "chat_access_requests",
                usePrimary = isModOrAbove,
                primaryQuery = db.collection("chat_access_requests"),
                fallbackQuery = db.collection("chat_access_requests").whereEqualTo("userId", authUid)
            ) { snapshot ->
                val requests = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    ChatAccessRequest(
                        id = doc.id,
                        userId = data["userId"] as? String ?: "",
                        userName = data["userName"] as? String ?: "",
                        desiredUsername = data["desiredUsername"] as? String ?: "",
                        fullName = data["fullName"] as? String ?: "",
                        group = data["group"] as? String ?: "",
                        avatarId = (data["avatarId"] as? String)?.takeIf { it != "default_user" } ?: "",
                        status = data["status"] as? String ?: "pending",
                        requestedAtEpochMs = (data["requestedAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                }
                _chatAccessRequests.value = requests.sortedByDescending { it.requestedAtEpochMs }

                val myReq = requests.find { it.userId == authUid || it.userId == _userProfile.value.id }
                if (myReq != null) {
                    val isApproved = myReq.status == "approved"
                    if (isApproved != _userProfile.value.chatAccessGranted || myReq.status != _userProfile.value.chatAccessStatus) {
                        _userProfile.value = _userProfile.value.copy(
                            chatAccessGranted = isApproved || _userProfile.value.isAdmin || _userProfile.value.isDeveloper,
                            chatAccessStatus = myReq.status
                        )
                        saveUserProfileToStorage()
                    }
                }
            }

            // Support tickets listener
            attachQueryWithPermissionFallback(
                pathLabel = "support_tickets",
                usePrimary = isQaOrStaff,
                primaryQuery = db.collection("support_tickets"),
                fallbackQuery = db.collection("support_tickets").whereEqualTo("userId", authUid)
            ) { snapshot ->
                val tickets = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    SupportTicket(
                        id = doc.id,
                        userId = data["userId"] as? String ?: "",
                        userName = data["userName"] as? String ?: "",
                        userEmail = data["userEmail"] as? String ?: "",
                        userGroup = data["userGroup"] as? String ?: "",
                        category = data["category"] as? String ?: "Техническая проблема",
                        subject = data["subject"] as? String ?: "",
                        description = data["description"] as? String ?: "",
                        screenshotUrl = data["screenshotUrl"] as? String ?: "",
                        status = data["status"] as? String ?: "Новое",
                        createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        replyText = data["replyText"] as? String ?: ""
                    )
                }
                _supportTickets.value = tickets.sortedByDescending { it.createdAtEpochMs }
            }

            // Real-time polls sync with Firestore
            firestoreDataListeners += db.collection("polls").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "polls", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                hasRemotePollsSnapshot = true
                val list = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val optionsRaw = (data["options"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    val votesRaw = (data["votes"] as? Map<*, *>)?.mapNotNull { (k, v) ->
                        val keyStr = k as? String ?: return@mapNotNull null
                        val valInt = (v as? Number)?.toInt() ?: 0
                        keyStr to valInt
                    }?.toMap() ?: emptyMap()
                    val votedUsersRaw = (data["votedUserIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

                    AppPoll(
                        id = doc.id,
                        title = data["title"] as? String ?: "",
                        question = data["question"] as? String ?: "",
                        options = optionsRaw,
                        votes = votesRaw,
                        votedUserIds = votedUsersRaw,
                        isMandatory = data["isMandatory"] as? Boolean ?: false,
                        isActive = data["isActive"] as? Boolean ?: true,
                        createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                        author = data["author"] as? String ?: "Администрация",
                        expiresAtEpochMs = (data["expiresAtEpochMs"] as? Number)?.toLong(),
                        targetAudience = data["targetAudience"] as? String ?: "ALL"
                    )
                }.sortedByDescending { it.createdAtEpochMs }
                _polls.value = list
                savePollsToStorage()
            }

            val savedLocalDesign = sharedPrefs?.getString("student_pass_design_$authUid", null)
            if (!savedLocalDesign.isNullOrBlank()) {
                _selectedPassCardDesign.value = PassCardDesign.fromCode(savedLocalDesign)
            }

            // Own account-bound digital student pass document (/student_passes/{authUid})
            firestoreDataListeners += db.collection("student_passes").document(authUid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "student_passes/$authUid", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val data = snapshot.data ?: emptyMap()
                        val record = StudentPassRecord.fromMap(snapshot.id, data)
                        _studentPass.value = record
                        _selectedPassCardDesign.value = record.designEnum
                        cacheStudentPassSnapshot(record)
                        sharedPrefs?.edit()?.putString("student_pass_design_$authUid", record.designEnum.code)?.apply()
                        notifyWidgetsChanged()
                    } else {
                        _studentPass.value = null
                        cacheStudentPassSnapshot(null)
                        notifyWidgetsChanged()
                    }
                }

            // Private user account data (/users/{authUid}/private/account)
            privateAccountListener = db.collection("users").document(authUid)
                .collection("private").document("account")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "users/$authUid/private/account", error, "HbkRepository")
                        return@addSnapshotListener
                    }
                    if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                    val remoteEmail = snapshot.getString("email")?.trim().orEmpty()
                    if (remoteEmail.isNotBlank() && _userProfile.value.email != remoteEmail) {
                        _userProfile.value = _userProfile.value.copy(email = remoteEmail)
                        sharedPrefs?.edit()?.putString("user_email", remoteEmail)?.apply()
                    }
                    val remoteBlackList = (snapshot.get("blackList") as? List<*>)?.filterIsInstance<String>()
                    if (remoteBlackList != null) {
                        _blackList.value = remoteBlackList.distinct()
                    }
                    val nsMap = snapshot.get("notificationSettings") as? Map<*, *>
                    if (nsMap != null) {
                        val parsedSettings = UserNotificationSettings(
                            pushEnabled = nsMap["pushEnabled"] as? Boolean ?: true,
                            newsEnabled = nsMap["newsEnabled"] as? Boolean ?: true,
                            scheduleEnabled = nsMap["scheduleEnabled"] as? Boolean ?: true,
                            substitutionsEnabled = nsMap["substitutionsEnabled"] as? Boolean ?: true,
                            pollsEnabled = nsMap["pollsEnabled"] as? Boolean ?: true,
                            systemEnabled = nsMap["systemEnabled"] as? Boolean ?: true,
                            premiumEnabled = nsMap["premiumEnabled"] as? Boolean ?: true,
                            chatEventsEnabled = nsMap["chatEventsEnabled"] as? Boolean ?: true
                        )
                        if (parsedSettings != _notificationSettings.value) {
                            _notificationSettings.value = parsedSettings
                            sharedPrefs?.edit()?.apply {
                                putBoolean("push_enabled", parsedSettings.pushEnabled)
                                putBoolean("news_enabled", parsedSettings.newsEnabled)
                                putBoolean("schedule_enabled", parsedSettings.scheduleEnabled)
                                putBoolean("subs_enabled", parsedSettings.substitutionsEnabled)
                                putBoolean("polls_enabled", parsedSettings.pollsEnabled)
                                putBoolean("system_enabled", parsedSettings.systemEnabled)
                                putBoolean("premium_enabled", parsedSettings.premiumEnabled)
                                putBoolean("chats_enabled", parsedSettings.chatEventsEnabled)
                                apply()
                            }
                        }
                    }
                    val remoteReadIds = (snapshot.get("readNotificationIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
                    val remoteDismissedIds = (snapshot.get("dismissedNotificationIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
                    val readChanged = remoteReadIds.isNotEmpty() && persistedReadNotificationIds.addAll(remoteReadIds)
                    val dismissedChanged = remoteDismissedIds.isNotEmpty() && persistedDismissedNotificationIds.addAll(remoteDismissedIds)
                    if (readChanged || dismissedChanged) {
                        sharedPrefs?.edit()
                            ?.putStringSet("read_notification_ids", persistedReadNotificationIds.toList().takeLast(300).toSet())
                            ?.putStringSet("dismissed_notification_ids", persistedDismissedNotificationIds.toList().takeLast(300).toSet())
                            ?.apply()
                        val curNotifs = _notifications.value
                        if (curNotifs.isNotEmpty()) {
                            _notifications.value = curNotifs
                                .filterNot { persistedDismissedNotificationIds.contains(it.id) }
                                .map { notif ->
                                    if (!notif.isRead && persistedReadNotificationIds.contains(notif.id)) {
                                        notif.copy(isRead = true)
                                    } else {
                                        notif
                                    }
                                }
                        }
                    }
                }

            // College groups sync (/college_groups)
            firestoreDataListeners += db.collection("college_groups").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "college_groups", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                hasRemoteGroupsSnapshot = true
                val activeNorm = normalizeGroupName(_currentGroup.value).lowercase()
                val baseDefaults = CollegeSchedulesData.defaultGroups.map {
                    it.copy(isCurrent = normalizeGroupName(it.name).lowercase() == activeNorm)
                }
                val defaultNorms = baseDefaults.mapTo(HashSet()) { normalizeGroupName(it.name).lowercase() }
                val seenNorms = defaultNorms.toMutableSet()
                val remoteCustom = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val name = (data["name"] as? String)?.trim().orEmpty()
                    if (name.isBlank()) return@mapNotNull null
                    val norm = normalizeGroupName(name).lowercase()
                    if (!seenNorms.add(norm)) return@mapNotNull null
                    CollegeGroup(
                        id = doc.id,
                        name = name,
                        lessonCount = (data["lessonCount"] as? Number)?.toInt()?.coerceIn(1, 12) ?: 8,
                        finishTime = data["finishTime"] as? String ?: "16:10",
                        isCurrent = norm == activeNorm,
                        isUnderDevelopment = data["isUnderDevelopment"] as? Boolean ?: false,
                        course = (data["course"] as? Number)?.toInt()?.coerceIn(1, 6) ?: getCourseForGroup(name)
                    )
                }
                _groups.value = baseDefaults + remoteCustom
                saveCustomGroupsToStorage()
                recalculateSchedules()
            }

            // Group schedule overrides sync (/group_schedules)
            firestoreDataListeners += db.collection("group_schedules").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "group_schedules", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                var updatedAny = false
                for (doc in snapshot.documents) {
                    val data = doc.data ?: continue
                    val groupName = (data["groupName"] as? String)?.trim().orEmpty()
                    if (groupName.isBlank()) continue
                    val norm = normalizeGroupName(groupName)
                    val daysRaw = data["days"] as? Map<*, *> ?: continue
                    val parsedDays = mutableMapOf<DayOfWeekEnum, MutableList<Lesson>>()
                    for ((dayKey, listAny) in daysRaw) {
                        val dayName = dayKey as? String ?: continue
                        val dayEnum = try { DayOfWeekEnum.valueOf(dayName) } catch (_: Exception) { null } ?: continue
                        val rawLessons = listAny as? List<*> ?: continue
                        val dayLessons = rawLessons.mapNotNull { item ->
                            val m = item as? Map<*, *> ?: return@mapNotNull null
                            val num = (m["number"] as? Number)?.toInt() ?: return@mapNotNull null
                            Lesson(
                                number = num,
                                timeStart = m["timeStart"] as? String ?: "09:00",
                                timeEnd = m["timeEnd"] as? String ?: "09:45",
                                subject = m["subject"] as? String ?: "—",
                                room = m["room"] as? String ?: "—",
                                teacher = m["teacher"] as? String ?: "",
                                status = try { LessonStatus.valueOf(m["status"] as? String ?: LessonStatus.UPCOMING.name) } catch (_: Exception) { LessonStatus.UPCOMING },
                                note = (m["note"] as? String)?.takeIf { it.isNotBlank() }
                            )
                        }.sortedBy { it.number }.toMutableList()
                        parsedDays[dayEnum] = dayLessons
                    }
                    if (parsedDays.isNotEmpty()) {
                        customGroupSchedules[groupName] = parsedDays
                        customGroupSchedules[norm] = parsedDays
                        updatedAny = true
                    }
                }
                if (updatedAny) {
                    saveScheduleOverridesToStorage()
                    _scheduleRevision.value += 1
                    recalculateSchedules()
                }
            }

            // Audit logs sync (/audit_logs) for administrators
            if (isAdminOrDev) {
                firestoreDataListeners += db.collection("audit_logs")
                    .orderBy("timestampEpochMs", Query.Direction.DESCENDING)
                    .limit(100)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            FirestoreErrorHandler.handle(OperationType.LISTEN, "audit_logs", error, "HbkRepository")
                            return@addSnapshotListener
                        }
                        if (snapshot == null) return@addSnapshotListener
                        _adminLogs.value = snapshot.documents.mapNotNull { doc ->
                            val data = doc.data ?: return@mapNotNull null
                            AdminLogItem(
                                id = doc.id,
                                actorId = data["actorId"] as? String ?: "",
                                actorName = data["actorName"] as? String ?: "",
                                actorRole = data["actorRole"] as? String ?: "",
                                targetUserId = data["targetUserId"] as? String ?: "",
                                targetUserName = data["targetUserName"] as? String ?: "",
                                targetUserUsername = data["targetUserUsername"] as? String ?: "",
                                action = data["action"] as? String ?: "",
                                oldValue = data["oldValue"] as? String ?: "",
                                newValue = data["newValue"] as? String ?: "",
                                reason = data["reason"] as? String ?: "",
                                timestampEpochMs = (data["timestampEpochMs"] as? Number)?.toLong() ?: 0L,
                                time = data["time"] as? String ?: ""
                            )
                        }
                    }
            }

            // User reports sync (/user_reports)
            attachQueryWithPermissionFallback(
                pathLabel = "user_reports",
                usePrimary = isModOrAbove || _userProfile.value.userRole.canViewReports,
                primaryQuery = db.collection("user_reports"),
                fallbackQuery = db.collection("user_reports").whereEqualTo("authorId", authUid)
            ) { snapshot ->
                _userReports.value = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    UserReport(
                        id = doc.id,
                        authorId = data["authorId"] as? String ?: "",
                        authorName = data["authorName"] as? String ?: "",
                        authorUsername = data["authorUsername"] as? String ?: "",
                        targetUserId = data["targetUserId"] as? String ?: "",
                        targetUserName = data["targetUserName"] as? String ?: "",
                        targetUserUsername = data["targetUserUsername"] as? String ?: "",
                        reason = data["reason"] as? String ?: "",
                        evidenceDetails = data["evidenceDetails"] as? String ?: "",
                        status = data["status"] as? String ?: "pending",
                        adminDecision = data["adminDecision"] as? String,
                        timestampEpochMs = (data["timestampEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                }.sortedByDescending { it.timestampEpochMs }
            }

            // User tags sync (/user_tags)
            firestoreDataListeners += db.collection("user_tags").addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "user_tags", error, "HbkRepository")
                    return@addSnapshotListener
                }
                if (snapshot == null || snapshot.isEmpty) return@addSnapshotListener
                hasRemoteTagsSnapshot = true
                val remoteTags = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    UserTag(
                        id = doc.id,
                        name = data["name"] as? String ?: return@mapNotNull null,
                        colorHex = data["colorHex"] as? String ?: "#CCFF00",
                        description = data["description"] as? String ?: "",
                        privileges = (data["privileges"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        isActive = data["isActive"] as? Boolean ?: true
                    )
                }
                if (remoteTags.isNotEmpty()) {
                    _tagsList.value = remoteTags
                }
            }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "loadFirestoreData", e, "HbkRepository")
        }
    }

    private fun cacheStudentPassSnapshot(record: StudentPassRecord?) {
        val edit = sharedPrefs?.edit() ?: return
        if (record == null) {
            edit.remove("cached_pass_status")
                .remove("cached_pass_fullname")
                .remove("cached_pass_group")
                .remove("cached_pass_number")
                .remove("cached_pass_uid")
                .remove("cached_pass_design")
                .remove("cached_pass_ready")
                .remove("cached_pass_provider")
                .remove("cached_pass_cred_ref")
                .apply()
        } else {
            edit.putString("cached_pass_status", record.status)
                .putString("cached_pass_fullname", record.fullName)
                .putString("cached_pass_group", record.groupName)
                .putString("cached_pass_number", record.officialPassNumber)
                .putString("cached_pass_uid", record.cardUid)
                .putString("cached_pass_design", record.designEnum.code)
                .putBoolean("cached_pass_ready", record.turnstileIntegrationReady)
                .putString("cached_pass_provider", record.providerId)
                .putString("cached_pass_cred_ref", record.credentialRefId)
                .apply()
        }
    }

    fun sendFriendRequest(targetUser: AppUser, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val user = _userProfile.value
        if (user.id == targetUser.id) {
            onError("Нельзя отправить заявку самому себе")
            return
        }

        val alreadyFriends = _friendships.value.any { 
            (it.userId1 == user.id && it.userId2 == targetUser.id) || 
            (it.userId2 == user.id && it.userId1 == targetUser.id) 
        }
        if (alreadyFriends) {
            onError("Вы уже являетесь друзьями")
            return
        }

        val pendingReq = _friendRequests.value.any { 
            ((it.senderId == user.id && it.receiverId == targetUser.id) || 
             (it.senderId == targetUser.id && it.receiverId == user.id)) && it.status == "pending" 
        }
        if (pendingReq) {
            onError("Заявка в друзья уже ожидает подтверждения")
            return
        }

        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val authUid = FirestoreProvider.currentAuthUser(context)?.uid ?: user.id
                val reqId = "req_${UUID.randomUUID().toString().take(8)}"
                val req = mapOf(
                    "id" to reqId,
                    "senderId" to authUid,
                    "senderName" to user.name,
                    "senderAvatar" to user.avatarId,
                    "senderGroup" to user.group,
                    "receiverId" to targetUser.id,
                    "status" to "pending",
                    "createdAtEpochMs" to System.currentTimeMillis()
                )
                db.collection("friend_requests").document(reqId).set(req).await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "friend_requests", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка отправки заявки") }
            }
        }
    }

    fun acceptFriendRequest(request: FriendRequest, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("friend_requests").document(request.id).update("status", "accepted").await()

                val fsId = "fs_${UUID.randomUUID().toString().take(8)}"
                val friendship = mapOf(
                    "id" to fsId,
                    "userId1" to request.senderId,
                    "userId2" to request.receiverId,
                    "createdAtEpochMs" to System.currentTimeMillis()
                )
                db.collection("friends").document(fsId).set(friendship).await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "friends", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка принятия заявки") }
            }
        }
    }

    fun rejectFriendRequest(request: FriendRequest, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("friend_requests").document(request.id).update("status", "rejected").await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "friend_requests/${request.id}", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка отклонения") }
            }
        }
    }

    fun cancelFriendRequest(requestId: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("friend_requests").document(requestId).delete().await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "friend_requests/$requestId", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка отмены") }
            }
        }
    }

    fun removeFriend(friendId: String, onSuccess: () -> Unit = {}) {
        val context = appContext ?: return
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        val currentUserId = authUid ?: _userProfile.value.id
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val query = db.collection("friends")
                    .whereEqualTo("userId1", currentUserId)
                    .whereEqualTo("userId2", friendId)
                    .get().await()
                for (doc in query.documents) {
                    doc.reference.delete().await()
                }
                val query2 = db.collection("friends")
                    .whereEqualTo("userId1", friendId)
                    .whereEqualTo("userId2", currentUserId)
                    .get().await()
                for (doc in query2.documents) {
                    doc.reference.delete().await()
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "friends", e, "HbkRepository")
            }
        }
    }

    fun redeemGiftCertificate(code: String, onSuccess: (Int) -> Unit, onError: (String) -> Unit) {
        val context = appContext ?: return
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        if (authUid.isNullOrBlank()) {
            onError("Требуется авторизация для активации сертификата")
            return
        }
        val cleanCode = code.trim()
        if (cleanCode.isBlank()) {
            onError("Введите код сертификата")
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val certQuery = db.collection("gift_certificates")
                    .whereEqualTo("code", cleanCode)
                    .whereEqualTo("isRedeemed", false)
                    .limit(1)
                    .get()
                    .await()
                if (certQuery.isEmpty) {
                    withContext(Dispatchers.Main) { onError("Сертификат не найден или уже использован") }
                    return@launch
                }
                val certRef = certQuery.documents.first().reference
                val userRef = db.collection("users").document(authUid)

                val resultPair = db.runTransaction { transaction ->
                    val certSnap = transaction.get(certRef)
                    val userSnap = transaction.get(userRef)
                    val alreadyRedeemed = certSnap.getBoolean("isRedeemed") ?: false
                    if (!certSnap.exists() || alreadyRedeemed) {
                        throw IllegalStateException("Сертификат уже был активирован ранее")
                    }
                    val durationDays = (certSnap.get("durationDays") as? Number)?.toInt() ?: 30
                    val now = System.currentTimeMillis()
                    val currentExpiry = (userSnap.get("premiumExpiresAt") as? Number)?.toLong() ?: _userProfile.value.premiumExpiresAt
                    val baseTime = maxOf(now, currentExpiry)
                    val newExpiry = baseTime + (durationDays.toLong() * 24L * 60L * 60L * 1000L)

                    transaction.update(
                        certRef,
                        mapOf(
                            "isRedeemed" to true,
                            "redeemedBy" to authUid,
                            "redeemedAtEpochMs" to now
                        )
                    )
                    transaction.update(
                        userRef,
                        mapOf(
                            "isPremium" to true,
                            "premiumExpiresAt" to newExpiry,
                            "redeemedCertId" to certRef.id
                        )
                    )
                    durationDays to newExpiry
                }.await()

                val durationDays = resultPair.first
                val newExpiry = resultPair.second
                withContext(Dispatchers.Main) {
                    _userProfile.value = _userProfile.value.copy(
                        isPremium = true,
                        premiumExpiresAt = newExpiry
                    )
                    saveUserProfileToStorage()
                    onSuccess(durationDays)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка активации сертификата") }
            }
        }
    }

    fun createGiftCertificate(durationDays: Int, onSuccess: (String) -> Unit, onError: (String) -> Unit) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val code = "HBK-PREMIUM-" + UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
                val certId = "cert_${UUID.randomUUID().toString().take(8)}"
                val cert = mapOf(
                    "id" to certId,
                    "code" to code,
                    "durationDays" to durationDays,
                    "isRedeemed" to false,
                    "createdAtEpochMs" to System.currentTimeMillis()
                )
                db.collection("gift_certificates").document(certId).set(cert).await()
                withContext(Dispatchers.Main) { onSuccess(code) }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "gift_certificates", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка создания сертификата") }
            }
        }
    }

    fun recordProfileView(targetUserId: String) {
        val visitor = _userProfile.value
        if (targetUserId == visitor.id) return
        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val targetRef = db.collection("users").document(targetUserId)
                db.runTransaction { transaction ->
                    val snapshot = transaction.get(targetRef)
                    val currentViews = (snapshot.get("profileViewsCount") as? Number)?.toInt() ?: 0
                    transaction.update(targetRef, "profileViewsCount", currentViews + 1)
                }.await()
            } catch (_: Exception) {}
        }
    }

    fun setProfileMusic(music: ProfileMusic?, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val updated = _userProfile.value.copy(profileMusic = music)
        _userProfile.value = updated
        saveUserProfileToStorage()
        syncUserProfileToFirestore(updated)
        onSuccess()
    }

    fun syncUserToFirestore(user: AppUser) {
        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        val isDevUser = user.email.equals(DEVELOPER_EMAIL, ignoreCase = true)
        val roleEnum = user.userRole
        val finalRoleStr = if (isDevUser) "Владелец • Разработчик" else user.role
        val seq = userWriteSeq.computeIfAbsent(user.id) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
        storageIoScope.launch {
            if (seq < (userWriteSeq[user.id]?.get() ?: 0L)) return@launch
            try {
                val db = FirestoreProvider.getDb(context)
                val historyMaps = user.blockHistory.map { item ->
                    hashMapOf(
                        "reason" to item.reason,
                        "duration" to item.duration,
                        "date" to item.date,
                        "admin" to item.admin
                    )
                }
                val dataMap = hashMapOf<String, Any>(
                    "username" to user.username,
                    "name" to user.name,
                    "group" to user.group,
                    "role" to finalRoleStr,
                    "userRoleCode" to roleEnum.code,
                    "isAdmin" to (isDevUser || user.isAdmin || roleEnum.isAdmin),
                    "isDeveloper" to isDevUser,
                    "isStaff" to roleEnum.hasAdminPanelAccess,
                    "chatAccessGranted" to (user.chatAccessGranted || roleEnum.hasAdminPanelAccess),
                    "chatAccessStatus" to (if (roleEnum.hasAdminPanelAccess) "approved" else user.chatAccessStatus),
                    "isBlocked" to user.isBlocked,
                    "blockReason" to (user.blockReason ?: ""),
                    "blockExpiresAt" to (user.blockExpiresAt ?: ""),
                    "blockExpiresEpochMs" to (user.blockExpiresEpochMs ?: 0L),
                    "blockHistory" to historyMaps,
                    "avatarId" to user.avatarId,
                    "bannerUri" to (user.bannerUri ?: ""),
                    "bannerPreset" to user.bannerPreset,
                    "bannerAppearEffect" to user.bannerAppearEffect,
                    "avatarEffect" to user.avatarEffect,
                    "avatarAppearEffect" to user.avatarAppearEffect,
                    "avatarFrame" to user.avatarFrame,
                    "avatarShape" to user.avatarShape,
                    "profileEffect" to user.profileEffect,
                    "aboutGlowEffect" to user.aboutGlowEffect,
                    "description" to user.description,
                    "lastRoleGrantId" to user.lastRoleGrantId,
                    "lastRoleGrantCode" to user.lastRoleGrantCode,
                    "lastRoleGrantTitle" to user.lastRoleGrantTitle,
                    "lastRoleGrantLevel" to user.lastRoleGrantLevel,
                    "lastRoleGrantedBy" to user.lastRoleGrantedBy,
                    "lastRoleGrantedAtEpochMs" to user.lastRoleGrantedAtEpochMs,
                    "clientInstanceId" to repoInstanceId,
                    "clientWriteSeq" to seq
                )
                db.collection("users").document(user.id).set(dataMap, SetOptions.merge()).await()
                syncedUserWriteSeq[user.id] = seq
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/${user.id}", e, "HbkRepository")
            }
        }
    }

    private suspend fun syncUserProfileToFirestoreBlocking(profile: UserProfile = _userProfile.value) {
        val context = appContext ?: return
        val authUser = FirestoreProvider.currentAuthUser(context) ?: return
        val lowerEmail = profile.email.trim().ifBlank { authUser.email.orEmpty().trim() }.lowercase()
        val isDev = lowerEmail == DEVELOPER_EMAIL.lowercase()
        val uid = authUser.uid.takeIf { it.isNotBlank() } ?: return
        val seq = userWriteSeq.computeIfAbsent(uid) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()

        try {
            val db = FirestoreProvider.getDb(context)
            val now = System.currentTimeMillis()
            val roleEnum = if (isDev) UserRole.OWNER else profile.userRole
            val canWritePrivileged = isDev || profile.isAdmin || roleEnum.isAdmin

            val ownerSafeMap = hashMapOf<String, Any>(
                "username" to profile.username,
                "name" to profile.name,
                "firstName" to profile.firstName,
                "lastName" to profile.lastName,
                "group" to profile.group,
                "role" to (if (isDev) "Владелец • Разработчик" else profile.role),
                "description" to profile.description,
                "statusText" to profile.statusText,
                "telegram" to profile.telegram,
                "steam" to profile.steam,
                "vk" to profile.vk,
                "tiktok" to profile.tiktok,
                "bannerUri" to (profile.bannerUri ?: ""),
                "bannerPreset" to profile.bannerPreset,
                "bannerAppearEffect" to profile.bannerAppearEffect,
                "isLiveBanner" to profile.isLiveBanner,
                "avatarId" to profile.avatarId,
                "isLiveAvatar" to profile.isLiveAvatar,
                "avatarEffect" to profile.avatarEffect,
                "avatarAppearEffect" to profile.avatarAppearEffect,
                "avatarFrame" to profile.avatarFrame,
                "avatarShape" to profile.avatarShape,
                "profileEffect" to profile.profileEffect,
                "profileBorderEffect" to profile.profileBorderEffect,
                "aboutGlowEffect" to profile.aboutGlowEffect,
                "isProfileEffectEnabled" to profile.isProfileEffectEnabled,
                "isAvatarEffectEnabled" to profile.isAvatarEffectEnabled,
                "effectIntensity" to profile.effectIntensity.toDouble(),
                "profileBadge" to profile.profileBadge,
                "profileBackground" to profile.profileBackground,
                "activeEffects" to profile.activeEffects,
                "isPowerSaveMode" to profile.isPowerSaveMode,
                "selectedTheme" to profile.selectedTheme,
                "showcaseItems" to profile.showcaseItems,
                "pointsBalance" to profile.pointsBalance,
                "lastDailyBonusEpochMs" to profile.lastDailyBonusEpochMs,
                "equippedCarId" to profile.equippedCarId,
                "equippedFrameId" to profile.equippedFrameId,
                "equippedAvatarId" to profile.equippedAvatarId,
                "profileMusicTitle" to (profile.profileMusic?.title ?: ""),
                "profileMusicArtist" to (profile.profileMusic?.artist ?: ""),
                "profileMusicUrl" to (profile.profileMusic?.audioUrl ?: ""),
                "isOnline" to (profile.isOnline ?: true),
                "lastActiveEpochMs" to now,
                "clientInstanceId" to repoInstanceId,
                "clientWriteSeq" to seq
            )

            val docRef = db.collection("users").document(uid)
            val existingSnap = docRef.get().await()

            val payload: Map<String, Any> = if (!existingSnap.exists()) {
                val createMap = HashMap(ownerSafeMap)
                if (canWritePrivileged) {
                    createMap["userRoleCode"] = roleEnum.code
                    createMap["isAdmin"] = true
                    createMap["isDeveloper"] = isDev
                    createMap["isStaff"] = true
                    createMap["isPremium"] = profile.isPremium
                    createMap["premiumExpiresAt"] = profile.premiumExpiresAt
                    createMap["premiumId"] = profile.premiumId
                    createMap["premiumActivatedAtEpochMs"] = profile.premiumActivatedAtEpochMs
                    createMap["chatAccessGranted"] = true
                    createMap["chatAccessStatus"] = "approved"
                } else {
                    createMap["userRoleCode"] = "USER"
                    createMap["isAdmin"] = false
                    createMap["isDeveloper"] = false
                    createMap["isStaff"] = false
                    createMap["isBlocked"] = false
                    createMap["isDeleted"] = false
                    createMap["isPremium"] = false
                    createMap["chatAccessGranted"] = false
                    createMap["chatAccessStatus"] = "none"
                }
                createMap
            } else if (canWritePrivileged) {
                val adminMap = HashMap(ownerSafeMap)
                adminMap["userRoleCode"] = roleEnum.code
                adminMap["isAdmin"] = true
                adminMap["isDeveloper"] = isDev
                adminMap["isStaff"] = roleEnum.hasAdminPanelAccess
                adminMap["isPremium"] = profile.isPremium
                adminMap["premiumExpiresAt"] = profile.premiumExpiresAt
                adminMap["premiumId"] = profile.premiumId
                adminMap["premiumActivatedAtEpochMs"] = profile.premiumActivatedAtEpochMs
                adminMap["chatAccessGranted"] = (profile.chatAccessGranted || roleEnum.hasAdminPanelAccess)
                adminMap["chatAccessStatus"] = (if (roleEnum.hasAdminPanelAccess) "approved" else profile.chatAccessStatus)
                adminMap
            } else {
                ownerSafeMap
            }

            docRef.set(payload, SetOptions.merge()).await()
            syncedUserWriteSeq[uid] = seq
            syncPrivateAccountToFirestore(uid)
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.WRITE, "users/$uid", e, "HbkRepository")
        }
    }

    fun syncUserProfileToFirestore(profile: UserProfile = _userProfile.value) {
        val context = appContext ?: return
        val authUser = FirestoreProvider.currentAuthUser(context) ?: return
        val uid = authUser.uid.takeIf { it.isNotBlank() } ?: return
        val expectedSeq = (userWriteSeq[uid]?.get() ?: 0L) + 1L
        storageIoScope.launch {
            if (expectedSeq < (userWriteSeq[uid]?.get() ?: 0L)) return@launch
            syncUserProfileToFirestoreBlocking(profile)
        }
    }

    fun setSelectedTheme(themeId: String) {
        _userProfile.value = _userProfile.value.copy(selectedTheme = themeId)
        sharedPrefs?.edit()?.putString("user_selected_theme", themeId)?.apply()
        syncUserProfileToFirestore()
    }

    fun updateShowcaseItems(items: List<String>) {
        _userProfile.value = _userProfile.value.copy(showcaseItems = items)
        syncUserProfileToFirestore()
    }

    fun updateUserDropProfile(points: Int? = null, lastBonusMs: Long? = null) {
        val cur = _userProfile.value
        val updated = cur.copy(
            pointsBalance = points ?: cur.pointsBalance,
            lastDailyBonusEpochMs = lastBonusMs ?: cur.lastDailyBonusEpochMs
        )
        _userProfile.value = updated
        saveUserProfileToStorage()
        syncUserProfileToFirestore()
    }

    fun updateEquippedCar(carId: String) {
        _userProfile.value = _userProfile.value.copy(equippedCarId = carId)
        sharedPrefs?.edit()?.putString("user_equipped_car_id", carId)?.apply()
        saveUserProfileToStorage()
        syncUserProfileToFirestore()
    }

    fun updateEquippedFrame(frameId: String) {
        _userProfile.value = _userProfile.value.copy(equippedFrameId = frameId, avatarFrame = frameId)
        sharedPrefs?.edit()?.putString("user_equipped_frame_id", frameId)?.apply()
        saveUserProfileToStorage()
        syncUserProfileToFirestore()
    }

    fun updateEquippedAvatar(avatarId: String) {
        _userProfile.value = _userProfile.value.copy(equippedAvatarId = avatarId, avatarId = avatarId)
        sharedPrefs?.edit()?.putString("user_equipped_avatar_id", avatarId)?.apply()
        saveUserProfileToStorage()
        syncUserProfileToFirestore()
    }

    fun grantUserPremium(
        targetUserId: String,
        durationDays: Int,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val now = System.currentTimeMillis()
                val expiresAt = if (durationDays > 0) now + durationDays * 24 * 3600 * 1000L else 0L
                val premId = "HBK-PREM-${UUID.randomUUID().toString().take(4).uppercase()}"

                db.collection("users").document(targetUserId).set(
                    mapOf(
                        "isPremium" to true,
                        "premiumExpiresAt" to expiresAt,
                        "premiumActivatedAtEpochMs" to now,
                        "premiumId" to premId
                    ),
                    SetOptions.merge()
                ).await()

                logAdminAction("Выдача ХБ Premium", "Выдан Premium для $targetUserId на $durationDays дней")

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/$targetUserId", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка выдачи Premium") }
            }
        }
    }

    fun revokeUserPremium(
        targetUserId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("users").document(targetUserId).set(
                    mapOf(
                        "isPremium" to false,
                        "premiumExpiresAt" to 0L
                    ),
                    SetOptions.merge()
                ).await()

                logAdminAction("Отзыв ХБ Premium", "Отозван Premium для $targetUserId")

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/$targetUserId", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка отзыва Premium") }
            }
        }
    }

    fun extendUserPremium(
        targetUserId: String,
        additionalDays: Int,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val targetDoc = db.collection("users").document(targetUserId).get().await()
                val currentExpiry = (targetDoc.get("premiumExpiresAt") as? Number)?.toLong() ?: 0L
                val baseTime = if (currentExpiry > System.currentTimeMillis()) currentExpiry else System.currentTimeMillis()
                val newExpiry = baseTime + additionalDays * 24 * 3600 * 1000L

                db.collection("users").document(targetUserId).set(
                    mapOf(
                        "isPremium" to true,
                        "premiumExpiresAt" to newExpiry
                    ),
                    SetOptions.merge()
                ).await()

                logAdminAction("Продление ХБ Premium", "Продлён Premium для $targetUserId на $additionalDays дней")

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/$targetUserId", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка продления Premium") }
            }
        }
    }

    fun createGiftCertificateBatch(
        durationDays: Int,
        count: Int,
        onSuccess: (List<String>) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val createdCodes = mutableListOf<String>()
                val batch = db.batch()

                repeat(count.coerceIn(1, 20)) {
                    val code = "HBK-PREMIUM-" + UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
                    val certId = "cert_${UUID.randomUUID().toString().take(8)}"
                    val certRef = db.collection("gift_certificates").document(certId)
                    val certData = mapOf(
                        "id" to certId,
                        "code" to code,
                        "durationDays" to durationDays,
                        "isRedeemed" to false,
                        "createdAtEpochMs" to System.currentTimeMillis()
                    )
                    batch.set(certRef, certData)
                    createdCodes.add(code)
                }

                batch.commit().await()
                logAdminAction("Генерация сертификатов", "Создано $count сертификатов на $durationDays дней")

                withContext(Dispatchers.Main) { onSuccess(createdCodes) }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "gift_certificates", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка генерации сертификатов") }
            }
        }
    }




    fun updateUserBanner(bannerUri: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val context = appContext ?: run {
            _userProfile.value = _userProfile.value.copy(bannerUri = bannerUri)
            saveUserProfileToStorage()
            onSuccess()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val currentProfile = _userProfile.value
                val resolvedUid = (if (currentProfile.id.isNotBlank() && currentProfile.id != "local_user") currentProfile.id else null)
                    ?: (sharedPrefs?.getString("user_id", null)?.takeIf { it.isNotBlank() })
                    ?: (if (currentProfile.email.isNotBlank()) _usersList.value.find { it.email.equals(currentProfile.email, ignoreCase = true) }?.id else null)
                    ?: currentProfile.id

                val persistentUri = com.example.util.ImagePersistenceHelper.processAndPersistImageUri(
                    context = context,
                    uriString = bannerUri,
                    maxDimension = 900,
                    quality = 80,
                    userId = resolvedUid,
                    photoType = "banner"
                )
                withContext(Dispatchers.Main) {
                    _userProfile.value = _userProfile.value.copy(bannerUri = persistentUri)
                    saveUserProfileToStorage()
                    updateLocalUsersListMedia(resolvedUid, bannerUri = persistentUri)
                }
                sharedPrefs?.edit()?.putString("user_banner_uri", persistentUri)?.apply()
                if (resolvedUid.isNotBlank() && !persistentUri.startsWith("file://") && persistentUri.length < 950_000) {
                    try {
                        val db = FirestoreProvider.getDb(context)
                        db.collection("users").document(resolvedUid).set(mapOf("bannerUri" to persistentUri), SetOptions.merge()).await()
                        syncUserProfileToFirestore()
                    } catch (e: Exception) {
                        FirestoreErrorHandler.handle(OperationType.WRITE, "users/$resolvedUid", e, "HbkRepository")
                    }
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onError("Ошибка сохранения: ${e.message}") }
            }
        }
    }

    fun removeUserBanner(onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        _userProfile.value = _userProfile.value.copy(bannerUri = null, bannerPreset = "none")
        sharedPrefs?.edit()?.remove("user_banner_uri")?.putString("user_banner_preset", "none")?.apply()
        saveUserProfileToStorage()
        val context = appContext ?: run { onSuccess(); return }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val uid = FirestoreProvider.currentAuthUser(context)?.uid ?: _userProfile.value.id
                if (uid.isNotBlank()) {
                    db.collection("users").document(uid).set(mapOf("bannerUri" to "", "bannerPreset" to "none"), SetOptions.merge()).await()
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/banner", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError("Ошибка сохранения на сервере: ${e.message}") }
            }
        }
    }

    fun removeUserAvatar(onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        _userProfile.value = _userProfile.value.copy(avatarId = "")
        sharedPrefs?.edit()?.putString("user_avatar", "")?.apply()
        saveUserProfileToStorage()
        val context = appContext ?: run { onSuccess(); return }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val uid = FirestoreProvider.currentAuthUser(context)?.uid ?: _userProfile.value.id
                if (uid.isNotBlank()) {
                    db.collection("users").document(uid).set(mapOf("avatarId" to ""), SetOptions.merge()).await()
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "users/avatar", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError("Ошибка сохранения на сервере: ${e.message}") }
            }
        }
    }

    fun updateUserAvatar(avatarUri: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val context = appContext ?: run {
            _userProfile.value = _userProfile.value.copy(avatarId = avatarUri)
            saveUserProfileToStorage()
            onSuccess()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val currentProfile = _userProfile.value
                val resolvedUid = (if (currentProfile.id.isNotBlank() && currentProfile.id != "local_user") currentProfile.id else null)
                    ?: (sharedPrefs?.getString("user_id", null)?.takeIf { it.isNotBlank() })
                    ?: (if (currentProfile.email.isNotBlank()) _usersList.value.find { it.email.equals(currentProfile.email, ignoreCase = true) }?.id else null)
                    ?: currentProfile.id

                val persistentUri = com.example.util.ImagePersistenceHelper.processAndPersistImageUri(
                    context = context,
                    uriString = avatarUri,
                    maxDimension = 600,
                    quality = 80,
                    userId = resolvedUid,
                    photoType = "avatar"
                )
                withContext(Dispatchers.Main) {
                    _userProfile.value = _userProfile.value.copy(avatarId = persistentUri)
                    saveUserProfileToStorage()
                    updateLocalUsersListMedia(resolvedUid, avatarId = persistentUri)
                }
                sharedPrefs?.edit()?.putString("user_avatar", persistentUri)?.apply()
                if (resolvedUid.isNotBlank() && !persistentUri.startsWith("file://") && persistentUri.length < 950_000) {
                    try {
                        val db = FirestoreProvider.getDb(context)
                        db.collection("users").document(resolvedUid).set(mapOf("avatarId" to persistentUri), SetOptions.merge()).await()
                        syncUserProfileToFirestore()
                    } catch (e: Exception) {
                        FirestoreErrorHandler.handle(OperationType.WRITE, "users/$resolvedUid", e, "HbkRepository")
                    }
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onError("Ошибка сохранения: ${e.message}") }
            }
        }
    }

    private fun updateLocalUsersListMedia(
        resolvedUid: String,
        avatarId: String? = null,
        bannerUri: String? = null
    ) {
        val currentProfile = _userProfile.value
        val curList = _usersList.value
        val matchIdx = curList.indexOfFirst {
            it.id == resolvedUid ||
                (currentProfile.email.isNotBlank() && it.email.equals(currentProfile.email, ignoreCase = true))
        }
        if (matchIdx >= 0) {
            val existing = curList[matchIdx]
            val updated = existing.copy(
                avatarId = avatarId ?: existing.avatarId,
                bannerUri = bannerUri ?: existing.bannerUri
            )
            val newList = curList.toMutableList()
            newList[matchIdx] = updated
            _usersList.value = newList
            saveUsersToStorage()
        }
    }


    fun sendAdminNotification(
        title: String,
        message: String,
        category: NotificationCategory = NotificationCategory.ALL,
        targetGroup: String? = null,
        targetUserId: String? = null,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val user = _userProfile.value
        val notifId = "notif_${UUID.randomUUID().toString().take(8)}"
        val timeNow = "Сегодня, ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}"
        val createdAt = System.currentTimeMillis()
        val authorName = user.name.ifBlank { "Администрация" }

        val context = appContext ?: run {
            onError("Контекст приложения недоступен")
            return
        }

        HbkNotificationHelper.showSystemNotification(
            context = context,
            title = title,
            message = message,
            category = category,
            targetScreen = "notifications"
        )

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val data = mapOf(
                    "id" to notifId,
                    "title" to title,
                    "message" to message,
                    "category" to category.name,
                    "time" to timeNow,
                    "targetGroup" to (targetGroup ?: "ALL"),
                    "targetUserId" to (targetUserId ?: "ALL"),
                    "author" to authorName,
                    "iconType" to "bell",
                    "targetScreen" to "notifications",
                    "targetId" to (targetUserId ?: targetGroup),
                    "isRead" to false,
                    "createdAtEpochMs" to createdAt
                )
                db.collection("notifications").document(notifId).set(data).await()
                withContext(Dispatchers.Main) {
                    showInAppBanner(
                        title = "Уведомление отправлено!",
                        message = "Сообщение успешно доставлено.",
                        author = "Система",
                        isSuccessToast = true
                    )
                    onSuccess()
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "notifications/$notifId", e, "HbkRepository")
                withContext(Dispatchers.Main) {
                    onError("Ошибка отправки: ${e.message}")
                }
            }
        }
    }

    // Group Chats CRUD
    fun createGroupChat(
        name: String,
        description: String,
        avatarUrl: String = "",
        memberIds: List<String>,
        onSuccess: (GroupChat) -> Unit,
        onError: (String) -> Unit
    ) {
        val context = appContext ?: run {
            onError("Контекст приложения недоступен")
            return
        }
        val user = _userProfile.value
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid ?: user.id
        val groupId = "grp_${UUID.randomUUID().toString().take(8)}"
        val allMembers = (memberIds + authUid).distinct()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val persistentAvatar = if (avatarUrl.isNotBlank()) {
                    ImagePersistenceHelper.processAndPersistImageUri(context, avatarUrl, maxDimension = 400, quality = 80)
                } else ""

                val newGroup = GroupChat(
                    id = groupId,
                    name = name.trim().ifBlank { "Группа ХБ" },
                    description = description.trim(),
                    avatarUrl = persistentAvatar,
                    ownerId = authUid,
                    adminIds = listOf(authUid),
                    memberIds = allMembers,
                    createdAtEpochMs = System.currentTimeMillis(),
                    lastMessageText = "Группа создана",
                    lastMessageTimeEpochMs = System.currentTimeMillis(),
                    isPrivate = true
                )

                val db = FirestoreProvider.getDb(context)
                val groupData = mapOf(
                    "id" to groupId,
                    "name" to newGroup.name,
                    "description" to newGroup.description,
                    "avatarUrl" to newGroup.avatarUrl,
                    "ownerId" to newGroup.ownerId,
                    "adminIds" to newGroup.adminIds,
                    "memberIds" to newGroup.memberIds,
                    "createdAtEpochMs" to newGroup.createdAtEpochMs,
                    "lastMessageText" to newGroup.lastMessageText,
                    "lastMessageTimeEpochMs" to newGroup.lastMessageTimeEpochMs,
                    "isPrivate" to true,
                    "allowMemberMessages" to true,
                    "allowMemberMedia" to true
                )
                db.collection("group_chats").document(groupId).set(groupData).await()

                withContext(Dispatchers.Main) {
                    _groupChats.value = listOf(newGroup) + _groupChats.value.filterNot { it.id == groupId }
                    saveGroupChatsToStorage()
                    onSuccess(newGroup)
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "group_chats/$groupId", e, "HbkRepository")
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Ошибка сохранения группы на сервере")
                }
            }
        }
    }

    fun updateGroupChat(group: GroupChat, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        _groupChats.value = _groupChats.value.map { if (it.id == group.id) group else it }
        saveGroupChatsToStorage()
        val context = appContext ?: run { onSuccess(); return }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("group_chats").document(group.id).set(
                    mapOf(
                        "name" to group.name,
                        "description" to group.description,
                        "avatarUrl" to group.avatarUrl,
                        "ownerId" to group.ownerId,
                        "adminIds" to group.adminIds,
                        "memberIds" to group.memberIds,
                        "chatBackgroundUrl" to (group.chatBackgroundUrl ?: ""),
                        "pinnedMessageId" to (group.pinnedMessageId ?: ""),
                        "pinnedMessageText" to (group.pinnedMessageText ?: ""),
                        "allowMemberMessages" to group.allowMemberMessages,
                        "allowMemberMedia" to group.allowMemberMedia
                    ),
                    SetOptions.merge()
                ).await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "group_chats/${group.id}", e, "HbkRepository")
                withContext(Dispatchers.Main) { onError(e.localizedMessage ?: "Ошибка обновления группы") }
            }
        }
    }

    fun leaveGroupChat(groupId: String, onSuccess: () -> Unit = {}) {
        val user = _userProfile.value
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updatedMembers = group.memberIds - user.id
        val updatedAdmins = group.adminIds - user.id

        if (updatedMembers.isEmpty()) {
            deleteGroupChat(groupId, onSuccess)
            return
        }

        val updatedGroup = group.copy(
            memberIds = updatedMembers,
            adminIds = updatedAdmins,
            ownerId = if (group.ownerId == user.id) updatedMembers.first() else group.ownerId
        )
        updateGroupChat(updatedGroup, onSuccess)
    }

    fun deleteGroupChat(groupId: String, onSuccess: () -> Unit = {}) {
        _groupChats.value = _groupChats.value.filterNot { it.id == groupId }
        val context = appContext ?: run { onSuccess(); return }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("group_chats").document(groupId).delete().await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "group_chats/$groupId", e, "HbkRepository")
                withContext(Dispatchers.Main) { onSuccess() }
            }
        }
    }

    fun addGroupMembers(groupId: String, newMemberIds: List<String>, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updated = group.copy(memberIds = (group.memberIds + newMemberIds).distinct())
        updateGroupChat(updated, onSuccess)
    }

    fun removeGroupMember(groupId: String, memberId: String, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updated = group.copy(
            memberIds = group.memberIds - memberId,
            adminIds = group.adminIds - memberId
        )
        updateGroupChat(updated, onSuccess)
    }

    fun setGroupAdminRole(groupId: String, memberId: String, isAdmin: Boolean, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updatedAdmins = if (isAdmin) (group.adminIds + memberId).distinct() else group.adminIds - memberId
        val updated = group.copy(adminIds = updatedAdmins)
        updateGroupChat(updated, onSuccess)
    }

    fun transferGroupOwnership(groupId: String, newOwnerId: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onError("Группа не найдена"); return }
        val user = _userProfile.value
        if (group.ownerId != user.id && !user.isDeveloper) {
            onError("Только владелец группы может передать права")
            return
        }
        val updatedAdmins = (group.adminIds + newOwnerId + user.id).distinct()
        val updated = group.copy(ownerId = newOwnerId, adminIds = updatedAdmins)
        updateGroupChat(updated, onSuccess, onError)
    }

    fun pinGroupMessage(groupId: String, messageId: String, text: String, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updated = group.copy(pinnedMessageId = messageId, pinnedMessageText = text)
        updateGroupChat(updated, onSuccess)
    }

    fun unpinGroupMessage(groupId: String, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updated = group.copy(pinnedMessageId = null, pinnedMessageText = null)
        updateGroupChat(updated, onSuccess)
    }

    fun updateGroupBackground(groupId: String, bgUrl: String, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updated = group.copy(chatBackgroundUrl = bgUrl)
        updateGroupChat(updated, onSuccess)
    }

    fun updateGroupPermissions(groupId: String, allowMessages: Boolean, allowMedia: Boolean, onSuccess: () -> Unit = {}) {
        val group = _groupChats.value.find { it.id == groupId } ?: run { onSuccess(); return }
        val updated = group.copy(allowMemberMessages = allowMessages, allowMemberMedia = allowMedia)
        updateGroupChat(updated, onSuccess)
    }

    private fun saveGroupChatsToStorage() {
        val prefs = sharedPrefs ?: return
        val snapshot = _groupChats.value.toList()
        storageIoScope.launch {
            try {
                val jsonArray = JSONArray()
                for (group in snapshot) {
                    val obj = JSONObject().apply {
                        put("id", group.id)
                        put("name", group.name)
                        put("description", group.description)
                        put("avatarUrl", group.avatarUrl)
                        put("ownerId", group.ownerId)
                        put("adminIds", JSONArray(group.adminIds))
                        put("memberIds", JSONArray(group.memberIds))
                        put("createdAtEpochMs", group.createdAtEpochMs)
                        put("lastMessageText", group.lastMessageText)
                        put("lastMessageTimeEpochMs", group.lastMessageTimeEpochMs)
                        put("isPrivate", group.isPrivate)
                        group.chatBackgroundUrl?.let { put("chatBackgroundUrl", it) }
                        group.pinnedMessageId?.let { put("pinnedMessageId", it) }
                        group.pinnedMessageText?.let { put("pinnedMessageText", it) }
                        put("allowMemberMessages", group.allowMemberMessages)
                        put("allowMemberMedia", group.allowMemberMedia)
                    }
                    jsonArray.put(obj)
                }
                prefs.edit().putString("cached_group_chats", jsonArray.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    private fun loadGroupChatsFromStorage() {
        val prefs = sharedPrefs ?: return
        val raw = prefs.getString("cached_group_chats", null) ?: return
        try {
            val array = JSONArray(raw)
            val list = mutableListOf<GroupChat>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val adminArr = obj.optJSONArray("adminIds")
                val adminList = mutableListOf<String>()
                if (adminArr != null) {
                    for (j in 0 until adminArr.length()) adminList.add(adminArr.getString(j))
                }
                val memberArr = obj.optJSONArray("memberIds")
                val memberList = mutableListOf<String>()
                if (memberArr != null) {
                    for (j in 0 until memberArr.length()) memberList.add(memberArr.getString(j))
                }
                list.add(
                    GroupChat(
                        id = obj.getString("id"),
                        name = obj.optString("name", "Группа ХБ"),
                        description = obj.optString("description", ""),
                        avatarUrl = obj.optString("avatarUrl", ""),
                        ownerId = obj.optString("ownerId", ""),
                        adminIds = adminList,
                        memberIds = memberList,
                        createdAtEpochMs = obj.optLong("createdAtEpochMs", 0L),
                        lastMessageText = obj.optString("lastMessageText", ""),
                        lastMessageTimeEpochMs = obj.optLong("lastMessageTimeEpochMs", 0L),
                        isPrivate = obj.optBoolean("isPrivate", true),
                        chatBackgroundUrl = obj.optString("chatBackgroundUrl").takeIf { it.isNotBlank() } ?: "",
                        pinnedMessageId = obj.optString("pinnedMessageId").takeIf { it.isNotBlank() },
                        pinnedMessageText = obj.optString("pinnedMessageText").takeIf { it.isNotBlank() },
                        allowMemberMessages = obj.optBoolean("allowMemberMessages", true),
                        allowMemberMedia = obj.optBoolean("allowMemberMedia", true)
                    )
                )
            }
            if (list.isNotEmpty()) {
                _groupChats.value = list
            }
        } catch (_: Exception) {}
    }

    // User Base Reset Audit & Preparation
    data class UserBaseResetAuditReport(
        val totalUsersCount: Int = 0,
        val regularUsersCount: Int = 0,
        val protectedAccountsCount: Int = 0,
        val protectedDeveloperEmail: String = DEVELOPER_EMAIL,
        val protectedAdminEmails: List<String> = ADMIN_EMAILS.toList(),
        val backupJson: String = "",
        val timestampFormatted: String = "",
        val isReadyForConfirmation: Boolean = true
    )

    fun prepareUserBaseResetAudit(): UserBaseResetAuditReport {
        val users = _usersList.value
        val protectedUsers = users.filter { 
            it.email.equals(DEVELOPER_EMAIL, ignoreCase = true) || 
            it.email.equals(ADMIN_EMAIL_2, ignoreCase = true) ||
            it.userRole.isSuperAdmin ||
            it.role.contains("OWNER", ignoreCase = true) ||
            it.role.contains("Владелец", ignoreCase = true) ||
            it.role.contains("SUPER_ADMIN", ignoreCase = true) ||
            it.role.contains("Разработчик", ignoreCase = true)
        }
        val regularUsers = users.filterNot { 
            it.email.equals(DEVELOPER_EMAIL, ignoreCase = true) || 
            it.email.equals(ADMIN_EMAIL_2, ignoreCase = true) ||
            it.userRole.isSuperAdmin ||
            it.role.contains("OWNER", ignoreCase = true) ||
            it.role.contains("Владелец", ignoreCase = true) ||
            it.role.contains("SUPER_ADMIN", ignoreCase = true) ||
            it.role.contains("Разработчик", ignoreCase = true)
        }

        val backupArray = JSONArray()
        for (u in users) {
            val obj = JSONObject().apply {
                put("id", u.id)
                put("name", u.name)
                put("username", u.username)
                put("email", u.email)
                put("group", u.group)
                put("role", u.role)
                put("registeredAt", u.registeredAt)
            }
            backupArray.put(obj)
        }

        val now = (auditTimestampFormatter.get() ?: java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.getDefault())).format(java.util.Date())

        return UserBaseResetAuditReport(
            totalUsersCount = users.size,
            regularUsersCount = regularUsers.size,
            protectedAccountsCount = protectedUsers.size,
            backupJson = backupArray.toString(2),
            timestampFormatted = now,
            isReadyForConfirmation = true
        )
    }

    fun requestChatAccess(
        desiredUsername: String,
        fullName: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val user = _userProfile.value
        val context = appContext ?: run {
            onError("Контекст приложения недоступен")
            return
        }
        val cleanUsername = desiredUsername.trim().removePrefix("@")
        val cleanFullName = fullName.trim()

        if (cleanUsername.isBlank()) {
            onError("Введите желаемый @username")
            return
        }
        if (cleanFullName.isBlank()) {
            onError("Введите ваше имя и фамилию")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                val reqId = "req_${user.id}"
                val reqData = mapOf(
                    "id" to reqId,
                    "userId" to user.id,
                    "userName" to user.name.ifBlank { cleanFullName },
                    "desiredUsername" to cleanUsername,
                    "fullName" to cleanFullName,
                    "group" to user.group,
                    "avatarId" to user.avatarId,
                    "status" to "pending",
                    "requestedAtEpochMs" to System.currentTimeMillis()
                )
                db.collection("chat_access_requests").document(reqId).set(reqData).await()

                // Update local state
                withContext(Dispatchers.Main) {
                    _userProfile.value = _userProfile.value.copy(
                        chatAccessStatus = "pending"
                    )
                    saveUserProfileToStorage()
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Ошибка отправки заявки на доступ к чату")
                }
            }
        }
    }

    fun approveChatAccess(
        requestId: String,
        targetUserId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                db.collection("chat_access_requests").document(requestId).set(
                    mapOf("status" to "approved"),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()

                db.collection("users").document(targetUserId).set(
                    mapOf(
                        "chatAccessGranted" to true,
                        "chatAccessStatus" to "approved"
                    ),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()

                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Ошибка одобрения доступа")
                }
            }
        }
    }

    fun rejectChatAccess(
        requestId: String,
        targetUserId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                db.collection("chat_access_requests").document(requestId).set(
                    mapOf("status" to "rejected"),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()

                db.collection("users").document(targetUserId).set(
                    mapOf(
                        "chatAccessGranted" to false,
                        "chatAccessStatus" to "rejected"
                    ),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()

                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Ошибка отклонения заявки")
                }
            }
        }
    }

    fun confirmChatAuthorization(
        username: String,
        fullName: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cleanUser = username.trim().removePrefix("@")
        val cleanName = fullName.trim()
        if (cleanUser.isBlank()) {
            onError("Введите @username")
            return
        }
        if (cleanName.isBlank()) {
            onError("Введите имя и фамилию")
            return
        }

        _userProfile.value = _userProfile.value.copy(
            username = cleanUser,
            name = cleanName,
            chatAccessGranted = true,
            chatAccessStatus = "approved"
        )
        saveUserProfileToStorage()
        syncUserProfileToFirestore()
        onSuccess()
    }

    fun createSupportTicket(
        category: String,
        subject: String,
        description: String,
        screenshotUri: String? = null,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        if (subject.isBlank()) {
            onError("Укажите тему обращения")
            return
        }
        if (description.isBlank()) {
            onError("Заполните описание обращения")
            return
        }

        val ticketId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        CoroutineScope(Dispatchers.IO).launch {
            val processedScreenshot = if (!screenshotUri.isNullOrBlank() && appContext != null) {
                try {
                    com.example.util.ImagePersistenceHelper.processAndPersistImageUri(appContext!!, screenshotUri, maxDimension = 600, quality = 70)
                } catch (_: Exception) {
                    screenshotUri
                }
            } else ""

            val effectiveUid = FirebaseAuth.getInstance().currentUser?.uid?.takeIf { it.isNotBlank() } ?: cur.id
            val ticket = SupportTicket(
                id = ticketId,
                userId = effectiveUid,
                userName = cur.name.ifBlank { "Студент" },
                userEmail = cur.email,
                userGroup = cur.group,
                category = category,
                subject = subject,
                description = description,
                screenshotUrl = processedScreenshot,
                status = "Новое",
                createdAtEpochMs = now
            )

            try {
                appContext?.let { ctx ->
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance(ctx.getString(R.string.firestore_database_id))
                    val data = mapOf(
                        "id" to ticket.id,
                        "userId" to ticket.userId,
                        "userName" to ticket.userName,
                        "userEmail" to ticket.userEmail,
                        "userGroup" to ticket.userGroup,
                        "category" to ticket.category,
                        "subject" to ticket.subject,
                        "description" to ticket.description,
                        "screenshotUrl" to ticket.screenshotUrl,
                        "status" to ticket.status,
                        "createdAtEpochMs" to ticket.createdAtEpochMs,
                        "replyText" to ""
                    )
                    db.collection("support_tickets").document(ticketId).set(data).await()
                }
                withContext(Dispatchers.Main) {
                    _supportTickets.value = listOf(ticket) + _supportTickets.value
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Ошибка отправки обращения")
                }
            }
        }
    }

    fun updateSupportTicketStatus(
        ticketId: String,
        newStatus: String,
        replyText: String = "",
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        val existing = _supportTickets.value.find { it.id == ticketId }
        val isQaTicket = existing?.category?.startsWith("QA", ignoreCase = true) == true
        val hasAccess = cur.isAdmin ||
            cur.isDeveloper ||
            cur.userRole.canViewReports ||
            (isQaTicket && cur.userRole.canUseQaTools)
        if (!hasAccess) {
            onError("Доступ запрещен")
            return
        }

        val previousTickets = _supportTickets.value
        _supportTickets.value = previousTickets.map {
            if (it.id == ticketId) {
                it.copy(
                    status = newStatus,
                    replyText = if (replyText.isNotBlank()) replyText else it.replyText
                )
            } else it
        }

        val context = appContext
        onSuccess()
        if (context != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                    val updates = mutableMapOf<String, Any>("status" to newStatus)
                    if (replyText.isNotBlank()) {
                        updates["replyText"] = replyText
                    }
                    db.collection("support_tickets").document(ticketId).update(updates).await()
                } catch (e: Exception) {
                    android.util.Log.w("HbkRepository", "updateSupportTicketStatus Firestore sync failed (offline/test): ${e.message}")
                }
            }
        }
    }

    fun submitQaBugReport(
        priority: String,
        section: String,
        title: String,
        steps: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cur = _userProfile.value
        if (!cur.userRole.canUseQaTools && !cur.isDeveloper && !cur.isAdmin) {
            onError("Требуются права тестировщика или администратора")
            return
        }
        val cleanTitle = title.trim()
        val cleanSteps = steps.trim()
        if (cleanTitle.isBlank()) {
            onError("Укажите краткий заголовок бага")
            return
        }
        if (cleanSteps.length < 5) {
            onError("Опишите шаги воспроизведения (от 5 символов)")
            return
        }

        val now = System.currentTimeMillis()
        val reportId = "qa_${now}_${java.util.UUID.randomUUID().toString().take(6)}"
        val authUid = FirebaseAuth.getInstance().currentUser?.uid ?: cur.id
        val reportTicket = SupportTicket(
            id = reportId,
            userId = authUid,
            userName = cur.name.ifBlank { "Тестировщик" },
            userEmail = cur.email,
            userGroup = cur.group,
            category = "QA Баг-репорт • $priority",
            subject = "[$section] $cleanTitle",
            description = cleanSteps,
            status = "Новое",
            createdAtEpochMs = now
        )

        val previousTickets = _supportTickets.value
        _supportTickets.value = listOf(reportTicket) + previousTickets.filterNot { it.id == reportId }
        logAdminAction("QA Баг-репорт", "[$priority • $section] $cleanTitle")

        val context = appContext
        onSuccess()
        if (context != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                    val data = mapOf(
                        "id" to reportTicket.id,
                        "userId" to reportTicket.userId,
                        "userName" to reportTicket.userName,
                        "userEmail" to reportTicket.userEmail,
                        "userGroup" to reportTicket.userGroup,
                        "category" to reportTicket.category,
                        "subject" to reportTicket.subject,
                        "description" to reportTicket.description,
                        "screenshotUrl" to "",
                        "status" to reportTicket.status,
                        "createdAtEpochMs" to reportTicket.createdAtEpochMs,
                        "replyText" to ""
                    )
                    db.collection("support_tickets").document(reportId).set(data).await()
                } catch (e: Exception) {
                    android.util.Log.w("HbkRepository", "submitQaBugReport Firestore sync failed (offline/test): ${e.message}")
                }
            }
        }
    }

    fun triggerQaScheduleAndWidgetRefresh(context: Context) {
        val cur = _userProfile.value
        if (!cur.userRole.canUseQaTools && !cur.isDeveloper && !cur.isAdmin) return
        recalculateSchedules()
        runCatching {
            com.example.widget.WidgetUpdateCoordinator.refreshAllWidgets(context.applicationContext)
        }
        logAdminAction("QA Диагностика", "Принудительный пересчёт расписания и обновление виджетов")
    }

    fun getDevicePassCapabilities(context: Context): com.example.data.pass.DevicePassCapabilities =
        com.example.data.pass.DevicePassCapabilities.inspect(context)

    fun getTurnstilePassProvider(): com.example.data.pass.TurnstilePassProvider =
        com.example.data.pass.UnconnectedCollegeTurnstileProvider

    fun linkScannedNfcPass(
        scannedTag: com.example.data.pass.ScannedNfcPassTag,
        cardDesign: PassCardDesign = _selectedPassCardDesign.value,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: run {
            onError("Контекст приложения не инициализирован")
            return
        }
        val authUser = FirestoreProvider.currentAuthUser(context) ?: run {
            onError("Войдите в аккаунт Google, чтобы сохранить пропуск")
            return
        }
        val existing = _studentPass.value
        val existingStatus = existing?.resolvedStatusForDisplay()
        if (existingStatus == StudentPassStatus.REVOKED) {
            onError("Ваш пропуск отозван администрацией колледжа. Обратитесь в деканат.")
            return
        }
        if (existingStatus == StudentPassStatus.ACTIVE) {
            onError("У вас уже активен подключённый пропуск СКУД.")
            return
        }

        val cur = _userProfile.value
        val fullName = listOf(cur.firstName.trim(), cur.lastName.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { cur.name.trim().ifBlank { authUser.displayName?.trim().orEmpty() } }
            .ifBlank { "Студент ХБ Калинковичи" }
        val now = System.currentTimeMillis()
        val authUid = authUser.uid
        val previousUidKey = existing?.cardUidKey?.trim().orEmpty()

        val newRecord = StudentPassRecord(
            userId = authUid,
            fullName = fullName.take(140),
            groupName = cur.group.ifBlank { "Группа 9" }.take(64),
            collegeName = OFFICIAL_COLLEGE_NAME,
            officialPassNumber = existing?.officialPassNumber.orEmpty(),
            cardUid = scannedTag.cardUidDisplay.take(64),
            cardUidKey = scannedTag.cardUidKey.take(64),
            cardTech = scannedTag.techLabel.take(120),
            cardDesignId = cardDesign.code,
            status = StudentPassStatus.SCANNED_NFC_CARD.code,
            preferredChannel = PassIntegrationChannel.COLLEGE_SYSTEM.code,
            providerId = UNCONNECTED_TURNSTILE_PROVIDER_ID,
            turnstileIntegrationReady = false,
            credentialRefId = "",
            requestNote = "",
            reviewComment = existing?.reviewComment.orEmpty(),
            reviewedByUid = existing?.reviewedByUid.orEmpty(),
            reviewedByName = existing?.reviewedByName.orEmpty(),
            requestedAtEpochMs = existing?.requestedAtEpochMs?.takeIf { it > 0L } ?: now,
            reviewedAtEpochMs = existing?.reviewedAtEpochMs ?: 0L,
            updatedAtEpochMs = now
        )

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val passRef = db.collection("student_passes").document(authUid)
                val newClaimRef = db.collection("student_pass_claims").document(scannedTag.cardUidKey)
                val oldClaimRef = if (previousUidKey.isNotBlank() && previousUidKey != scannedTag.cardUidKey) {
                    db.collection("student_pass_claims").document(previousUidKey)
                } else null

                db.runTransaction { tx ->
                    val claimSnap = tx.get(newClaimRef)
                    if (claimSnap.exists()) {
                        val owner = claimSnap.getString("ownerUid").orEmpty()
                        if (owner.isNotBlank() && owner != authUid) {
                            throw IllegalStateException("Эта физическая карта уже привязана к другому аккаунту. Чужой пропуск привязать нельзя.")
                        }
                    }
                    if (oldClaimRef != null) {
                        val oldSnap = tx.get(oldClaimRef)
                        if (oldSnap.exists() && oldSnap.getString("ownerUid") == authUid) {
                            tx.delete(oldClaimRef)
                        }
                    }
                    tx.set(
                        newClaimRef,
                        mapOf(
                            "cardUidKey" to scannedTag.cardUidKey,
                            "ownerUid" to authUid,
                            "updatedAtEpochMs" to now
                        )
                    )
                    tx.set(passRef, newRecord.toFirestoreMap())
                    null
                }.await()

                sharedPrefs?.edit()?.putString("student_pass_design_$authUid", cardDesign.code)?.apply()
                cacheStudentPassSnapshot(newRecord)
                withContext(Dispatchers.Main) {
                    _selectedPassCardDesign.value = cardDesign
                    _studentPass.value = newRecord
                    notifyWidgetsChanged()
                    onSuccess()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("HbkRepository", "linkScannedNfcPass failed: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onError(e.message?.takeIf { it.isNotBlank() } ?: "Не удалось сохранить считанный пропуск")
                }
            }
        }
    }

    fun updateStudentPassCardDesign(
        design: PassCardDesign,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        _selectedPassCardDesign.value = design
        val context = appContext
        val authUser = context?.let { FirestoreProvider.currentAuthUser(it) }
        val authUid = authUser?.uid ?: _userProfile.value.id
        if (authUid.isNotBlank()) {
            sharedPrefs?.edit()?.putString("student_pass_design_$authUid", design.code)?.apply()
        }

        val current = _studentPass.value
        if (current == null || authUser == null || context == null) {
            onSuccess()
            return
        }
        val currentStatus = current.resolvedStatusForDisplay()
        if (currentStatus == StudentPassStatus.REVOKED) {
            onError("Изменение дизайна недоступно для отозванного пропуска")
            return
        }

        val now = System.currentTimeMillis()
        val previous = current
        _studentPass.value = current.copy(cardDesignId = design.code, updatedAtEpochMs = now)
        cacheStudentPassSnapshot(_studentPass.value)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("student_passes").document(authUser.uid)
                    .update(
                        mapOf(
                            "cardDesignId" to design.code,
                            "updatedAtEpochMs" to now
                        )
                    )
                    .await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("HbkRepository", "updateStudentPassCardDesign failed: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    _studentPass.value = previous
                    cacheStudentPassSnapshot(previous)
                    onError(e.localizedMessage ?: "Не удалось сохранить дизайн карты")
                }
            }
        }
    }

    fun submitStudentPassRequest(
        preferredChannel: PassIntegrationChannel,
        requestNote: String = "",
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: run {
            onError("Контекст приложения не инициализирован")
            return
        }
        val authUser = FirestoreProvider.currentAuthUser(context) ?: run {
            onError("Войдите в аккаунт Google, чтобы привязать пропуск")
            return
        }
        val existingStatus = _studentPass.value?.resolvedStatusForDisplay()
        if (existingStatus == StudentPassStatus.REVOKED) {
            onError("Ваш цифровой пропуск был отозван администрацией колледжа. Обратитесь в деканат.")
            return
        }
        if (existingStatus == StudentPassStatus.VERIFIED_AWAITING_INTEGRATION || existingStatus == StudentPassStatus.ACTIVE) {
            onError("Ваш пропуск уже подтверждён и привязан к аккаунту.")
            return
        }

        val cur = _userProfile.value
        val fullName = listOf(cur.firstName.trim(), cur.lastName.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { cur.name.trim().ifBlank { authUser.displayName?.trim().orEmpty() } }
            .ifBlank { "Студент ХБ Калинковичи" }
        val now = System.currentTimeMillis()
        val previous = _studentPass.value
        val newRecord = StudentPassRecord(
            userId = authUser.uid,
            fullName = fullName.take(140),
            groupName = cur.group.ifBlank { "Группа 9" }.take(64),
            collegeName = OFFICIAL_COLLEGE_NAME,
            officialPassNumber = previous?.officialPassNumber.orEmpty(),
            cardUid = previous?.cardUid.orEmpty(),
            cardUidKey = previous?.cardUidKey.orEmpty(),
            cardTech = previous?.cardTech.orEmpty(),
            cardDesignId = _selectedPassCardDesign.value.code,
            status = StudentPassStatus.PENDING_VERIFICATION.code,
            preferredChannel = preferredChannel.code,
            providerId = UNCONNECTED_TURNSTILE_PROVIDER_ID,
            turnstileIntegrationReady = false,
            credentialRefId = "",
            requestNote = requestNote.trim().take(400),
            reviewComment = previous?.reviewComment.orEmpty(),
            reviewedByUid = previous?.reviewedByUid.orEmpty(),
            reviewedByName = previous?.reviewedByName.orEmpty(),
            requestedAtEpochMs = previous?.requestedAtEpochMs?.takeIf { it > 0L } ?: now,
            reviewedAtEpochMs = previous?.reviewedAtEpochMs ?: 0L,
            updatedAtEpochMs = now
        )

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("student_passes").document(authUser.uid)
                    .set(newRecord.toFirestoreMap())
                    .await()
                withContext(Dispatchers.Main) {
                    _studentPass.value = newRecord
                    onSuccess()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("HbkRepository", "submitStudentPassRequest failed: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Не удалось отправить заявку на цифровой пропуск")
                }
            }
        }
    }

    fun cancelStudentPassRequest(
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val context = appContext ?: return
        val authUser = FirestoreProvider.currentAuthUser(context) ?: run {
            onError("Войдите в аккаунт Google")
            return
        }
        val current = _studentPass.value
        val currentStatus = current?.resolvedStatusForDisplay() ?: StudentPassStatus.NOT_LINKED
        if (currentStatus == StudentPassStatus.REVOKED) {
            onError("Нельзя удалить отозванный пропуск")
            return
        }

        val uidKey = current?.cardUidKey?.trim().orEmpty()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val batch = db.batch()
                batch.delete(db.collection("student_passes").document(authUser.uid))
                if (uidKey.isNotBlank()) {
                    batch.delete(db.collection("student_pass_claims").document(uidKey))
                }
                batch.commit().await()
                withContext(Dispatchers.Main) {
                    _studentPass.value = null
                    cacheStudentPassSnapshot(null)
                    notifyWidgetsChanged()
                    onSuccess()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("HbkRepository", "cancelStudentPassRequest failed: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onError(e.localizedMessage ?: "Не удалось удалить пропуск")
                }
            }
        }
    }

    suspend fun uploadAndSetRadioSong(
        context: Context,
        uri: Uri,
        title: String,
        artist: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val audioUrl = com.example.util.FirebaseStorageManager.uploadRadioTrack(context, uri)
            val currentUid = auth.currentUser?.uid.orEmpty()
            val now = System.currentTimeMillis()
            val songData = mapOf(
                "title" to title.trim().ifBlank { "Радио ХБ" },
                "artist" to artist.trim().ifBlank { "ХБ Калинковичи" },
                "audioUrl" to audioUrl,
                "updatedAtEpochMs" to now
            )
            firestore.collection("app_config").document("radio").set(
                mapOf(
                    "song" to songData,
                    "updatedByUid" to currentUid,
                    "updatedAtEpochMs" to now
                ),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
            logAdminAction("Радио", "Обновлен трек: $title — $artist")
        }
    }

    suspend fun stopRadio(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val currentUid = auth.currentUser?.uid.orEmpty()
            val now = System.currentTimeMillis()
            firestore.collection("app_config").document("radio").set(
                mapOf(
                    "song" to null,
                    "updatedByUid" to currentUid,
                    "updatedAtEpochMs" to now
                ),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
            logAdminAction("Радио", "Радио остановлено")
        }
    }
}

