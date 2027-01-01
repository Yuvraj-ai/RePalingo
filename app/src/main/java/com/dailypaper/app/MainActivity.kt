package com.dailypaper.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.dailypaper.app.notification.ReminderScheduler
import com.dailypaper.app.ui.MainViewModel
import com.dailypaper.app.ui.screens.HistoryScreen
import com.dailypaper.app.ui.screens.ReaderScreen
import com.dailypaper.app.ui.screens.SettingsScreen
import com.dailypaper.app.ui.screens.StatsScreen
import com.dailypaper.app.ui.screens.TodayScreen
import com.dailypaper.app.ui.theme.RePalingoTheme
import kotlinx.coroutines.launch

private enum class NavTab(val label: String) {
    TODAY("Today"),
    HISTORY("History"),
    STATS("Stats"),
    SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as DailyPaperApp
        MainViewModel.Factory(
            repository = app.repository,
            settings = app.settingsRepository,
            onRescheduleBackground = {
                lifecycleScope.launch {
                    ReminderScheduler.rescheduleAll(applicationContext)
                }
            }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            RePalingoTheme {
                val context = LocalContext.current
                val haptics = LocalHapticFeedback.current
                val todayState by viewModel.todayState.collectAsStateWithLifecycle()
                val streakState by viewModel.streakState.collectAsStateWithLifecycle()
                val readHistory by viewModel.readHistory.collectAsStateWithLifecycle()
                val missedHistory by viewModel.missedHistory.collectAsStateWithLifecycle()
                val allAssignments by viewModel.allAssignments.collectAsStateWithLifecycle()
                val preferences by viewModel.preferences.collectAsStateWithLifecycle()
                val readerTarget by viewModel.readerTarget.collectAsStateWithLifecycle()

                var selectedTab by rememberSaveable { mutableStateOf(NavTab.TODAY) }

                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {}
                LaunchedEffect(Unit) {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val activeReader = readerTarget
                if (activeReader != null) {
                    ReaderScreen(
                        target = activeReader,
                        darkMode = preferences.darkReaderMode,
                        showDarkModePrompt = !preferences.darkReaderPromptShown,
                        onDismissDarkModePrompt = viewModel::dismissDarkReaderPrompt,
                        onToggleDarkMode = viewModel::setDarkReaderMode,
                        onSavePosition = viewModel::saveReaderPosition,
                        onMarkRead = viewModel::markAsRead,
                        onBack = viewModel::closeReader
                    )
                } else {
                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                NavTab.entries.forEach { tab ->
                                    val icon = when (tab) {
                                        NavTab.TODAY -> Icons.Rounded.AutoStories
                                        NavTab.HISTORY -> Icons.Rounded.History
                                        NavTab.STATS -> Icons.Rounded.BarChart
                                        NavTab.SETTINGS -> Icons.Rounded.Settings
                                    }
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedTab = tab
                                        },
                                        icon = { Icon(icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) }
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        when (selectedTab) {
                            NavTab.TODAY -> TodayScreen(
                                state = todayState,
                                streakState = streakState,
                                onReadClick = viewModel::openReader,
                                onRerollClick = viewModel::rerollToday,
                                onMarkReadConfirm = viewModel::markAsRead,
                                onRetryClick = viewModel::syncToday,
                                onSimulateNextDay = viewModel::simulateNextDay,
                                modifier = Modifier.padding(innerPadding)
                            )
                            NavTab.HISTORY -> HistoryScreen(
                                readItems = readHistory,
                                missedItems = missedHistory,
                                onReadMissedPaper = viewModel::openReader,
                                modifier = Modifier.padding(innerPadding)
                            )
                            NavTab.STATS -> StatsScreen(
                                streakState = streakState,
                                assignments = allAssignments,
                                modifier = Modifier.padding(innerPadding)
                            )
                            NavTab.SETTINGS -> SettingsScreen(
                                preferences = preferences,
                                onSetDeliveryTime = viewModel::setDeliveryTime,
                                onSetReminderTime = viewModel::setReminderTime,
                                onToggleCategory = viewModel::toggleCategory,
                                onSetMinCitations = viewModel::setMinCitations,
                                onSetDarkReaderMode = viewModel::setDarkReaderMode,
                                onSetOpenAlexApiKey = viewModel::setOpenAlexApiKey,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.syncToday()
    }
}
