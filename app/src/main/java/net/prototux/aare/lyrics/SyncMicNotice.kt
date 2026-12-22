package net.prototux.aare.lyrics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import net.prototux.aare.R

/** LS-1 part 2: the phone's side of "allow the microphone": a notification that opens MyPlay where it is allowed. */
object SyncMicNotice {
    private const val CHANNEL = "myplay_lyrics_sync"
    private const val ID = 0x15_51

    fun show(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.myplay_lyrics_sync_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        open.putExtra(EXTRA_OPEN, OPEN_MIC)
        val pi = PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(ID, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.myplay_lyrics_sync_mic_title))
            .setContentText(context.getString(R.string.myplay_lyrics_sync_mic_text))
            .setContentIntent(pi).setAutoCancel(true).build())
    }

    /** For the log: the outcome, no audio, no song. */
    fun logWord(r: SyncMeasure.Result): String = when (r) {
        is SyncMeasure.Result.Measured -> "measured ${r.ms} ms"
        SyncMeasure.Result.NotHeard -> "didn't hear it clearly"
        SyncMeasure.Result.Failed -> "failed"
        SyncMeasure.Result.Cancelled -> "cancelled"
        SyncMeasure.Result.NoMic -> "needs the microphone"
    }

    /** Asks the phone app to open the page with the Microphone row (the Phone worker routes it). */
    const val EXTRA_OPEN = "net.prototux.aare.extra.OPEN_PAGE"
    const val OPEN_MIC = "car_more_mic"
}
