package app.minimise.apps.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.minimise.R
import app.minimise.apps.domain.AutoVaultNotice
import app.minimise.launcher.HomeActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import timber.log.Timber

/** "Instagram went into the Vault", as a quiet notification. */
class NotificationAutoVaultNotice @Inject constructor(
    @ApplicationContext private val context: Context,
) : AutoVaultNotice {
    override fun show(appLabel: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.notice_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.auto_vault_notice, appLabel))
            .setContentText(context.getString(R.string.auto_vault_notice_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(appLabel.hashCode(), notification) }.onFailure { Timber.w(it, "Could not post the notice") }
    }

    private companion object {
        const val CHANNEL = "notices"
    }
}
