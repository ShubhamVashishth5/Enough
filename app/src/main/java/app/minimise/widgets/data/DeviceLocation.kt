package app.minimise.widgets.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import app.minimise.core.Defaults
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * The phone's location, from Android's own LocationManager (no Play Services). The weather line only needs
 * coarse location: a couple of kilometres is plenty there. Places need precise location, asked for when the
 * first place is added.
 */
class DeviceLocation @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val locationManager: LocationManager? = context.getSystemService(LocationManager::class.java)

    /** Either precise or approximate location is allowed. */
    fun hasPermission(): Boolean = granted(Manifest.permission.ACCESS_COARSE_LOCATION) || hasPrecisePermission()

    fun hasPrecisePermission(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    /** Location is switched on in the phone's settings. */
    fun isLocationOn(): Boolean = runCatching { locationManager?.isLocationEnabled == true }.getOrDefault(false)

    /**
     * A last known location no older than [maxAge] if there is one, otherwise a new reading. With [fallBack],
     * an older last known location stands in when no new one comes, which is fine for the weather; without
     * it, null. Null too when location isn't allowed.
     */
    @SuppressLint("MissingPermission")
    suspend fun current(maxAge: Duration = Defaults.LOCATION_FRESH_FOR, fallBack: Boolean = true): Location? {
        val manager = locationManager ?: return null
        if (!hasPermission()) return null
        val last = runCatching {
            manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.elapsedRealtimeNanos }
        }.onFailure { Timber.w(it, "No last known location") }.getOrNull()
        if (last != null && age(last) < maxAge) return last
        val older = last.takeIf { fallBack }
        val precise = hasPrecisePermission()
        val provider = provider(manager, precise) ?: return older
        // The system may answer from its own cache, so hold that to the same age.
        return withTimeoutOrNull(Defaults.LOCATION_TIMEOUT) { fresh(manager, provider, precise) }
            ?.takeIf { fallBack || age(it) < maxAge.coerceAtLeast(Defaults.LOCATION_TIMEOUT) }
            ?: older
    }

    private fun granted(permission: String): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun age(location: Location) = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos).nanoseconds

    /**
     * With coarse location only, GPS is usable from Android 12, which blurs it like the network fix. With
     * precise location GPS can be used on every version, and is tried before the network.
     */
    private fun provider(manager: LocationManager, precise: Boolean): String? {
        val enabled = manager.getProviders(true)
        val fused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in enabled
        val gps = LocationManager.GPS_PROVIDER in enabled && (precise || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val network = LocationManager.NETWORK_PROVIDER in enabled
        return when {
            fused -> LocationManager.FUSED_PROVIDER
            precise && gps -> LocationManager.GPS_PROVIDER
            network -> LocationManager.NETWORK_PROVIDER
            gps -> LocationManager.GPS_PROVIDER
            else -> null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fresh(manager: LocationManager, provider: String, precise: Boolean): Location? = suspendCancellableCoroutine { cont ->
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                // A place needs the best fix the phone can give; the weather is fine with less.
                val quality = if (precise) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY
                val request = LocationRequest.Builder(0)
                    .setQuality(quality)
                    .setDurationMillis(Defaults.LOCATION_TIMEOUT.inWholeMilliseconds)
                    .build()
                manager.getCurrentLocation(provider, request, signal, context.mainExecutor) { cont.resume(it) }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                manager.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) }
            } else {
                // Android 10's LocationListener has no default methods, so every one is written out.
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (cont.isActive) cont.resume(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

                    override fun onProviderEnabled(provider: String) = Unit

                    override fun onProviderDisabled(provider: String) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                cont.invokeOnCancellation { manager.removeUpdates(listener) }
                @Suppress("DEPRECATION")
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        } catch (e: RuntimeException) {
            Timber.w(e, "No location from %s", provider)
            if (cont.isActive) cont.resume(null)
        }
    }
}

/** Marked as coming from a mock location app. */
val Location.isMockReading: Boolean
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else @Suppress("DEPRECATION") isFromMockProvider
