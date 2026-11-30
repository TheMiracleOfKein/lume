package com.lume.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.prefs.AppPreferences
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.theme.AppColors

/**
 * The title's "Keep chapters ahead" count: the default (the global setting, shown in brackets),
 * off, or a number. [value] null = the default.
 */
@Composable
internal fun KeepAheadRow(value: Int?, default: Int, onChange: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val off = stringResource(R.string.keep_ahead_off)
    Column(modifier) {
        Text(stringResource(R.string.title_keep_ahead), color = AppColors.textPrimary, fontSize = 15.sp)
        Text(
            stringResource(R.string.title_keep_ahead_hint),
            color = AppColors.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip(
                label = stringResource(R.string.title_keep_ahead_default, if (default == 0) off else default.toString()),
                selected = value == null,
                onClick = { onChange(null) },
            )
            AppPreferences.KEEP_AHEAD_CHOICES.forEach { n ->
                ChoiceChip(
                    label = if (n == 0) off else n.toString(),
                    selected = value == n,
                    onClick = { onChange(n) },
                )
            }
        }
    }
}
