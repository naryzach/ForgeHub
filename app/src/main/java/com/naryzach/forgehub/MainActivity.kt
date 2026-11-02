package com.naryzach.forgehub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.naryzach.forgehub.data.storage.AuthPreferences
import com.naryzach.forgehub.ui.navigation.NavGraph
import com.naryzach.forgehub.ui.theme.ForgeHubTheme

class MainActivity : ComponentActivity() {

    private lateinit var authPreferences: AuthPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authPreferences = AuthPreferences(applicationContext)

        setContent {
            ForgeHubTheme {
                val activeAccount by authPreferences.activeAccountFlow.collectAsState(initial = null)
                val accounts by authPreferences.accountsFlow.collectAsState(initial = emptyList())

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NavGraph(
                        activeAccount = activeAccount,
                        accounts = accounts,
                        authPrefs = authPreferences
                    )
                }
            }
        }
    }
}
