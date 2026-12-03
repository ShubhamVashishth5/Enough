package app.minimise.stickers

import app.minimise.stickers.data.RoomModeStickerRepository
import app.minimise.stickers.domain.ModeStickerRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class StickersModule {
    @Binds
    abstract fun modeStickerRepository(impl: RoomModeStickerRepository): ModeStickerRepository
}
