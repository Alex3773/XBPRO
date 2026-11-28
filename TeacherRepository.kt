package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.data.model.TeacherProfile
import com.example.data.model.TeacherReview
import com.example.data.remote.FirestoreErrorHandler
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType
import com.example.util.ImagePersistenceHelper
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

object TeacherRepository {

    private const val TAG = "TeacherRepository"
    private const val PREFS_NAME = "hbk_teachers_prefs"
    private const val KEY_CACHED_TEACHERS = "cached_teachers_json"

    private var appContext: Context? = null
    private var sharedPrefs: SharedPreferences? = null

    private val _teachers = MutableStateFlow<List<TeacherProfile>>(emptyList())
    val teachers: StateFlow<List<TeacherProfile>> = _teachers.asStateFlow()

    private val _reviewsByTeacher = MutableStateFlow<Map<String, List<TeacherReview>>>(emptyMap())
    val reviewsByTeacher: StateFlow<Map<String, List<TeacherReview>>> = _reviewsByTeacher.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private var teachersListener: ListenerRegistration? = null
    private var activeReviewsListener: ListenerRegistration? = null
    private var activeReviewsTeacherId: String? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        sharedPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadCachedTeachers()
        refreshListener()
    }

    private fun isFirebaseAvailable(context: Context): Boolean =
        FirestoreProvider.isFirebaseAvailable(context)

    fun getCurrentEffectiveUserId(): String = getAuthUserId().orEmpty()

    private fun getAuthUserId(): String? {
        val ctx = appContext
        val authUid = FirestoreProvider.currentAuthUser(ctx)?.uid
        if (!authUid.isNullOrBlank()) return authUid
        val profile = HbkRepository.userProfile.value
        return if (profile.isAuthenticated && profile.id.isNotBlank() && profile.id != "local_user") {
            profile.id
        } else {
            null
        }
    }

    fun refreshListener(force: Boolean = false) {
        val ctx = appContext ?: return
        if (!isFirebaseAvailable(ctx)) return
        val currentUser = FirestoreProvider.currentAuthUser(ctx)
        if (currentUser == null) {
            detachListeners()
            return
        }
        if (force) {
            try { teachersListener?.remove() } catch (_: Exception) {}
            teachersListener = null
        }
        if (teachersListener != null) return

        try {
            _isLoading.value = _teachers.value.isEmpty()
            val db = FirestoreProvider.getDb(ctx)
            teachersListener = db.collection("teachers")
                .addSnapshotListener { snapshot, error ->
                    _isLoading.value = false
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "teachers", error, TAG)
                        try { teachersListener?.remove() } catch (_: Exception) {}
                        teachersListener = null
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        FirestoreErrorHandler.clearError("teachers")
                        val parsed = snapshot.documents.mapNotNull { doc ->
                            val data = doc.data ?: return@mapNotNull null
                            parseTeacherFromMap(doc.id, data)
                        }.sortedWith(
                            compareByDescending<TeacherProfile> { it.averageRating }
                                .thenByDescending { it.ratingsCount }
                                .thenBy { it.fullName.lowercase() }
                        )
                        _teachers.value = parsed
                        saveCachedTeachers(parsed)
                    }
                }
        } catch (e: Exception) {
            _isLoading.value = false
            teachersListener = null
            FirestoreErrorHandler.handle(OperationType.LISTEN, "teachers", e, TAG)
        }
    }

    fun detachListeners() {
        try {
            teachersListener?.remove()
        } catch (_: Exception) {}
        teachersListener = null
        stopListeningToTeacherReviews()
        _reviewsByTeacher.value = emptyMap()
        _isLoading.value = false
    }

    @androidx.annotation.VisibleForTesting
    fun resetForTests() {
        detachListeners()
        _teachers.value = emptyList()
        _reviewsByTeacher.value = emptyMap()
        _isLoading.value = false
        sharedPrefs?.edit()?.clear()?.commit()
    }

    fun listenToTeacherReviews(teacherId: String) {
        if (teacherId.isBlank()) return
        if (activeReviewsTeacherId == teacherId && activeReviewsListener != null) return
        stopListeningToTeacherReviews()

        val ctx = appContext ?: return
        if (!isFirebaseAvailable(ctx)) return
        FirestoreProvider.currentAuthUser(ctx) ?: return

        activeReviewsTeacherId = teacherId
        try {
            val db = FirestoreProvider.getDb(ctx)
            activeReviewsListener = db.collection("teachers")
                .document(teacherId)
                .collection("reviews")
                .orderBy("updatedAtEpochMs", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(
                            OperationType.LISTEN,
                            "teachers/$teacherId/reviews",
                            error,
                            TAG
                        )
                        try { activeReviewsListener?.remove() } catch (_: Exception) {}
                        activeReviewsListener = null
                        activeReviewsTeacherId = null
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        FirestoreErrorHandler.clearError("teachers/$teacherId/reviews")
                        val reviews = snapshot.documents.mapNotNull { doc ->
                            val data = doc.data ?: return@mapNotNull null
                            parseReviewFromMap(doc.id, teacherId, data)
                        }
                        val nextMap = _reviewsByTeacher.value.toMutableMap()
                        nextMap[teacherId] = reviews
                        _reviewsByTeacher.value = nextMap
                    }
                }
        } catch (e: Exception) {
            activeReviewsListener = null
            activeReviewsTeacherId = null
            FirestoreErrorHandler.handle(OperationType.LISTEN, "teachers/$teacherId/reviews", e, TAG)
        }
    }

    fun stopListeningToTeacherReviews() {
        try {
            activeReviewsListener?.remove()
        } catch (_: Exception) {}
        activeReviewsListener = null
        activeReviewsTeacherId = null
    }

    fun saveTeacher(
        teacher: TeacherProfile,
        pickedLocalPhotoUri: String? = null,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!HbkRepository.isCurrentUserOwnerDeveloper()) {
            onError("Только владелец приложения может добавлять и редактировать преподавателей")
            return
        }
        val trimmedName = teacher.fullName.trim()
        if (trimmedName.isEmpty()) {
            onError("Введите ФИО преподавателя")
            return
        }

        val ctx = appContext
        val safeId = teacher.id.ifBlank { "teacher_${UUID.randomUUID()}" }
            .replace(Regex("[^a-zA-Z0-9_\\-.]"), "_")
            .take(120)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resolvedPhotoUri = resolveTeacherPhotoUri(
                    ctx = ctx,
                    pickedLocalPhotoUri = pickedLocalPhotoUri,
                    existingPhotoUri = teacher.photoUri,
                    safeId = safeId
                )

                val existingLocal = _teachers.value.firstOrNull { it.id == safeId }
                val now = System.currentTimeMillis()
                val baseStarCounts = normalizedStarCounts(existingLocal?.starCounts ?: teacher.starCounts)
                val baseRatingsCount = baseStarCounts.values.sum()
                val baseAverageRating = if (baseRatingsCount > 0) {
                    (existingLocal?.averageRating ?: teacher.averageRating).coerceIn(1.0, 5.0)
                } else {
                    0.0
                }
                var normalized = teacher.copy(
                    id = safeId,
                    fullName = trimmedName.take(120),
                    subjects = teacher.subjects.trim().take(200),
                    position = teacher.position.trim().take(120),
                    room = teacher.room.trim().take(64),
                    info = teacher.info.trim().take(3000),
                    photoUri = resolvedPhotoUri,
                    tags = teacher.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12),
                    averageRating = baseAverageRating,
                    ratingsCount = baseRatingsCount,
                    starCounts = baseStarCounts,
                    createdAtEpochMs = existingLocal?.createdAtEpochMs?.takeIf { it > 0L }
                        ?: teacher.createdAtEpochMs.takeIf { it > 0L }
                        ?: now,
                    updatedAtEpochMs = now
                )

                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    val db = FirestoreProvider.getDb(ctx)
                    val teacherRef = db.collection("teachers").document(normalized.id)
                    normalized = db.runTransaction { tx ->
                        val remoteSnap = tx.get(teacherRef)
                        val remoteData = remoteSnap.data
                        val merged = if (remoteData != null) {
                            val remoteTeacher = parseTeacherFromMap(normalized.id, remoteData)
                            normalized.copy(
                                averageRating = remoteTeacher.averageRating,
                                ratingsCount = remoteTeacher.ratingsCount,
                                starCounts = normalizedStarCounts(remoteTeacher.starCounts),
                                createdAtEpochMs = remoteTeacher.createdAtEpochMs.takeIf { it > 0L }
                                    ?: normalized.createdAtEpochMs,
                                updatedAtEpochMs = now
                            )
                        } else {
                            normalized
                        }
                        tx.set(teacherRef, teacherToMap(merged))
                        merged
                    }.await()
                }

                val updatedList = _teachers.value.toMutableList().apply {
                    val idx = indexOfFirst { it.id == normalized.id }
                    if (idx >= 0) set(idx, normalized) else add(0, normalized)
                }.sortedWith(
                    compareByDescending<TeacherProfile> { it.averageRating }
                        .thenByDescending { it.ratingsCount }
                        .thenBy { it.fullName.lowercase() }
                )
                _teachers.value = updatedList
                saveCachedTeachers(updatedList)

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "teachers/${teacher.id}", e, TAG)
                withContext(Dispatchers.Main) {
                    onError(e.message?.takeIf { it.startsWith("Не удалось обработать фото") }
                        ?: "Не удалось сохранить карточку: ${e.localizedMessage ?: "ошибка сети"}")
                }
            }
        }
    }

    private suspend fun resolveTeacherPhotoUri(
        ctx: Context?,
        pickedLocalPhotoUri: String?,
        existingPhotoUri: String,
        safeId: String
    ): String {
        val maxPhotoChars = 440_000
        if (pickedLocalPhotoUri.isNullOrBlank()) {
            val trimmed = existingPhotoUri.trim()
            if (trimmed.length > maxPhotoChars) {
                throw IllegalArgumentException("Не удалось обработать фото: размер превышает лимит.")
            }
            return trimmed
        }
        if (ctx == null) return ""

        val attempts = listOf(420 to 70, 300 to 56, 220 to 45)
        var latest = ""
        for ((dim, quality) in attempts) {
            val candidate = ImagePersistenceHelper.processAndPersistImageUri(
                context = ctx,
                uriString = pickedLocalPhotoUri,
                maxDimension = dim,
                quality = quality,
                userId = "teacher_$safeId",
                photoType = "teacher_photo"
            ).trim()
            latest = candidate
            val isRemoteOrInline = candidate.startsWith("data:") ||
                candidate.startsWith("http://") ||
                candidate.startsWith("https://")
            if (isRemoteOrInline && candidate.length <= maxPhotoChars) {
                return candidate
            }
            if (!candidate.startsWith("data:")) break
        }

        throw IllegalArgumentException(
            if (latest.startsWith("content://") || latest.startsWith("file://")) {
                "Не удалось обработать фото. Выберите обычное изображение (JPG/PNG)."
            } else {
                "Не удалось обработать фото: изображение слишком большое даже после сжатия."
            }
        )
    }

    fun deleteTeacher(
        teacherId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!HbkRepository.isCurrentUserOwnerDeveloper()) {
            onError("Только владелец приложения может удалять преподавателей")
            return
        }
        val ctx = appContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    val db = FirestoreProvider.getDb(ctx)
                    val teacherRef = db.collection("teachers").document(teacherId)
                    try {
                        val reviewsSnap = teacherRef.collection("reviews").get().await()
                        reviewsSnap.documents.chunked(450).forEach { chunk ->
                            val batch = db.batch()
                            chunk.forEach { batch.delete(it.reference) }
                            batch.commit().await()
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed batch cleaning teacher reviews: ${e.message}")
                    }
                    teacherRef.delete().await()
                }

                val updatedList = _teachers.value.filterNot { it.id == teacherId }
                _teachers.value = updatedList
                saveCachedTeachers(updatedList)
                val nextReviews = _reviewsByTeacher.value.toMutableMap()
                nextReviews.remove(teacherId)
                _reviewsByTeacher.value = nextReviews

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "teachers/$teacherId", e, TAG)
                withContext(Dispatchers.Main) {
                    onError("Не удалось удалить преподавателя: ${e.localizedMessage ?: "ошибка"}")
                }
            }
        }
    }

    fun submitOrUpdateReview(
        teacherId: String,
        rating: Int,
        comment: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val uid = getAuthUserId()
        if (uid.isNullOrBlank()) {
            onError("Войдите в аккаунт Google, чтобы оценить преподавателя")
            return
        }
        val safeRating = rating.coerceIn(1, 5)
        val safeComment = comment.trim().take(1000)
        val ctx = appContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                var updatedTeacherLocal: TeacherProfile? = null
                var savedReviewLocal: TeacherReview? = null

                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    val db = FirestoreProvider.getDb(ctx)
                    val teacherRef = db.collection("teachers").document(teacherId)
                    val reviewRef = teacherRef.collection("reviews").document(uid)

                    db.runTransaction { tx ->
                        val teacherSnap = tx.get(teacherRef)
                        val existingTeacherData = teacherSnap.data
                            ?: throw IllegalStateException("Преподаватель не найден")
                        val existingTeacher = parseTeacherFromMap(teacherId, existingTeacherData)

                        val reviewSnap = tx.get(reviewRef)
                        val oldRating = if (reviewSnap.exists()) {
                            (reviewSnap.get("rating") as? Number)?.toInt()?.coerceIn(1, 5)
                        } else null
                        val createdAt = if (reviewSnap.exists()) {
                            (reviewSnap.get("createdAtEpochMs") as? Number)?.toLong()?.takeIf { it > 0L } ?: now
                        } else {
                            now
                        }
                        val safeUpdatedAt = maxOf(now, createdAt)

                        val newCounts = normalizedStarCounts(existingTeacher.starCounts).toMutableMap()
                        if (oldRating != null) {
                            val key = oldRating.toString()
                            newCounts[key] = ((newCounts[key] ?: 0) - 1).coerceAtLeast(0)
                        }
                        val newKey = safeRating.toString()
                        newCounts[newKey] = (newCounts[newKey] ?: 0) + 1

                        val totalCount = newCounts.values.sum()
                        val weightedSum = (1..5).sumOf { star -> star * (newCounts[star.toString()] ?: 0) }
                        val avg = if (totalCount > 0) {
                            ((weightedSum.toDouble() / totalCount.toDouble()) * 100.0).roundToInt() / 100.0
                        } else 0.0

                        val curProfile = HbkRepository.userProfile.value
                        val resolvedAuthorName = curProfile.name.trim()
                            .ifBlank { curProfile.username.trim() }
                            .ifBlank { "Студент" }
                            .take(120)
                        val resolvedAuthorAvatar = curProfile.avatarId.trim().let { rawAvatar ->
                            if (rawAvatar.startsWith("data:") && rawAvatar.length > 120_000) "" else rawAvatar.take(140_000)
                        }
                        val reviewObj = TeacherReview(
                            id = uid,
                            teacherId = teacherId,
                            authorId = uid,
                            authorName = resolvedAuthorName,
                            authorAvatarId = resolvedAuthorAvatar,
                            rating = safeRating,
                            comment = safeComment,
                            createdAtEpochMs = createdAt,
                            updatedAtEpochMs = safeUpdatedAt
                        )
                        savedReviewLocal = reviewObj
                        updatedTeacherLocal = existingTeacher.copy(
                            averageRating = avg,
                            ratingsCount = totalCount,
                            starCounts = newCounts,
                            updatedAtEpochMs = now
                        )

                        tx.set(reviewRef, reviewToMap(reviewObj))
                        tx.update(
                            teacherRef,
                            mapOf(
                                "averageRating" to avg,
                                "ratingsCount" to totalCount,
                                "starCounts" to newCounts,
                                "updatedAtEpochMs" to now
                            )
                        )
                        null
                    }.await()
                } else {
                    // Local-only fallback for offline / unit tests without FirebaseApp
                    val curTeacher = _teachers.value.firstOrNull { it.id == teacherId }
                    if (curTeacher != null) {
                        val currentReviews = _reviewsByTeacher.value[teacherId].orEmpty()
                        val existingRev = currentReviews.firstOrNull { it.id == uid }
                        val newCounts = normalizedStarCounts(curTeacher.starCounts).toMutableMap()
                        if (existingRev != null) {
                            val oldKey = existingRev.rating.coerceIn(1, 5).toString()
                            newCounts[oldKey] = ((newCounts[oldKey] ?: 0) - 1).coerceAtLeast(0)
                        }
                        val newKey = safeRating.toString()
                        newCounts[newKey] = (newCounts[newKey] ?: 0) + 1
                        val totalCount = newCounts.values.sum()
                        val weightedSum = (1..5).sumOf { star -> star * (newCounts[star.toString()] ?: 0) }
                        val avg = if (totalCount > 0) {
                            ((weightedSum.toDouble() / totalCount.toDouble()) * 100.0).roundToInt() / 100.0
                        } else 0.0
                        val curProfile = HbkRepository.userProfile.value
                        val resolvedAuthorName = curProfile.name.trim()
                            .ifBlank { curProfile.username.trim() }
                            .ifBlank { "Студент" }
                            .take(120)
                        val resolvedAuthorAvatar = curProfile.avatarId.trim().let { rawAvatar ->
                            if (rawAvatar.startsWith("data:") && rawAvatar.length > 120_000) "" else rawAvatar.take(140_000)
                        }
                        savedReviewLocal = TeacherReview(
                            id = uid,
                            teacherId = teacherId,
                            authorId = uid,
                            authorName = resolvedAuthorName,
                            authorAvatarId = resolvedAuthorAvatar,
                            rating = safeRating,
                            comment = safeComment,
                            createdAtEpochMs = existingRev?.createdAtEpochMs ?: now,
                            updatedAtEpochMs = now
                        )
                        updatedTeacherLocal = curTeacher.copy(
                            averageRating = avg,
                            ratingsCount = totalCount,
                            starCounts = newCounts,
                            updatedAtEpochMs = now
                        )
                    }
                }

                savedReviewLocal?.let { rev ->
                    val currentMap = _reviewsByTeacher.value.toMutableMap()
                    val list = currentMap[teacherId].orEmpty().toMutableList()
                    val idx = list.indexOfFirst { it.id == rev.id }
                    if (idx >= 0) list[idx] = rev else list.add(0, rev)
                    currentMap[teacherId] = list.sortedByDescending { it.updatedAtEpochMs }
                    _reviewsByTeacher.value = currentMap
                }

                updatedTeacherLocal?.let { t ->
                    val list = _teachers.value.toMutableList()
                    val idx = list.indexOfFirst { it.id == t.id }
                    if (idx >= 0) list[idx] = t
                    _teachers.value = list
                    saveCachedTeachers(list)
                }

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "teachers/$teacherId/reviews/$uid", e, TAG)
                withContext(Dispatchers.Main) {
                    onError("Не удалось сохранить оценку: ${e.localizedMessage ?: "ошибка"}")
                }
            }
        }
    }

    fun deleteReview(
        teacherId: String,
        reviewId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val currentUid = getAuthUserId()
        val isOwnerDev = HbkRepository.isCurrentUserOwnerDeveloper()
        if (currentUid != reviewId && !isOwnerDev) {
            onError("Нет прав на удаление этого отзыва")
            return
        }
        val ctx = appContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                var updatedTeacherLocal: TeacherProfile? = null

                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    val db = FirestoreProvider.getDb(ctx)
                    val teacherRef = db.collection("teachers").document(teacherId)
                    val reviewRef = teacherRef.collection("reviews").document(reviewId)

                    db.runTransaction { tx ->
                        val teacherSnap = tx.get(teacherRef)
                        val existingTeacherData = teacherSnap.data
                            ?: throw IllegalStateException("Преподаватель не найден")
                        val existingTeacher = parseTeacherFromMap(teacherId, existingTeacherData)

                        val reviewSnap = tx.get(reviewRef)
                        val oldRating = if (reviewSnap.exists()) {
                            (reviewSnap.get("rating") as? Number)?.toInt()?.coerceIn(1, 5)
                        } else null

                        val newCounts = normalizedStarCounts(existingTeacher.starCounts).toMutableMap()
                        if (oldRating != null) {
                            val key = oldRating.toString()
                            newCounts[key] = ((newCounts[key] ?: 0) - 1).coerceAtLeast(0)
                        }
                        val totalCount = newCounts.values.sum()
                        val weightedSum = (1..5).sumOf { star -> star * (newCounts[star.toString()] ?: 0) }
                        val avg = if (totalCount > 0) {
                            ((weightedSum.toDouble() / totalCount.toDouble()) * 100.0).roundToInt() / 100.0
                        } else 0.0

                        updatedTeacherLocal = existingTeacher.copy(
                            averageRating = avg,
                            ratingsCount = totalCount,
                            starCounts = newCounts,
                            updatedAtEpochMs = now
                        )

                        tx.delete(reviewRef)
                        tx.update(
                            teacherRef,
                            mapOf(
                                "averageRating" to avg,
                                "ratingsCount" to totalCount,
                                "starCounts" to newCounts,
                                "updatedAtEpochMs" to now
                            )
                        )
                        null
                    }.await()
                } else {
                    val curTeacher = _teachers.value.firstOrNull { it.id == teacherId }
                    val existingRev = _reviewsByTeacher.value[teacherId].orEmpty().firstOrNull { it.id == reviewId }
                    if (curTeacher != null && existingRev != null) {
                        val newCounts = normalizedStarCounts(curTeacher.starCounts).toMutableMap()
                        val oldKey = existingRev.rating.coerceIn(1, 5).toString()
                        newCounts[oldKey] = ((newCounts[oldKey] ?: 0) - 1).coerceAtLeast(0)
                        val totalCount = newCounts.values.sum()
                        val weightedSum = (1..5).sumOf { star -> star * (newCounts[star.toString()] ?: 0) }
                        val avg = if (totalCount > 0) {
                            ((weightedSum.toDouble() / totalCount.toDouble()) * 100.0).roundToInt() / 100.0
                        } else 0.0
                        updatedTeacherLocal = curTeacher.copy(
                            averageRating = avg,
                            ratingsCount = totalCount,
                            starCounts = newCounts,
                            updatedAtEpochMs = now
                        )
                    }
                }

                val currentMap = _reviewsByTeacher.value.toMutableMap()
                currentMap[teacherId] = currentMap[teacherId].orEmpty().filterNot { it.id == reviewId }
                _reviewsByTeacher.value = currentMap

                updatedTeacherLocal?.let { t ->
                    val list = _teachers.value.toMutableList()
                    val idx = list.indexOfFirst { it.id == t.id }
                    if (idx >= 0) list[idx] = t
                    _teachers.value = list
                    saveCachedTeachers(list)
                }

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "teachers/$teacherId/reviews/$reviewId", e, TAG)
                withContext(Dispatchers.Main) {
                    onError("Не удалось удалить отзыв: ${e.localizedMessage ?: "ошибка"}")
                }
            }
        }
    }

    private fun normalizedStarCounts(raw: Map<String, Int>?): Map<String, Int> {
        return mapOf(
            "1" to (raw?.get("1") ?: 0).coerceAtLeast(0),
            "2" to (raw?.get("2") ?: 0).coerceAtLeast(0),
            "3" to (raw?.get("3") ?: 0).coerceAtLeast(0),
            "4" to (raw?.get("4") ?: 0).coerceAtLeast(0),
            "5" to (raw?.get("5") ?: 0).coerceAtLeast(0)
        )
    }

    private fun teacherToMap(teacher: TeacherProfile): Map<String, Any> = mapOf(
        "id" to teacher.id,
        "fullName" to teacher.fullName,
        "subjects" to teacher.subjects,
        "position" to teacher.position,
        "room" to teacher.room,
        "info" to teacher.info,
        "photoUri" to teacher.photoUri,
        "tags" to teacher.tags,
        "averageRating" to teacher.averageRating,
        "ratingsCount" to teacher.ratingsCount,
        "starCounts" to normalizedStarCounts(teacher.starCounts),
        "createdAtEpochMs" to teacher.createdAtEpochMs,
        "updatedAtEpochMs" to teacher.updatedAtEpochMs
    )

    private fun reviewToMap(review: TeacherReview): Map<String, Any> = mapOf(
        "id" to review.id,
        "teacherId" to review.teacherId,
        "authorId" to review.authorId,
        "authorName" to review.authorName,
        "authorAvatarId" to review.authorAvatarId,
        "rating" to review.rating,
        "comment" to review.comment,
        "createdAtEpochMs" to review.createdAtEpochMs,
        "updatedAtEpochMs" to review.updatedAtEpochMs
    )

    private fun parseTeacherFromMap(docId: String, data: Map<String, Any>): TeacherProfile {
        val rawCounts = (data["starCounts"] as? Map<*, *>)?.entries?.associate { (k, v) ->
            k.toString() to ((v as? Number)?.toInt() ?: 0).coerceAtLeast(0)
        }
        val tagsList = (data["tags"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        return TeacherProfile(
            id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
            fullName = (data["fullName"] as? String).orEmpty(),
            subjects = (data["subjects"] as? String).orEmpty(),
            position = (data["position"] as? String).orEmpty(),
            room = (data["room"] as? String).orEmpty(),
            info = (data["info"] as? String).orEmpty(),
            photoUri = (data["photoUri"] as? String).orEmpty(),
            tags = tagsList,
            averageRating = ((data["averageRating"] as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 5.0),
            ratingsCount = ((data["ratingsCount"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            starCounts = normalizedStarCounts(rawCounts),
            createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: 0L,
            updatedAtEpochMs = (data["updatedAtEpochMs"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun parseReviewFromMap(docId: String, teacherId: String, data: Map<String, Any>): TeacherReview {
        return TeacherReview(
            id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
            teacherId = (data["teacherId"] as? String)?.takeIf { it.isNotBlank() } ?: teacherId,
            authorId = (data["authorId"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
            authorName = (data["authorName"] as? String).orEmpty(),
            authorAvatarId = (data["authorAvatarId"] as? String).orEmpty(),
            rating = ((data["rating"] as? Number)?.toInt() ?: 5).coerceIn(1, 5),
            comment = (data["comment"] as? String).orEmpty(),
            createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            updatedAtEpochMs = (data["updatedAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    private fun loadCachedTeachers() {
        val raw = sharedPrefs?.getString(KEY_CACHED_TEACHERS, null) ?: return
        try {
            val arr = JSONArray(raw)
            val list = mutableListOf<TeacherProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tags = mutableListOf<String>()
                val tagsArr = obj.optJSONArray("tags")
                if (tagsArr != null) {
                    for (j in 0 until tagsArr.length()) {
                        tagsArr.optString(j).takeIf { it.isNotBlank() }?.let { tags.add(it) }
                    }
                }
                val countsObj = obj.optJSONObject("starCounts")
                val starCounts = mapOf(
                    "1" to (countsObj?.optInt("1", 0) ?: 0),
                    "2" to (countsObj?.optInt("2", 0) ?: 0),
                    "3" to (countsObj?.optInt("3", 0) ?: 0),
                    "4" to (countsObj?.optInt("4", 0) ?: 0),
                    "5" to (countsObj?.optInt("5", 0) ?: 0)
                )
                list.add(
                    TeacherProfile(
                        id = obj.optString("id"),
                        fullName = obj.optString("fullName"),
                        subjects = obj.optString("subjects"),
                        position = obj.optString("position"),
                        room = obj.optString("room"),
                        info = obj.optString("info"),
                        photoUri = obj.optString("photoUri"),
                        tags = tags,
                        averageRating = obj.optDouble("averageRating", 0.0),
                        ratingsCount = obj.optInt("ratingsCount", 0),
                        starCounts = starCounts,
                        createdAtEpochMs = obj.optLong("createdAtEpochMs", 0L),
                        updatedAtEpochMs = obj.optLong("updatedAtEpochMs", 0L)
                    )
                )
            }
            if (_teachers.value.isEmpty() && list.isNotEmpty()) {
                _teachers.value = list
            }
        } catch (_: Exception) {}
    }

    private fun saveCachedTeachers(list: List<TeacherProfile>) {
        try {
            val arr = JSONArray()
            list.forEach { t ->
                val obj = JSONObject()
                obj.put("id", t.id)
                obj.put("fullName", t.fullName)
                obj.put("subjects", t.subjects)
                obj.put("position", t.position)
                obj.put("room", t.room)
                obj.put("info", t.info)
                obj.put("photoUri", t.photoUri)
                obj.put("tags", JSONArray(t.tags))
                obj.put("averageRating", t.averageRating)
                obj.put("ratingsCount", t.ratingsCount)
                val countsObj = JSONObject()
                normalizedStarCounts(t.starCounts).forEach { (k, v) -> countsObj.put(k, v) }
                obj.put("starCounts", countsObj)
                obj.put("createdAtEpochMs", t.createdAtEpochMs)
                obj.put("updatedAtEpochMs", t.updatedAtEpochMs)
                arr.put(obj)
            }
            sharedPrefs?.edit()?.putString(KEY_CACHED_TEACHERS, arr.toString())?.apply()
        } catch (_: Exception) {}
    }
}
