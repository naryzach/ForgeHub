package com.naryzach.forgehub.ui.navigation

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.model.ServerAccount
import com.naryzach.forgehub.data.storage.Accounts
import com.naryzach.forgehub.data.storage.AuthPreferences
import com.naryzach.forgehub.ui.components.SignOutDialog
import com.naryzach.forgehub.ui.screens.auth.LoginScreen
import com.naryzach.forgehub.ui.screens.auth.LoginViewModel
import com.naryzach.forgehub.ui.screens.home.HomeScreen
import com.naryzach.forgehub.ui.screens.home.HomeViewModel
import com.naryzach.forgehub.ui.screens.repo.RepoScreen
import com.naryzach.forgehub.ui.screens.repo.RepoTab
import com.naryzach.forgehub.ui.screens.repo.RepoViewModel
import com.naryzach.forgehub.ui.screens.settings.SettingsScreen
import kotlinx.coroutines.launch

private fun ServerAccount.client() = ForgejoApiClient(serverUrl, token)

/** Going back twice in a row must not close the first screen. */
private fun NavHostController.back() {
    if (previousBackStackEntry != null) popBackStack()
}

private fun NavHostController.startWith(route: String) = navigate(route) { popUpTo(graph.id) { inclusive = true } }

@Composable
fun NavGraph(accounts: Accounts, preferences: AuthPreferences) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val active = accounts.active
    val start = rememberSaveable { if (active == null) Screen.Login.route else Screen.Home.route }
    var signingOut by rememberSaveable { mutableStateOf<String?>(null) }

    val select: (String) -> Unit = { id -> scope.launch { preferences.switchAccount(id) } }
    val open: (String) -> Unit = { route -> navController.navigate(route) { launchSingleTop = true } }

    NavHost(navController = navController, startDestination = start) {
        composable(
            route = Screen.Login.route,
            arguments = listOf(navArgument("address") { type = NavType.StringType; defaultValue = "" })
        ) { entry ->
            LoginScreen(
                viewModel = viewModel { LoginViewModel(preferences, entry.arguments!!.getString("address")!!) },
                onDone = { navController.startWith(Screen.Home.route) },
                onBack = if (navController.previousBackStackEntry == null) null else navController::back
            )
        }
        composable(Screen.Home.route) {
            if (active != null) {
                HomeScreen(
                    // Another account, or a new token, needs its own list.
                    viewModel = viewModel(key = "${active.id} ${active.token.hashCode()}") { HomeViewModel(active.client()) },
                    account = active,
                    accounts = accounts,
                    onRepoClick = { owner, repo, releases -> open(Screen.Repo.route(owner, repo, if (releases) RepoTab.RELEASES else RepoTab.README)) },
                    onSelectAccount = select,
                    onAddAccount = { open(Screen.Login.route()) },
                    onSignInAgain = { open(Screen.Login.route(active.serverUrl)) },
                    onSignOut = { signingOut = it },
                    onSettingsClick = { open(Screen.Settings.route) }
                )
            }
        }
        composable(
            route = Screen.Repo.route,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
                navArgument("tab") { type = NavType.StringType; defaultValue = RepoTab.README.name }
            )
        ) { entry ->
            val arguments = entry.arguments!!
            if (active != null) {
                RepoScreen(
                    viewModel = viewModel { RepoViewModel(active.client(), arguments.getString("owner")!!, arguments.getString("repo")!!) },
                    host = active.hostDisplayName,
                    firstTab = RepoTab.valueOf(arguments.getString("tab")!!),
                    onBack = navController::back
                )
            }
        }
        composable(Screen.Settings.route) {
            val context = LocalContext.current
            SettingsScreen(
                accounts = accounts,
                version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() },
                onBackClick = navController::back,
                onAddAccount = { open(Screen.Login.route()) },
                onSelectAccount = select,
                onSignOut = { signingOut = it }
            )
        }
    }

    // Signed out of the last server.
    LaunchedEffect(active == null) {
        if (active == null && navController.currentDestination?.route != Screen.Login.route) navController.startWith(Screen.Login.route())
    }

    accounts.all.firstOrNull { it.id == signingOut }?.let { account ->
        SignOutDialog(
            account = account,
            onSignOut = {
                signingOut = null
                scope.launch { preferences.removeAccount(account.id) }
            },
            onDismiss = { signingOut = null }
        )
    }
}
