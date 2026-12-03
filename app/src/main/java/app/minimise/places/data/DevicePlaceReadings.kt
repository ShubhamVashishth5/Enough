package app.minimise.places.data

import app.minimise.places.domain.LocationReading
import app.minimise.places.domain.PlaceReadings
import app.minimise.widgets.data.DeviceLocation
import app.minimise.widgets.data.isMockReading
import javax.inject.Inject
import kotlin.time.Duration

class DevicePlaceReadings @Inject constructor(
    private val location: DeviceLocation,
) : PlaceReadings {
    override fun precise(): Boolean = location.hasPrecisePermission()

    override fun locationOn(): Boolean = location.isLocationOn()

    override suspend fun fresh(maxAge: Duration): LocationReading? =
        location.current(maxAge = maxAge, fallBack = false)?.let {
            LocationReading(
                latitude = it.latitude,
                longitude = it.longitude,
                accuracyMeters = it.accuracy.takeIf { _ -> it.hasAccuracy() },
                isMock = it.isMockReading,
            )
        }
}
