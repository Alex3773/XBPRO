package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.*
import com.example.data.remote.FirestoreErrorHandler
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType
import com.example.util.HbkNotificationHelper
import com.example.util.NewsMediaResolver
import com.google.firebase.firestore.FieldValue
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
import java.text.SimpleDateFormat
import java.util.*

object AppNewsRepository {

    private const val TAG = "AppNewsRepository"
    private const val KEY_CACHED_NEWS = "cached_app_news_json"

    private val newsDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru"))
    }

    private var appContext: Context? = null
    private var sharedPrefs: SharedPreferences? = null

    private val _allNewsList = MutableStateFlow<List<AppNewsPost>>(emptyList())
    val allNewsList: StateFlow<List<AppNewsPost>> = _allNewsList.asStateFlow()

    private val _publishedNewsList = MutableStateFlow<List<AppNewsPost>>(emptyList())
    val publishedNewsList: StateFlow<List<AppNewsPost>> = _publishedNewsList.asStateFlow()

    private val _draftNewsList = MutableStateFlow<List<AppNewsPost>>(emptyList())
    val draftNewsList: StateFlow<List<AppNewsPost>> = _draftNewsList.asStateFlow()

    private val _readNewsIds = MutableStateFlow<Set<String>>(emptySet())
    val readNewsIds: StateFlow<Set<String>> = _readNewsIds.asStateFlow()

    private val _unreadNewsCount = MutableStateFlow(0)
    val unreadNewsCount: StateFlow<Int> = _unreadNewsCount.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private var newsListener: ListenerRegistration? = null
    private var lastListenerWasModerator: Boolean? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        sharedPrefs = appCtx.getSharedPreferences("hbk_app_news_prefs", Context.MODE_PRIVATE)

        val savedReadIds = sharedPrefs?.getStringSet("read_news_ids", emptySet()) ?: emptySet()
        if (_readNewsIds.value != savedReadIds) {
            _readNewsIds.value = savedReadIds
        }

        loadCachedNews()
        refreshListener()
    }

    fun refreshListener(force: Boolean = false) {
        val ctx = appContext ?: return
        if (!FirestoreProvider.isFirebaseAvailable(ctx)) return
        val authUser = FirestoreProvider.currentAuthUser(ctx)
        if (authUser == null) {
            detachListeners()
            return
        }
        val isModerator = isUserDeveloper()
        if (!force && newsListener != null && lastListenerWasModerator == isModerator) return
        loadFirestoreNews(forcePublishedOnly = false)
    }

    fun detachListeners() {
        try {
            newsListener?.remove()
        } catch (_: Exception) {}
        newsListener = null
        lastListenerWasModerator = null
        _isLoading.value = false
    }

    fun isUserDeveloper(): Boolean {
        val currentProfile = HbkRepository.userProfile.value
        val curEmail = currentProfile.email.lowercase().trim()
        val authEmail = FirestoreProvider.currentAuthUser(appContext)?.email?.lowercase()?.trim().orEmpty()

        return curEmail == HbkRepository.DEVELOPER_EMAIL.lowercase() ||
            authEmail == HbkRepository.DEVELOPER_EMAIL.lowercase() ||
            curEmail == HbkRepository.ADMIN_EMAIL_2.lowercase() ||
            authEmail == HbkRepository.ADMIN_EMAIL_2.lowercase() ||
            currentProfile.isDeveloper ||
            currentProfile.isAdmin ||
            currentProfile.userRole.canPublishNews
    }

    private fun updateNewsState(posts: List<AppNewsPost>, persistCache: Boolean = true) {
        val sorted = posts.sortedByDescending { it.createdAtEpochMs }
        _allNewsList.value = sorted
        _publishedNewsList.value = sorted.filter { it.isPublished }
        _draftNewsList.value = sorted.filter { !it.isPublished }

        val readSet = _readNewsIds.value
        _unreadNewsCount.value = _publishedNewsList.value.count { it.id !in readSet }

        if (persistCache) {
            saveCachedNews(sorted)
        }
    }

    fun markNewsAsRead(newsId: String) {
        val updatedSet = _readNewsIds.value + newsId
        _readNewsIds.value = updatedSet
        sharedPrefs?.edit()?.putStringSet("read_news_ids", updatedSet)?.apply()
        _unreadNewsCount.value = _publishedNewsList.value.count { it.id !in updatedSet }
    }

    fun markAllAsRead() {
        val allPublishedIds = _publishedNewsList.value.map { it.id }.toSet()
        val updatedSet = _readNewsIds.value + allPublishedIds
        _readNewsIds.value = updatedSet
        sharedPrefs?.edit()?.putStringSet("read_news_ids", updatedSet)?.apply()
        _unreadNewsCount.value = 0
    }

    fun saveNewsPost(
        post: AppNewsPost,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!isUserDeveloper()) {
            onError("Доступ запрещен: публикация новостей доступна модераторам и выше")
            return
        }
        val context = appContext
        if (context == null || FirestoreProvider.currentAuthUser(context) == null) {
            onError("Требуется авторизация для публикации новости")
            return
        }

        val formattedDate = if (post.publishedAtFormatted.isNotBlank()) post.publishedAtFormatted
        else (newsDateFormatter.get() ?: SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru"))).format(Date(post.createdAtEpochMs))

        val finalPost = post.copy(
            publishedAtFormatted = formattedDate,
            youtubeVideoId = NewsMediaResolver.extractYouTubeVideoId(post.youtubeUrl)
        )

        val previousList = _allNewsList.value
        val current = previousList.toMutableList()
        val existingIndex = current.indexOfFirst { it.id == finalPost.id }
        if (existingIndex >= 0) {
            current[existingIndex] = finalPost
        } else {
            current.add(0, finalPost)
        }
        updateNewsState(current)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val docData = mutableMapOf<String, Any>(
                    "id" to finalPost.id,
                    "title" to finalPost.title,
                    "content" to finalPost.content,
                    "category" to finalPost.category,
                    "photos" to finalPost.photos,
                    "videoUrl" to (finalPost.videoUrl ?: ""),
                    "youtubeUrl" to (finalPost.youtubeUrl ?: ""),
                    "youtubeVideoId" to (finalPost.youtubeVideoId ?: ""),
                    "authorName" to finalPost.authorName,
                    "authorEmail" to finalPost.authorEmail,
                    "authorRole" to finalPost.authorRole,
                    "isPublished" to finalPost.isPublished,
                    "isImportant" to finalPost.isImportant,
                    "createdAtEpochMs" to finalPost.createdAtEpochMs,
                    "publishedAtFormatted" to finalPost.publishedAtFormatted,
                    "viewsCount" to finalPost.viewsCount,
                    "likedUserIds" to finalPost.likedUserIds,
                    "commentsCount" to finalPost.commentsCount,
                    "mediaEmbeds" to finalPost.mediaEmbeds.map { embed ->
                        mapOf(
                            "id" to embed.id,
                            "platform" to embed.platform.name,
                            "contentType" to embed.contentType.name,
                            "originalUrl" to embed.originalUrl,
                            "resolvedMediaUrl" to (embed.resolvedMediaUrl ?: ""),
                            "embedUrl" to (embed.embedUrl ?: ""),
                            "thumbnailUrl" to (embed.thumbnailUrl ?: ""),
                            "title" to (embed.title ?: ""),
                            "description" to (embed.description ?: ""),
                            "status" to embed.status.name,
                            "localFilePath" to (embed.localFilePath ?: "")
                        )
                    }
                )

                finalPost.interactiveMiniApp?.let { miniApp ->
                    docData["interactiveMiniApp"] = mapOf(
                        "type" to miniApp.type.name,
                        "title" to miniApp.title,
                        "question" to miniApp.question,
                        "options" to miniApp.options,
                        "correctOptionIndex" to miniApp.correctOptionIndex,
                        "explanation" to miniApp.explanation,
                        "steps" to miniApp.steps,
                        "votedUserIds" to miniApp.votedUserIds,
                        "acknowledgedUserIds" to miniApp.acknowledgedUserIds
                    )
                }

                db.collection("app_news").document(finalPost.id).set(docData).await()
                if (finalPost.isPublished) {
                    HbkNotificationHelper.showSystemNotification(
                        context = context,
                        title = "Новости колледжа: ${finalPost.title}",
                        message = finalPost.content.take(120),
                        category = NotificationCategory.NEWS,
                        targetScreen = "news",
                        targetId = finalPost.id
                    )
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.WRITE, "app_news/${finalPost.id}", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError(e.localizedMessage ?: "Ошибка сохранения новости")
                }
            }
        }
    }

    fun deleteNewsPost(
        newsId: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!isUserDeveloper()) {
            onError("Доступ запрещен: действие разрешено модераторам и выше")
            return
        }
        val context = appContext
        if (context == null || FirestoreProvider.currentAuthUser(context) == null) {
            onError("Требуется авторизация")
            return
        }

        val previousList = _allNewsList.value
        updateNewsState(previousList.filter { it.id != newsId })

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("app_news").document(newsId).delete().await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.DELETE, "app_news/$newsId", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError(e.localizedMessage ?: "Ошибка удаления новости")
                }
            }
        }
    }

    fun togglePublishStatus(
        newsId: String,
        isPublished: Boolean,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!isUserDeveloper()) {
            onError("Доступ запрещен: действие разрешено модераторам и выше")
            return
        }
        val context = appContext
        if (context == null || FirestoreProvider.currentAuthUser(context) == null) {
            onError("Требуется авторизация")
            return
        }

        val previousList = _allNewsList.value
        updateNewsState(previousList.map {
            if (it.id == newsId) it.copy(isPublished = isPublished) else it
        })

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("app_news").document(newsId).update("isPublished", isPublished).await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.UPDATE, "app_news/$newsId", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError(e.localizedMessage ?: "Ошибка изменения статуса публикации")
                }
            }
        }
    }

    fun voteInMiniApp(
        newsId: String,
        optionIndex: Int,
        userId: String,
        onError: (String) -> Unit = {}
    ) {
        val authUid = FirestoreProvider.currentAuthUser(appContext)?.uid ?: userId
        if (authUid.isBlank()) return
        val previousList = _allNewsList.value
        val post = previousList.firstOrNull { it.id == newsId } ?: return
        val miniApp = post.interactiveMiniApp ?: return
        if (authUid in miniApp.votedUserIds || userId in miniApp.votedUserIds) return

        val updatedVotedUsers = (miniApp.votedUserIds + authUid).distinct()
        val updatedMiniApp = miniApp.copy(votedUserIds = updatedVotedUsers)

        val updatedPost = post.copy(interactiveMiniApp = updatedMiniApp)
        updatePostMiniAppInStorage(updatedPost)

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("app_news").document(newsId)
                    .update("interactiveMiniApp.votedUserIds", updatedVotedUsers)
                    .await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.UPDATE, "app_news/$newsId", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError("Не удалось сохранить голос")
                }
            }
        }
    }

    fun acknowledgeMiniApp(
        newsId: String,
        userId: String,
        onError: (String) -> Unit = {}
    ) {
        val authUid = FirestoreProvider.currentAuthUser(appContext)?.uid ?: userId
        if (authUid.isBlank()) return
        val previousList = _allNewsList.value
        val post = previousList.firstOrNull { it.id == newsId } ?: return
        val miniApp = post.interactiveMiniApp ?: return
        if (authUid in miniApp.acknowledgedUserIds || userId in miniApp.acknowledgedUserIds) return

        val updatedAckUsers = (miniApp.acknowledgedUserIds + authUid).distinct()
        val updatedMiniApp = miniApp.copy(acknowledgedUserIds = updatedAckUsers)

        val updatedPost = post.copy(interactiveMiniApp = updatedMiniApp)
        updatePostMiniAppInStorage(updatedPost)

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                db.collection("app_news").document(newsId)
                    .update("interactiveMiniApp.acknowledgedUserIds", updatedAckUsers)
                    .await()
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.UPDATE, "app_news/$newsId", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError("Не удалось подтвердить ознакомление")
                }
            }
        }
    }

    private fun updatePostMiniAppInStorage(post: AppNewsPost) {
        val current = _allNewsList.value.map { if (it.id == post.id) post else it }
        updateNewsState(current)
    }

    private fun loadFirestoreNews(forcePublishedOnly: Boolean) {
        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        try {
            try { newsListener?.remove() } catch (_: Exception) {}
            newsListener = null

            val isModerator = !forcePublishedOnly && isUserDeveloper()
            lastListenerWasModerator = isModerator
            _isLoading.value = _allNewsList.value.isEmpty()

            val db = FirestoreProvider.getDb(context)
            val query = if (isModerator) {
                db.collection("app_news")
            } else {
                db.collection("app_news").whereEqualTo("isPublished", true)
            }

            newsListener = query.addSnapshotListener { snapshot, error ->
                _isLoading.value = false
                if (error != null) {
                    FirestoreErrorHandler.handle(OperationType.LISTEN, "app_news", error, TAG)
                    try { newsListener?.remove() } catch (_: Exception) {}
                    newsListener = null
                    lastListenerWasModerator = null

                    if (isModerator && FirestoreErrorHandler.isPermissionDenied(error)) {
                        loadFirestoreNews(forcePublishedOnly = true)
                    }
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener

                FirestoreErrorHandler.clearError("app_news")
                val loaded = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    parseNewsDoc(doc.id, data)
                }

                if (forcePublishedOnly || !isModerator) {
                    val preservedDrafts = _allNewsList.value.filter { !it.isPublished }
                    updateNewsState(loaded + preservedDrafts)
                } else {
                    updateNewsState(loaded)
                }
            }
        } catch (e: Exception) {
            _isLoading.value = false
            newsListener = null
            lastListenerWasModerator = null
            FirestoreErrorHandler.handle(OperationType.LISTEN, "app_news", e, TAG)
        }
    }

    private fun parseNewsDoc(docId: String, data: Map<String, Any>): AppNewsPost {
        @Suppress("UNCHECKED_CAST")
        val photoList = (data["photos"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        @Suppress("UNCHECKED_CAST")
        val rawEmbeds = data["mediaEmbeds"] as? List<Map<String, Any>> ?: emptyList()
        val parsedEmbeds = rawEmbeds.mapNotNull { m ->
            try {
                NewsMediaEmbed(
                    id = m["id"] as? String ?: UUID.randomUUID().toString(),
                    platform = try { MediaPlatform.valueOf(m["platform"] as? String ?: "UNKNOWN") } catch (_: Exception) { MediaPlatform.UNKNOWN },
                    contentType = try { MediaContentType.valueOf(m["contentType"] as? String ?: "IMAGE") } catch (_: Exception) { MediaContentType.IMAGE },
                    originalUrl = m["originalUrl"] as? String ?: "",
                    resolvedMediaUrl = (m["resolvedMediaUrl"] as? String)?.ifBlank { null },
                    embedUrl = (m["embedUrl"] as? String)?.ifBlank { null },
                    thumbnailUrl = (m["thumbnailUrl"] as? String)?.ifBlank { null },
                    title = (m["title"] as? String)?.ifBlank { null },
                    description = (m["description"] as? String)?.ifBlank { null },
                    status = try { EmbedStatus.valueOf(m["status"] as? String ?: "AVAILABLE") } catch (_: Exception) { EmbedStatus.AVAILABLE },
                    localFilePath = (m["localFilePath"] as? String)?.ifBlank { null }
                )
            } catch (_: Exception) {
                null
            }
        }

        val likedUsers = (data["likedUserIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

        @Suppress("UNCHECKED_CAST")
        val miniAppData = data["interactiveMiniApp"] as? Map<String, Any>
        val parsedMiniApp = miniAppData?.let { m ->
            try {
                val parsedType = when (m["type"] as? String) {
                    "QUIZ" -> MiniAppType.QUIZ
                    "ACKNOWLEDGE" -> MiniAppType.ACKNOWLEDGE
                    "STEP_GUIDE" -> MiniAppType.STEP_GUIDE
                    else -> null
                }
                if (parsedType == null) {
                    null
                } else {
                    InteractiveMiniApp(
                        type = parsedType,
                        title = m["title"] as? String ?: "",
                        question = m["question"] as? String ?: "",
                        options = (m["options"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        correctOptionIndex = (m["correctOptionIndex"] as? Number)?.toInt() ?: 0,
                        explanation = m["explanation"] as? String ?: "",
                        steps = (m["steps"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        votedUserIds = (m["votedUserIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        acknowledgedUserIds = (m["acknowledgedUserIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

        return AppNewsPost(
            id = docId,
            title = data["title"] as? String ?: "",
            content = data["content"] as? String ?: "",
            category = data["category"] as? String ?: AppNewsCategory.NEWS.title,
            photos = photoList,
            videoUrl = (data["videoUrl"] as? String)?.ifBlank { null },
            youtubeUrl = (data["youtubeUrl"] as? String)?.ifBlank { null },
            youtubeVideoId = (data["youtubeVideoId"] as? String)?.ifBlank { null },
            authorName = data["authorName"] as? String ?: "Разработчик",
            authorEmail = data["authorEmail"] as? String ?: "",
            authorRole = data["authorRole"] as? String ?: "Разработчик",
            isPublished = data["isPublished"] as? Boolean ?: true,
            isImportant = data["isImportant"] as? Boolean ?: false,
            createdAtEpochMs = (data["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            publishedAtFormatted = data["publishedAtFormatted"] as? String ?: "",
            viewsCount = (data["viewsCount"] as? Number)?.toInt() ?: 0,
            likedUserIds = likedUsers,
            commentsCount = (data["commentsCount"] as? Number)?.toInt() ?: 0,
            mediaEmbeds = parsedEmbeds,
            interactiveMiniApp = parsedMiniApp
        )
    }

    fun toggleLike(
        newsId: String,
        userId: String,
        onError: (String) -> Unit = {}
    ) {
        val authUid = FirestoreProvider.currentAuthUser(appContext)?.uid ?: userId
        if (authUid.isBlank()) return
        val previousList = _allNewsList.value
        val post = previousList.firstOrNull { it.id == newsId } ?: return
        val currentlyLiked = authUid in post.likedUserIds || userId in post.likedUserIds
        val updatedLikes = if (currentlyLiked) {
            post.likedUserIds.filterNot { it == authUid || it == userId }
        } else {
            (post.likedUserIds + authUid).distinct()
        }

        val updatedPost = post.copy(likedUserIds = updatedLikes)
        updatePostMiniAppInStorage(updatedPost)

        val context = appContext ?: return
        if (FirestoreProvider.currentAuthUser(context) == null) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val docRef = db.collection("app_news").document(newsId)
                if (currentlyLiked) {
                    docRef.update("likedUserIds", FieldValue.arrayRemove(authUid, userId)).await()
                } else {
                    docRef.update("likedUserIds", FieldValue.arrayUnion(authUid)).await()
                }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.UPDATE, "app_news/$newsId", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError("Не удалось обновить лайк")
                }
            }
        }
    }

    fun addComment(newsId: String, text: String, onSuccess: () -> Unit = {}, onError: (String) -> Unit = {}) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val context = appContext
        val authUid = FirestoreProvider.currentAuthUser(context)?.uid
        if (context == null || authUid.isNullOrBlank()) {
            onError("Требуется авторизация")
            return
        }
        val currentProfile = HbkRepository.userProfile.value
        val commentId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val comment = NewsComment(
            id = commentId,
            postId = newsId,
            authorId = authUid,
            authorName = currentProfile.name.ifBlank { "Студент" },
            authorAvatar = currentProfile.avatarId,
            text = trimmed,
            createdAtEpochMs = now
        )

        val previousList = _allNewsList.value
        val post = previousList.firstOrNull { it.id == newsId }
        if (post != null) {
            updatePostMiniAppInStorage(post.copy(commentsCount = post.commentsCount + 1))
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirestoreProvider.getDb(context)
                val commentData = mapOf(
                    "id" to comment.id,
                    "postId" to comment.postId,
                    "authorId" to comment.authorId,
                    "authorName" to comment.authorName,
                    "authorAvatar" to comment.authorAvatar,
                    "text" to comment.text,
                    "createdAtEpochMs" to comment.createdAtEpochMs
                )
                db.collection("app_news").document(newsId).collection("comments").document(commentId).set(commentData).await()
                db.collection("app_news").document(newsId).update(
                    "commentsCount",
                    FieldValue.increment(1)
                ).await()
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                FirestoreErrorHandler.handle(OperationType.CREATE, "app_news/$newsId/comments/$commentId", e, TAG)
                withContext(Dispatchers.Main) {
                    updateNewsState(previousList)
                    onError(e.localizedMessage ?: "Ошибка отправки комментария")
                }
            }
        }
    }

    fun listenToComments(newsId: String, onCommentsChanged: (List<NewsComment>) -> Unit): ListenerRegistration? {
        val context = appContext ?: return null
        if (FirestoreProvider.currentAuthUser(context) == null) return null
        return try {
            val db = FirestoreProvider.getDb(context)
            db.collection("app_news").document(newsId).collection("comments")
                .orderBy("createdAtEpochMs", Query.Direction.ASCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handle(OperationType.LISTEN, "app_news/$newsId/comments", error, TAG)
                        return@addSnapshotListener
                    }
                    if (snapshot == null) return@addSnapshotListener
                    val list = snapshot.documents.mapNotNull { doc ->
                        val d = doc.data ?: return@mapNotNull null
                        NewsComment(
                            id = doc.id,
                            postId = newsId,
                            authorId = d["authorId"] as? String ?: "",
                            authorName = d["authorName"] as? String ?: "Пользователь",
                            authorAvatar = (d["authorAvatar"] as? String)?.takeIf { it != "default_user" } ?: "",
                            text = d["text"] as? String ?: "",
                            createdAtEpochMs = (d["createdAtEpochMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                        )
                    }
                    onCommentsChanged(list)
                }
        } catch (e: Exception) {
            FirestoreErrorHandler.handle(OperationType.LISTEN, "app_news/$newsId/comments", e, TAG)
            null
        }
    }

    private fun saveCachedNews(posts: List<AppNewsPost>) {
        val prefs = sharedPrefs ?: return
        try {
            val arr = JSONArray()
            posts.forEach { p ->
                val obj = JSONObject().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("content", p.content)
                    put("category", p.category)
                    put("photos", JSONArray(p.photos))
                    put("videoUrl", p.videoUrl ?: "")
                    put("youtubeUrl", p.youtubeUrl ?: "")
                    put("youtubeVideoId", p.youtubeVideoId ?: "")
                    put("authorName", p.authorName)
                    put("authorEmail", p.authorEmail)
                    put("authorRole", p.authorRole)
                    put("isPublished", p.isPublished)
                    put("isImportant", p.isImportant)
                    put("createdAtEpochMs", p.createdAtEpochMs)
                    put("publishedAtFormatted", p.publishedAtFormatted)
                    put("viewsCount", p.viewsCount)
                    put("likedUserIds", JSONArray(p.likedUserIds))
                    put("commentsCount", p.commentsCount)
                    val embedsArr = JSONArray()
                    p.mediaEmbeds.forEach { e ->
                        embedsArr.put(JSONObject().apply {
                            put("id", e.id)
                            put("platform", e.platform.name)
                            put("contentType", e.contentType.name)
                            put("originalUrl", e.originalUrl)
                            put("resolvedMediaUrl", e.resolvedMediaUrl ?: "")
                            put("embedUrl", e.embedUrl ?: "")
                            put("thumbnailUrl", e.thumbnailUrl ?: "")
                            put("title", e.title ?: "")
                            put("description", e.description ?: "")
                            put("status", e.status.name)
                            put("localFilePath", e.localFilePath ?: "")
                        })
                    }
                    put("mediaEmbeds", embedsArr)
                    p.interactiveMiniApp?.let { m ->
                        put("interactiveMiniApp", JSONObject().apply {
                            put("type", m.type.name)
                            put("title", m.title)
                            put("question", m.question)
                            put("options", JSONArray(m.options))
                            put("correctOptionIndex", m.correctOptionIndex)
                            put("explanation", m.explanation)
                            put("steps", JSONArray(m.steps))
                            put("votedUserIds", JSONArray(m.votedUserIds))
                            put("acknowledgedUserIds", JSONArray(m.acknowledgedUserIds))
                        })
                    }
                }
                arr.put(obj)
            }
            prefs.edit().putString(KEY_CACHED_NEWS, arr.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun loadCachedNews() {
        val raw = sharedPrefs?.getString(KEY_CACHED_NEWS, null) ?: return
        if (raw.isBlank()) return
        try {
            val arr = JSONArray(raw)
            val list = mutableListOf<AppNewsPost>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val photos = mutableListOf<String>()
                obj.optJSONArray("photos")?.let { pArr ->
                    for (j in 0 until pArr.length()) {
                        pArr.optString(j).takeIf { it.isNotBlank() }?.let { photos.add(it) }
                    }
                }
                val liked = mutableListOf<String>()
                obj.optJSONArray("likedUserIds")?.let { lArr ->
                    for (j in 0 until lArr.length()) {
                        lArr.optString(j).takeIf { it.isNotBlank() }?.let { liked.add(it) }
                    }
                }
                val embeds = mutableListOf<NewsMediaEmbed>()
                obj.optJSONArray("mediaEmbeds")?.let { eArr ->
                    for (j in 0 until eArr.length()) {
                        val eObj = eArr.optJSONObject(j) ?: continue
                        embeds.add(
                            NewsMediaEmbed(
                                id = eObj.optString("id", UUID.randomUUID().toString()),
                                platform = try { MediaPlatform.valueOf(eObj.optString("platform", "UNKNOWN")) } catch (_: Exception) { MediaPlatform.UNKNOWN },
                                contentType = try { MediaContentType.valueOf(eObj.optString("contentType", "IMAGE")) } catch (_: Exception) { MediaContentType.IMAGE },
                                originalUrl = eObj.optString("originalUrl", ""),
                                resolvedMediaUrl = eObj.optString("resolvedMediaUrl").ifBlank { null },
                                embedUrl = eObj.optString("embedUrl").ifBlank { null },
                                thumbnailUrl = eObj.optString("thumbnailUrl").ifBlank { null },
                                title = eObj.optString("title").ifBlank { null },
                                description = eObj.optString("description").ifBlank { null },
                                status = try { EmbedStatus.valueOf(eObj.optString("status", "AVAILABLE")) } catch (_: Exception) { EmbedStatus.AVAILABLE },
                                localFilePath = eObj.optString("localFilePath").ifBlank { null }
                            )
                        )
                    }
                }
                val miniObj = obj.optJSONObject("interactiveMiniApp")
                val miniApp = miniObj?.let { m ->
                    val type = when (m.optString("type")) {
                        "QUIZ" -> MiniAppType.QUIZ
                        "ACKNOWLEDGE" -> MiniAppType.ACKNOWLEDGE
                        "STEP_GUIDE" -> MiniAppType.STEP_GUIDE
                        else -> null
                    }
                    type?.let {
                        val opts = mutableListOf<String>()
                        m.optJSONArray("options")?.let { oArr -> for (k in 0 until oArr.length()) opts.add(oArr.optString(k)) }
                        val steps = mutableListOf<String>()
                        m.optJSONArray("steps")?.let { sArr -> for (k in 0 until sArr.length()) steps.add(sArr.optString(k)) }
                        val voted = mutableListOf<String>()
                        m.optJSONArray("votedUserIds")?.let { vArr -> for (k in 0 until vArr.length()) voted.add(vArr.optString(k)) }
                        val acked = mutableListOf<String>()
                        m.optJSONArray("acknowledgedUserIds")?.let { aArr -> for (k in 0 until aArr.length()) acked.add(aArr.optString(k)) }
                        InteractiveMiniApp(
                            type = it,
                            title = m.optString("title", ""),
                            question = m.optString("question", ""),
                            options = opts,
                            correctOptionIndex = m.optInt("correctOptionIndex", 0),
                            explanation = m.optString("explanation", ""),
                            steps = steps,
                            votedUserIds = voted,
                            acknowledgedUserIds = acked
                        )
                    }
                }
                list.add(
                    AppNewsPost(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        content = obj.optString("content"),
                        category = obj.optString("category", AppNewsCategory.NEWS.title),
                        photos = photos,
                        videoUrl = obj.optString("videoUrl").ifBlank { null },
                        youtubeUrl = obj.optString("youtubeUrl").ifBlank { null },
                        youtubeVideoId = obj.optString("youtubeVideoId").ifBlank { null },
                        authorName = obj.optString("authorName", "Разработчик"),
                        authorEmail = obj.optString("authorEmail", ""),
                        authorRole = obj.optString("authorRole", "Разработчик"),
                        isPublished = obj.optBoolean("isPublished", true),
                        isImportant = obj.optBoolean("isImportant", false),
                        createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
                        publishedAtFormatted = obj.optString("publishedAtFormatted", ""),
                        viewsCount = obj.optInt("viewsCount", 0),
                        likedUserIds = liked,
                        commentsCount = obj.optInt("commentsCount", 0),
                        mediaEmbeds = embeds,
                        interactiveMiniApp = miniApp
                    )
                )
            }
            if (_allNewsList.value.isEmpty() && list.isNotEmpty()) {
                updateNewsState(list, persistCache = false)
            }
        } catch (_: Exception) {}
    }
}
