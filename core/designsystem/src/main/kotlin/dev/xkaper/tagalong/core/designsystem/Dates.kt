package dev.xkaper.tagalong.core.designsystem

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext
import java.util.Date

object Dates {
    fun time(c: Context, at: Long): String = DateFormat.getTimeFormat(c).format(Date(at))

    fun day(c: Context, at: Long): String = when {
        DateUtils.isToday(at) -> c.getString(R.string.today)
        DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> c.getString(R.string.yesterday)
        else -> DateUtils.formatDateTime(c, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }

    fun dayAndTime(c: Context, at: Long): String = c.getString(R.string.day_and_time, day(c, at), time(c, at))
    /** The time alone for today, the day for anything older. */
    fun short(c: Context, at: Long): String = if (DateUtils.isToday(at)) time(c, at) else day(c, at)
}

@Composable @ReadOnlyComposable fun dayText(at: Long) = Dates.day(LocalContext.current, at)
@Composable @ReadOnlyComposable fun dayAndTimeText(at: Long) = Dates.dayAndTime(LocalContext.current, at)
@Composable @ReadOnlyComposable fun shortTimeText(at: Long) = Dates.short(LocalContext.current, at)
