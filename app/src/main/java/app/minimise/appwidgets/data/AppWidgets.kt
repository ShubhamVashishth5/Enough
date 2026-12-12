package app.minimise.appwidgets.data

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.SizeF
import androidx.core.graphics.drawable.toBitmap
import app.minimise.appwidgets.domain.CatalogWidget
import app.minimise.appwidgets.domain.SizeSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import timber.log.Timber

/** How a widget's settings screen ended, for the widget [id]. */
data class ConfigureResult(val id: Int, val ok: Boolean)

/**
 * Enough's side of Android's widgets: the one AppWidgetHost that every widget on the sheet belongs to,
 * and the calls to list, add, set up, size and remove them. Only the phone's main profile: no work
 * profile or Private space widgets.
 */
@Singleton
class AppWidgets @Inject constructor(@ApplicationContext private val context: Context) {
    /** False on phones without widgets (some Android Go builds): the option then stays off. */
    val supported: Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS)

    private val manager: AppWidgetManager? = if (supported) AppWidgetManager.getInstance(context) else null

    private val removedIds = MutableSharedFlow<Int>(extraBufferCapacity = 16)

    /** A widget Android took away, as when its app updated without it. */
    val removed: SharedFlow<Int> = removedIds.asSharedFlow()

    private val configureResults = MutableSharedFlow<ConfigureResult>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each widget settings screen opened by [startConfiguring], as it closes. */
    val configured: SharedFlow<ConfigureResult> = configureResults.asSharedFlow()

    private val providersChangedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** An app with widgets was installed, updated or removed: the picker's list is out of date. */
    val providersChanged: SharedFlow<Unit> = providersChangedEvents.asSharedFlow()

    private val host = object : AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            WidgetHostView(context)

        override fun onProvidersChanged() {
            providers.clear()
            providersChangedEvents.tryEmit(Unit)
        }

        override fun onAppWidgetRemoved(appWidgetId: Int) {
            removedIds.tryEmit(appWidgetId)
        }
    }

    /** Every widget the picker last listed, by provider, so picking one needn't ask Android again. */
    private val providers = ConcurrentHashMap<String, AppWidgetProviderInfo>()

    /** The widget whose settings screen is open: its result may come back without the id. */
    @Volatile
    private var configuring: Int? = null

    /** While the sheet is on screen: widgets update only while their host listens. */
    fun startListening() {
        if (!supported) return
        runCatching { host.startListening() }.onFailure { Timber.w(it, "Widget host didn't start listening") }
    }

    fun stopListening() {
        if (!supported) return
        runCatching { host.stopListening() }.onFailure { Timber.w(it, "Widget host didn't stop listening") }
    }

    /** Every widget offered for home screens, apart from those their apps keep out of pickers. */
    suspend fun catalog(): List<CatalogWidget> = withContext(Dispatchers.IO) {
        val manager = manager ?: return@withContext emptyList()
        val packages = context.packageManager
        val density = context.resources.displayMetrics.density
        val appLabels = mutableMapOf<String, String>()
        manager.getInstalledProvidersForProfile(Process.myUserHandle())
            .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
            .filter { it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
            .mapNotNull { info ->
                runCatching {
                    val provider = providerOf(info)
                    val packageName = info.provider.packageName
                    providers[provider] = info
                    CatalogWidget(
                        provider = provider,
                        packageName = packageName,
                        appLabel = appLabels.getOrPut(packageName) { appLabel(packages, packageName) },
                        label = info.loadLabel(packages).orEmpty().ifBlank { packageName },
                        spec = spec(info, density),
                        description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            info.loadDescription(context)?.toString()?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        },
                    )
                }.onFailure { Timber.w(it, "Skipped widget %s", info.provider) }.getOrNull()
            }
    }

    /** What Android knows of the widget [id] on this phone; null once it's gone (its app removed). */
    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager?.getAppWidgetInfo(id) }.getOrNull()

    fun spec(info: AppWidgetProviderInfo): SizeSpec = spec(info, context.resources.displayMetrics.density)

    fun label(info: AppWidgetProviderInfo): String = runCatching { info.loadLabel(context.packageManager) }.getOrNull().orEmpty()

    /** True when the widget's app lets you change its settings after it's on the sheet. */
    fun reconfigurable(info: AppWidgetProviderInfo): Boolean =
        info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

    /** True when the widget's app has a settings screen to show before it's placed. Optional ones are skipped. */
    fun needsConfiguring(info: AppWidgetProviderInfo): Boolean {
        if (info.configure == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 &&
            reconfigurable(info)
        ) {
            return false
        }
        return true
    }

    /** The provider info for a widget the picker listed. */
    fun provider(provider: String): AppWidgetProviderInfo? = providers[provider]

    /** A new widget id, before the widget is bound to it; null on failure. */
    fun allocate(): Int? = if (supported) runCatching { host.allocateAppWidgetId() }.onFailure { Timber.w(it, "No widget id") }.getOrNull() else null

    fun delete(id: Int) {
        if (!supported) return
        runCatching { host.deleteAppWidgetId(id) }.onFailure { Timber.w(it, "Couldn't delete widget %d", id) }
    }

    /** Binds [id] to [info]'s widget if the user has let Enough add widgets; false means [bindIntent] must ask. */
    fun bind(id: Int, info: AppWidgetProviderInfo, options: Bundle): Boolean =
        runCatching { manager?.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, options) == true }
            .onFailure { Timber.w(it, "Couldn't bind widget %s", info.provider) }
            .getOrDefault(false)

    /** Android's own "Allow Enough to create widgets" question, for one widget. */
    fun bindIntent(id: Int, info: AppWidgetProviderInfo): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    /** Passes on a size once the user allowed the widget through [bindIntent], which can't carry one. */
    fun updateOptions(id: Int, options: Bundle) {
        runCatching { manager?.updateAppWidgetOptions(id, options) }.onFailure { Timber.w(it, "Couldn't size widget %d", id) }
    }

    /**
     * Opens the widget's own settings screen. Its result reaches [onActivityResult] through [activity],
     * as AppWidgetHost has no ActivityResult API. False if it couldn't be opened.
     */
    fun startConfiguring(activity: Activity, id: Int): Boolean {
        configuring = id
        return try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null)
            true
        } catch (e: ActivityNotFoundException) {
            Timber.w(e, "No settings screen for widget %d", id)
            configuring = null
            false
        } catch (e: SecurityException) {
            Timber.w(e, "Not allowed to open settings for widget %d", id)
            configuring = null
            false
        }
    }

    /** Called by the activity for every result; true if it was a widget settings screen's. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQUEST_CONFIGURE) return false
        val id = configuring ?: data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        configuring = null
        if (id != null && id != AppWidgetManager.INVALID_APPWIDGET_ID) configureResults.tryEmit(ConfigureResult(id, resultCode == Activity.RESULT_OK))
        return true
    }

    /** A view for the widget [id], or null if Android no longer knows it. Each call makes a new view. */
    fun createView(viewContext: Context, id: Int): WidgetHostView? {
        val info = info(id) ?: return null
        return runCatching { host.createView(viewContext, id, info) as? WidgetHostView }
            .onFailure { Timber.w(it, "Couldn't show widget %d", id) }
            .getOrNull()
    }

    /** Every id this host holds, bound or not. */
    fun heldIds(): Set<Int> = if (supported) runCatching { host.appWidgetIds.toSet() }.getOrDefault(emptySet()) else emptySet()

    /** A widget's preview from its app, or its app's icon, scaled to fit [maxPx]. */
    suspend fun preview(provider: String, maxPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val info = providers[provider] ?: return@withContext null
        runCatching {
            val drawable = info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0) ?: return@runCatching null
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxPx
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxPx
            val scale = minOf(1f, maxPx.toFloat() / max(width, height))
            drawable.toBitmap((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
        }.onFailure { Timber.w(it, "No preview for %s", provider) }.getOrNull()
    }

    private fun appLabel(packages: PackageManager, packageName: String): String =
        runCatching { packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString() }.getOrDefault(packageName)

    companion object {
        /** Any number works, as long as it never changes: Android files this app's widgets under it. */
        private const val HOST_ID = 0x454E

        /** Small, so it can't meet an ActivityResultRegistry code (those start at 0x10000). */
        private const val REQUEST_CONFIGURE = 0x5747

        /** The size to tell a widget's app, in dp: every size key launchers send, so old and new widgets both read it. */
        fun sizeOptions(widthDp: Float, heightDp: Float): Bundle {
            val width = widthDp.roundToInt()
            val height = heightDp.roundToInt()
            return Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
                putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(width.toFloat(), height.toFloat())))
                }
            }
        }

        /** Android gives a widget's sizes in pixels; the sheet works in dp. */
        private fun spec(info: AppWidgetProviderInfo, density: Float): SizeSpec {
            val newer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            return SizeSpec(
                minWidth = info.minWidth / density,
                minHeight = info.minHeight / density,
                minResizeWidth = info.minResizeWidth / density,
                minResizeHeight = info.minResizeHeight / density,
                maxResizeWidth = if (newer) info.maxResizeWidth / density else 0f,
                maxResizeHeight = if (newer) info.maxResizeHeight / density else 0f,
                targetColumns = if (newer) info.targetCellWidth else 0,
                targetRows = if (newer) info.targetCellHeight else 0,
                resizesHorizontally = info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0,
                resizesVertically = info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0,
            )
        }

        /** "package/class", as the sheet's list stores it. */
        fun providerOf(info: AppWidgetProviderInfo): String = info.provider.flattenToString()
    }
}
