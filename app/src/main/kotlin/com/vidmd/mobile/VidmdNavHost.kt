package com.vidmd.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vidmd.mobile.browser.BrowserScreen
import com.vidmd.mobile.player.PlayerScreen
import com.vidmd.mobile.settings.SettingsScreen

private const val ROUTE_BROWSER = "browser"
private const val ROUTE_PLAYER = "player/{encodedPath}"
private const val ROUTE_SETTINGS = "settings"
private const val ARG_ENCODED_PATH = "encodedPath"

@Composable
fun VidmdNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = ROUTE_BROWSER) {
        composable(ROUTE_BROWSER) {
            BrowserScreen(
                onOpenVideo = { path -> navController.navigate("player/${NavPathCodec.encode(path)}") },
            )
        }
        composable(
            route = ROUTE_PLAYER,
            arguments = listOf(navArgument(ARG_ENCODED_PATH) { type = NavType.StringType }),
        ) { backStackEntry ->
            val path = NavPathCodec.decode(backStackEntry.arguments?.getString(ARG_ENCODED_PATH).orEmpty())
            if (path == null) {
                // Can't happen with routes built by NavPathCodec.encode — just don't crash.
                LaunchedEffect(Unit) { navController.popBackStack() }
                return@composable
            }
            PlayerScreen(
                path = path,
                // BrowserScreen is still on the back stack with its ViewModel intact, still
                // showing the folder this video was opened from — popping back to it is enough,
                // no need to thread a "start dir" argument through.
                onBrowse = { navController.popBackStack() },
                onSettings = { navController.navigate(ROUTE_SETTINGS) },
            )
        }
        composable(ROUTE_SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
