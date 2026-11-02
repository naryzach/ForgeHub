package com.naryzach.forgehub.ui.navigation

sealed class Screen(val route: String) {
    object Login : Screen("login")
    object Home : Screen("home")
    object Settings : Screen("settings")
    object RepoDetail : Screen("repo/{owner}/{repo}?tab={tab}") {
        fun createRoute(owner: String, repo: String, tab: Int = 0): String {
            return "repo/$owner/$repo?tab=$tab"
        }
    }
}
