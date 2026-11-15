package app.topor.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

object Routes {
    const val AMOUNT = "amount"
    const val WHAT = "what"
    const val HISTORY = "history"
    const val CHART = "chart"
    const val RECURRING = "recurring"
    const val INBOX = "inbox"
    const val SETTINGS = "settings?needRates=false"
    const val SETTINGS_NEED_RATES = "settings?needRates=true"
    fun edit(id: Long) = "edit/$id"
    fun receipt(id: Long) = "receipt/$id"
    fun recurring(id: Long) = "recurring/$id"
    fun inbox(id: Long) = "inbox/$id"
}

@Composable
fun AppNav() {
    val nav = rememberNavController()
    // One entry state for both entry screens, kept while the activity lives.
    val entry: EntryViewModel = viewModel()

    NavHost(nav, startDestination = Routes.AMOUNT) {
        composable(Routes.AMOUNT) {
            AmountScreen(
                vm = entry,
                onNext = { nav.navigate(Routes.WHAT) { launchSingleTop = true } },
                onOpen = { route -> nav.navigate(route) { launchSingleTop = true } },
                onReceipt = { id -> nav.navigate(Routes.receipt(id)) { launchSingleTop = true } },
            )
        }
        composable(Routes.WHAT) {
            WhatScreen(
                vm = entry,
                onBack = { nav.popBackStack() },
                onSaved = { nav.popBackStack(Routes.AMOUNT, inclusive = false) },
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(onBack = { nav.popBackStack() }, onEdit = { id -> nav.navigate(Routes.edit(id)) { launchSingleTop = true } })
        }
        composable("edit/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entryStack ->
            EditExpenseScreen(id = entryStack.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() })
        }
        composable(Routes.CHART) {
            ChartScreen(onBack = { nav.popBackStack() }, onSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } })
        }
        composable(Routes.INBOX) {
            InboxScreen(onBack = { nav.popBackStack() }, onEdit = { id -> nav.navigate(Routes.inbox(id)) { launchSingleTop = true } })
        }
        composable("inbox/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entryStack ->
            InboxEditScreen(id = entryStack.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() })
        }
        composable(Routes.RECURRING) {
            RecurringScreen(onBack = { nav.popBackStack() }, onEdit = { id -> nav.navigate(Routes.recurring(id)) { launchSingleTop = true } })
        }
        composable("recurring/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entryStack ->
            RecurringEditScreen(id = entryStack.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() })
        }
        composable(
            "settings?needRates={needRates}",
            arguments = listOf(navArgument("needRates") { type = NavType.BoolType; defaultValue = false }),
        ) { entryStack ->
            SettingsScreen(needRates = entryStack.arguments?.getBoolean("needRates") ?: false, onBack = { nav.popBackStack() })
        }
        composable("receipt/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entryStack ->
            ReceiptScreen(
                id = entryStack.arguments?.getLong("id") ?: 0L,
                onBack = { nav.popBackStack() },
                onSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
            )
        }
    }
}
