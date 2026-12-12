package com.rush.flashcards.data.drive

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.os.Build

sealed class TokenResult {
    data class Success(val token: String, val accountName: String) : TokenResult()
    data class NeedsUserConsent(val intent: Intent, val accountName: String) : TokenResult()
    data class Error(val message: String, val needsAccountSelection: Boolean = false) : TokenResult()
}

class GoogleDriveAuthHelper(private val context: Context) {

    companion object {
        const val DRIVE_AUTH_TOKEN_TYPE = "oauth2:https://www.googleapis.com/auth/drive"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }

    fun createChooseAccountIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(GOOGLE_ACCOUNT_TYPE),
                null,
                null,
                null,
                null
            )
        } else {
            @Suppress("DEPRECATION")
            AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf(GOOGLE_ACCOUNT_TYPE),
                false,
                null,
                null,
                null,
                null
            )
        }
    }

    fun acquireToken(preferredAccountName: String?): TokenResult {
        val am = AccountManager.get(context)
        val accounts = runCatching { am.getAccountsByType(GOOGLE_ACCOUNT_TYPE) }.getOrNull().orEmpty()
        val account: Account? = when {
            preferredAccountName != null -> accounts.firstOrNull { it.name.equals(preferredAccountName, ignoreCase = true) }
                ?: Account(preferredAccountName, GOOGLE_ACCOUNT_TYPE)
            accounts.size == 1 -> accounts.first()
            else -> null
        }

        if (account == null) {
            return TokenResult.Error(
                message = "Select a Google account to connect Google Drive.",
                needsAccountSelection = true
            )
        }

        return try {
            @Suppress("DEPRECATION")
            val future = am.getAuthToken(account, DRIVE_AUTH_TOKEN_TYPE, null, false, null, null)
            val bundle = future.result
            val consentIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bundle.getParcelable(AccountManager.KEY_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                bundle.getParcelable(AccountManager.KEY_INTENT)
            }
            if (consentIntent != null) {
                TokenResult.NeedsUserConsent(consentIntent, account.name)
            } else {
                val token = bundle.getString(AccountManager.KEY_AUTHTOKEN)
                if (!token.isNullOrBlank()) {
                    TokenResult.Success(token, account.name)
                } else {
                    TokenResult.Error("Unable to obtain Google Drive access token.", needsAccountSelection = true)
                }
            }
        } catch (e: Exception) {
            TokenResult.Error(
                message = e.localizedMessage ?: "Google account authentication failed.",
                needsAccountSelection = false
            )
        }
    }

    fun invalidateToken(token: String) {
        runCatching {
            AccountManager.get(context).invalidateAuthToken(GOOGLE_ACCOUNT_TYPE, token)
        }
    }
}
