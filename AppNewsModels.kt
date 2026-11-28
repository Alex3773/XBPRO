package com.example.data.model

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class AppNewsCategory(val title: String) {
    NEWS("Новости"),
    UPDATES("Обновления"),
    NEW_FEATURES("Новые функции"),
    BUG_FIXES("Исправления ошибок"),
    IMPORTANT("Важное"),
    ANNOUNCEMENTS("Объявления");

    companion object {
        fun fromString(str: String): AppNewsCategory {
            return entries.firstOrNull { it.title.equals(str, ignoreCase = true) || it.name.equals(str, ignoreCase = true) } ?: NEWS
        }
    }
}

enum class MiniAppType(val title: String) {
    QUIZ("Викторина"),
    ACKNOWLEDGE("Интерактивное объявление"),
    STEP_GUIDE("Пошаговая инструкция")
}

@Immutable
data class InteractiveMiniApp(
    val type: MiniAppType = MiniAppType.ACKNOWLEDGE,
    val title: String = "",
    val question: String = "",
    val options: List<String> = emptyList(),
    val correctOptionIndex: Int = 0,
    val explanation: String = "",
    val steps: List<String> = emptyList(),
    val votedUserIds: List<String> = emptyList(), // User UIDs who answered
    val acknowledgedUserIds: List<String> = emptyList() // User UIDs who clicked "Ознакомлен"
)

enum class MediaPlatform(val title: String) {
    PINTEREST("Pinterest"),
    GOOGLE_PHOTOS("Google Photos"),
    TIKTOK("TikTok"),
    YOUTUBE("YouTube"),
    DIRECT_FILE("Загруженный файл"),
    DIRECT_IMAGE("Изображение"),
    DIRECT_VIDEO("Видео"),
    UNKNOWN("Внешний источник")
}

enum class MediaContentType {
    IMAGE,
    VIDEO,
    SHORT_VIDEO,
    ALBUM,
    EMBED_WEB
}

enum class EmbedStatus {
    LOADING,
    AVAILABLE,
    FALLBACK_CARD,
    ERROR
}

@Immutable
data class NewsMediaEmbed(
    val id: String = UUID.randomUUID().toString(),
    val platform: MediaPlatform = MediaPlatform.UNKNOWN,
    val contentType: MediaContentType = MediaContentType.IMAGE,
    val originalUrl: String = "",
    val resolvedMediaUrl: String? = null,
    val embedUrl: String? = null,
    val thumbnailUrl: String? = null,
    val title: String? = null,
    val description: String? = null,
    val status: EmbedStatus = EmbedStatus.AVAILABLE,
    val localFilePath: String? = null,
    val albumImageUrls: List<String> = emptyList()
)

@Immutable
data class NewsComment(
    val id: String = UUID.randomUUID().toString(),
    val postId: String = "",
    val authorId: String = "",
    val authorName: String = "Пользователь",
    val authorAvatar: String = "",
    val text: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Immutable
data class AppNewsPost(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val category: String = AppNewsCategory.NEWS.title,
    val photos: List<String> = emptyList(),
    val videoUrl: String? = null,
    val youtubeUrl: String? = null,
    val youtubeVideoId: String? = null,
    val authorName: String = "Разработчик",
    val authorEmail: String = "",
    val authorRole: String = "Разработчик",
    val isPublished: Boolean = true,
    val isImportant: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val publishedAtFormatted: String = "",
    val viewsCount: Int = 0,
    val likedUserIds: List<String> = emptyList(),
    val commentsCount: Int = 0,
    val interactiveMiniApp: InteractiveMiniApp? = null,
    val mediaEmbeds: List<NewsMediaEmbed> = emptyList()
) {
    val likesCount: Int get() = likedUserIds.size
    fun getFormattedDate(): String {
        return if (publishedAtFormatted.isNotBlank()) {
            publishedAtFormatted
        } else {
            try {
                NEWS_DATE_FORMATTER.get()?.format(Date(createdAtEpochMs)) ?: "Недавно"
            } catch (_: Exception) {
                "Недавно"
            }
        }
    }

    companion object {
        private val NEWS_DATE_FORMATTER = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat {
                return SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru"))
            }
        }
        fun extractYouTubeVideoId(url: String?): String? {
            if (url.isNullOrBlank()) return null
            val trimmed = url.trim()
            if (trimmed.length == 11 && trimmed.matches(Regex("^[a-zA-Z0-9_-]{11}$"))) {
                return trimmed
            }
            val ytRegex = Regex("(?:https?:\\/\\/)?(?:www\\.|m\\.)?(?:youtube\\.com\\/(?:watch\\?.*?v=|embed\\/|v\\/|shorts\\/)|youtu\\.be\\/)([a-zA-Z0-9_-]{11})")
            val match = ytRegex.find(trimmed)
            if (match != null && match.groupValues.size > 1) {
                return match.groupValues[1]
            }
            return null
        }
    }
}
