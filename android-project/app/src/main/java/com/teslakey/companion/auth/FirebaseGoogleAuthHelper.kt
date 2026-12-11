package com.teslakey.companion.auth

import android.app.Activity
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.OAuthProvider

data class GoogleAuthUser(
    val email: String,
    val displayName: String,
    val idToken: String?
)

/**
 * Firebase Auth Google Sign-In via standard `OAuthProvider("google.com")` and
 * `startActivityForSignInWithProvider` (Chrome Custom Tabs via `androidx.browser`).
 *
 * Does NOT use CredentialManager or GoogleSignInOptions, so no SHA-1 fingerprint is required
 * and Google Sign-In works automatically across any debug or release build.
 */
object FirebaseGoogleAuthHelper {

    const val GOOGLE_PROVIDER_ID = "google.com"

    fun buildGoogleProvider(): OAuthProvider {
        return OAuthProvider.newBuilder(GOOGLE_PROVIDER_ID)
            .setScopes(listOf("email", "profile"))
            .addCustomParameter("prompt", "select_account")
            .build()
    }

    fun isFirebaseInitialized(context: Context): Boolean {
        if (FirebaseApp.getApps(context).isNotEmpty()) return true
        return runCatching { FirebaseApp.initializeApp(context) != null }.getOrDefault(false)
    }

    fun syncExistingUser(
        context: Context,
        onSignedIn: (GoogleAuthUser) -> Unit
    ) {
        if (!isFirebaseInitialized(context)) return
        val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return
        val email = currentUser.email?.trim().orEmpty()
        if (email.isEmpty()) return
        val displayName = currentUser.displayName?.trim().orEmpty()
        currentUser.getIdToken(false)
            .addOnCompleteListener { task ->
                val token = if (task.isSuccessful) task.result?.token?.trim() else null
                onSignedIn(GoogleAuthUser(email = email, displayName = displayName, idToken = token))
            }
    }

    fun checkPendingAuthResult(
        context: Context,
        onSuccess: (GoogleAuthUser) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isFirebaseInitialized(context)) return
        val pendingTask = runCatching { FirebaseAuth.getInstance().pendingAuthResult }.getOrNull() ?: return
        pendingTask
            .addOnSuccessListener { result ->
                resolveAuthResult(result, onSuccess, onError)
            }
            .addOnFailureListener { exc ->
                onError(exc.localizedMessage ?: "Google sign-in failed")
            }
    }

    fun startGoogleSignIn(
        activity: Activity,
        onSuccess: (GoogleAuthUser) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isFirebaseInitialized(activity)) {
            onError("Firebase config (google-services.json) is not present in this build.")
            return
        }

        val auth = runCatching { FirebaseAuth.getInstance() }.getOrElse { exc ->
            onError(exc.localizedMessage ?: "Firebase Auth is unavailable")
            return
        }

        val pendingTask = auth.pendingAuthResult
        if (pendingTask != null) {
            pendingTask
                .addOnSuccessListener { result ->
                    resolveAuthResult(result, onSuccess, onError)
                }
                .addOnFailureListener { exc ->
                    onError(exc.localizedMessage ?: "Google sign-in failed")
                }
            return
        }

        val provider = buildGoogleProvider()
        auth.startActivityForSignInWithProvider(activity, provider)
            .addOnSuccessListener { result ->
                resolveAuthResult(result, onSuccess, onError)
            }
            .addOnFailureListener { exc ->
                onError(exc.localizedMessage ?: "Google sign-in cancelled or failed")
            }
    }

    fun signOut(context: Context) {
        if (!isFirebaseInitialized(context)) return
        runCatching { FirebaseAuth.getInstance().signOut() }
    }

    private fun resolveAuthResult(
        result: AuthResult,
        onSuccess: (GoogleAuthUser) -> Unit,
        onError: (String) -> Unit
    ) {
        val user = result.user
        val email = user?.email?.trim().orEmpty()
        if (user == null || email.isEmpty()) {
            onError("Google account email was not returned.")
            return
        }
        val displayName = user.displayName?.trim().orEmpty()
        user.getIdToken(false)
            .addOnCompleteListener { tokenTask ->
                val token = if (tokenTask.isSuccessful) tokenTask.result?.token?.trim() else null
                onSuccess(
                    GoogleAuthUser(
                        email = email,
                        displayName = displayName,
                        idToken = token
                    )
                )
            }
    }
}
