package com.wakeme.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.io.File
import kotlin.math.ln

/**
 * Ensures osmdroid is initialized with internal app cache storage and a valid User-Agent
 * so OpenStreetMap tiles load reliably without external storage permissions or API keys.
 */
fun ensureOsmDroidConfigured(context: Context) {
    val appCtx = context.applicationContext
    val config = Configuration.getInstance()
    val baseDir = File(appCtx.cacheDir, "osmdroid")
    val tileDir = File(baseDir, "tiles")
    if (!tileDir.exists()) tileDir.mkdirs()
    config.osmdroidBasePath = baseDir
    config.osmdroidTileCache = tileDir
    config.userAgentValue = "WakeMeAndroidApp/1.0 (${appCtx.packageName})"
    config.load(appCtx, appCtx.getSharedPreferences("osmdroid_prefs", Context.MODE_PRIVATE))
}

private fun zoomForRadiusMeters(radiusMeters: Int): Double {
    // Choose a comfortable zoom so the wake radius circle fills roughly half the view.
    val clamped = radiusMeters.coerceIn(100, 5000).toDouble()
    return (15.5 - ln(clamped / 250.0) / ln(2.0)).coerceIn(11.5, 16.5)
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun DestinationMapPicker(
    selectedPoint: Pair<Double, Double>?,
    userLocation: Pair<Double, Double>?,
    radiusMeters: Int,
    onSelectPoint: (Double, Double) -> Unit,
    onCenterGps: (() -> Unit)? = null,
    onExpand: (() -> Unit)? = null,
    onOpenExternal: (() -> Unit)? = null,
    mapHeight: Dp = 240.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnSelect by rememberUpdatedState(onSelectPoint)

    // Default initial camera to user GPS, selected point, or a neutral world/city view.
    val defaultCenter = remember {
        selectedPoint?.let { GeoPoint(it.first, it.second) }
            ?: userLocation?.let { GeoPoint(it.first, it.second) }
            ?: GeoPoint(20.5937, 78.9629)
    }
    val initialZoom = remember {
        when {
            selectedPoint != null -> zoomForRadiusMeters(radiusMeters)
            userLocation != null -> 14.5
            else -> 4.5
        }
    }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var lastCenteredTarget by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var userInitiatedTap by remember { mutableStateOf(false) }

    val mapView = remember {
        ensureOsmDroidConfigured(context)
        MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
            controller.setZoom(initialZoom)
            controller.setCenter(defaultCenter)

            // Prevent parent ScrollView / ModalBottomSheet from hijacking map pans & pinches.
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }

            val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                    if (p != null) {
                        userInitiatedTap = true
                        latestOnSelect(p.latitude, p.longitude)
                    }
                    return true
                }

                override fun longPressHelper(p: GeoPoint?): Boolean {
                    if (p != null) {
                        userInitiatedTap = true
                        latestOnSelect(p.latitude, p.longitude)
                    }
                    return true
                }
            })
            overlays.add(0, eventsOverlay)
        }.also { mapViewRef = it }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        mapView.onResume()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    // Update destination marker, wake-radius circle, and current GPS marker whenever inputs change.
    LaunchedEffect(selectedPoint, userLocation, radiusMeters, mapView) {
        val eventsOverlay = mapView.overlays.firstOrNull { it is MapEventsOverlay }
        mapView.overlays.clear()
        if (eventsOverlay != null) {
            mapView.overlays.add(eventsOverlay)
        }

        if (userLocation != null) {
            val userPoint = GeoPoint(userLocation.first, userLocation.second)
            val userCircle = Polygon(mapView).apply {
                points = Polygon.pointsAsCircle(userPoint, 45.0)
                fillPaint.color = AndroidColor.argb(60, 56, 189, 248)
                outlinePaint.color = AndroidColor.argb(220, 14, 165, 233)
                outlinePaint.strokeWidth = 3f
                setOnClickListener { _, _, _ -> false }
            }
            val userMarker = Marker(mapView).apply {
                position = userPoint
                title = "Your location"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(userCircle)
            mapView.overlays.add(userMarker)
        }

        if (selectedPoint != null) {
            val destPoint = GeoPoint(selectedPoint.first, selectedPoint.second)
            val radiusCircle = Polygon(mapView).apply {
                points = Polygon.pointsAsCircle(destPoint, radiusMeters.coerceIn(100, 5000).toDouble())
                fillPaint.color = AndroidColor.argb(50, 7, 89, 133)
                fillPaint.style = Paint.Style.FILL
                outlinePaint.color = AndroidColor.argb(230, 7, 89, 133)
                outlinePaint.strokeWidth = 4f
                setOnClickListener { _, _, _ -> false }
            }
            val marker = Marker(mapView).apply {
                position = destPoint
                title = "Destination wake zone"
                snippet = "Radius: ${radiusMeters} m"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(radiusCircle)
            mapView.overlays.add(marker)

            if (selectedPoint != lastCenteredTarget) {
                if (userInitiatedTap) {
                    userInitiatedTap = false
                } else {
                    mapView.controller.animateTo(destPoint, zoomForRadiusMeters(radiusMeters), 350L)
                }
                lastCenteredTarget = selectedPoint
            }
        } else if (userLocation != null && lastCenteredTarget == null) {
            mapView.controller.animateTo(GeoPoint(userLocation.first, userLocation.second), 14.5, 350L)
            lastCenteredTarget = userLocation
        }

        mapView.invalidate()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(mapHeight)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            ) {
                AndroidView(
                    factory = { mapView },
                    modifier = Modifier.fillMaxSize()
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onCenterGps != null) {
                        FilledTonalIconButton(
                            onClick = {
                                onCenterGps()
                                userLocation?.let { loc ->
                                    mapViewRef?.controller?.animateTo(
                                        GeoPoint(loc.first, loc.second),
                                        15.0,
                                        350L
                                    )
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MyLocation,
                                contentDescription = "Center on GPS",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (onExpand != null) {
                        FilledTonalIconButton(
                            onClick = onExpand,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fullscreen,
                                contentDescription = "Expand map",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (onOpenExternal != null && selectedPoint != null) {
                        FilledTonalIconButton(
                            onClick = onOpenExternal,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Open in map app",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (selectedPoint == null) {
                        "Tap the map to drop a destination pin"
                    } else {
                        "Tap anywhere to move pin · Blue circle = wake zone"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "© OSM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}
