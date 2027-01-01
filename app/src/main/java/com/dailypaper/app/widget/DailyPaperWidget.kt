package com.dailypaper.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.dailypaper.app.MainActivity
import com.dailypaper.app.R
import com.dailypaper.app.data.local.AssignmentStatus
import com.dailypaper.app.data.local.DailyPaperDatabase
import com.dailypaper.app.data.local.SettingsRepository
import com.dailypaper.app.domain.DayKeyCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale

private enum class DayDotStatus { READ, FROZEN, MISSED, PENDING, EMPTY }

private data class DayDot(val initial: String, val status: DayDotStatus, val isToday: Boolean)

private data class WidgetData(
    val streak: Int,
    val longestStreak: Int,
    val freezesRemaining: Int,
    val totalRead: Int,
    val todayStatus: DayDotStatus,
    val todayTitle: String?,
    val todayCategory: String?,
    val last7Days: List<DayDot>
)

class DailyPaperWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = withContext(Dispatchers.IO) {
            val db = DailyPaperDatabase.getInstance(context)
            val dao = db.dao()
            val prefs = SettingsRepository(context).getSnapshot()
            val today = DayKeyCalculator.currentDayKey(
                Clock.systemDefaultZone(),
                prefs.deliveryTime,
                prefs.debugDayOffset
            )

            val streakState = dao.getStreakState()
            val todayWithPaper = dao.getAssignmentWithPaper(today.toString())
            val allMap = dao.observeAllAssignments().first().associateBy { it.dayKey }

            val last7 = (6 downTo 0).map { daysAgo ->
                val date: LocalDate = today.minusDays(daysAgo.toLong())
                val entry = allMap[date.toString()]
                val dotStatus = when {
                    entry == null -> DayDotStatus.EMPTY
                    entry.status == AssignmentStatus.READ.name -> DayDotStatus.READ
                    entry.status == AssignmentStatus.MISSED.name && entry.freezeUsed -> DayDotStatus.FROZEN
                    entry.status == AssignmentStatus.MISSED.name -> DayDotStatus.MISSED
                    entry.status == AssignmentStatus.PENDING.name -> DayDotStatus.PENDING
                    else -> DayDotStatus.EMPTY
                }
                val initial = date.dayOfWeek
                    .getDisplayName(JavaTextStyle.NARROW, Locale.getDefault())
                    .uppercase(Locale.getDefault())
                DayDot(initial = initial, status = dotStatus, isToday = daysAgo == 0)
            }

            val todayStatus = when {
                todayWithPaper == null -> DayDotStatus.EMPTY
                todayWithPaper.assignment.status == AssignmentStatus.READ.name -> DayDotStatus.READ
                todayWithPaper.assignment.status == AssignmentStatus.MISSED.name && todayWithPaper.assignment.freezeUsed -> DayDotStatus.FROZEN
                todayWithPaper.assignment.status == AssignmentStatus.MISSED.name -> DayDotStatus.MISSED
                todayWithPaper.assignment.status == AssignmentStatus.PENDING.name -> DayDotStatus.PENDING
                else -> DayDotStatus.EMPTY
            }

            val category = todayWithPaper?.paper?.categories
                ?.split(",")
                ?.firstOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            WidgetData(
                streak = streakState?.currentStreak ?: 0,
                longestStreak = streakState?.longestStreak ?: 0,
                freezesRemaining = streakState?.freezesRemaining ?: 5,
                totalRead = streakState?.totalRead ?: 0,
                todayStatus = todayStatus,
                todayTitle = todayWithPaper?.paper?.title,
                todayCategory = category,
                last7Days = last7
            )
        }

        provideContent {
            GlanceTheme {
                val size: DpSize = LocalSize.current
                when {
                    size.height >= 120.dp && size.width >= 220.dp -> LargeWidget(data)
                    size.width >= 220.dp -> WideWidget(data)
                    else -> CompactWidget(data)
                }
            }
        }
    }

    @Composable
    private fun CompactWidget(data: WidgetData) {
        val isRead = data.todayStatus == DayDotStatus.READ
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(GlanceTheme.colors.primaryContainer)
                .clickable(actionStartActivity<MainActivity>())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .size(44.dp)
                    .cornerRadius(16.dp)
                    .background(if (isRead) GlanceTheme.colors.primary else GlanceTheme.colors.secondary),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_flame),
                        contentDescription = "Streak",
                        modifier = GlanceModifier.size(16.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary)
                    )
                    Text(
                        text = "${data.streak}",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            Spacer(GlanceModifier.width(10.dp))

            Column(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RePalingo",
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimaryContainer,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                Text(
                    text = if (isRead) "Done today" else "${data.totalRead} read",
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun WideWidget(data: WidgetData) {
        val isRead = data.todayStatus == DayDotStatus.READ
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(GlanceTheme.colors.primaryContainer)
                .clickable(actionStartActivity<MainActivity>())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Hero Streak Pill
            Box(
                modifier = GlanceModifier
                    .cornerRadius(18.dp)
                    .background(if (isRead) GlanceTheme.colors.primary else GlanceTheme.colors.tertiary)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_flame),
                        contentDescription = "Streak",
                        modifier = GlanceModifier.size(20.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary)
                    )
                    Spacer(GlanceModifier.width(4.dp))
                    Text(
                        text = "${data.streak}",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            Spacer(GlanceModifier.width(12.dp))

            Column(modifier = GlanceModifier.defaultWeight()) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "RePalingo",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )
                    StatusPill(isRead = isRead, label = if (isRead) "READ" else "TODAY")
                }

                Spacer(GlanceModifier.height(6.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    data.last7Days.forEach { dot ->
                        MiniDot(dot = dot)
                        Spacer(GlanceModifier.width(4.dp))
                    }
                    Spacer(GlanceModifier.defaultWeight())
                    Text(
                        text = "${data.totalRead} read",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }
        }
    }

    @Composable
    private fun LargeWidget(data: WidgetData) {
        val isRead = data.todayStatus == DayDotStatus.READ
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(26.dp)
                .background(GlanceTheme.colors.primaryContainer)
                .clickable(actionStartActivity<MainActivity>())
                .padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Top bar: brand + freeze badge + status pill
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_book),
                    contentDescription = "RePalingo",
                    modifier = GlanceModifier.size(16.dp),
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.primary)
                )
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    text = "RePalingo",
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimaryContainer,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = GlanceModifier.defaultWeight()
                )

                // Freeze pill
                Row(
                    modifier = GlanceModifier
                        .cornerRadius(10.dp)
                        .background(GlanceTheme.colors.surface)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_freeze),
                        contentDescription = "Freezes left",
                        modifier = GlanceModifier.size(12.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.tertiary)
                    )
                    Spacer(GlanceModifier.width(3.dp))
                    Text(
                        text = "${data.freezesRemaining}",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }

                Spacer(GlanceModifier.width(6.dp))
                StatusPill(isRead = isRead, label = if (isRead) "DONE" else "UNREAD")
            }

            Spacer(GlanceModifier.height(10.dp))

            // Middle: Big streak counter + 7-day strip
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = GlanceModifier
                        .cornerRadius(18.dp)
                        .background(if (isRead) GlanceTheme.colors.primary else GlanceTheme.colors.secondary)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_flame),
                        contentDescription = "Current streak",
                        modifier = GlanceModifier.size(22.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary)
                    )
                    Spacer(GlanceModifier.width(5.dp))
                    Column {
                        Text(
                            text = "${data.streak}",
                            style = TextStyle(
                                color = GlanceTheme.colors.onPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            text = "STREAK",
                            style = TextStyle(
                                color = GlanceTheme.colors.onPrimary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    }
                }

                Spacer(GlanceModifier.width(12.dp))

                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = "${data.totalRead} papers read  •  Best ${data.longestStreak}d",
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(6.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start
                    ) {
                        data.last7Days.forEach { dot ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = GlanceModifier.defaultWeight()
                            ) {
                                MiniDot(dot = dot)
                                Spacer(GlanceModifier.height(2.dp))
                                Text(
                                    text = dot.initial,
                                    style = TextStyle(
                                        color = if (dot.isToday) GlanceTheme.colors.primary
                                        else GlanceTheme.colors.onPrimaryContainer,
                                        fontSize = 9.sp,
                                        fontWeight = if (dot.isToday) FontWeight.Bold else FontWeight.Normal
                                    )
                                )
                            }
                        }
                    }
                }
            }

            Spacer(GlanceModifier.height(10.dp))

            // Bottom inner card: Today's paper teaser
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(16.dp)
                    .background(GlanceTheme.colors.surface)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = data.todayCategory?.let { "TODAY  •  $it" } ?: "TODAY'S PAPER",
                        style = TextStyle(
                            color = GlanceTheme.colors.primary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = data.todayTitle ?: "Tap to fetch today's research paper",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 2
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .size(28.dp)
                        .cornerRadius(14.dp)
                        .background(if (isRead) GlanceTheme.colors.secondaryContainer else GlanceTheme.colors.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(
                            if (isRead) R.drawable.ic_widget_check else R.drawable.ic_widget_book
                        ),
                        contentDescription = if (isRead) "Read" else "Open",
                        modifier = GlanceModifier.size(15.dp),
                        colorFilter = ColorFilter.tint(
                            if (isRead) GlanceTheme.colors.onSecondaryContainer
                            else GlanceTheme.colors.onPrimary
                        )
                    )
                }
            }
        }
    }

    @Composable
    private fun StatusPill(isRead: Boolean, label: String) {
        Box(
            modifier = GlanceModifier
                .cornerRadius(10.dp)
                .background(if (isRead) GlanceTheme.colors.primary else GlanceTheme.colors.surface)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = TextStyle(
                    color = if (isRead) GlanceTheme.colors.onPrimary else GlanceTheme.colors.primary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }
    }

    @Composable
    private fun MiniDot(dot: DayDot) {
        val bg = when (dot.status) {
            DayDotStatus.READ -> GlanceTheme.colors.primary
            DayDotStatus.FROZEN -> GlanceTheme.colors.tertiary
            DayDotStatus.MISSED -> GlanceTheme.colors.error
            DayDotStatus.PENDING -> GlanceTheme.colors.secondary
            DayDotStatus.EMPTY -> GlanceTheme.colors.surface
        }
        Box(
            modifier = GlanceModifier
                .size(if (dot.isToday) 16.dp else 13.dp)
                .cornerRadius(8.dp)
                .background(bg),
            contentAlignment = Alignment.Center
        ) {
            if (dot.status == DayDotStatus.READ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_check),
                    contentDescription = "Read",
                    modifier = GlanceModifier.size(9.dp),
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary)
                )
            } else if (dot.status == DayDotStatus.FROZEN) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_freeze),
                    contentDescription = "Frozen",
                    modifier = GlanceModifier.size(8.dp),
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.onTertiary)
                )
            }
        }
    }
}

class DailyPaperWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyPaperWidget()
}
