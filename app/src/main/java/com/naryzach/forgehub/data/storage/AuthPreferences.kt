package com.naryzach.forgehub.data.storage

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.naryzach.forgehub.data.model.ServerAccount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "forgehub_auth_v2")

class AuthPreferences(private val context: Context) {
    companion object {
        private val KEY_ACCOUNTS_JSON = stringPreferencesKey("server_accounts_json")
        private val KEY_ACTIVE_ACCOUNT_ID = stringPreferencesKey("active_account_id")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    val accountsFlow: Flow<List<ServerAccount>> = context.dataStore.data.map { prefs ->
        val rawJson = prefs[KEY_ACCOUNTS_JSON]
        if (!rawJson.isNullOrBlank()) {
            try {
                json.decodeFromString<List<ServerAccount>>(rawJson)
            } catch (e: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    val activeAccountFlow: Flow<ServerAccount?> = context.dataStore.data.map { prefs ->
        val activeId = prefs[KEY_ACTIVE_ACCOUNT_ID]
        val rawJson = prefs[KEY_ACCOUNTS_JSON]
        if (!rawJson.isNullOrBlank()) {
            try {
                val list = json.decodeFromString<List<ServerAccount>>(rawJson)
                list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }
    }

    suspend fun addOrUpdateAccount(
        serverUrl: String,
        token: String,
        username: String,
        fullName: String? = null,
        avatarUrl: String? = null
    ): ServerAccount {
        val cleanUrl = serverUrl.trim().trimEnd('/')
        var savedAccount: ServerAccount? = null

        context.dataStore.edit { prefs ->
            val rawJson = prefs[KEY_ACCOUNTS_JSON]
            val existingList = if (!rawJson.isNullOrBlank()) {
                try {
                    json.decodeFromString<List<ServerAccount>>(rawJson).toMutableList()
                } catch (e: Exception) {
                    mutableListOf()
                }
            } else {
                mutableListOf()
            }

            // Check if server & username already exists
            val existingIndex = existingList.indexOfFirst {
                it.cleanServerUrl.equals(cleanUrl, ignoreCase = true) &&
                        it.username.equals(username, ignoreCase = true)
            }

            val account = if (existingIndex >= 0) {
                val updated = existingList[existingIndex].copy(
                    token = token.trim(),
                    fullName = fullName ?: existingList[existingIndex].fullName,
                    avatarUrl = avatarUrl ?: existingList[existingIndex].avatarUrl
                )
                existingList[existingIndex] = updated
                updated
            } else {
                val newAcc = ServerAccount(
                    serverUrl = cleanUrl,
                    token = token.trim(),
                    username = username.trim(),
                    fullName = fullName,
                    avatarUrl = avatarUrl
                )
                existingList.add(newAcc)
                newAcc
            }

            savedAccount = account
            prefs[KEY_ACCOUNTS_JSON] = json.encodeToString(existingList)
            prefs[KEY_ACTIVE_ACCOUNT_ID] = account.id
        }

        return savedAccount ?: ServerAccount(serverUrl = cleanUrl, token = token, username = username)
    }

    suspend fun switchAccount(accountId: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_ACCOUNT_ID] = accountId
        }
    }

    suspend fun removeAccount(accountId: String) {
        context.dataStore.edit { prefs ->
            val rawJson = prefs[KEY_ACCOUNTS_JSON]
            if (!rawJson.isNullOrBlank()) {
                val list = try {
                    json.decodeFromString<List<ServerAccount>>(rawJson).filter { it.id != accountId }
                } catch (e: Exception) {
                    emptyList()
                }
                prefs[KEY_ACCOUNTS_JSON] = json.encodeToString(list)
                if (prefs[KEY_ACTIVE_ACCOUNT_ID] == accountId) {
                    prefs[KEY_ACTIVE_ACCOUNT_ID] = list.firstOrNull()?.id ?: ""
                }
            }
        }
    }

    suspend fun clearAll() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_ACCOUNTS_JSON)
            prefs.remove(KEY_ACTIVE_ACCOUNT_ID)
        }
    }
}
