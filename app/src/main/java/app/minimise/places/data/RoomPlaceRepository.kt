package app.minimise.places.data

import app.minimise.core.db.PlaceDao
import app.minimise.core.db.PlaceEntity
import app.minimise.places.domain.Place
import app.minimise.places.domain.PlaceRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomPlaceRepository @Inject constructor(
    private val dao: PlaceDao,
) : PlaceRepository {
    override val places: Flow<List<Place>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun all(): List<Place> = dao.all().map { it.toDomain() }

    override suspend fun get(id: Long): Place? = dao.get(id)?.toDomain()

    override suspend fun save(place: Place) {
        dao.upsert(
            PlaceEntity(
                id = place.id,
                name = place.name,
                latitude = place.latitude,
                longitude = place.longitude,
                radiusMeters = place.radiusMeters,
                modeId = place.modeId,
            ),
        )
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    private fun PlaceEntity.toDomain() = Place(id, name, latitude, longitude, radiusMeters, modeId)
}
