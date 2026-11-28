package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.firebase.firestore.IgnoreExtraProperties
import java.util.UUID

enum class TeacherSortOption(val title: String) {
    RATING("По рейтингу"),
    NAME("По алфавиту"),
    REVIEWS("По оценкам")
}

val TEACHER_SUGGESTED_TAGS = listOf(
    "Куратор",
    "Понятные лекции",
    "Строгий",
    "С юмором",
    "Автомат возможен",
    "Практик",
    "Курсовые и дипломы"
)

@Keep
@IgnoreExtraProperties
@Immutable
data class TeacherProfile(
    val id: String = UUID.randomUUID().toString(),
    val fullName: String = "",
    val subjects: String = "",
    val position: String = "",
    val room: String = "",
    val info: String = "",
    val photoUri: String = "",
    val tags: List<String> = emptyList(),
    val averageRating: Double = 0.0,
    val ratingsCount: Int = 0,
    val starCounts: Map<String, Int> = mapOf(
        "1" to 0,
        "2" to 0,
        "3" to 0,
        "4" to 0,
        "5" to 0
    ),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun countForStar(star: Int): Int = starCounts[star.toString()] ?: 0
}

@Keep
@IgnoreExtraProperties
@Immutable
data class TeacherReview(
    val id: String = "",
    val teacherId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorAvatarId: String = "",
    val rating: Int = 5,
    val comment: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
