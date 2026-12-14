package com.fitnesslink.fit.ui.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.fitnesslink.fit.ui.home.EditDashboardScreen
import com.fitnesslink.fit.ui.home.HomeDashboardRoutes

/** Home Dashboard PRD §14: Edit Dashboard (and its Add Cards library). */
fun NavGraphBuilder.homeDashboardRoutes(navController: NavHostController) {
    composable(
        HomeDashboardRoutes.EDIT,
        arguments = listOf(navArgument("library") { type = NavType.IntType; defaultValue = 0 })
    ) { entry ->
        EditDashboardScreen(
            startInLibrary = entry.arguments?.getInt("library") == 1,
            onClose = { navController.popBackStack() }
        )
    }
}
