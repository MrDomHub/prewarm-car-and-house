package com.prewarm.watch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.prewarm.watch.data.PrewarmConfig

@Composable
fun SettingsScreen(
    config: PrewarmConfig,
    onSave: (workerUrl: String, apiToken: String, hmacSecret: String) -> Unit,
    onBack: () -> Unit
) {
    val listState = rememberScalingLazyListState()
    var workerUrl by remember(config.workerUrl) { mutableStateOf(config.workerUrl) }
    var apiToken by remember(config.apiToken) { mutableStateOf(config.apiToken) }
    var hmacSecret by remember(config.hmacSecret) { mutableStateOf(config.hmacSecret) }

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState
        ) {
            item {
                Text(
                    text = "Worker Settings",
                    style = MaterialTheme.typography.title3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                WatchInputField(
                    label = "Worker URL (https://...)",
                    value = workerUrl,
                    onValueChange = { workerUrl = it }
                )
            }

            item {
                WatchInputField(
                    label = "API Bearer Token",
                    value = apiToken,
                    onValueChange = { apiToken = it }
                )
            }

            item {
                WatchInputField(
                    label = "HMAC Secret (optional)",
                    value = hmacSecret,
                    onValueChange = { hmacSecret = it }
                )
            }

            item {
                Chip(
                    onClick = { onSave(workerUrl, apiToken, hmacSecret) },
                    label = { Text("Save") },
                    colors = ChipDefaults.primaryChipColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
            }

            item {
                CompactChip(
                    onClick = onBack,
                    label = { Text("Cancel") },
                    colors = ChipDefaults.secondaryChipColors()
                )
            }
        }
    }
}

@Composable
private fun WatchInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    Text(
        text = label,
        style = MaterialTheme.typography.caption3,
        color = Color.LightGray,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 12.sp),
        cursorBrush = SolidColor(MaterialTheme.colors.primary),
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF222222), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}
