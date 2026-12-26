package com.naryzach.forgehub.ui.screens.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.api.ForgejoException
import com.naryzach.forgehub.data.api.parseServerUrl
import com.naryzach.forgehub.data.storage.AuthPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** What was typed stays when the phone is turned, and is never written to its storage. */
/** @param known The address of a server to sign in to again. */
class LoginViewModel(private val accounts: AuthPreferences, known: String = "") : ViewModel() {
    var address by mutableStateOf(known)
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var code by mutableStateOf("")
    var token by mutableStateOf("")

    /** The server that answered, null as long as its address is being asked for. */
    var server by mutableStateOf<String?>(null)
        private set
    var version by mutableStateOf("")
        private set
    var needsCode by mutableStateOf(false)
        private set
    var isBusy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var isDone by mutableStateOf(false)
        private set

    init {
        if (known.isNotEmpty()) connect()
    }

    fun clearError() {
        error = null
    }

    fun connect() {
        val url = parseServerUrl(address)?.toString()?.trimEnd('/')
        if (url == null) {
            error = if (address.isBlank()) "Enter the address of your server." else "This is not an address of a server."
            return
        }
        attempt {
            version = ForgejoApiClient(url, "").getVersion().getOrThrow()
            server = url
        }
    }

    fun changeServer() {
        server = null
        error = null
        needsCode = false
        password = ""
        code = ""
        token = ""
    }

    /** Lets the server make a token for this app. The password is not kept. */
    fun signIn(phone: String) {
        val url = server ?: return
        if (username.isBlank() || password.isEmpty()) {
            error = "Enter your user name and your password."
            return
        }
        attempt {
            // The server wants another name for every token.
            val name = "ForgeHub on $phone, ${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)}"
            finish(url, ForgejoApiClient(url, "").createAccessToken(username.trim(), password, code, name).getOrThrow().sha1)
        }
    }

    fun useToken() {
        val url = server ?: return
        if (token.isBlank()) {
            error = "Paste the token first."
            return
        }
        attempt {
            try {
                finish(url, token.trim())
            } catch (e: ForgejoException) {
                if (e.code == 401) throw ForgejoException("The server does not accept this token. Is it complete?", e.code)
                throw e
            }
        }
    }

    /** Only an account that works is saved, under the name the server uses for it. */
    private suspend fun finish(url: String, token: String) {
        accounts.save(url, token, ForgejoApiClient(url, token).getCurrentUser().getOrThrow())
        password = ""
        code = ""
        this.token = ""
        isDone = true
    }

    private fun attempt(action: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true
        error = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ForgejoException) {
                if (e.needsCode) needsCode = true
                // The first time this is a question, not a mistake.
                error = if (e.needsCode && code.isEmpty()) null else e.message
            } catch (e: Exception) {
                error = "This phone cannot save the token (${e.javaClass.simpleName})."
            } finally {
                isBusy = false
            }
        }
    }
}
