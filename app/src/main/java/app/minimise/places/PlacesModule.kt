package app.minimise.places

import app.minimise.places.data.DevicePlaceReadings
import app.minimise.places.data.RoomPlaceRepository
import app.minimise.places.domain.PlaceReadings
import app.minimise.places.domain.PlaceRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PlacesModule {
    @Binds
    abstract fun placeRepository(impl: RoomPlaceRepository): PlaceRepository

    @Binds
    abstract fun placeReadings(impl: DevicePlaceReadings): PlaceReadings
}
