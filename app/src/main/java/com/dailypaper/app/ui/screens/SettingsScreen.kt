package com.dailypaper.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.dailypaper.app.data.local.UserPreferences
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private sealed interface TimePickerTarget {
    data object Delivery : TimePickerTarget
    data class Reminder(val index: Int) : TimePickerTarget
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    onSetDeliveryTime: (Int, Int) -> Unit,
    onSetReminderTime: (Int, Int, Int) -> Unit,
    onToggleCategory: (String) -> Unit,
    onSetMinCitations: (Int) -> Unit,
    onSetDarkReaderMode: (Boolean) -> Unit,
    onSetOpenAlexApiKey: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }

    var pickerTarget by remember { mutableStateOf<TimePickerTarget?>(null) }
    var apiKeyDraft by remember(preferences.openAlexApiKey) { mutableStateOf(preferences.openAlexApiKey) }
    var minCitationsSlider by remember(preferences.minCitations) {
        mutableIntStateOf(preferences.minCitations)
    }

    var hasNotifPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    val powerManager = remember { context.getSystemService(PowerManager::class.java) }
    val ignoringBatteryOpt = remember {
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Text("Settings", style = MaterialTheme.typography.headlineMedium)

        // Delivery & Reminders
        ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Schedule", style = MaterialTheme.typography.titleMedium)

                SettingRow(
                    title = "Daily delivery time",
                    subtitle = "New paper arrives & previous day rolls over",
                    actionLabel = preferences.deliveryTime.format(timeFormatter),
                    onClick = { pickerTarget = TimePickerTarget.Delivery }
                )

                preferences.reminderTimes.forEachIndexed { idx, time ->
                    SettingRow(
                        title = "Reminder ${idx + 1}",
                        subtitle = "Stops once today's paper is read",
                        actionLabel = time.format(timeFormatter),
                        onClick = { pickerTarget = TimePickerTarget.Reminder(idx) }
                    )
                }
            }
        }

        // Topics & Citations
        ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("arXiv Topics", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    UserPreferences.ALL_CATEGORIES.forEach { (code, label) ->
                        val selected = code in preferences.enabledCategories
                        FilterChip(
                            selected = selected,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleCategory(code)
                            },
                            label = { Text("$code · $label") }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Minimum citations: $minCitationsSlider",
                    style = MaterialTheme.typography.titleMedium
                )
                Slider(
                    value = minCitationsSlider.toFloat().coerceIn(0f, 1000f),
                    onValueChange = { minCitationsSlider = (it / 25f).roundToInt() * 25 },
                    onValueChangeFinished = { onSetMinCitations(minCitationsSlider) },
                    valueRange = 0f..1000f
                )
            }
        }

        // Reader & API
        ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Reader & Citation API", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Dark Reading Mode", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Inverts PDF pages for low-light reading",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.darkReaderMode,
                        onCheckedChange = { onSetDarkReaderMode(it) }
                    )
                }

                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    label = { Text("OpenAlex API Key (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onSetOpenAlexApiKey(apiKeyDraft) }) {
                        Text("Save Key")
                    }
                }
            }
        }

        // Permissions & Reliability
        ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Reliability", style = MaterialTheme.typography.titleMedium)

                SettingRow(
                    title = "Notifications",
                    subtitle = if (hasNotifPermission) "Allowed" else "Permission required for reminders",
                    actionLabel = if (hasNotifPermission) "Allowed" else "Allow",
                    onClick = {
                        if (!hasNotifPermission) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )

                SettingRow(
                    title = "Battery optimization",
                    subtitle = if (ignoringBatteryOpt) "Unrestricted (recommended)" else "May delay scheduled alarms",
                    actionLabel = if (ignoringBatteryOpt) "OK" else "Configure",
                    onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    pickerTarget?.let { target ->
        val initial: LocalTime = when (target) {
            TimePickerTarget.Delivery -> preferences.deliveryTime
            is TimePickerTarget.Reminder -> preferences.reminderTimes[target.index]
        }
        val state = rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickerTarget = null },
            title = {
                Text(
                    when (target) {
                        TimePickerTarget.Delivery -> "Set Delivery Time"
                        is TimePickerTarget.Reminder -> "Set Reminder ${target.index + 1}"
                    }
                )
            },
            text = { TimePicker(state = state) },
            confirmButton = {
                Button(
                    onClick = {
                        when (target) {
                            TimePickerTarget.Delivery -> onSetDeliveryTime(state.hour, state.minute)
                            is TimePickerTarget.Reminder -> onSetReminderTime(target.index, state.hour, state.minute)
                        }
                        pickerTarget = null
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickerTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(onClick = onClick) {
            Text(actionLabel)
        }
    }
}
