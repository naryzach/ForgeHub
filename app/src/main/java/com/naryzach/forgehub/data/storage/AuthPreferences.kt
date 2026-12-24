package com.naryzach.forgehub.data.storage

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.naryzach.forgehub.data.model.ServerAccount
import com.naryzach.forgehub.data.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.IOException

private val Context.dataStore by preferencesDataStore(
    name = "forgehub_auth_v2",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class Accounts(val all: List<ServerAccount>, val active: ServerAccount?)

/**
 * The servers the user signed in to. Their tokens are encrypted.
 *
 * Every change is made to the saved text itself, one account at a time. An entry that this version cannot read, or a
 * token that cannot be decrypted right now, stays as it is when another account is changed.
 */
class AuthPreferences(private val store: DataStore<Preferences>, private val cipher: SecretCipher) {
    constructor(context: Context) : this(context.applicationContext.dataStore, KeystoreCipher())

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    val accounts: Flow<Accounts> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            Log.w(TAG, "The accounts cannot be read", e)
            emit(emptyPreferences())
        }
        .map { it[ACCOUNTS].orEmpty() to it[ACTIVE_ID] }
        .distinctUntilChanged()
        .map { (saved, activeId) ->
            val all = rows(saved).mapNotNull { row ->
                runCatching { json.decodeFromJsonElement<ServerAccount>(row.mapToken(::open)) }.getOrNull()
            }.distinctBy { it.id }
            Accounts(all, all.firstOrNull { it.id == activeId } ?: all.firstOrNull())
        }
        .flowOn(Dispatchers.Default)

    /** Adds an account and makes it the active one. Signing in once more only replaces the token. */
    suspend fun save(serverUrl: String, token: String, user: User) {
        change { rows, _ ->
            val url = serverUrl.trim().trimEnd('/')
            val index = rows.indexOfFirst { it.isFor(url, user.login) }
            val new = ServerAccount(serverUrl = url, token = token.trim(), username = user.login, fullName = user.fullName, avatarUrl = user.avatarUrl)
            val account = rows.getOrNull(index)?.text("id")?.let { new.copy(id = it) } ?: new
            val row = json.encodeToJsonElement(account).jsonObject.mapToken(::seal)
            (if (index < 0) rows + row else rows.toMutableList().also { it[index] = row }) to account.id
        }
    }

    suspend fun switchAccount(accountId: String) = change { rows, _ -> rows to accountId }

    suspend fun removeAccount(accountId: String) = change { rows, active ->
        rows.filterNot { it.text("id") == accountId } to active.takeIf { it != accountId }
    }

    /** Older versions saved the tokens as plain text. */
    suspend fun encryptOldTokens() = change { rows, active -> rows.map { it.mapToken(::seal) } to active }

    private suspend fun change(change: (List<JsonObject>, String?) -> Pair<List<JsonObject>, String?>) {
        withContext(Dispatchers.Default) {
            store.edit { prefs ->
                val rows = rows(prefs[ACCOUNTS].orEmpty())
                val (newRows, active) = change(rows, prefs[ACTIVE_ID])
                if (newRows != rows) prefs[ACCOUNTS] = JsonArray(newRows).toString()
                if (active == null) prefs.remove(ACTIVE_ID) else prefs[ACTIVE_ID] = active
            }
        }
    }

    private fun rows(saved: String): List<JsonObject> =
        runCatching { (json.parseToJsonElement(saved) as JsonArray).filterIsInstance<JsonObject>() }.getOrDefault(emptyList())

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.isFor(url: String, username: String) =
        text("serverUrl")?.trim()?.trimEnd('/').equals(url, ignoreCase = true) && text("username").equals(username, ignoreCase = true)

    private fun JsonObject.mapToken(change: (String) -> String): JsonObject {
        val token = text("token")
        return if (token.isNullOrEmpty()) this else JsonObject(this + ("token" to JsonPrimitive(change(token))))
    }

    private fun seal(token: String): String = if (token.startsWith(SEALED)) token else SEALED + cipher.encrypt(token)

    /** Empty if it was encrypted on another phone. The server then asks to sign in again. */
    private fun open(token: String): String {
        if (!token.startsWith(SEALED)) return token
        return try {
            cipher.decrypt(token.removePrefix(SEALED))
        } catch (e: Exception) {
            Log.w(TAG, "A token cannot be decrypted", e)
            ""
        }
    }

    private companion object {
        const val TAG = "AuthPreferences"
        const val SEALED = "encrypted:"
        val ACCOUNTS = stringPreferencesKey("server_accounts_json")
        val ACTIVE_ID = stringPreferencesKey("active_account_id")
    }
}
