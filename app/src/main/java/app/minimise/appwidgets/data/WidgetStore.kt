package app.minimise.appwidgets.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.minimise.appwidgets.domain.PlacedWidget
import app.minimise.appwidgets.domain.PlacedWidgetCodec
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Its own file, apart from settings: widget ids belong to this phone, so the list stays out of the
 * backup file and device-to-device transfer (see data_extraction_rules.xml).
 */
private val Context.widgetData: DataStore<Preferences> by preferencesDataStore(name = "widgets")

/** The widgets on the sheet, in order. Not a setting: changes apply at once, in and out of a lock period. */
@Singleton
class WidgetStore @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.widgetData

    val widgets: Flow<List<PlacedWidget>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { PlacedWidgetCodec.decode(it[KEY]) }
        .distinctUntilChanged()

    suspend fun current(): List<PlacedWidget> = widgets.first()

    suspend fun update(change: (List<PlacedWidget>) -> List<PlacedWidget>) {
        store.edit { it[KEY] = PlacedWidgetCodec.encode(change(PlacedWidgetCodec.decode(it[KEY]))) }
    }

    private companion object {
        val KEY = stringPreferencesKey("placed_widgets")
    }
}
