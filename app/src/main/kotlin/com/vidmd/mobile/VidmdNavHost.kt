package com.vidmd.mobile

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vidmd.mobile.browser.BrowserScreen
import com.vidmd.mobile.player.PlayerScreen
import com.vidmd.mobile.settings.SettingsScreen
import java.net.URLDecoder
import java.net.URLEncoder

private const val ROUTE_BROWSER = "browser"
private const val ROUTE_PLAYER = "player/{encodedPath}"
private const val ROUTE_SETTINGS = "settings"
private const val ARG_ENCODED_PATH = "encodedPath"
private const val CHARSET = "UTF-8"

@Composable
fun VidmdNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = ROUTE_BROWSER) {
        composable(ROUTE_BROWSER) {
            BrowserScreen(
                onOpenVideo = { path ->
                    val encoded = URLEncoder.encode(path, CHARSET)
                    navController.navigate("player/$encoded")
                },
            )
        }
        composable(
            route = ROUTE_PLAYER,
            arguments = listOf(navArgument(ARG_ENCODED_PATH) { type = NavType.StringType }),
        ) { backStackEntry ->
            val encoded = backStackEntry.arguments?.getString(ARG_ENCODED_PATH).orEmpty()
            PlayerScreen(
                path = URLDecoder.decode(encoded, CHARSET),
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
