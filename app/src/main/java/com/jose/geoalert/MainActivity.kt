package com.jose.geoalert

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import com.jose.geoalert.domain.ProximityCalculator

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                DespiertAppScreen()
            }
        }
    }

    private fun activarAlarmaPrueba(nombreDestino: String, retrasoMs: Long = 15_000L) {
        val alarmManager = getSystemService(AlarmManager::class.java) ?: return
        val alarmIntent = Intent(this, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_DESTINO, nombreDestino.ifBlank { "Destino de prueba" })
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            999,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val abrirApp = PendingIntent.getActivity(
            this,
            998,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val momento = System.currentTimeMillis() + retrasoMs
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(momento, abrirApp),
                pendingIntent
            )
        } catch (_: SecurityException) {
            sendBroadcast(alarmIntent)
        }
    }

    private fun iniciarMonitoreoServicio(destino: LatLng, nombreDestino: String, radio: Double) {
        val intent = Intent(this, LocationTrackingService::class.java).apply {
            action = LocationTrackingService.ACTION_START
            putExtra(LocationTrackingService.EXTRA_DEST_LAT, destino.latitude)
            putExtra(LocationTrackingService.EXTRA_DEST_LON, destino.longitude)
            putExtra(LocationTrackingService.EXTRA_DEST_NAME, nombreDestino)
            putExtra(LocationTrackingService.EXTRA_RADIUS, radio)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun detenerTodo() {
        // 1. Detener servicio de ubicación
        val stopTrackingIntent = Intent(this, LocationTrackingService::class.java).apply {
            action = LocationTrackingService.ACTION_STOP
        }
        startService(stopTrackingIntent)
        stopService(Intent(this, LocationTrackingService::class.java))

        // 2. Detener servicio de alarma y cancelar alarma programada de prueba si existía
        val stopAlarmIntent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_DETENER
        }
        startService(stopAlarmIntent)
        stopService(Intent(this, AlarmService::class.java))

        val alarmManager = getSystemService(AlarmManager::class.java)
        val pendingTestAlarm = PendingIntent.getBroadcast(
            this,
            999,
            Intent(this, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager?.cancel(pendingTestAlarm)

        // 3. Reiniciar estado para dejar "Iniciar viaje" listo para un nuevo trayecto
        LocationTrackingService.resetForNewTrip()
    }

    @Composable
    fun DespiertAppScreen() {
        val context = LocalContext.current
        val trackingState by LocationTrackingService.state.collectAsState()

        var nombreLugar by remember { mutableStateOf("") }
        var radioSlider by remember { mutableStateOf(500f) }
        var mostrarAvisoPrivacidad by remember { mutableStateOf(false) }
        var permisoUbicacionConcedido by remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
            )
        }

        val cameraPositionState = rememberCameraPositionState {
            position = CameraPosition.fromLatLngZoom(LatLng(4.8600, -74.0550), 13f)
        }

        val backgroundPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { }

        val foregroundPermissionsLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
            permisoUbicacionConcedido = fineGranted
            if (fineGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        }

        LaunchedEffect(Unit) {
            if (!permisoUbicacionConcedido) {
                mostrarAvisoPrivacidad = true
            } else {
                val fused = LocationServices.getFusedLocationProviderClient(context)
                fused.lastLocation.addOnSuccessListener { loc ->
                    if (loc != null) {
                        cameraPositionState.move(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(loc.latitude, loc.longitude),
                                14f
                            )
                        )
                    }
                }
            }
        }

        if (mostrarAvisoPrivacidad) {
            AlertDialog(
                onDismissRequest = { },
                title = { Text("Aviso de Privacidad y Ubicación") },
                text = {
                    Text(
                        "DespiertApp utiliza tu ubicación en primer y segundo plano únicamente " +
                                "mientras tienes una alarma de destino activa, para calcular la distancia " +
                                "a tu lugar de llegada incluso con la pantalla bloqueada. Los datos se " +
                                "procesan solo en este dispositivo (Ley 1581 de 2012)."
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        mostrarAvisoPrivacidad = false
                        val permisos = mutableListOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permisos.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        foregroundPermissionsLauncher.launch(permisos.toTypedArray())
                    }) {
                        Text("Aceptar y continuar")
                    }
                }
            )
        }

        val necesitaPermisoFullScreen = remember(context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val manager = context.getSystemService(NotificationManager::class.java)
                manager != null && !manager.canUseFullScreenIntent()
            } else {
                false
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "DespiertApp",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = trackingState.statusMessage,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = nombreLugar,
                        onValueChange = { nuevoNombre ->
                            nombreLugar = nuevoNombre
                            LocationTrackingService.updateSelection(
                                trackingState.destination,
                                nuevoNombre,
                                radioSlider.toDouble()
                            )
                        },
                        label = { Text("Nombre del lugar de destino") },
                        placeholder = { Text("Ej. Portal Norte, Terminal Chía...") },
                        singleLine = true,
                        enabled = !trackingState.isTracking,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (necesitaPermisoFullScreen) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                    val i = Intent(
                                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(i)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Habilitar alarma en pantalla bloqueada")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Radio de alerta: ${radioSlider.toInt()} m",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = radioSlider,
                        onValueChange = { nuevoRadio ->
                            radioSlider = nuevoRadio
                            LocationTrackingService.updateSelection(
                                trackingState.destination,
                                nombreLugar,
                                nuevoRadio.toDouble()
                            )
                        },
                        valueRange = ProximityCalculator.MIN_RADIUS_METERS.toFloat()..ProximityCalculator.MAX_RADIUS_METERS.toFloat(),
                        enabled = !trackingState.isTracking
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val dest = trackingState.destination
                                if (dest != null) {
                                    iniciarMonitoreoServicio(
                                        destino = dest,
                                        nombreDestino = nombreLugar,
                                        radio = radioSlider.toDouble()
                                    )
                                }
                            },
                            enabled = trackingState.destination != null && !trackingState.isTracking,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Iniciar viaje")
                        }

                        OutlinedButton(
                            onClick = { detenerTodo() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Detener")
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = { activarAlarmaPrueba(nombreLugar, 15_000L) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Probar alarma en bloqueo (15 s)")
                    }
                }
            }

            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(isMyLocationEnabled = permisoUbicacionConcedido),
                onMapClick = { latLng ->
                    if (!trackingState.isTracking) {
                        LocationTrackingService.updateSelection(
                            latLng,
                            nombreLugar,
                            radioSlider.toDouble()
                        )
                    }
                }
            ) {
                trackingState.destination?.let { dest ->
                    Marker(
                        state = MarkerState(position = dest),
                        title = nombreLugar.trim().ifEmpty { "Destino seleccionado" }
                    )
                    Circle(
                        center = dest,
                        radius = trackingState.radiusMeters,
                        fillColor = Color(0x331E88E5),
                        strokeColor = Color(0xFF1E88E5),
                        strokeWidth = 3f
                    )
                }
            }
        }
    }
}