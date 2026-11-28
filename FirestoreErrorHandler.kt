package com.example.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class OperationType {
    GET,
    LIST,
    CREATE,
    UPDATE,
    DELETE,
    WRITE,
    LISTEN
}

data class FirestoreErrorInfo(
    val operation: OperationType,
    val path: String,
    val code: String,
    val message: String,
    val isPermissionDenied: Boolean,
    val timestampEpochMs: Long = System.currentTimeMillis()
)

object FirestoreErrorHandler {

    private const val TAG = "FirestoreSync"

    private val _lastError = MutableStateFlow<FirestoreErrorInfo?>(null)
    val lastError: StateFlow<FirestoreErrorInfo?> = _lastError.asStateFlow()

    fun isPermissionDenied(error: Throwable?): Boolean {
        val fsEx = error as? FirebaseFirestoreException ?: return false
        return fsEx.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    }

    fun handle(
        operation: OperationType,
        path: String,
        error: Throwable,
        sourceTag: String = TAG
    ): FirestoreErrorInfo {
        val fsEx = error as? FirebaseFirestoreException
        val codeName = fsEx?.code?.name ?: error.javaClass.simpleName
        val permDenied = fsEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        val authUser = try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Throwable) {
            null
        }

        val info = FirestoreErrorInfo(
            operation = operation,
            path = path,
            code = codeName,
            message = error.localizedMessage ?: error.message ?: "Firestore error",
            isPermissionDenied = permDenied
        )

        Log.e(
            sourceTag,
            "Firestore error op=${operation.name} path=$path code=$codeName uid=${authUser?.uid ?: "null"} emailVerified=${authUser?.isEmailVerified ?: false} msg=${info.message}",
            error
        )

        _lastError.value = info
        return info
    }

    fun clearError(path: String? = null) {
        val current = _lastError.value ?: return
        if (path == null || current.path == path) {
            _lastError.value = null
        }
    }
}
