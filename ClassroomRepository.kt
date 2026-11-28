package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.example.data.model.ClassroomInfo
import com.example.data.model.ClassroomPhoto
import com.example.data.model.ClassroomRating
import com.example.data.model.stableClassroomDocId
import com.example.data.remote.FirestoreErrorHandler
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType
import com.example.util.FirebaseStorageManager
import com.google.firebase.firestore.ListenerRegistration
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

object ClassroomRepository {

    private const val TAG = "ClassroomRepository"
    private const val PREFS_NAME = "hbk_classrooms_prefs"
    private const val KEY_CACHED_CLASSROOMS = "cached_classrooms_json"
    private const val KEY_CACHED_MY_RATINGS = "cached_my_classroom_ratings_json"

    private var appContext: Context? = null
    private var sharedPrefs: SharedPreferences? = null

    private val _classroomsById = MutableStateFlow<Map<String, ClassroomInfo>>(emptyMap())
    val classroomsById: StateFlow<Map<String, ClassroomInfo>> = _classroomsById.asStateFlow()

    private val _myRatingsByRoomId = MutableStateFlow<Map<String, Int>>(emptyMap())
    val myRatingsByRoomId: StateFlow<Map<String, Int>> = _myRatingsByRoomId.asStateFlow()

    private var classroomsListener: ListenerRegistration? = null
    private var activeRatingListener: ListenerRegistration? = null
    private var activeRatingKey: String? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        sharedPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadCachedClassrooms()
        loadCachedMyRatings()
        refreshListener()
    }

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
        if (!FirestoreProvider.isFirebaseAvailable(ctx)) return
        val currentUser = FirestoreProvider.currentAuthUser(ctx)
        if (currentUser == null) {
            detachListeners()
            return
        }
        if (force) {
            try { classroomsListener?.remove() } catch (_: Exception) {}
            classroomsListener = null
        }
        if (classroomsListener != null) return

        try {
            val db = FirestoreProvider.getDb(ctx)
            classroomsListener = db.collection("classrooms")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "classrooms", error, TAG)
                        try { classroomsListener?.remove() } catch (_: Exception) {}
                        classroomsListener = null
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        FirestoreErrorHandler.clearError("classrooms")
                        val nextMap = mutableMapOf<String, ClassroomInfo>()
                        for (doc in snapshot.documents) {
                            val data = doc.data ?: continue
                            val parsed = parseClassroomFromMap(doc.id, data)
                            nextMap[parsed.id] = parsed
                        }
                        _classroomsById.value = nextMap
                        saveCachedClassrooms(nextMap.values.toList())
                    }
                }
        } catch (e: Exception) {
            classroomsListener = null
            FirestoreErrorHandler.handle(OperationType.LISTEN, "classrooms", e, TAG)
        }
    }

    fun detachListeners() {
        try { classroomsListener?.remove() } catch (_: Exception) {}
        classroomsListener = null
        stopListeningToOwnClassroomRating()
    }

    fun listenToOwnClassroomRating(roomName: String) {
        val cleanRoom = roomName.trim()
        if (cleanRoom.isBlank()) return
        val roomId = stableClassroomDocId(cleanRoom)
        val ctx = appContext ?: return
        val uid = getAuthUserId() ?: return
        if (!FirestoreProvider.isFirebaseAvailable(ctx)) return
        FirestoreProvider.currentAuthUser(ctx) ?: return

        val key = "${roomId}_$uid"
        if (activeRatingKey == key && activeRatingListener != null) return
        stopListeningToOwnClassroomRating()
        activeRatingKey = key

        try {
            val db = FirestoreProvider.getDb(ctx)
            activeRatingListener = db.collection("classrooms")
                .document(roomId)
                .collection("ratings")
                .document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(
                            OperationType.LISTEN,
                            "classrooms/$roomId/ratings/$uid",
                            error,
                            TAG
                        )
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        val ratingVal = (snapshot.get("rating") as? Number)?.toInt()?.coerceIn(1, 5)
                        if (ratingVal != null) {
                            val updated = _myRatingsByRoomId.value.toMutableMap()
                            updated[roomId] = ratingVal
                            _myRatingsByRoomId.value = updated
                            saveCachedMyRatings(updated)
                        }
                    }
                }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "classrooms/$roomId/ratings", e, TAG)
        }
    }

    fun stopListeningToOwnClassroomRating() {
        try { activeRatingListener?.remove() } catch (_: Exception) {}
        activeRatingListener = null
        activeRatingKey = null
    }

    fun rateClassroom(
        roomName: String,
        rating: Int,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val cleanRoom = roomName.trim()
        if (cleanRoom.isBlank()) {
            onError("Не указан кабинет")
            return
        }
        val uid = getAuthUserId()
        if (uid.isNullOrBlank()) {
            onError("Войдите в аккаунт Google, чтобы оценить кабинет")
            return
        }
        val safeRating = rating.coerceIn(1, 5)
        val roomId = stableClassroomDocId(cleanRoom)
        val ctx = appContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                var updatedRoomLocal: ClassroomInfo? = null

                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    val db = FirestoreProvider.getDb(ctx)
                    val roomRef = db.collection("classrooms").document(roomId)
                    val ratingRef = roomRef.collection("ratings").document(uid)

                    db.runTransaction { tx ->
                        val roomSnap = tx.get(roomRef)
                        val existingRoom = if (roomSnap.exists() && roomSnap.data != null) {
                            parseClassroomFromMap(roomId, roomSnap.data!!)
                        } else {
                            ClassroomInfo(
                                id = roomId,
                                roomName = cleanRoom.take(64),
                                description = "",
                                photos = emptyList(),
                                starCounts = emptyStarCounts(),
                                updatedAtEpochMs = now
                            )
                        }

                        val ratingSnap = tx.get(ratingRef)
                        val oldRating = if (ratingSnap.exists()) {
                            (ratingSnap.get("rating") as? Number)?.toInt()?.coerceIn(1, 5)
                        } else null

                        val newCounts = normalizedStarCounts(existingRoom.starCounts).toMutableMap()
                        if (oldRating != null) {
                            val oldKey = oldRating.toString()
                            newCounts[oldKey] = ((newCounts[oldKey] ?: 0) - 1).coerceAtLeast(0)
                        }
                        val newKey = safeRating.toString()
                        newCounts[newKey] = (newCounts[newKey] ?: 0) + 1

                        val totalCount = newCounts.values.sum()
                        val weightedSum = (1..5).sumOf { star -> star * (newCounts[star.toString()] ?: 0) }
                        val avg = if (totalCount > 0) {
                            ((weightedSum.toDouble() / totalCount.toDouble()) * 100.0).roundToInt() / 100.0
                        } else 0.0

                        val nextRoom = existingRoom.copy(
                            id = roomId,
                            roomName = existingRoom.roomName.ifBlank { cleanRoom.take(64) },
                            averageRating = avg,
                            ratingsCount = totalCount,
                            starCounts = newCounts,
                            updatedAtEpochMs = now
                        )
                        updatedRoomLocal = nextRoom

                        val ratingPayload = mapOf(
                            "id" to uid,
                            "roomId" to roomId,
                            "userId" to uid,
                            "rating" to safeRating,
                            "updatedAtEpochMs" to now
                        )

                        if (roomSnap.exists()) {
                            tx.update(
                                roomRef,
                                mapOf(
                                    "averageRating" to avg,
                                    "ratingsCount" to totalCount,
                                    "starCounts" to newCounts,
                                    "updatedAtEpochMs" to now
                                )
                            )
                        } else {
                            tx.set(roomRef, classroomToMap(nextRoom))
                        }
                        tx.set(ratingRef, ratingPayload)
                        null
                    }.await()
                } else {
                    val current = _classroomsById.value[roomId] ?: ClassroomInfo(
                        id = roomId,
                        roomName = cleanRoom.take(64)
                    )
                    val oldRating = _myRatingsByRoomId.value[roomId]
                    val newCounts = normalizedStarCounts(current.starCounts).toMutableMap()
                    if (oldRating != null) {
                        val oldKey = oldRating.toString()
                        newCounts[oldKey] = ((newCounts[oldKey] ?: 0) - 1).coerceAtLeast(0)
                    }
                    val newKey = safeRating.toString()
                    newCounts[newKey] = (newCounts[newKey] ?: 0) + 1
                    val totalCount = newCounts.values.sum()
                    val weightedSum = (1..5).sumOf { star -> star * (newCounts[star.toString()] ?: 0) }
                    val avg = if (totalCount > 0) {
                        ((weightedSum.toDouble() / totalCount.toDouble()) * 100.0).roundToInt() / 100.0
                    } else 0.0
                    updatedRoomLocal = current.copy(
                        averageRating = avg,
                        ratingsCount = totalCount,
                        starCounts = newCounts,
                        updatedAtEpochMs = now
                    )
                }

                updatedRoomLocal?.let { roomObj ->
                    val nextMap = _classroomsById.value.toMutableMap()
                    nextMap[roomId] = roomObj
                    _classroomsById.value = nextMap
                    saveCachedClassrooms(nextMap.values.toList())
                }
                val nextMy = _myRatingsByRoomId.value.toMutableMap()
                nextMy[roomId] = safeRating
                _myRatingsByRoomId.value = nextMy
                saveCachedMyRatings(nextMy)

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "classrooms/$roomId/ratings/$uid", e, TAG)
                withContext(Dispatchers.Main) {
                    onError("Не удалось сохранить оценку: ${e.localizedMessage ?: "ошибка"}")
                }
            }
        }
    }

    fun addClassroomPhoto(
        roomName: String,
        photoUri: Uri,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!HbkRepository.isCurrentUserOwnerDeveloper()) {
            onError("Добавлять фото кабинета может только разработчик")
            return
        }
        val cleanRoom = roomName.trim()
        if (cleanRoom.isBlank()) {
            onError("Не указан кабинет")
            return
        }
        val uid = getAuthUserId()
        val ctx = appContext
        if (uid.isNullOrBlank() || ctx == null || FirestoreProvider.currentAuthUser(ctx) == null) {
            onError("Войдите в аккаунт Google, чтобы добавить фото кабинета")
            return
        }

        val roomId = stableClassroomDocId(cleanRoom)
        val curProfile = HbkRepository.userProfile.value
        val uploaderName = curProfile.name.trim()
            .ifBlank { curProfile.username.trim() }
            .ifBlank { "Студент" }
            .take(120)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val downloadUrl = FirebaseStorageManager.uploadClassroomPhoto(
                    context = ctx,
                    roomId = roomId,
                    uri = photoUri
                )
                val now = System.currentTimeMillis()
                val newPhoto = ClassroomPhoto(
                    id = "photo_${UUID.randomUUID()}",
                    url = downloadUrl,
                    uploaderId = uid,
                    uploaderName = uploaderName,
                    createdAtEpochMs = now
                )

                val db = FirestoreProvider.getDb(ctx)
                val roomRef = db.collection("classrooms").document(roomId)
                var updatedRoomLocal: ClassroomInfo? = null

                db.runTransaction { tx ->
                    val roomSnap = tx.get(roomRef)
                    val existingRoom = if (roomSnap.exists() && roomSnap.data != null) {
                        parseClassroomFromMap(roomId, roomSnap.data!!)
                    } else {
                        ClassroomInfo(
                            id = roomId,
                            roomName = cleanRoom.take(64),
                            description = "",
                            photos = emptyList(),
                            starCounts = emptyStarCounts(),
                            updatedAtEpochMs = now
                        )
                    }
                    if (existingRoom.photos.size >= 24) {
                        throw IllegalStateException("Достигнут лимит фотографий для кабинета (24)")
                    }
                    val updatedPhotos = (existingRoom.photos + newPhoto).takeLast(24)
                    val nextRoom = existingRoom.copy(
                        id = roomId,
                        roomName = existingRoom.roomName.ifBlank { cleanRoom.take(64) },
                        photos = updatedPhotos,
                        updatedAtEpochMs = now
                    )
                    updatedRoomLocal = nextRoom

                    if (roomSnap.exists()) {
                        tx.update(
                            roomRef,
                            mapOf(
                                "photos" to updatedPhotos.map { photoToMap(it) },
                                "updatedAtEpochMs" to now
                            )
                        )
                    } else {
                        tx.set(roomRef, classroomToMap(nextRoom))
                    }
                    null
                }.await()

                updatedRoomLocal?.let { roomObj ->
                    val nextMap = _classroomsById.value.toMutableMap()
                    nextMap[roomId] = roomObj
                    _classroomsById.value = nextMap
                    saveCachedClassrooms(nextMap.values.toList())
                }

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "classrooms/$roomId", e, TAG)
                withContext(Dispatchers.Main) {
                    onError(e.message?.takeIf { it.isNotBlank() } ?: "Не удалось добавить фото кабинета")
                }
            }
        }
    }

    fun deleteClassroomPhoto(
        roomName: String,
        photoId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!HbkRepository.isCurrentUserOwnerDeveloper()) {
            onError("Удалять фотографии может только разработчик")
            return
        }
        val cleanRoom = roomName.trim()
        val roomId = stableClassroomDocId(cleanRoom)
        val ctx = appContext ?: return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                val db = FirestoreProvider.getDb(ctx)
                val roomRef = db.collection("classrooms").document(roomId)
                var updatedRoomLocal: ClassroomInfo? = null

                db.runTransaction { tx ->
                    val roomSnap = tx.get(roomRef)
                    val data = roomSnap.data ?: return@runTransaction null
                    val existingRoom = parseClassroomFromMap(roomId, data)
                    val filteredPhotos = existingRoom.photos.filterNot { it.id == photoId }
                    updatedRoomLocal = existingRoom.copy(
                        photos = filteredPhotos,
                        updatedAtEpochMs = now
                    )
                    tx.update(
                        roomRef,
                        mapOf(
                            "photos" to filteredPhotos.map { photoToMap(it) },
                            "updatedAtEpochMs" to now
                        )
                    )
                    null
                }.await()

                updatedRoomLocal?.let { roomObj ->
                    val nextMap = _classroomsById.value.toMutableMap()
                    nextMap[roomId] = roomObj
                    _classroomsById.value = nextMap
                    saveCachedClassrooms(nextMap.values.toList())
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "classrooms/$roomId", e, TAG)
                withContext(Dispatchers.Main) {
                    onError("Не удалось удалить фото: ${e.localizedMessage ?: "ошибка"}")
                }
            }
        }
    }

    fun updateClassroomDescription(
        roomName: String,
        description: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!HbkRepository.isCurrentUserOwnerDeveloper()) {
            onError("Только разработчик может изменять описание кабинета")
            return
        }
        val cleanRoom = roomName.trim()
        if (cleanRoom.isBlank()) {
            onError("Не указан кабинет")
            return
        }
        val roomId = stableClassroomDocId(cleanRoom)
        val safeDesc = description.trim().take(2000)
        val ctx = appContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                val existing = _classroomsById.value[roomId] ?: ClassroomInfo(
                    id = roomId,
                    roomName = cleanRoom.take(64)
                )
                val nextRoom = existing.copy(
                    id = roomId,
                    roomName = existing.roomName.ifBlank { cleanRoom.take(64) },
                    description = safeDesc,
                    updatedAtEpochMs = now
                )

                if (ctx != null && FirestoreProvider.currentAuthUser(ctx) != null) {
                    val db = FirestoreProvider.getDb(ctx)
                    val roomRef = db.collection("classrooms").document(roomId)
                    db.runTransaction { tx ->
                        val snap = tx.get(roomRef)
                        if (snap.exists()) {
                            tx.update(
                                roomRef,
                                mapOf(
                                    "description" to safeDesc,
                                    "updatedAtEpochMs" to now
                                )
                            )
                        } else {
                            tx.set(roomRef, classroomToMap(nextRoom))
                        }
                        null
                    }.await()
                }

                val nextMap = _classroomsById.value.toMutableMap()
                nextMap[roomId] = nextRoom
                _classroomsById.value = nextMap
                saveCachedClassrooms(nextMap.values.toList())

                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "classrooms/$roomId", e, TAG)
                withContext(Dispatchers.Main) {
                    onError("Не удалось сохранить описание: ${e.localizedMessage ?: "ошибка"}")
                }
            }
        }
    }

    private fun emptyStarCounts(): Map<String, Int> = mapOf(
        "1" to 0, "2" to 0, "3" to 0, "4" to 0, "5" to 0
    )

    private fun normalizedStarCounts(raw: Map<String, Int>?): Map<String, Int> = mapOf(
        "1" to (raw?.get("1") ?: 0).coerceAtLeast(0),
        "2" to (raw?.get("2") ?: 0).coerceAtLeast(0),
        "3" to (raw?.get("3") ?: 0).coerceAtLeast(0),
        "4" to (raw?.get("4") ?: 0).coerceAtLeast(0),
        "5" to (raw?.get("5") ?: 0).coerceAtLeast(0)
    )

    private fun photoToMap(photo: ClassroomPhoto): Map<String, Any> = mapOf(
        "id" to photo.id,
        "url" to photo.url,
        "uploaderId" to photo.uploaderId,
        "uploaderName" to photo.uploaderName,
        "createdAtEpochMs" to photo.createdAtEpochMs
    )

    private fun classroomToMap(room: ClassroomInfo): Map<String, Any> = mapOf(
        "id" to room.id,
        "roomName" to room.roomName,
        "description" to room.description,
        "photos" to room.photos.map { photoToMap(it) },
        "averageRating" to room.averageRating,
        "ratingsCount" to room.ratingsCount,
        "starCounts" to normalizedStarCounts(room.starCounts),
        "updatedAtEpochMs" to room.updatedAtEpochMs
    )

    private fun parseClassroomFromMap(docId: String, data: Map<String, Any>): ClassroomInfo {
        val rawCounts = (data["starCounts"] as? Map<*, *>)?.entries?.associate { (k, v) ->
            k.toString() to ((v as? Number)?.toInt() ?: 0).coerceAtLeast(0)
        }
        val photosList = (data["photos"] as? List<*>)?.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val url = (m["url"] as? String)?.trim().orEmpty()
            if (url.isBlank()) return@mapNotNull null
            ClassroomPhoto(
                id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                url = url,
                uploaderId = (m["uploaderId"] as? String).orEmpty(),
                uploaderName = (m["uploaderName"] as? String).orEmpty(),
                createdAtEpochMs = (m["createdAtEpochMs"] as? Number)?.toLong() ?: 0L
            )
        }.orEmpty()
        return ClassroomInfo(
            id = (data["id"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
            roomName = (data["roomName"] as? String).orEmpty(),
            description = (data["description"] as? String).orEmpty(),
            photos = photosList,
            averageRating = ((data["averageRating"] as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 5.0),
            ratingsCount = ((data["ratingsCount"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            starCounts = normalizedStarCounts(rawCounts),
            updatedAtEpochMs = (data["updatedAtEpochMs"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun loadCachedClassrooms() {
        val raw = sharedPrefs?.getString(KEY_CACHED_CLASSROOMS, null) ?: return
        try {
            val arr = JSONArray(raw)
            val map = mutableMapOf<String, ClassroomInfo>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val photos = mutableListOf<ClassroomPhoto>()
                val photosArr = obj.optJSONArray("photos")
                if (photosArr != null) {
                    for (j in 0 until photosArr.length()) {
                        val p = photosArr.optJSONObject(j) ?: continue
                        val url = p.optString("url")
                        if (url.isNotBlank()) {
                            photos.add(
                                ClassroomPhoto(
                                    id = p.optString("id"),
                                    url = url,
                                    uploaderId = p.optString("uploaderId"),
                                    uploaderName = p.optString("uploaderName"),
                                    createdAtEpochMs = p.optLong("createdAtEpochMs", 0L)
                                )
                            )
                        }
                    }
                }
                val countsObj = obj.optJSONObject("starCounts")
                val counts = mapOf(
                    "1" to (countsObj?.optInt("1", 0) ?: 0),
                    "2" to (countsObj?.optInt("2", 0) ?: 0),
                    "3" to (countsObj?.optInt("3", 0) ?: 0),
                    "4" to (countsObj?.optInt("4", 0) ?: 0),
                    "5" to (countsObj?.optInt("5", 0) ?: 0)
                )
                val info = ClassroomInfo(
                    id = obj.optString("id"),
                    roomName = obj.optString("roomName"),
                    description = obj.optString("description"),
                    photos = photos,
                    averageRating = obj.optDouble("averageRating", 0.0),
                    ratingsCount = obj.optInt("ratingsCount", 0),
                    starCounts = counts,
                    updatedAtEpochMs = obj.optLong("updatedAtEpochMs", 0L)
                )
                if (info.id.isNotBlank()) {
                    map[info.id] = info
                }
            }
            if (_classroomsById.value.isEmpty() && map.isNotEmpty()) {
                _classroomsById.value = map
            }
        } catch (_: Exception) {}
    }

    private fun saveCachedClassrooms(list: List<ClassroomInfo>) {
        try {
            val arr = JSONArray()
            list.forEach { room ->
                val obj = JSONObject().apply {
                    put("id", room.id)
                    put("roomName", room.roomName)
                    put("description", room.description)
                    put("averageRating", room.averageRating)
                    put("ratingsCount", room.ratingsCount)
                    put("updatedAtEpochMs", room.updatedAtEpochMs)
                    val countsObj = JSONObject()
                    normalizedStarCounts(room.starCounts).forEach { (k, v) -> countsObj.put(k, v) }
                    put("starCounts", countsObj)
                    val photosArr = JSONArray()
                    room.photos.forEach { p ->
                        photosArr.put(
                            JSONObject().apply {
                                put("id", p.id)
                                put("url", p.url)
                                put("uploaderId", p.uploaderId)
                                put("uploaderName", p.uploaderName)
                                put("createdAtEpochMs", p.createdAtEpochMs)
                            }
                        )
                    }
                    put("photos", photosArr)
                }
                arr.put(obj)
            }
            sharedPrefs?.edit()?.putString(KEY_CACHED_CLASSROOMS, arr.toString())?.apply()
        } catch (_: Exception) {}
    }

    private fun loadCachedMyRatings() {
        val raw = sharedPrefs?.getString(KEY_CACHED_MY_RATINGS, null) ?: return
        try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optInt(k, 0)
                if (v in 1..5) map[k] = v
            }
            if (_myRatingsByRoomId.value.isEmpty() && map.isNotEmpty()) {
                _myRatingsByRoomId.value = map
            }
        } catch (_: Exception) {}
    }

    private fun saveCachedMyRatings(map: Map<String, Int>) {
        try {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            sharedPrefs?.edit()?.putString(KEY_CACHED_MY_RATINGS, obj.toString())?.apply()
        } catch (_: Exception) {}
    }
}
