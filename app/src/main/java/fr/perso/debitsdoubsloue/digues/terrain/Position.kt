package fr.perso.debitsdoubsloue.digues.terrain

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Position GPS (WGS84) et précision. */
data class Fix(val lon: Double, val lat: Double, val accuracy: Double?, val time: Long)

/**
 * GPS du téléphone (sans service Google : fonctionne hors réseau) et boussole pour l'azimut des photos.
 * Actif seulement quand l'onglet Digues est à l'écran.
 */
class PositionSource(context: Context) : LocationListener, SensorEventListener {
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val _fix = MutableStateFlow<Fix?>(null)
    val fix: StateFlow<Fix?> = _fix
    /** Azimut (degrés, 0 = nord) du haut du téléphone, ou null sans boussole. */
    @Volatile var azimuth: Double? = null; private set
    private var users = 0

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start() {
        if (users++ > 0) return
        runCatching {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { lm.isProviderEnabled(it) }.forEach { p ->
                lm.getLastKnownLocation(p)?.let { if (_fix.value == null) onLocationChanged(it) }
                lm.requestLocationUpdates(p, 1000L, 0f, this, Looper.getMainLooper())
            }
        }
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    @Synchronized
    fun stop() {
        if (users == 0 || --users > 0) return
        runCatching { lm.removeUpdates(this) }
        sm.unregisterListener(this)
    }

    override fun onLocationChanged(l: Location) {
        val cur = _fix.value
        // on garde le GPS s'il est plus précis qu'une position réseau récente
        if (cur != null && l.provider == LocationManager.NETWORK_PROVIDER && (cur.accuracy ?: 99.0) < l.accuracy && l.time - cur.time < 20_000) return
        _fix.value = Fix(l.longitude, l.latitude, if (l.hasAccuracy()) l.accuracy.toDouble() else null, l.time)
    }

    @Deprecated("API") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    private val rot = FloatArray(9); private val ori = FloatArray(3)
    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        SensorManager.getOrientation(rot, ori)
        azimuth = (Math.toDegrees(ori[0].toDouble()) + 360) % 360
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit

    /** Pour les tests et captures : position imposée. */
    fun set(f: Fix?) { _fix.value = f }
}
