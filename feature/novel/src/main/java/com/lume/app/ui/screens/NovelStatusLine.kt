package com.lume.app.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lume.app.R
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import java.util.Date

/**
 * A quiet line under the text while the bars are hidden: the time, the chapter/book progress and
 * estimated reading time left, and the battery, as in paper-like readers. Screen readers skip it;
 * the bars say the same.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelStatusLine(
    percent: Int,
    palette: NovelPalette,
    modifier: Modifier = Modifier,
    remainingMinutes: Int? = null,
    bookChapterPosition: Pair<Int, Int>? = null,
) {
    val context = LocalContext.current
    val time by produceState(clockText(context)) {
        while (true) {
            val now = System.currentTimeMillis()
            delay(MINUTE_MS - now % MINUTE_MS + 50)
            value = clockText(context)
        }
    }
    val battery by produceState<Int?>(null) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                value = batteryPercent(intent)
            }
        }
        // A sticky broadcast: registering returns the current level at once.
        val sticky = ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        sticky?.let { value = batteryPercent(it) }
        try {
            awaitCancellation()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }
    val color = palette.textSecondary
    val timeLeft = when {
        remainingMinutes == null -> null
        remainingMinutes == 0 -> stringResource(R.string.novel_time_left_under_min)
        else -> stringResource(R.string.novel_time_left_min, remainingMinutes)
    }
    val centerText = listOfNotNull(
        bookChapterPosition?.let { (n, total) -> "$n/$total" },
        "$percent%",
        timeLeft,
    ).joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.background)
            .then(modifier)
            .windowInsetsPadding(
                WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility).only(WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, color = color, fontSize = 11.sp, modifier = Modifier.weight(0.7f))
        Text(
            centerText,
            color = color,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.6f),
        )
        Row(Modifier.weight(0.7f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            battery?.let {
                Icon(Icons.Outlined.BatteryStd, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
                Text("$it%", color = color, fontSize = 11.sp)
            }
        }
    }
}

private const val MINUTE_MS = 60_000L

private fun clockText(context: Context): String = DateFormat.getTimeFormat(context).format(Date())

private fun batteryPercent(intent: Intent): Int? {
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    return if (level < 0 || scale <= 0) null else level * 100 / scale
}
