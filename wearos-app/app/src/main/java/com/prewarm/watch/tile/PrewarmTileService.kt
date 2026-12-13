package com.prewarm.watch.tile

import android.content.Context
import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Chip
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.prewarm.watch.MainActivity
import com.prewarm.watch.R
import com.prewarm.watch.data.PrewarmAction
import com.prewarm.watch.data.PrewarmApiClient
import com.prewarm.watch.data.PrewarmResult
import com.prewarm.watch.data.SecureConfigStore
import kotlinx.coroutines.Dispatchers

private const val RESOURCES_VERSION = "1"
private const val ID_BOTH = "both"
private const val ID_HOUSE = "house"
private const val ID_CAR = "car"
private const val ICON_BOTH = "ic_both"
private const val ICON_HOME = "ic_home"
private const val ICON_CAR = "ic_car"

private const val COLOR_AMBER = 0xFFE65100.toInt()
private const val COLOR_TEAL = 0xFF00695C.toInt()
private const val COLOR_BLUE = 0xFF1565C0.toInt()
private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
private const val COLOR_SUBTLE = 0xFFB0BEC5.toInt()
private const val COLOR_GREEN = 0xFF66BB6A.toInt()
private const val COLOR_WARN = 0xFFFFB74D.toInt()
private const val COLOR_ERR = 0xFFEF5350.toInt()

/**
 * Wear OS Tile allowing one-swipe access to trigger Car & House, House, or Car
 * directly from the Galaxy Watch carousel without opening the full app.
 */
class PrewarmTileService : TileService() {

    private val apiClient = PrewarmApiClient()

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest
    ): ListenableFuture<TileBuilders.Tile> =
        SuspendToFutureAdapter.launchFuture(Dispatchers.IO) {
            val config = SecureConfigStore(applicationContext).load()
            val clickedId = requestParams.currentState.lastClickableId

            val (statusText, statusColor) = when {
                !config.isConfigured -> "Open app to configure" to COLOR_WARN
                clickedId in listOf(ID_BOTH, ID_HOUSE, ID_CAR) -> {
                    val action = when (clickedId) {
                        ID_BOTH -> PrewarmAction.BOTH
                        ID_HOUSE -> PrewarmAction.HOUSE
                        else -> PrewarmAction.CAR
                    }
                    when (val res = apiClient.trigger(config, action)) {
                        is PrewarmResult.Confirmed -> res.message to COLOR_GREEN
                        is PrewarmResult.SentUnconfirmed -> res.message to COLOR_WARN
                        is PrewarmResult.Failure -> res.error to COLOR_ERR
                    }
                }
                else -> "Tap to prewarm" to COLOR_SUBTLE
            }

            buildTile(
                context = applicationContext,
                deviceParams = requestParams.deviceConfiguration,
                statusText = statusText,
                statusColor = statusColor
            )
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        SuspendToFutureAdapter.launchFuture(Dispatchers.Default) {
            ResourceBuilders.Resources.Builder()
                .setVersion(RESOURCES_VERSION)
                .addIdToImageMapping(
                    ICON_BOTH,
                    ResourceBuilders.ImageResource.Builder()
                        .setAndroidResourceByResId(
                            ResourceBuilders.AndroidImageResourceByResId.Builder()
                                .setResourceId(R.drawable.ic_both)
                                .build()
                        )
                        .build()
                )
                .addIdToImageMapping(
                    ICON_HOME,
                    ResourceBuilders.ImageResource.Builder()
                        .setAndroidResourceByResId(
                            ResourceBuilders.AndroidImageResourceByResId.Builder()
                                .setResourceId(R.drawable.ic_home)
                                .build()
                        )
                        .build()
                )
                .addIdToImageMapping(
                    ICON_CAR,
                    ResourceBuilders.ImageResource.Builder()
                        .setAndroidResourceByResId(
                            ResourceBuilders.AndroidImageResourceByResId.Builder()
                                .setResourceId(R.drawable.ic_car)
                                .build()
                        )
                        .build()
                )
                .build()
        }

    private fun buildTile(
        context: Context,
        deviceParams: DeviceParametersBuilders.DeviceParameters,
        statusText: String,
        statusColor: Int
    ): TileBuilders.Tile {
        val column = LayoutElementBuilders.Column.Builder()
            .setWidth(expand())
            .addContent(
                actionChip(
                    context = context,
                    deviceParams = deviceParams,
                    id = ID_BOTH,
                    label = "Car & House",
                    iconId = ICON_BOTH,
                    bgColor = COLOR_AMBER
                )
            )
            .addContent(spacer(4f))
            .addContent(
                actionChip(
                    context = context,
                    deviceParams = deviceParams,
                    id = ID_HOUSE,
                    label = "House",
                    iconId = ICON_HOME,
                    bgColor = COLOR_TEAL
                )
            )
            .addContent(spacer(4f))
            .addContent(
                actionChip(
                    context = context,
                    deviceParams = deviceParams,
                    id = ID_CAR,
                    label = "Car",
                    iconId = ICON_CAR,
                    bgColor = COLOR_BLUE
                )
            )
            .addContent(spacer(4f))
            .addContent(
                Text.Builder(context, statusText)
                    .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                    .setColor(argb(statusColor))
                    .setMaxLines(2)
                    .build()
            )
            .build()

        val openAppClickable = ModifiersBuilders.Clickable.Builder()
            .setId("open_app")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(context.packageName)
                            .setClassName(MainActivity::class.java.name)
                            .build()
                    )
                    .build()
            )
            .build()

        val layout = PrimaryLayout.Builder(deviceParams)
            .setResponsiveContentInsetEnabled(true)
            .setPrimaryLabelTextContent(
                Text.Builder(context, "Prewarm")
                    .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                    .setColor(argb(COLOR_WHITE))
                    .build()
            )
            .setContent(column)
            .setPrimaryChipContent(
                CompactChip.Builder(context, "Open App", openAppClickable, deviceParams)
                    .build()
            )
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(
                                LayoutElementBuilders.Layout.Builder()
                                    .setRoot(layout)
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .build()
    }

    private fun actionChip(
        context: Context,
        deviceParams: DeviceParametersBuilders.DeviceParameters,
        id: String,
        label: String,
        iconId: String,
        bgColor: Int
    ): Chip {
        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        return Chip.Builder(context, clickable, deviceParams)
            .setWidth(expand())
            .setPrimaryLabelContent(label)
            .setIconContent(iconId)
            .setChipColors(ChipColors(argb(bgColor), argb(COLOR_WHITE)))
            .build()
    }

    private fun spacer(heightDp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder()
            .setHeight(dp(heightDp))
            .build()
}
