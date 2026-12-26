package com.naryzach.forgehub.ui.navigation

import android.net.Uri
import com.naryzach.forgehub.ui.screens.repo.RepoTab

sealed class Screen(val route: String) {
    data object Login : Screen("login?address={address}") {
        fun route(address: String = "") = "login?address=${Uri.encode(address)}"
    }
    data object Home : Screen("home")
    data object Settings : Screen("settings")
    data object Repo : Screen("repo/{owner}/{repo}?tab={tab}") {
        fun route(owner: String, repo: String, tab: RepoTab) = "repo/${Uri.encode(owner)}/${Uri.encode(repo)}?tab=${tab.name}"
    }
}
