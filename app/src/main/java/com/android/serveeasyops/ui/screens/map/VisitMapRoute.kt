package com.android.serveeasyops.ui.screens.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.components.NoticeAction
import com.android.serveeasyops.ui.components.NoticeKind
import com.android.serveeasyops.ui.components.StatusNotice
import com.android.serveeasyops.ui.screens.detail.BookingDetailRoute
import com.android.serveeasyops.ui.screens.detail.BookingDetailViewModel
import com.android.serveeasyops.ui.screens.schedule.StatusBadge
import com.android.serveeasyops.ui.screens.schedule.TodayUiState
import com.android.serveeasyops.ui.screens.schedule.glyphId
import com.android.serveeasyops.ui.screens.schedule.labelId
import com.android.serveeasyops.ui.theme.LocalDaybook
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalConfiguration

@Composable
internal fun VisitMapRoute(
    day: TodayUiState,
    detail: BookingDetailViewModel,
    online: Boolean,
    onRetryDay: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val visits = day.visits.filter { it.hasMapCoordinates }
    var bookingId by rememberSaveable { mutableStateOf<String?>(null) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var headerPx by remember { mutableIntStateOf(0) }
    var mapHeightPx by remember { mutableIntStateOf(0) }
    var loaded by remember(attempt) { mutableStateOf(false) }
    var timedOut by remember(attempt) { mutableStateOf(false) }
    var framed by rememberSaveable(day.date.toString()) { mutableStateOf(false) }
    var locationMissing by remember { mutableStateOf(false) }
    val location = rememberMapLocation()
    val precise = location.access == LocationAccess.PRECISE
    val granted = precise || location.access == LocationAccess.APPROXIMATE
    val locationEnabled = location.requested && granted && location.enabled
    val available = remember(context, attempt) {
        BuildConfig.HAS_MAPS_KEY && GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(27.7172, 85.324), 13f)
    }
    val time = remember(LocalConfiguration.current.locales[0], day.zone) {
        DateTimeFormatter.ofPattern("HH:mm", context.resources.configuration.locales[0]).withZone(day.zone)
    }
    val framePadding = with(density) { 24.dp.roundToPx() }

    BackHandler(enabled = bookingId == null && !showKey, onBack = onBack)
    LaunchedEffect(available, attempt, loaded) {
        if (available && !loaded) {
            delay(12_000)
            timedOut = true
        }
    }
    LaunchedEffect(loaded, headerPx, mapHeightPx, day.complete, visits.map { Triple(it.id, it.latitude, it.longitude) }) {
        if (!loaded || headerPx == 0 || mapHeightPx - headerPx <= 2 * framePadding ||
            !day.complete || framed || visits.isEmpty()) return@LaunchedEffect
        val points = visits.map { LatLng(it.latitude, it.longitude) }.distinct()
        val update = if (points.size == 1) {
            CameraUpdateFactory.newLatLngZoom(points.single(), 15f)
        } else {
            val bounds = LatLngBounds.builder().apply { points.forEach(::include) }.build()
            CameraUpdateFactory.newLatLngBounds(bounds, framePadding)
        }
        camera.move(update)
        framed = true
    }
    LaunchedEffect(loaded, locationEnabled, precise, location.requestNumber) {
        locationMissing = false
        if (loaded && locationEnabled) {
            val point = currentMapLocation(context, precise)
            if (point == null) locationMissing = true else {
                camera.animate(CameraUpdateFactory.newLatLngZoom(point, if (precise) 16f else 13f))
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxHeaderHeight = maxHeight * 0.65f
        if (available) {
            val daybook = LocalDaybook.current
            val size = with(density) { 48.dp.roundToPx() }.coerceAtLeast(48)
            val style = remember { MapStyleOptions(MUTED_MAP_STYLE) }
            val icons = remember(loaded, daybook, size) { mutableMapOf<BookingStatus, BitmapDescriptor>() }
            key(attempt) {
                GoogleMap(
                    modifier = Modifier.fillMaxSize().onSizeChanged { mapHeightPx = it.height },
                    cameraPositionState = camera,
                    properties = MapProperties(isMyLocationEnabled = locationEnabled, mapStyleOptions = style),
                    uiSettings = MapUiSettings(myLocationButtonEnabled = false, mapToolbarEnabled = false),
                    contentPadding = PaddingValues(
                        start = insets.calculateStartPadding(direction),
                        top = with(density) { headerPx.toDp() },
                        end = insets.calculateEndPadding(direction),
                        bottom = insets.calculateBottomPadding(),
                    ),
                    onMapLoaded = { loaded = true },
                ) {
                    for (visit in visits) key(visit.id) {
                        val point = LatLng(visit.latitude, visit.longitude)
                        val marker = remember { MarkerState(point) }
                        SideEffect { marker.position = point }
                        val colors = daybook.badges.getValue(visit.status)
                        val icon = remember(icons, visit.status) {
                            icons.getOrPut(visit.status) {
                                markerIcon(context, size, visit.status, colors.fill.toArgb(), colors.ink.toArgb())
                            }
                        }
                        val label = stringResource(R.string.map_marker_description, visit.customer,
                            stringResource(visit.status.labelId()), time.format(visit.slot))
                        Marker(
                            state = marker, title = label, contentDescription = label, icon = icon,
                            onClick = { bookingId = visit.id; true },
                        )
                    }
                }
            }
        }

        Column(Modifier.align(Alignment.TopCenter).onSizeChanged { headerPx = it.height }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 12.dp, vertical = 8.dp)) {
            Surface(shape = MaterialTheme.shapes.large, tonalElevation = 4.dp, shadowElevation = 3.dp) {
                Column(
                    Modifier.widthIn(max = 600.dp).heightIn(max = maxHeaderHeight)
                        .verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_arrow), stringResource(R.string.view_schedule),
                                modifier = Modifier.size(24.dp).rotate(180f))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.visit_map), style = MaterialTheme.typography.titleLarge)
                            if (day.complete) {
                                Text(pluralStringResource(R.plurals.mapped_visits, visits.size, visits.size))
                            }
                        }
                        TextButton(onClick = { showKey = true }) { Text(stringResource(R.string.map_key)) }
                    }
                    TextButton(onClick = location.show, enabled = available) {
                        Text(stringResource(R.string.map_show_location))
                    }
                    if (!online) StatusNotice(R.string.network_offline, kind = NoticeKind.Offline)
                    if (location.requested) {
                        when {
                            location.access == LocationAccess.DENIED -> LocationRecovery(R.string.map_location_denied, R.string.retry, location.show)
                            location.access == LocationAccess.SETTINGS -> LocationRecovery(R.string.map_location_denied, R.string.map_app_settings, location.show)
                            granted && !location.enabled -> LocationRecovery(R.string.map_location_disabled, R.string.map_enable_location, location.show)
                            locationMissing -> LocationRecovery(R.string.map_location_not_found, R.string.retry, location.show)
                            location.access == LocationAccess.APPROXIMATE -> Text(stringResource(R.string.map_location_approximate))
                        }
                    }
                    when {
                        !available || (!loaded && timedOut) -> {
                            StatusNotice(R.string.map_unavailable) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NoticeAction(R.string.retry, { attempt++ })
                                    TextButton(onClick = onBack) { Text(stringResource(R.string.view_schedule)) }
                                }
                            }
                        }
                        day.failed && !day.complete -> LocationRecovery(R.string.map_visits_unavailable, R.string.retry, onRetryDay)
                        day.complete && visits.isEmpty() -> Text(stringResource(R.string.map_no_visits))
                    }
                }
            }
        }
    }
    if (showKey) {
        AlertDialog(
            onDismissRequest = { showKey = false },
            title = { Text(stringResource(R.string.map_key)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BookingStatus.entries.forEach { StatusBadge(it) }
                }
            },
            confirmButton = { TextButton(onClick = { showKey = false }) { Text(stringResource(R.string.close)) } },
        )
    }
    bookingId?.let { id -> BookingDetailRoute(id, day.zone, detail) { bookingId = null } }
}

@Composable
private fun LocationRecovery(message: Int, action: Int, onClick: () -> Unit) {
    StatusNotice(message) { NoticeAction(action, onClick) }
}

private fun markerIcon(context: android.content.Context, size: Int, status: BookingStatus, fill: Int, ink: Int): BitmapDescriptor {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply { scale(size / 48f, size / 48f) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    val pointer = Path().apply {
        moveTo(16f, 34f)
        lineTo(24f, 47f)
        lineTo(32f, 34f)
        close()
    }
    canvas.drawPath(pointer, paint)
    canvas.drawCircle(24f, 21f, 20f, paint)
    paint.color = fill
    canvas.drawCircle(24f, 21f, 17f, paint)
    ContextCompat.getDrawable(context, status.glyphId())?.mutate()?.apply {
        setTint(ink)
        setBounds(13, 10, 35, 32)
        draw(canvas)
    }
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

private const val MUTED_MAP_STYLE = """[
  {"featureType":"poi","stylers":[{"saturation":-65}]},
  {"featureType":"landscape","stylers":[{"saturation":-45},{"lightness":12}]},
  {"featureType":"road","stylers":[{"saturation":-65}]},
  {"featureType":"water","stylers":[{"saturation":-50},{"lightness":12}]}
]"""
