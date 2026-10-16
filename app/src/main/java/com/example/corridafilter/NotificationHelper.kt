package com.example.corridafilter

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build

/** Notificação fixa que mostra o estado do filtro e permite ativar/desativar. */
object NotificationHelper {
    private const val CHANNEL_ID = "status"
    private const val NOTIF_ID = 1
    const val ACTION_TOGGLE = "com.example.corridafilter.TOGGLE"

    fun update(context: Context) {
        val ctx = context.applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = Prefs(ctx)
        val enabled = prefs.enabled

        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Status do filtro", NotificationManager.IMPORTANCE_LOW)
            )
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val togglePi = PendingIntent.getBroadcast(
            ctx, 0,
            Intent(ctx, ToggleReceiver::class.java).setAction(ACTION_TOGGLE),
            flags
        )
        val openPi = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java), flags
        )

        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL_ID)
        else Notification.Builder(ctx).setPriority(Notification.PRIORITY_LOW)

        val title = if (enabled) "Filtro ativo" else "Filtro pausado"
        val text = if (enabled)
            String.format("Recusando corridas abaixo de R$ %.2f/km", prefs.minPerKm)
        else "Nenhuma corrida será recusada"
        val actionLabel = if (enabled) "Desativar" else "Ativar"
        val actionIcon = if (enabled) android.R.drawable.ic_menu_close_clear_cancel
        else android.R.drawable.ic_media_play

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(ctx, actionIcon), actionLabel, togglePi
                ).build()
            )
            .build()

        nm.notify(NOTIF_ID, notification)
    }

    fun cancel(context: Context) {
        context.applicationContext
            .getSystemService(NotificationManager::class.java)
            .cancel(NOTIF_ID)
    }
}
