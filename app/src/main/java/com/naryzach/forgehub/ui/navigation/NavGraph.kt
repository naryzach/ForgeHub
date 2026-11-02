package com.naryzach.forgehub.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.naryzach.forgehub.data.model.ServerAccount
import com.naryzach.forgehub.data.storage.AuthPreferences
import com.naryzach.forgehub.ui.screens.auth.LoginScreen
import com.naryzach.forgehub.ui.screens.home.HomeScreen
import com.naryzach.forgehub.ui.screens.repo.RepoDetailScreen
import com.naryzach.forgehub.ui.screens.settings.SettingsScreen
import kotlinx.coroutines.launch

@Composable
fun NavGraph(
    activeAccount: ServerAccount?,
    accounts: List<ServerAccount>,
    authPrefs: AuthPreferences
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val startDestination = if (activeAccount != null) Screen.Home.route else Screen.Login.route

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Screen.Login.route) {
            LoginScreen(
                authPrefs = authPrefs,
                onLoginSuccess = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                },
                onBack = if (accounts.isNotEmpty()) {
                    { navController.popBackStack() }
                } else null
            )
        }

        composable(Screen.Home.route) {
            if (activeAccount != null) {
                HomeScreen(
                    activeAccount = activeAccount,
                    accounts = accounts,
                    onRepoClick = { owner, repo, tab ->
                        navController.navigate(Screen.RepoDetail.createRoute(owner, repo, tab))
                    },
                    onSelectAccount = { acc ->
                        scope.launch {
                            authPrefs.switchAccount(acc.id)
                        }
                    },
                    onAddNewAccount = {
                        navController.navigate(Screen.Login.route)
                    },
                    onDeleteAccount = { acc ->
                        scope.launch {
                            authPrefs.removeAccount(acc.id)
                        }
                    },
                    onSettingsClick = {
                        navController.navigate(Screen.Settings.route)
                    }
                )
            } else {
                LoginScreen(
                    authPrefs = authPrefs,
                    onLoginSuccess = {
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Login.route) { inclusive = true }
                        }
                    }
                )
            }
        }

        composable(
            route = Screen.RepoDetail.route,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
                navArgument("tab") {
                    type = NavType.IntType
                    defaultValue = 0
                }
            )
        ) { backStackEntry ->
            val owner = backStackEntry.arguments?.getString("owner") ?: ""
            val repo = backStackEntry.arguments?.getString("repo") ?: ""
            val tab = backStackEntry.arguments?.getInt("tab") ?: 0

            if (activeAccount != null) {
                RepoDetailScreen(
                    owner = owner,
                    repoName = repo,
                    initialTab = tab,
                    serverAccount = activeAccount,
                    onBackClick = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.Settings.route) {
            if (activeAccount != null) {
                SettingsScreen(
                    activeAccount = activeAccount,
                    accounts = accounts,
                    authPrefs = authPrefs,
                    onBackClick = { navController.popBackStack() },
                    onAddServerClick = { navController.navigate(Screen.Login.route) },
                    onSelectAccount = { acc ->
                        scope.launch {
                            authPrefs.switchAccount(acc.id)
                        }
                    },
                    onLogoutCurrent = {
                        scope.launch {
                            authPrefs.removeAccount(activeAccount.id)
                            if (accounts.size <= 1) {
                                navController.navigate(Screen.Login.route) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        }
                    }
                )
            }
        }
    }
}
