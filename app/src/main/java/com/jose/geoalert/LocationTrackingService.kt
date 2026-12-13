package com.jose.geoalert

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.model.LatLng
import com.jose.geoalert.domain.ProximityCalculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TrackingSnapshot(
    val isTracking: Boolean = false,
    val userLocation: LatLng? = null,
    val destination: LatLng? = null,
    val destinationName: String = "",
    val radiusMeters: Double = 500.0,
    val currentDistanceMeters: Double? = null,
    val statusMessage: String = "Toca el mapa y escribe el nombre del lugar"
)

class LocationTrackingService : Service() {

    companion object {
        const val ACTION_START = "com.jose.geoalert.ACTION_START_TRACKING"
        const val ACTION_STOP = "com.jose.geoalert.ACTION_STOP_TRACKING"
        const val EXTRA_DEST_LAT = "extra_dest_lat"
        const val EXTRA_DEST_LON = "extra_dest_lon"
        const val EXTRA_DEST_NAME = "extra_dest_name"
        const val EXTRA_RADIUS = "extra_radius"

        private const val CHANNEL_ID = "location_tracking_channel"
        private const val NOTIFICATION_ID = 2

        private val _state = MutableStateFlow(TrackingSnapshot())
        val state: StateFlow<TrackingSnapshot> = _state.asStateFlow()

        fun updateSelection(
            destination: LatLng?,
            destinationName: String,
            radiusMeters: Double
        ) {
            val clamped = radiusMeters.coerceIn(
                ProximityCalculator.MIN_RADIUS_METERS,
                ProximityCalculator.MAX_RADIUS_METERS
            )
            val cleanName = destinationName.trim()
            _state.value = _state.value.copy(
                destination = destination,
                destinationName = cleanName,
                radiusMeters = clamped,
                statusMessage = when {
                    destination != null && cleanName.isNotEmpty() ->
                        "Destino: $cleanName (${clamped.toInt()} m)"
                    destination != null ->
                        "Destino seleccionado (${clamped.toInt()} m)"
                    else ->
                        "Toca el mapa y escribe el nombre del lugar"
                }
            )
        }
        fun resetForNewTrip(message: String = "Viaje detenido. Listo para iniciar de nuevo") {
            val current = _state.value
            _state.value = current.copy(
                isTracking = false,
                currentDistanceMeters = null,
                statusMessage = if (current.destination != null) {
                    val label = current.destinationName.ifBlank { "Destino seleccionado" }
                    "$message ($label · ${current.radiusMeters.toInt()} m)"
                } else {
                    message
                }
            )
        }
    }

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    private var destLat: Double = 0.0
    private var destLon: Double = 0.0
    private var destName: String = "Destino"
    private var targetRadius: Double = 500.0

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopTrackingAndSelf("Monitoreo detenido")
            return START_NOT_STICKY
        }

        if (intent.action == ACTION_START) {
            destLat = intent.getDoubleExtra(EXTRA_DEST_LAT, 0.0)
            destLon = intent.getDoubleExtra(EXTRA_DEST_LON, 0.0)
            val rawName = intent.getStringExtra(EXTRA_DEST_NAME)?.trim().orEmpty()
            destName = if (rawName.isNotEmpty()) rawName else "Destino seleccionado"
            targetRadius = intent.getDoubleExtra(EXTRA_RADIUS, 500.0)
                .coerceIn(ProximityCalculator.MIN_RADIUS_METERS, ProximityCalculator.MAX_RADIUS_METERS)

            val initialMsg = "Rumbo a $destName (radio ${targetRadius.toInt()} m)"
            val notification = buildNotification(initialMsg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            _state.value = _state.value.copy(
                isTracking = true,
                destination = LatLng(destLat, destLon),
                destinationName = destName,
                radiusMeters = targetRadius,
                statusMessage = initialMsg
            )

            startLocationUpdates()
        }

        return START_STICKY
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            stopTrackingAndSelf("Permiso de ubicación no concedido")
            return
        }

        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(2000L)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val currentLatLng = LatLng(loc.latitude, loc.longitude)

                val distance = ProximityCalculator.distanceMeters(
                    loc.latitude,
                    loc.longitude,
                    destLat,
                    destLon
                )

                val msg = "$destName — Distancia: ${distance.toInt()} m / ${targetRadius.toInt()} m"
                _state.value = _state.value.copy(
                    isTracking = true,
                    userLocation = currentLatLng,
                    currentDistanceMeters = distance,
                    statusMessage = msg
                )

                updateNotification(msg)

                if (distance <= targetRadius) {
                    triggerAlarm(destName, distance)
                    stopTrackingAndSelf("¡Llegaste a $destName!")
                }
            }
        }

        fusedLocationClient.requestLocationUpdates(
            request,
            locationCallback!!,
            Looper.getMainLooper()
        )
    }

    private fun triggerAlarm(placeName: String, distanceMeters: Double) {
        val alarmIntent = Intent(this, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_DESTINO, placeName)
            putExtra(AlarmReceiver.EXTRA_DISTANCIA_M, distanceMeters)
        }
        sendBroadcast(alarmIntent)
    }

    private fun stopTrackingAndSelf(finalMessage: String) {
        locationCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
            locationCallback = null
        }
        _state.value = _state.value.copy(
            isTracking = false,
            currentDistanceMeters = null,
            statusMessage = finalMessage
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(contentText: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Monitoreo de viaje",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene activo el seguimiento GPS hasta llegar a tu destino"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, LocationTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("DespiertApp — $destName")
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", stopIntent)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    override fun onDestroy() {
        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}