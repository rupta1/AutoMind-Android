package com.ruhxmind.app.security

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.util.UUID
import kotlinx.coroutines.tasks.await

/**
 * Firebase account and owner-scoped device registration.
 * No device identifiers, contacts, or location are uploaded by this class.
 */
class FirebaseAccountRepository(context: Context) {
    private val appContext = context.applicationContext
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()

    data class AccountState(
        val signedIn: Boolean,
        val email: String?,
        val emailVerified: Boolean
    )

    fun state(): AccountState {
        val user = auth.currentUser
        return AccountState(user != null, user?.email, user?.isEmailVerified == true)
    }

    suspend fun register(email: String, password: String) {
        require(email.isNotBlank()) { "Enter an email address." }
        require(password.length >= 8) { "Use at least 8 characters for the password." }
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        result.user?.sendEmailVerification()?.await()
            ?: error("Account was created, but verification email could not be requested.")
    }

    suspend fun signIn(email: String, password: String) {
        require(email.isNotBlank() && password.isNotEmpty()) { "Enter your email and password." }
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun resendVerification() {
        val user = auth.currentUser ?: error("Sign in first.")
        user.reload().await()
        if (!user.isEmailVerified) user.sendEmailVerification().await()
    }

    suspend fun refreshVerification(): Boolean {
        val user = auth.currentUser ?: return false
        user.reload().await()
        return user.isEmailVerified
    }

    suspend fun registerCurrentDevice(): String {
        val user = auth.currentUser ?: error("Sign in before registering this device.")
        user.reload().await()
        check(user.isEmailVerified) { "Verify your email before registering this device." }

        val prefs = appContext.getSharedPreferences("thieftether_device_identity", Context.MODE_PRIVATE)
        val deviceId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("device_id", it).commit()) { "Could not save device identity." }
        }
        val version = runCatching {
            val info: PackageInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toString() else info.versionCode.toString()
        }.getOrDefault("unknown")

        val device = hashMapOf(
            "deviceId" to deviceId,
            "platform" to "android",
            "appVersion" to version,
            "sdkInt" to Build.VERSION.SDK_INT,
            "registeredAt" to FieldValue.serverTimestamp(),
            "lastSeenAt" to FieldValue.serverTimestamp()
        )
        val deviceRef = db.collection("users").document(user.uid)
            .collection("devices").document(deviceId)
        val existing = deviceRef.get().await()
        if (existing.exists()) {
            deviceRef.update("lastSeenAt", FieldValue.serverTimestamp()).await()
        } else {
            deviceRef.set(device).await()
        }
        return deviceId
    }

    suspend fun signOut() {
        auth.signOut()
    }
}
