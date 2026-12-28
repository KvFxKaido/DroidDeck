package com.droiddeck.launcher.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.droiddeck.launcher.FrontEndActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File

/** The video player's session. [SoundtrackService] hosts it: a Lab build cannot declare a service of its own. */
internal object WatchSession {
    const val HINT = "droiddeck.watch"
    const val ACTION_SHOW = "com.droiddeck.launcher.WATCH"

    fun create(context: Context): MediaSession {
        val movie = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val player = ExoPlayer.Builder(context)
            .setAudioAttributes(movie, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val show = Intent(context, FrontEndActivity::class.java).setAction(ACTION_SHOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return MediaSession.Builder(context, player).setId("watch").setCallback(Resolver)
            .setSessionActivity(PendingIntent.getActivity(context, 1, show, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private object Resolver : MediaSession.Callback {
        private fun own(controller: MediaSession.ControllerInfo) = controller.uid == Process.myUid()

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            if (own(controller) || controller.isTrusted) MediaSession.ConnectionResult.AcceptedResultBuilder(session).build()
            else MediaSession.ConnectionResult.reject()

        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (!own(controller)) return Futures.immediateFailedFuture(SecurityException("Only DroidDeck can queue videos"))
            return Futures.immediateFuture(mediaItems.map { it.buildUpon().setUri(Uri.fromFile(File(it.mediaId))).build() }.toMutableList())
        }
    }
}
