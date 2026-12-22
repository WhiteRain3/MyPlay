package net.prototux.aare.lyrics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import net.prototux.aare.R

/** LS-1 part 2: the phone's side of "allow the microphone": a notification that opens MyPlay where it is allowed. */
object SyncMicNotice {
    private const val CHANNEL = "myplay_lyrics_sync"
    private const val ID = 0x15_51

    fun show(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.myplay_lyrics_sync_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val pi = net.prototux.aare.ui.phone.next.NextDeepLink.pendingIntent(context, MIC_ROUTE, net.prototux.aare.ui.phone.next.NextDeepLink.CODE_LYRICS_MIC)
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

    /** The phone's page with "Allow the microphone" for the lyrics (Car > Lyrics, the Phone worker's card). */
    const val MIC_ROUTE = "car/lyrics"
}
