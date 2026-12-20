package com.example.student_wallet.feature.group.sync

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

sealed interface GoogleOidcResult {
    data class Success(val idToken: String) : GoogleOidcResult
    data object Cancelled : GoogleOidcResult
    data class Error(val message: String) : GoogleOidcResult
}

/**
 * Launches Android Credential Manager with Google Identity (OpenID Connect)
 * and returns the signed Google ID Token for backend verification (`POST /api/auth/google`).
 */
object GoogleOidcSignInHelper {

    suspend fun requestGoogleIdToken(
        activityContext: Context,
        webClientId: String,
    ): GoogleOidcResult {
        val cleanedClientId = webClientId.trim()
        if (cleanedClientId.isBlank()) {
            return GoogleOidcResult.Error(
                "Server chưa cấu hình GOOGLE_WEB_CLIENT_ID trong .env.",
            )
        }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(cleanedClientId)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val credentialManager = CredentialManager.create(activityContext)
            val result = credentialManager.getCredential(
                context = activityContext,
                request = request,
            )
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                GoogleOidcResult.Success(googleIdTokenCredential.idToken)
            } else {
                GoogleOidcResult.Error("Không nhận được Google ID Token hợp lệ từ thiết bị.")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleOidcResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleOidcResult.Error(
                "Không tìm thấy tài khoản Google khả dụng trên máy (hoặc SHA-1 / Web Client ID chưa khớp).",
            )
        } catch (e: GoogleIdTokenParsingException) {
            GoogleOidcResult.Error("Không đọc được Google ID Token: ${e.message}")
        } catch (e: GetCredentialException) {
            GoogleOidcResult.Error(e.errorMessage?.toString() ?: e.message ?: "Đăng nhập Google thất bại.")
        } catch (e: Exception) {
            GoogleOidcResult.Error(e.message ?: "Đăng nhập Google thất bại.")
        }
    }
}
