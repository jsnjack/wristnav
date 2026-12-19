package io.github.jsnjack.wristnav.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.jsnjack.wristnav.geo.LatLon
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * What the map shows: the route, the destination and the walker, and the
 * route's rides on public transport, and the [start] the walker chose, when
 * that is not where they are. Once the walk ended on the watch, the
 * way [walked] takes the route's place. A journey in History shows instead
 * the route as [planned] (dashed), the way [walked] in parts, [marks]
 * where the walker left the route and [stops] where they stopped. History
 * itself shows its [heat] lines, fitted to [heatFocus].
 */
data class MapModel(
    val route: List<LatLon>? = null,
    val destination: LatLon? = null,
    val here: LatLon? = null,
    val rides: List<MapRide> = emptyList(),
    val planned: List<LatLon>? = null,
    val walked: List<List<LatLon>> = emptyList(),
    val marks: List<LatLon> = emptyList(),
    val stops: List<LatLon> = emptyList(),
    /** [route] is for a bike: it and the pin are blue rather than magenta. */
    val ride: Boolean = false,
    val heat: List<MapHeat> = emptyList(),
    /** The area the camera fits for [heat]; the lines themselves may reach beyond it. */
    val heatFocus: List<LatLon> = emptyList(),
    val start: LatLon? = null,
) {
    /** Everything the camera fits on screen. */
    val lines: List<LatLon>
        get() = route.orEmpty() + planned.orEmpty() + walked.flatten() + heatFocus

    /** With a chosen start the walker may be in another town, so the camera leaves them out. */
    val fitsHere: Boolean
        get() = route != null && start == null
}

/** A faint line of History's heatmap in [colour] (ARGB): a street taken often turns solid where its lines overlap. */
data class MapHeat(val points: List<LatLon>, val colour: Int)

/** A ride on public transport along the route, drawn in its line's colour (ARGB; null for none). */
data class MapRide(val points: List<LatLon>, val colour: Int?)

/**
 * The OpenStreetMap street map from OpenFreeMap (free, no key) through
 * MapLibre, with the route on it. [padding] is the part of the map that the
 * search bar and the sheet cover, so the route is fitted into the rest. A tap
 * or a long press goes to [onPick] when there is one.
 */
@Composable
fun RouteMap(model: MapModel, padding: PaddingValues, onPick: ((LatLon) -> Unit)?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val mapView = remember {
        // MapLibre needs its one instance before the first map view; later calls return it.
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    // History's heatmap goes on a grey map in the light theme, so its colours stand out against
    // the coloured roads and the blue water; the dark map is muted already.
    val muted = model.heat.isNotEmpty()
    LaunchedEffect(mapView, dark, muted) {
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.cameraPosition = CameraPosition.Builder().target(LatLng(30.0, 10.0)).zoom(1.5).build()
            val uri = when {
                dark -> STYLE_DARK
                muted -> STYLE_MUTED
                else -> STYLE_LIGHT
            }
            m.setStyle(Style.Builder().fromUri(uri)) { loaded ->
                addLayers(loaded)
                style = loaded
            }
        }
    }

    // The listeners are added once per map; they read the latest callback.
    val pick by rememberUpdatedState(onPick)
    DisposableEffect(map) {
        val m = map
        if (m == null) return@DisposableEffect onDispose {}
        fun picked(at: LatLng): Boolean {
            val callback = pick ?: return false
            callback(LatLon(at.latitude, at.longitude))
            return true
        }
        val tap = MapLibreMap.OnMapClickListener { picked(it) }
        val press = MapLibreMap.OnMapLongClickListener {
            picked(it).also { done -> if (done) mapView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        }
        m.addOnMapClickListener(tap)
        m.addOnMapLongClickListener(press)
        onDispose {
            m.removeOnMapClickListener(tap)
            m.removeOnMapLongClickListener(press)
        }
    }

    val insets = with(density) {
        intArrayOf(
            padding.calculateLeftPadding(LayoutDirection.Ltr).roundToPx(),
            padding.calculateTopPadding().roundToPx(),
            padding.calculateRightPadding(LayoutDirection.Ltr).roundToPx(),
            padding.calculateBottomPadding().roundToPx(),
        )
    }
    val margin = with(density) { MARGIN_DP.dp().roundToPx() }
    // The pin stands above its point, so the top needs room for it.
    val pin = with(density) { PIN_DP.dp().roundToPx() }

    LaunchedEffect(style, model) {
        val loaded = style ?: return@LaunchedEffect
        loaded.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(lines(listOfNotNull(model.route)))
        loaded.getSourceAs<GeoJsonSource>(PLANNED)?.setGeoJson(lines(listOfNotNull(model.planned)))
        loaded.getSourceAs<GeoJsonSource>(WALKED)?.setGeoJson(lines(model.walked))
        loaded.getSourceAs<GeoJsonSource>(MARKS)?.setGeoJson(FeatureCollection.fromFeatures(model.marks.map { Feature.fromGeometry(point(it)) }))
        loaded.getSourceAs<GeoJsonSource>(STOPS)?.setGeoJson(FeatureCollection.fromFeatures(model.stops.map { Feature.fromGeometry(point(it)) }))
        val rides = model.rides.filter { it.points.size >= 2 }.map { ride ->
            Feature.fromGeometry(LineString.fromLngLats(ride.points.map(::point))).apply {
                addStringProperty(COLOUR, "#%06x".format((ride.colour ?: RIDE_GREY) and 0xFFFFFF))
            }
        }
        loaded.getSourceAs<GeoJsonSource>(RIDES)?.setGeoJson(FeatureCollection.fromFeatures(rides))
        val heat = model.heat.filter { it.points.size >= 2 }.map { line ->
            Feature.fromGeometry(LineString.fromLngLats(line.points.map(::point))).apply {
                addStringProperty(COLOUR, "#%06x".format(line.colour and 0xFFFFFF))
            }
        }
        loaded.getSourceAs<GeoJsonSource>(HEAT)?.setGeoJson(FeatureCollection.fromFeatures(heat))
        loaded.getSourceAs<GeoJsonSource>(DESTINATION)?.setGeoJson(model.destination.toFeatures())
        loaded.getSourceAs<GeoJsonSource>(HERE)?.setGeoJson(model.here.toFeatures())
        loaded.getSourceAs<GeoJsonSource>(START)?.setGeoJson(model.start.toFeatures())
        loaded.getLayerAs<CircleLayer>(START)?.setProperties(PropertyFactory.circleStrokeColor(routeColor(model.ride).toArgb()))
        loaded.getLayerAs<LineLayer>(ROUTE)?.setProperties(PropertyFactory.lineColor(routeColor(model.ride).toArgb()))
        loaded.getLayerAs<SymbolLayer>(DESTINATION)?.setProperties(PropertyFactory.iconImage(if (model.ride) PIN_RIDE else PIN))
    }

    // Moves the camera only when what it should show changes, not on every redraw.
    val lines = model.lines
    val cameraKey = listOf(
        lines.size, lines.firstOrNull(), model.destination, model.start, model.here?.takeIf { lines.isEmpty() && model.destination == null },
    )
    LaunchedEffect(map, cameraKey, insets.toList()) {
        val m = map ?: return@LaunchedEffect
        m.uiSettings.setAttributionMargins(insets[0] + margin, 0, 0, insets[3] + margin)
        val focus = (lines + listOfNotNull(model.destination, model.start, model.here.takeIf { model.fitsHere }))
        when {
            focus.size >= 2 -> {
                val bounds = LatLngBounds.Builder().apply { focus.forEach { include(LatLng(it.lat, it.lon)) } }.build()
                m.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(
                        bounds, insets[0] + margin, insets[1] + margin + pin, insets[2] + margin, insets[3] + margin,
                    ),
                    CAMERA_MS,
                )
            }
            model.destination != null || model.here != null -> {
                val target = model.destination ?: model.here!!
                m.setPadding(insets[0], insets[1], insets[2], insets[3])
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(target.lat, target.lon), PLACE_ZOOM), CAMERA_MS)
            }
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun addLayers(style: Style) {
    style.addSource(GeoJsonSource(ROUTE))
    style.addSource(GeoJsonSource(PLANNED))
    style.addSource(GeoJsonSource(WALKED))
    style.addSource(GeoJsonSource(MARKS))
    style.addSource(GeoJsonSource(STOPS))
    style.addSource(GeoJsonSource(RIDES))
    style.addSource(GeoJsonSource(DESTINATION))
    style.addSource(GeoJsonSource(HERE))
    style.addSource(GeoJsonSource(START))
    style.addSource(GeoJsonSource(HEAT))
    style.addImage(PIN, pinBitmap(RouteColor))
    style.addImage(PIN_RIDE, pinBitmap(CyclingColor))
    // The route goes under the street names, so they stay readable, and over
    // everything else. Liberty draws one-way arrows (a symbol layer) below its
    // bridges and buildings, and the dark style draws railways and borders
    // after its one-way arrows, so the place is the first symbol layer after
    // the last layer that is not one.
    val layers = style.layers
    val shapes = layers.indexOfLast { it !is SymbolLayer }
    val labels = layers.drop(shapes + 1).firstOrNull { it is SymbolLayer }?.id
    val casing = LineLayer("$ROUTE-casing", ROUTE).withProperties(
        PropertyFactory.lineColor(Color.White.toArgb()),
        PropertyFactory.lineWidth(10f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val line = LineLayer(ROUTE, ROUTE).withProperties(
        PropertyFactory.lineColor(RouteColor.toArgb()),
        PropertyFactory.lineWidth(6f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    // A ride covers the route in its line's colour: the walker rides it, not walks it.
    val rides = LineLayer(RIDES, RIDES).withProperties(
        PropertyFactory.lineColor(Expression.toColor(Expression.get(COLOUR))),
        PropertyFactory.lineWidth(6f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    // History: the route as planned, dashed, under the way walked.
    val planned = LineLayer(PLANNED, PLANNED).withProperties(
        PropertyFactory.lineColor(RouteColor.toArgb()),
        PropertyFactory.lineWidth(4f),
        PropertyFactory.lineDasharray(arrayOf(1.5f, 1.5f)),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val walked = LineLayer(WALKED, WALKED).withProperties(
        PropertyFactory.lineColor(WalkedColor.toArgb()),
        PropertyFactory.lineWidth(5f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    // History's heatmap: each line faint, with a soft edge, so overlaps build up;
    // wider as the map zooms in, as a street is.
    val heatEdge = LineLayer("$HEAT-edge", HEAT).withProperties(
        PropertyFactory.lineColor(Expression.toColor(Expression.get(COLOUR))),
        PropertyFactory.lineWidth(byZoom(10f to 8f, 14f to 12f, 17f to 22f)),
        PropertyFactory.lineBlur(byZoom(10f to 5f, 14f to 7f, 17f to 12f)),
        PropertyFactory.lineOpacity(HEAT_EDGE_OPACITY),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    val heat = LineLayer(HEAT, HEAT).withProperties(
        PropertyFactory.lineColor(Expression.toColor(Expression.get(COLOUR))),
        PropertyFactory.lineWidth(byZoom(10f to 3f, 14f to 4.5f, 17f to 9f)),
        PropertyFactory.lineOpacity(HEAT_OPACITY),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    // A ride on public transport shows over the plan's dashes.
    for (layer in listOf(heatEdge, heat, casing, line, planned, rides, walked)) {
        if (labels != null) style.addLayerBelow(layer, labels) else style.addLayer(layer)
    }
    style.addLayer(
        CircleLayer(STOPS, STOPS).withProperties(
            PropertyFactory.circleRadius(6f),
            PropertyFactory.circleColor(StopColor.toArgb()),
            PropertyFactory.circleStrokeColor(Color.White.toArgb()),
            PropertyFactory.circleStrokeWidth(2f),
        ),
    )
    style.addLayer(
        CircleLayer(MARKS, MARKS).withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor(Color.Transparent.toArgb()),
            PropertyFactory.circleStrokeColor(RerouteColor.toArgb()),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    style.addLayer(
        CircleLayer(START, START).withProperties(
            PropertyFactory.circleRadius(6f),
            PropertyFactory.circleColor(Color.White.toArgb()),
            PropertyFactory.circleStrokeColor(RouteColor.toArgb()),
            PropertyFactory.circleStrokeWidth(4f),
        ),
    )
    style.addLayer(
        CircleLayer(HERE, HERE).withProperties(
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleColor(HereColor.toArgb()),
            PropertyFactory.circleStrokeColor(Color.White.toArgb()),
            PropertyFactory.circleStrokeWidth(3f),
        ),
    )
    style.addLayer(
        SymbolLayer(DESTINATION, DESTINATION).withProperties(
            PropertyFactory.iconImage(PIN),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ),
    )
}

/** A width that grows with the zoom between [stops] (zoom to dp). */
private fun byZoom(vararg stops: Pair<Float, Float>): Expression = Expression.interpolate(
    Expression.exponential(1.5f),
    Expression.zoom(),
    *stops.map { (zoom, width) -> Expression.stop(zoom, width) }.toTypedArray(),
)

/** A map pin in [color], the route's, with a white dot, drawn once. */
private fun pinBitmap(color: Color): Bitmap {
    val width = 64
    val height = 84
    val bitmap = createBitmap(width, height)
    val canvas = Canvas(bitmap)
    val r = width / 2f - 4f
    val cx = width / 2f
    val cy = r + 4f
    val pin = Path().apply {
        addCircle(cx, cy, r, Path.Direction.CW)
        moveTo(cx - r * 0.62f, cy + r * 0.78f)
        lineTo(cx, height - 2f)
        lineTo(cx + r * 0.62f, cy + r * 0.78f)
        close()
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 6f
    canvas.drawPath(pin, paint)
    paint.style = Paint.Style.FILL
    paint.color = color.toArgb()
    canvas.drawPath(pin, paint)
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(cx, cy, r * 0.38f, paint)
    return bitmap
}

private fun point(p: LatLon): Point = Point.fromLngLat(p.lon, p.lat)

/** Lines of two points or more, as features. */
private fun lines(parts: List<List<LatLon>>): FeatureCollection =
    FeatureCollection.fromFeatures(parts.filter { it.size >= 2 }.map { Feature.fromGeometry(LineString.fromLngLats(it.map(::point))) })

private fun LatLon?.toFeatures(): FeatureCollection =
    FeatureCollection.fromFeatures(listOfNotNull(this?.let { Feature.fromGeometry(point(it)) }))

private fun Int.dp() = androidx.compose.ui.unit.Dp(toFloat())

private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

/** Grey, for History's heatmap. */
private const val STYLE_MUTED = "https://tiles.openfreemap.org/styles/positron"
private const val ROUTE = "route"
private const val PLANNED = "planned"
private const val WALKED = "walked"
private const val MARKS = "marks"
private const val STOPS = "stops"
private const val RIDES = "rides"
private const val COLOUR = "colour"

/** A ride whose line has no colour of its own. */
private const val RIDE_GREY = 0x607D8B
private const val DESTINATION = "destination"
private const val HERE = "here"
private const val START = "start"
private const val HEAT = "heat"

/** One line of the heatmap; about four on one street look solid. */
private const val HEAT_OPACITY = 0.45f
private const val HEAT_EDGE_OPACITY = 0.12f
private const val PIN = "pin"
private const val PIN_RIDE = "pin-ride"
private const val MARGIN_DP = 24
private const val PIN_DP = 36
private const val PLACE_ZOOM = 15.0
private const val CAMERA_MS = 600
