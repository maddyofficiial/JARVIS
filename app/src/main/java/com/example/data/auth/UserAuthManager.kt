package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Manages Google Sign-In authentication via Jetpack Credential Manager and Firebase Auth.
 * Exclusively uses Google Sign-In (GetSignInWithGoogleOption for interactive sign-in and
 * GetGoogleIdOption in a separate request for silent auto-sign-in).
 */
class UserAuthManager(
    context: Context,
    private val auth: FirebaseAuth = Firebase.auth,
    private val credentialManager: CredentialManager = CredentialManager.create(context.applicationContext)
) {
    private val appContext: Context = context.applicationContext

    val currentUser: FirebaseUser?
        get() = auth.currentUser

    val currentUserId: String?
        get() = auth.currentUser?.uid

    fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Vault resources.")
    }

    /**
     * Reactive Flow of the current authenticated FirebaseUser.
     */
    fun observeAuthState(): Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser)
        }
        auth.addAuthStateListener(listener)
        awaitClose {
            auth.removeAuthStateListener(listener)
        }
    }

    /**
     * Silent auto sign-in on startup using GetGoogleIdOption in a single-option request.
     */
    suspend fun attemptSilentSignIn(activityOrContext: Context = appContext): Result<FirebaseUser> {
        auth.currentUser?.let { existingUser ->
            return Result.success(existingUser)
        }

        val webClientId = try {
            appContext.getString(R.string.default_web_client_id)
        } catch (e: Exception) {
            return Result.failure(IllegalStateException("Missing default_web_client_id resource", e))
        }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(true)
            .build()

        // One option per request keeps Credential Manager responsive on API 36
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val result = credentialManager.getCredential(activityOrContext, request)
            handleCredentialResult(result.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Interactive Google Sign-In triggered by user tap using GetSignInWithGoogleOption
     * in a dedicated single-option GetCredentialRequest.
     */
    suspend fun signInWithGoogleInteractive(
        activityContext: Context,
        onCancelled: () -> Unit = {}
    ): Result<FirebaseUser> {
        val webClientId = try {
            activityContext.getString(R.string.default_web_client_id)
        } catch (e: Exception) {
            return Result.failure(
                IllegalStateException("Google Sign-In configuration missing: default_web_client_id not found", e)
            )
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val hostContext = (activityContext as? Activity) ?: activityContext
            val result = credentialManager.getCredential(hostContext, request)
            handleCredentialResult(result.credential)
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            onCancelled()
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Interactive Google Sign-In failed", e)
            Result.failure(e)
        }
    }

    private suspend fun handleCredentialResult(credential: androidx.credentials.Credential): Result<FirebaseUser> {
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
            val authResult = auth.signInWithCredential(firebaseCredential).await()
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Firebase sign-in succeeded but user was null"))
            return Result.success(user)
        }
        return Result.failure(IllegalStateException("Unexpected credential type: ${credential.type}"))
    }

    /**
     * Clears Credential Manager state first inside NonCancellable before signing out of FirebaseAuth.
     */
    suspend fun signOut() {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                auth.signOut()
            }
        }
    }

    fun launchSignOut(scope: CoroutineScope, onSignOutComplete: () -> Unit = {}) {
        scope.launch {
            signOut()
            onSignOutComplete()
        }
    }

    private companion object {
        const val TAG = "UserAuthManager"
    }
}
