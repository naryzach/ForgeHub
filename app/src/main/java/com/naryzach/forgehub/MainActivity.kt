package com.naryzach.forgehub

import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.naryzach.forgehub.data.storage.Accounts
import com.naryzach.forgehub.data.storage.AuthPreferences
import com.naryzach.forgehub.ui.components.openInBrowser
import com.naryzach.forgehub.ui.navigation.NavGraph
import com.naryzach.forgehub.ui.theme.ForgeHubTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppViewModel(application: Application) : AndroidViewModel(application) {
    val preferences = AuthPreferences(application)

    /** Null until they are read, which is not the same as being signed out. */
    val accounts: StateFlow<Accounts?> = preferences.accounts.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            // Without a working key store the tokens stay as they are, and usable.
            runCatching { preferences.encryptOldTokens() }.onFailure { Log.w("ForgeHub", "The tokens cannot be encrypted", it) }
        }
    }
}

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ForgeHubTheme {
                val accounts by viewModel.accounts.collectAsStateWithLifecycle()
                val browser = remember {
                    object : UriHandler {
                        override fun openUri(uri: String) = openInBrowser(this@MainActivity, uri)
                    }
                }
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(LocalUriHandler provides browser) {
                        accounts?.let { NavGraph(it, viewModel.preferences) }
                    }
                }
            }
        }
    }
}
