package com.fourteenzones.serveeasy.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.fourteenzones.serveeasy.MainActivity
import com.fourteenzones.serveeasy.core.data.local.dao.BookingDao
import com.fourteenzones.serveeasy.core.data.sync.WidgetRefresher
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bonus Requirement: Jetpack Glance home-screen widget displaying today's pending booking count
 * directly from Room's local cache.
 */
class PendingBookingsGlanceWidget : GlanceAppWidget() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WidgetEntryPoint {
        fun bookingDao(): BookingDao
    }

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val entryPoint = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
        val today = LocalDate.now().toString()
        val counts =
            runCatching {
                entryPoint.bookingDao().observeTodayCounts(today).first()
            }.getOrNull()

        provideContent {
            GlanceTheme {
                WidgetContent(
                    pendingCount = counts?.pending ?: 0,
                    confirmedCount = counts?.confirmed ?: 0,
                    context = context,
                )
            }
        }
    }

    @Composable
    private fun WidgetContent(
        pendingCount: Int,
        confirmedCount: Int,
        context: Context,
    ) {
        val launchIntent = Intent(context, MainActivity::class.java)
        Column(
            modifier =
                GlanceModifier
                    .fillMaxSize()
                    .background(GlanceTheme.colors.surface)
                    .clickable(actionStartActivity(launchIntent))
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = "ServeEasy Today",
                style =
                    TextStyle(
                        fontSize = 12.sp,
                        color = GlanceTheme.colors.onSurfaceVariant,
                    ),
            )
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = "$pendingCount Pending",
                style =
                    TextStyle(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = GlanceTheme.colors.primary,
                    ),
            )
            Text(
                text = "$confirmedCount Confirmed",
                style =
                    TextStyle(
                        fontSize = 12.sp,
                        color = GlanceTheme.colors.onSurface,
                    ),
            )
        }
    }
}

class PendingBookingsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PendingBookingsGlanceWidget()
}

@Singleton
class GlanceWidgetRefresher
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : WidgetRefresher {
        override suspend fun refreshWidgets() {
            runCatching {
                PendingBookingsGlanceWidget().updateAll(context)
            }
        }
    }
