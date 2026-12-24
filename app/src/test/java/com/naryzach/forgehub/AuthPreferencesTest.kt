package com.naryzach.forgehub

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.naryzach.forgehub.data.model.User
import com.naryzach.forgehub.data.storage.AuthPreferences
import com.naryzach.forgehub.data.storage.SecretCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AuthPreferencesTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var store: DataStore<Preferences>
    private lateinit var preferences: AuthPreferences

    private object Backwards : SecretCipher {
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(encrypted: String) = if (encrypted == "lost") error("The key is gone") else encrypted.reversed()
    }

    private val savedAccounts = stringPreferencesKey("server_accounts_json")

    @Before
    fun open() {
        store = PreferenceDataStoreFactory.create(scope = scope) { folder.newFolder().resolve("accounts.preferences_pb") }
        preferences = AuthPreferences(store, Backwards)
    }

    @After
    fun close() = scope.cancel()

    private suspend fun raw() = store.data.first()[savedAccounts].orEmpty()
    private suspend fun now() = preferences.accounts.first()

    @Test
    fun signingInTwiceReplacesTheToken() = runBlocking {
        preferences.save("https://git.example.com/", "first", User(login = "ada", fullName = "Ada"))
        preferences.save("http://nas:3000", "other", User(login = "ada"))
        val id = now().all.first().id
        preferences.save("https://git.example.com", "second", User(login = "Ada"))
        assertEquals(listOf("second", "other"), now().all.map { it.token })
        assertEquals(id, now().active!!.id)
        assertFalse(raw(), "second" in raw() || "other" in raw())
    }

    @Test
    fun signingOutShowsTheNextServer() = runBlocking {
        preferences.save("https://a.example.com", "a", User(login = "ada"))
        preferences.save("https://b.example.com", "b", User(login = "ada"))
        assertEquals("b", now().active!!.token)
        preferences.removeAccount(now().active!!.id)
        assertEquals("a", now().active!!.token)
        preferences.removeAccount(now().active!!.id)
        assertNull(now().active)
        assertTrue(now().all.isEmpty())
    }

    @Test
    fun tokensOfOlderVersionsAreEncrypted() = runBlocking {
        store.edit { it[savedAccounts] = """[{"id":"1","serverUrl":"https://git.example.com","token":"plain","username":"ada","fullName":null}]""" }
        assertEquals("plain", now().active!!.token)
        preferences.encryptOldTokens()
        assertFalse("\"plain\"" in raw())
        assertEquals("plain", now().active!!.token)
        val once = raw()
        preferences.encryptOldTokens()
        assertEquals(once, raw())
    }

    @Test
    fun whatCannotBeReadStaysAsItIs() = runBlocking {
        store.edit { it[savedAccounts] = """[{"id":"1","kind":"of a later version"},{"id":"2","serverUrl":"https://b.example.com","token":"encrypted:lost","username":"ada"}]""" }
        assertEquals(listOf("" to "2"), now().all.map { it.token to it.id })
        preferences.save("https://c.example.com", "c", User(login = "ada"))
        assertTrue(raw(), "of a later version" in raw() && "encrypted:lost" in raw())
        store.edit { it[savedAccounts] = "not json" }
        assertTrue(now().all.isEmpty())
    }
}
