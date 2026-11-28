package com.example.data.remote

import android.content.Context
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings

/**
 * Centralized Firestore provider guaranteeing that every call targets the
 * named project database (`R.string.firestore_database_id`) and initializes
 * offline persistent cache settings exactly once.
 */
object FirestoreProvider {

    @Volatile
    private var cacheConfigured = false

    fun isFirebaseAvailable(context: Context?): Boolean {
        if (context == null) return false
        return try {
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    fun currentAuthUser(context: Context?): FirebaseUser? {
        if (!isFirebaseAvailable(context)) return null
        return try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Throwable) {
            null
        }
    }

    fun getDb(context: Context): FirebaseFirestore {
        val dbId = context.getString(R.string.firestore_database_id).trim()
        val db = FirebaseFirestore.getInstance(dbId)
        if (!cacheConfigured) {
            synchronized(this) {
                if (!cacheConfigured) {
                    try {
                        val settings = FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(
                                PersistentCacheSettings.newBuilder().build()
                            )
                            .build()
                        db.firestoreSettings = settings
                    } catch (_: IllegalStateException) {
                        // Firestore already started before settings call; safe to continue.
                    } catch (_: Throwable) {
                    }
                    cacheConfigured = true
                }
            }
        }
        return db
    }
}
