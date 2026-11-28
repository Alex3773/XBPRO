package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.firebase.firestore.IgnoreExtraProperties
import java.security.MessageDigest
import java.util.UUID

@Keep
@IgnoreExtraProperties
@Immutable
data class ClassroomPhoto(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "",
    val uploaderId: String = "",
    val uploaderName: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
@Immutable
data class ClassroomInfo(
    val id: String = "",
    val roomName: String = "",
    val description: String = "",
    val photos: List<ClassroomPhoto> = emptyList(),
    val averageRating: Double = 0.0,
    val ratingsCount: Int = 0,
    val starCounts: Map<String, Int> = mapOf(
        "1" to 0,
        "2" to 0,
        "3" to 0,
        "4" to 0,
        "5" to 0
    ),
    val updatedAtEpochMs: Long = 0L
) {
    fun countForStar(star: Int): Int = starCounts[star.toString()] ?: 0
}

@Keep
@IgnoreExtraProperties
@Immutable
data class ClassroomRating(
    val id: String = "",
    val roomId: String = "",
    val userId: String = "",
    val rating: Int = 5,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

fun stableClassroomDocId(roomName: String): String {
    val normalized = roomName.trim().lowercase()
    val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    val hex = digest.joinToString("") { "%02x".format(it) }.take(32)
    return "room_$hex"
}
