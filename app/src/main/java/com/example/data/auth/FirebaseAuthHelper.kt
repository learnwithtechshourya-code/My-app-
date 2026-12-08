package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.model.AuthProvider
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class VerifiedAccount(
    val uid: String,
    val displayName: String,
    val email: String,
    val provider: AuthProvider
)

sealed class AuthOutcome {
    data class Success(val account: VerifiedAccount) : AuthOutcome()
    data class Cancelled(val message: String) : AuthOutcome()
    data class Error(val message: String) : AuthOutcome()
}

object FirebaseAuthHelper {

    private const val TAG = "Auth"

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun readWebClientId(context: Context): String? {
        return try {
            context.getString(R.string.default_web_client_id).takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun getCurrentSignedInAccount(): VerifiedAccount? {
        val user = try {
            Firebase.auth.currentUser
        } catch (_: Exception) {
            null
        } ?: return null

        val isGoogleUser = user.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
        if (!isGoogleUser) return null

        val email = extractEmail(user) ?: return null
        val displayName = extractDisplayName(user, email)
        return VerifiedAccount(
            uid = user.uid,
            displayName = displayName,
            email = email,
            provider = AuthProvider.GOOGLE
        )
    }

    suspend fun attemptSilentGoogleSignIn(context: Context): VerifiedAccount? {
        getCurrentSignedInAccount()?.let { return it }

        val clientId = readWebClientId(context) ?: return null
        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val result = credentialManager.getCredential(context, request)
            val cred = result.credential
            if (cred is CustomCredential &&
                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                val firebaseResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(googleCred.idToken, null))
                    .await()
                val user = firebaseResult.user ?: return null
                val email = user.email?.takeIf { it.isNotBlank() }
                    ?: googleCred.id.takeIf { it.isNotBlank() }
                    ?: return null
                val name = user.displayName?.takeIf { it.isNotBlank() }
                    ?: googleCred.displayName?.takeIf { it.isNotBlank() }
                    ?: email.substringBefore("@")
                VerifiedAccount(
                    uid = user.uid,
                    displayName = name,
                    email = email,
                    provider = AuthProvider.GOOGLE
                )
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun signInWithGoogle(context: Context): AuthOutcome {
        val activity = context.findActivity()
            ?: return AuthOutcome.Error("Unable to find an active window for Google Sign-In.")
        val clientId = readWebClientId(context)
            ?: return AuthOutcome.Error(
                "Google Sign-In configuration missing (default_web_client_id not found)."
            )

        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential &&
                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                val firebaseResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(googleCred.idToken, null))
                    .await()
                val user = firebaseResult.user
                    ?: return AuthOutcome.Error("Google Sign-In completed without a user profile.")
                val email = user.email?.takeIf { it.isNotBlank() }
                    ?: googleCred.id.takeIf { it.isNotBlank() }
                    ?: return AuthOutcome.Error("Google account did not provide an email address.")
                val name = user.displayName?.takeIf { it.isNotBlank() }
                    ?: googleCred.displayName?.takeIf { it.isNotBlank() }
                    ?: email.substringBefore("@")

                AuthOutcome.Success(
                    VerifiedAccount(
                        uid = user.uid,
                        displayName = name,
                        email = email,
                        provider = AuthProvider.GOOGLE
                    )
                )
            } else {
                AuthOutcome.Error("Unexpected credential type returned by Google Sign-In.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            AuthOutcome.Cancelled("Google Sign-In was cancelled. Select a Google account to continue.")
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google accounts available on device: ${e.message}", e)
            AuthOutcome.Error("No Google account found on this device. Add a Google account in Android Settings.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            AuthOutcome.Error(e.localizedMessage ?: "Google Sign-In failed.")
        }
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            try {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                try {
                    Firebase.auth.signOut()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to sign out Firebase Auth: ${e.message}")
                }
            }
        }
    }

    private fun extractEmail(user: FirebaseUser): String? {
        return user.email?.takeIf { it.isNotBlank() }
            ?: user.providerData.firstNotNullOfOrNull { info ->
                info.email?.takeIf { it.isNotBlank() }
            }
    }

    private fun extractDisplayName(
        user: FirebaseUser,
        email: String
    ): String {
        return user.displayName?.takeIf { it.isNotBlank() }
            ?: user.providerData.firstNotNullOfOrNull { info ->
                info.displayName?.takeIf { it.isNotBlank() }
            }
            ?: email.substringBefore("@")
    }
}
