package com.example.data.model

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.HbkTheme

enum class LessonStatus(val label: String) {
    ONGOING("Идёт урок"),
    NEXT("Следующий"),
    UPCOMING("Скоро"),
    BREAK("Перемена"),
    FREE("Свободный урок");

    val color: Color
        @Composable get() = when (this) {
            ONGOING -> HbkTheme.colors.accentPrimary
            NEXT -> HbkTheme.colors.accentSecondary
            UPCOMING -> HbkTheme.colors.accentSecondary
            BREAK -> HbkTheme.colors.accentPrimary
            FREE -> HbkTheme.colors.accentSecondary
        }
}

enum class DayOfWeekEnum(val shortName: String, val fullName: String) {
    MON("Пн", "Понедельник"),
    TUE("Вт", "Вторник"),
    WED("Ср", "Среда"),
    THU("Чт", "Четверг"),
    FRI("Пт", "Пятница");

    fun getDynamicTitle(): String {
        return try {
            val today = java.time.LocalDate.now()
            val currentDow = today.dayOfWeek.value // 1..7 (1=Mon)
            val targetDow = ordinal + 1
            val daysDiff = (targetDow - currentDow).toLong()
            val targetDate = today.plusDays(daysDiff)
            "$fullName, ${targetDate.format(DYNAMIC_TITLE_FORMATTER)}"
        } catch (e: Exception) {
            "$fullName"
        }
    }

    companion object {
        private val DYNAMIC_TITLE_FORMATTER = java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale("ru"))
    }
}

@Immutable
data class Lesson(
    val number: Int,
    val timeStart: String,
    val timeEnd: String,
    val subject: String,
    val room: String,
    val teacher: String = "",
    val status: LessonStatus = LessonStatus.UPCOMING,
    val note: String? = null
) {
    val isNoLesson: Boolean
        get() = subject.isBlank() || subject.trim() == "—" || subject.trim().equals("Отмена", ignoreCase = true) || subject.trim().equals("Нет урока", ignoreCase = true) || subject.trim().equals("Урока нет", ignoreCase = true)
}

@Immutable
data class CollegeGroup(
    val id: String,
    val name: String,
    val lessonCount: Int = 8,
    val finishTime: String = "16:10",
    val isCurrent: Boolean = false,
    val isUnderDevelopment: Boolean = false,
    val course: Int = 2
)

enum class SubstitutionType(val title: String) {
    SUBSTITUTION("Замена"),
    CANCELLATION("Отмена"),
    ADDED("Добавлен урок");

    val badgeColor: Color
        @Composable get() = when (this) {
            SUBSTITUTION -> HbkTheme.colors.accentPrimary
            CANCELLATION -> Color(0xFFFF5252)
            ADDED -> HbkTheme.colors.accentSecondary
        }
}

@Immutable
data class Substitution(
    val id: String,
    val type: SubstitutionType,
    val title: String,
    val time: String,
    val room: String,
    val date: String = "",
    val isToday: Boolean = true,
    val group: String = "Группа 9",
    val day: DayOfWeekEnum = DayOfWeekEnum.MON,
    val lessonNumbersText: String = "1",
    val lessonNumbers: List<Int> = listOf(1),
    val replacementSubject: String = "",
    val teacher: String = "",
    val activeDateEpochDay: Long = 0L
) {
    val isExpired: Boolean
        get() = activeDateEpochDay > 0L && activeDateEpochDay < java.time.LocalDate.now().toEpochDay()
}

enum class NotificationCategory(val label: String) {
    ALL("Все"),
    IMPORTANT("Важные"),
    SYSTEM("Система"),
    NEWS("Новости"),
    SCHEDULE("Расписание"),
    SUBSTITUTIONS("Замены"),
    POLLS("Опросы"),
    CHATS("Чаты");

    val title: String get() = label
}

@Immutable
data class AppNotification(
    val id: String,
    val category: NotificationCategory,
    val title: String,
    val message: String,
    val time: String,
    val isRead: Boolean = false,
    val iconType: String = "bell",
    val mediaUri: String? = null,
    val author: String = "Администрация",
    val targetScreen: String? = null,
    val targetId: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

enum class GroupMemberRole(val title: String) {
    OWNER("Владелец"),
    ADMIN("Администратор"),
    MEMBER("Участник")
}

@Immutable
data class GroupChat(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val avatarUrl: String = "",
    val ownerId: String = "",
    val adminIds: List<String> = emptyList(),
    val memberIds: List<String> = emptyList(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastMessageText: String = "",
    val lastMessageTimeEpochMs: Long = 0L,
    val isPrivate: Boolean = true,
    val chatBackgroundUrl: String = "",
    val pinnedMessageId: String? = null,
    val pinnedMessageText: String? = null,
    val allowMemberMessages: Boolean = true,
    val allowMemberMedia: Boolean = true
) {
    fun getRoleFor(userId: String): GroupMemberRole {
        return when {
            userId == ownerId -> GroupMemberRole.OWNER
            adminIds.contains(userId) -> GroupMemberRole.ADMIN
            else -> GroupMemberRole.MEMBER
        }
    }

    fun canManageMembers(userId: String): Boolean {
        return userId == ownerId || adminIds.contains(userId)
    }

    fun canEditGroup(userId: String): Boolean {
        return userId == ownerId || adminIds.contains(userId)
    }

    fun canDeleteGroup(userId: String): Boolean {
        return userId == ownerId
    }
}

@Immutable
data class UserNotificationSettings(
    val pushEnabled: Boolean = true,
    val newsEnabled: Boolean = true,
    val scheduleEnabled: Boolean = true,
    val substitutionsEnabled: Boolean = true,
    val pollsEnabled: Boolean = true,
    val systemEnabled: Boolean = true,
    val premiumEnabled: Boolean = true,
    val chatEventsEnabled: Boolean = true
)

@Immutable
data class UserTag(
    val id: String,
    val name: String,
    val colorHex: String = "#CCFF00",
    val description: String = "",
    val privileges: List<String> = emptyList(),
    val isActive: Boolean = true
)

data class TypingStatus(
    val userId: String = "",
    val userName: String = "",
    val recipientId: String = "",
    val timestampEpochMs: Long = System.currentTimeMillis()
) {
    val isRecentlyActive: Boolean
        get() = (System.currentTimeMillis() - timestampEpochMs) < 6000L
}

@Immutable
data class ChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val senderId: String = "",
    val senderName: String = "",
    val senderAvatar: String = "",
    val senderGroup: String = "",
    val recipientId: String = "",
    val text: String = "",
    val mediaUri: String? = null,
    val mediaType: String? = null, // "image", "gif", "voice", "video"
    val voiceDurationSeconds: Int? = null,
    val is24hEphemeral: Boolean = false,
    val expiresAtEpochMs: Long? = null,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val isDelivered: Boolean = true,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null,
    val reactions: Map<String, List<String>> = emptyMap()
) {
    val isExpired: Boolean
        get() = is24hEphemeral && expiresAtEpochMs != null && System.currentTimeMillis() > expiresAtEpochMs
}

@Immutable
data class BlockHistoryItem(
    val reason: String = "",
    val duration: String = "",
    val date: String = "",
    val admin: String = ""
)

@Immutable
data class ProfileMusic(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val artist: String = "",
    val audioUrl: String = "",
    val coverUrl: String = "",
    val durationSeconds: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Immutable
data class UserUsageStats(
    val appVisits: Int = 1,
    val activeDays: Int = 1,
    val viewedNews: Int = 0,
    val registrationDate: String = "22.10.2026",
    val lastActiveEpochMs: Long = System.currentTimeMillis()
)

@Immutable
data class UserReport(
    val id: String = java.util.UUID.randomUUID().toString(),
    val authorId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val targetUserId: String = "",
    val targetUserName: String = "",
    val targetUserUsername: String = "",
    val reason: String = "",
    val evidenceDetails: String = "",
    val status: String = "pending", // "pending", "resolved", "dismissed"
    val adminDecision: String? = null,
    val timestampEpochMs: Long = System.currentTimeMillis()
)

enum class UserRole(
    val code: String,
    val title: String,
    val level: Int,
    val capabilitiesSummary: String
) {
    OWNER(
        code = "OWNER",
        title = "Владелец",
        level = 5,
        capabilitiesSummary = "Владелец и разработчик: полный доступ ко всем разделам, ролям, техперерыву, базе пользователей и журналу."
    ),
    SUPER_ADMIN(
        code = "SUPER_ADMIN",
        title = "Главный администратор",
        level = 4,
        capabilitiesSummary = "Назначение администраторов и модераторов, техперерыв, управление пользователями (кроме Владельца), рассылка, новости и расписание."
    ),
    ADMIN(
        code = "ADMIN",
        title = "Администратор",
        level = 3,
        capabilitiesSummary = "Управление пользователями и блокировками, назначение модераторов, жалобы, новости, рассылка, техперерыв, расписание и замены."
    ),
    MODERATOR(
        code = "MODERATOR",
        title = "Модератор",
        level = 2,
        capabilitiesSummary = "Модерация жалоб и тикетов, блокировка нарушителей (кроме админов), сброс аватара/баннера, публикация новостей и замен."
    ),
    JUNIOR_MODERATOR(
        code = "JUNIOR_MODERATOR",
        title = "Младший модератор",
        level = 1,
        capabilitiesSummary = "Управление заменами уроков, просмотр расписания и отклонение спам-жалоб без блокировки."
    ),
    TESTER(
        code = "TESTER",
        title = "Тестировщик",
        level = 1,
        capabilitiesSummary = "QA-инструменты в админ-панели, баг-репорты, диагностика и доступ к закрытым разделам."
    ),
    USER(
        code = "USER",
        title = "Пользователь",
        level = 0,
        capabilitiesSummary = "Стандартные права студента колледжа."
    );

    val isOwner: Boolean get() = this == OWNER
    val isSuperAdmin: Boolean get() = level >= SUPER_ADMIN.level
    val isAdmin: Boolean get() = level >= ADMIN.level
    val isModerator: Boolean get() = level >= MODERATOR.level
    val isJuniorModerator: Boolean get() = this == JUNIOR_MODERATOR
    val isTester: Boolean get() = this == TESTER || level >= ADMIN.level || isOwner
    val hasAdminPanelAccess: Boolean get() = this != TESTER && level >= JUNIOR_MODERATOR.level
    val canUseQaTools: Boolean get() = this == TESTER || level >= ADMIN.level
    val canAccessAdminPanel: Boolean get() = hasAdminPanelAccess || this == TESTER
    val hasAdminCheckmark: Boolean get() = level >= ADMIN.level

    val canManageMaintenance: Boolean get() = this == OWNER
    val canManageRoles: Boolean get() = level >= ADMIN.level
    val canManageUsers: Boolean get() = level >= MODERATOR.level
    val canBanUsers: Boolean get() = level >= MODERATOR.level
    val canDeleteUsers: Boolean get() = level >= ADMIN.level
    val canEditUserDetails: Boolean get() = level >= ADMIN.level
    val canPublishNews: Boolean get() = level >= MODERATOR.level
    val canSendBroadcast: Boolean get() = level >= ADMIN.level
    val canManageSchedule: Boolean get() = this == OWNER
    val canManageGroups: Boolean get() = level >= ADMIN.level
    val canManageSubstitutions: Boolean get() = level >= JUNIOR_MODERATOR.level
    val canViewReports: Boolean get() = level >= JUNIOR_MODERATOR.level
    val canResolveReportsWithBan: Boolean get() = level >= MODERATOR.level
    val canViewAuditLogs: Boolean get() = level >= ADMIN.level

    fun canModifyTarget(targetRole: UserRole): Boolean {
        if (this == OWNER) return targetRole != OWNER
        return this.level > targetRole.level && this.level >= MODERATOR.level
    }

    fun canAssignRole(targetCurrentRole: UserRole, newRole: UserRole, isSelf: Boolean = false): Boolean {
        if (!canManageRoles || isSelf) return false
        if (this == OWNER) return targetCurrentRole != OWNER
        return this.level > targetCurrentRole.level && this.level > newRole.level
    }

    companion object {
        fun fromString(value: String): UserRole {
            val v = value.trim().uppercase()
            return when {
                v == "OWNER" || v.contains("ВЛАДЕЛЕЦ") || v.contains("СОЗДАТЕЛЬ") -> OWNER
                v == "SUPER_ADMIN" || v.contains("ГЛАВНЫЙ АДМИНИСТРАТОР") || v.contains("РАЗРАБОТЧИК") -> SUPER_ADMIN
                v == "ADMIN" || v.contains("АДМИНИСТРАТОР") || v.contains("АДМИН") -> ADMIN
                v == "JUNIOR_MODERATOR" || v.contains("МЛАДШИЙ МОДЕРАТОР") || v.contains("JUNIOR") -> JUNIOR_MODERATOR
                v == "TESTER" || v == "QA" || v.contains("ТЕСТИРОВЩИК") -> TESTER
                v == "MODERATOR" || v.contains("МОДЕРАТОР") -> MODERATOR
                else -> USER
            }
        }
    }
}

@Immutable
data class UserProfile(
    val id: String = "local_user",
    val username: String = "",
    val name: String = "",
    val group: String = "Группа 9",
    val telegram: String = "",
    val steam: String = "",
    val vk: String = "",
    val tiktok: String = "",
    val email: String = "",
    val role: String = "Гость",
    val isAdmin: Boolean = false,
    val isDeveloper: Boolean = false,
    val isAuthenticated: Boolean = false,
    val avatarId: String = "",
    val isBlocked: Boolean = false,
    val blockReason: String? = null,
    val blockExpiresAt: String? = null,
    val blockExpiresEpochMs: Long? = null,
    val bannerUri: String? = null,
    val bannerPreset: String = "none",
    val bannerAppearEffect: String = "none",
    val isLiveBanner: Boolean = true,
    val isLiveAvatar: Boolean = true,
    val avatarEffect: String = "none",
    val avatarAppearEffect: String = "none",
    val avatarFrame: String = "none",
    val avatarShape: String = "circle",
    val profileEffect: String = "none",
    val profileBorderEffect: String = "none",
    val aboutGlowEffect: String = "none",
    val isProfileEffectEnabled: Boolean = true,
    val isAvatarEffectEnabled: Boolean = true,
    val effectIntensity: Float = 1.0f,
    val description: String = "",
    val statusText: String = "В сети",
    val tags: List<String> = emptyList(),
    val confirmationStatus: String = "CONFIRMED",
    val registeredAt: String = "22.10.2026",
    val lastActiveEpochMs: Long = 0L,
    val friendsList: List<String> = emptyList(),
    val blackList: List<String> = emptyList(),
    val isDeleted: Boolean = false,
    val isProfileCompleted: Boolean = true,
    val firstName: String = "",
    val lastName: String = "",
    val isPremium: Boolean = false,
    val premiumExpiresAt: Long = 0L,
    val profileViewsCount: Int = 0,
    val userStats: UserUsageStats = UserUsageStats(),
    val isStatsPublic: Boolean = true,
    val profileBadge: String = "none",
    val profileBackground: String = "none",
    val profileMusic: ProfileMusic? = null,
    val activeEffects: List<String> = emptyList(),
    val isPowerSaveMode: Boolean = false,
    val selectedTheme: String = "black_chrome",
    val premiumId: String = "",
    val premiumActivatedAtEpochMs: Long = 0L,
    val showcaseItems: List<String> = emptyList(),
    val chatAccessGranted: Boolean = false,
    val chatAccessStatus: String = "none", // "none", "pending", "approved", "rejected"
    val pointsBalance: Int = 12850,
    val lastDailyBonusEpochMs: Long = 0L,
    val equippedCarId: String = "car_bmw_m5",
    val equippedFrameId: String = "frame_neon_purple",
    val equippedAvatarId: String = "",
    val dropAchievements: List<String> = listOf("Первый кейс", "Коллекционер", "Топ-автомобиль"),
    val isOnline: Boolean? = null,
    val profileCheckmark: String = "none",
    val unlockedRewards: List<String> = emptyList()
) {
    val avatarUrl: String?
        get() = if (avatarId.isNotBlank() && avatarId != "default_user" && avatarId != "none") avatarId else null
    val bannerUrl: String?
        get() = if (!bannerUri.isNullOrBlank()) bannerUri else null
    val hasBanner: Boolean
        get() = !bannerUri.isNullOrBlank() || (bannerPreset.isNotBlank() && bannerPreset != "none")
    val hasAvatar: Boolean
        get() = !avatarUrl.isNullOrBlank()

    val isActuallyPremium: Boolean
        get() = isPremium && (premiumExpiresAt == 0L || premiumExpiresAt > System.currentTimeMillis())

    val displayPremiumId: String
        get() = if (premiumId.isNotBlank()) premiumId else "HBK-PREM-${id.takeLast(4).uppercase()}"

    val isVerifiedStaff: Boolean
        get() = isDeveloper || isAdmin || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || email.equals("larybusiness77@gmail.com", ignoreCase = true) || userRole.hasAdminPanelAccess

    val hasGlowingAdminNickname: Boolean
        get() = isDeveloper || isAdmin || userRole != UserRole.USER || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || email.equals("larybusiness77@gmail.com", ignoreCase = true)

    val hasAdminCheckmark: Boolean
        get() = isDeveloper || isAdmin || userRole.hasAdminCheckmark || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || email.equals("larybusiness77@gmail.com", ignoreCase = true)

    val hasTesterCheckmark: Boolean
        get() = !hasAdminCheckmark && userRole == UserRole.TESTER

    val hasSpecialRoleBadge: Boolean
        get() = hasAdminCheckmark || userRole != UserRole.USER

    val userRole: UserRole
        get() = when {
            isDeveloper || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || role.contains("OWNER", ignoreCase = true) || role.contains("Владелец", ignoreCase = true) || role.contains("Создатель", ignoreCase = true) -> UserRole.OWNER
            email.equals("larybusiness77@gmail.com", ignoreCase = true) || role.contains("SUPER_ADMIN", ignoreCase = true) || role.contains("Главный администратор", ignoreCase = true) || role.contains("Разработчик", ignoreCase = true) -> UserRole.SUPER_ADMIN
            isAdmin || role.contains("ADMIN", ignoreCase = true) || role.contains("Администратор", ignoreCase = true) || role.contains("Админ", ignoreCase = true) -> UserRole.ADMIN
            role.contains("JUNIOR", ignoreCase = true) || role.contains("Младший модератор", ignoreCase = true) -> UserRole.JUNIOR_MODERATOR
            role.contains("TESTER", ignoreCase = true) || role.contains("Тестировщик", ignoreCase = true) || role.trim().equals("QA", ignoreCase = true) -> UserRole.TESTER
            role.contains("MODERATOR", ignoreCase = true) || role.contains("Модератор", ignoreCase = true) -> UserRole.MODERATOR
            else -> UserRole.USER
        }

    val primaryTag: String
        get() = tags.firstOrNull() ?: if (userRole != UserRole.USER) userRole.code else "USER"
}

@Immutable
data class AppUser(
    val id: String,
    val username: String = "",
    val name: String,
    val group: String,
    val telegram: String,
    val email: String,
    val isBlocked: Boolean = false,
    val blockReason: String? = null,
    val blockExpiresAt: String? = null,
    val blockExpiresEpochMs: Long? = null,
    val role: String = "Ученик",
    val isAdmin: Boolean = false,
    val avatarId: String = "",
    val bannerUri: String? = null,
    val bannerPreset: String = "none",
    val bannerAppearEffect: String = "none",
    val avatarEffect: String = "none",
    val avatarAppearEffect: String = "none",
    val avatarFrame: String = "none",
    val avatarShape: String = "circle",
    val profileEffect: String = "none",
    val profileBorderEffect: String = "none",
    val aboutGlowEffect: String = "none",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val registeredAt: String = "22.10.2026",
    val confirmationStatus: String = "CONFIRMED",
    val lastActiveEpochMs: Long = 0L,
    val blockHistory: List<BlockHistoryItem> = emptyList(),
    val isDeleted: Boolean = false,
    val isProfileCompleted: Boolean = true,
    val firstName: String = "",
    val lastName: String = "",
    val isPremium: Boolean = false,
    val premiumExpiresAt: Long = 0L,
    val profileViewsCount: Int = 0,
    val userStats: UserUsageStats = UserUsageStats(),
    val isStatsPublic: Boolean = true,
    val profileBadge: String = "none",
    val profileBackground: String = "none",
    val profileMusic: ProfileMusic? = null,
    val activeEffects: List<String> = emptyList(),
    val isPowerSaveMode: Boolean = false,
    val selectedTheme: String = "black_chrome",
    val premiumId: String = "",
    val premiumActivatedAtEpochMs: Long = 0L,
    val showcaseItems: List<String> = emptyList(),
    val chatAccessGranted: Boolean = false,
    val chatAccessStatus: String = "none",
    val statusText: String = "",
    val steam: String = "",
    val vk: String = "",
    val tiktok: String = "",
    val pointsBalance: Int = 12850,
    val equippedCarId: String = "car_bmw_m5",
    val equippedFrameId: String = "frame_neon_purple",
    val dropAchievements: List<String> = listOf("Первый кейс", "Коллекционер"),
    val isOnline: Boolean? = null,
    val lastRoleGrantId: String = "",
    val lastRoleGrantCode: String = "",
    val lastRoleGrantTitle: String = "",
    val lastRoleGrantLevel: Int = 0,
    val lastRoleGrantedBy: String = "",
    val lastRoleGrantedAtEpochMs: Long = 0L,
    val profileCheckmark: String = "none",
    val unlockedRewards: List<String> = emptyList()
) {
    val avatarUrl: String?
        get() = if (avatarId.isNotBlank() && avatarId != "default_user" && avatarId != "none") avatarId else null
    val bannerUrl: String?
        get() = if (!bannerUri.isNullOrBlank()) bannerUri else null
    val hasBanner: Boolean
        get() = !bannerUri.isNullOrBlank() || (bannerPreset.isNotBlank() && bannerPreset != "none")
    val hasAvatar: Boolean
        get() = !avatarUrl.isNullOrBlank()

    val isActuallyPremium: Boolean
        get() = isPremium && (premiumExpiresAt == 0L || premiumExpiresAt > System.currentTimeMillis())

    val displayPremiumId: String
        get() = if (premiumId.isNotBlank()) premiumId else "HBK-PREM-${id.takeLast(4).uppercase()}"

    val isVerifiedStaff: Boolean
        get() = isAdmin || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || email.equals("larybusiness77@gmail.com", ignoreCase = true) || userRole.hasAdminPanelAccess

    val hasGlowingAdminNickname: Boolean
        get() = isAdmin || userRole != UserRole.USER || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || email.equals("larybusiness77@gmail.com", ignoreCase = true)

    val hasAdminCheckmark: Boolean
        get() = isAdmin || userRole.hasAdminCheckmark || email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || email.equals("larybusiness77@gmail.com", ignoreCase = true)

    val hasTesterCheckmark: Boolean
        get() = !hasAdminCheckmark && userRole == UserRole.TESTER

    val hasSpecialRoleBadge: Boolean
        get() = hasAdminCheckmark || userRole != UserRole.USER

    val userRole: UserRole
        get() = when {
            email.equals("sasha.evanof.2009@gmail.com", ignoreCase = true) || role.contains("OWNER", ignoreCase = true) || role.contains("Владелец", ignoreCase = true) || role.contains("Создатель", ignoreCase = true) -> UserRole.OWNER
            email.equals("larybusiness77@gmail.com", ignoreCase = true) || role.contains("SUPER_ADMIN", ignoreCase = true) || role.contains("Главный администратор", ignoreCase = true) || role.contains("Разработчик", ignoreCase = true) -> UserRole.SUPER_ADMIN
            isAdmin || role.contains("ADMIN", ignoreCase = true) || role.contains("Администратор", ignoreCase = true) || role.contains("Админ", ignoreCase = true) -> UserRole.ADMIN
            role.contains("JUNIOR", ignoreCase = true) || role.contains("Младший модератор", ignoreCase = true) -> UserRole.JUNIOR_MODERATOR
            role.contains("TESTER", ignoreCase = true) || role.contains("Тестировщик", ignoreCase = true) || role.trim().equals("QA", ignoreCase = true) -> UserRole.TESTER
            role.contains("MODERATOR", ignoreCase = true) || role.contains("Модератор", ignoreCase = true) -> UserRole.MODERATOR
            else -> UserRole.USER
        }

    val primaryTag: String
        get() = tags.firstOrNull() ?: if (userRole != UserRole.USER) userRole.code else "USER"

    fun toRoleGrantNoticeOrNull(): RoleGrantNotice? {
        if (lastRoleGrantId.isBlank() || userRole == UserRole.USER) return null
        val resolvedRole = UserRole.fromString(lastRoleGrantCode.ifBlank { role })
        if (resolvedRole == UserRole.USER) return null
        return RoleGrantNotice(
            id = lastRoleGrantId,
            roleCode = resolvedRole.code,
            roleTitle = lastRoleGrantTitle.ifBlank { resolvedRole.title },
            roleLevel = if (lastRoleGrantLevel > 0) lastRoleGrantLevel else resolvedRole.level,
            grantedBy = lastRoleGrantedBy.ifBlank { "Администратор" },
            grantedAtEpochMs = lastRoleGrantedAtEpochMs
        )
    }
}

@Immutable
data class RoleGrantNotice(
    val id: String = "",
    val roleCode: String = "",
    val roleTitle: String = "",
    val roleLevel: Int = 0,
    val grantedBy: String = "",
    val grantedAtEpochMs: Long = 0L
)


data class FriendRequest(
    val id: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderAvatar: String = "",
    val senderGroup: String = "",
    val receiverId: String = "",
    val status: String = "pending", // pending, accepted, rejected
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

data class Friendship(
    val id: String = "",
    val userId1: String = "",
    val userId2: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

data class GiftCertificate(
    val id: String = "",
    val code: String = "",
    val durationDays: Int = 30,
    val isRedeemed: Boolean = false,
    val redeemedBy: String? = null,
    val redeemedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Immutable
data class AdminLogItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val actorId: String = "",
    val actorName: String = "",
    val actorRole: String = "",
    val targetUserId: String = "",
    val targetUserName: String = "",
    val targetUserUsername: String = "",
    val action: String = "",
    val oldValue: String = "",
    val newValue: String = "",
    val reason: String = "",
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val time: String = ""
)


@Immutable
data class AppPoll(
    val id: String = "",
    val title: String = "",
    val question: String = "",
    val options: List<String> = emptyList(),
    val votes: Map<String, Int> = emptyMap(),
    val votedUserIds: List<String> = emptyList(),
    val isMandatory: Boolean = false,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val author: String = "Разработчик",
    val expiresAtEpochMs: Long? = null,
    val targetAudience: String = "ALL"
) {
    val isExpired: Boolean
        get() = expiresAtEpochMs != null && expiresAtEpochMs > 0L && System.currentTimeMillis() > expiresAtEpochMs
}

data class ChatAccessRequest(
    val id: String = java.util.UUID.randomUUID().toString(),
    val userId: String = "",
    val userName: String = "",
    val desiredUsername: String = "",
    val fullName: String = "",
    val group: String = "",
    val avatarId: String = "",
    val status: String = "pending", // "pending", "approved", "rejected"
    val requestedAtEpochMs: Long = System.currentTimeMillis()
)

@Immutable
data class SupportTicket(
    val id: String = java.util.UUID.randomUUID().toString(),
    val userId: String = "",
    val userName: String = "",
    val userEmail: String = "",
    val userGroup: String = "",
    val category: String = "Техническая проблема",
    val subject: String = "",
    val description: String = "",
    val screenshotUrl: String = "",
    val status: String = "Новое", // "Новое", "В работе", "Ожидает ответа", "Решено", "Закрыто"
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val replyText: String = ""
)

@Immutable
data class RadioSong(
    val title: String = "",
    val artist: String = "",
    val audioUrl: String = "",
    val updatedAtEpochMs: Long = 0L
)


