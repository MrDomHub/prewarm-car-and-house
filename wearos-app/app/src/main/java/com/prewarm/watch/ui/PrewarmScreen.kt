package com.prewarm.watch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import com.prewarm.watch.data.PrewarmAction

private val WarmAmber = Color(0xFFE65100)
private val HouseTeal = Color(0xFF00695C)
private val CarBlue = Color(0xFF1565C0)
private val SuccessGreen = Color(0xFF66BB6A)
private val PendingAmber = Color(0xFFFFB74D)
private val ErrorRed = Color(0xFFEF5350)

@Composable
fun PrewarmScreen(
    uiState: PrewarmUiState,
    onTrigger: (PrewarmAction) -> Unit,
    onOpenSettings: () -> Unit
) {
    val listState = rememberScalingLazyListState()
    val haptic = LocalHapticFeedback.current
    val isLoading = uiState.status is UiStatus.Loading

    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState
        ) {
            item {
                Text(
                    text = "Prewarm",
                    style = MaterialTheme.typography.title3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                )
            }

            if (uiState.status !is UiStatus.Idle || !uiState.config.isConfigured) {
                item {
                    StatusBanner(
                        status = uiState.status,
                        isConfigured = uiState.config.isConfigured
                    )
                }
            }

            item {
                Chip(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTrigger(PrewarmAction.BOTH)
                    },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ChipDefaults.primaryChipColors(backgroundColor = WarmAmber),
                    label = {
                        Text("Car & House", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    secondaryLabel = {
                        Text("19.5°C + Car climate", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        if (uiState.status is UiStatus.Loading && uiState.status.action == PrewarmAction.BOTH) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    Icons.Default.DirectionsCar,
                                    contentDescription = "Car",
                                    modifier = Modifier.size(16.dp)
                                )
                                Icon(
                                    Icons.Default.Home,
                                    contentDescription = "House",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                )
            }

            item {
                Chip(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTrigger(PrewarmAction.HOUSE)
                    },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ChipDefaults.primaryChipColors(backgroundColor = HouseTeal),
                    label = {
                        Text("House", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    secondaryLabel = {
                        Text("Boiler to 19.5°C", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        if (uiState.status is UiStatus.Loading && uiState.status.action == PrewarmAction.HOUSE) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Home, contentDescription = null)
                        }
                    }
                )
            }

            item {
                Chip(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTrigger(PrewarmAction.CAR)
                    },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ChipDefaults.primaryChipColors(backgroundColor = CarBlue),
                    label = {
                        Text("Car", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    secondaryLabel = {
                        Text("Climate + seat if cold", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    icon = {
                        if (uiState.status is UiStatus.Loading && uiState.status.action == PrewarmAction.CAR) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.DirectionsCar, contentDescription = null)
                        }
                    }
                )
            }

            item {
                CompactChip(
                    onClick = onOpenSettings,
                    label = { Text("Settings") },
                    icon = {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusBanner(status: UiStatus, isConfigured: Boolean) {
    val (text, color) = when {
        status is UiStatus.Loading -> "Sending ${status.action.label}..." to Color.LightGray
        status is UiStatus.Confirmed -> status.message to SuccessGreen
        status is UiStatus.SentUnconfirmed -> status.message to PendingAmber
        status is UiStatus.Error -> status.message to ErrorRed
        !isConfigured -> "Open Settings to link Worker" to PendingAmber
        else -> return
    }

    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.caption2,
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}
