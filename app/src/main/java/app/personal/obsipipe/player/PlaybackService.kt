package app.personal.obsipipe.player

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.personal.obsipipe.MainActivity
import app.personal.obsipipe.data.extractor.OkHttpDownloader
import java.io.File

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var simpleCache: SimpleCache? = null

    override fun onCreate() {
        super.onCreate()

        // Use chunked 2 MiB HTTP Range requests for googlevideo.com to counter YouTube throttling.
        val upstreamFactory = YoutubeChunkingDataSource.Factory(
            client = OkHttpDownloader.sharedClient(),
            userAgent = OkHttpDownloader.USER_AGENT,
        )

        // 96 MiB LRU disk cache so replays and short seeks stay off the network.
        val cacheDir = File(cacheDir, "media_cache")
        val cache = SimpleCache(
            cacheDir,
            LeastRecentlyUsedCacheEvictor(96L * 1024L * 1024L),
            StandaloneDatabaseProvider(this),
        ).also { simpleCache = it }

        val dataSourceFactory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val defaultFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory)

        val mergingFactory = object : MediaSource.Factory by defaultFactory {
            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val audioUrl = mediaItem.mediaMetadata.extras?.getString(EXTRA_AUDIO_URL)
                return if (!audioUrl.isNullOrBlank()) {
                    Log.d(TAG, "Creating MergingMediaSource (chunked video + audio)")
                    val videoSource = progressiveFactory.createMediaSource(mediaItem)
                    val audioItem = MediaItem.fromUri(audioUrl)
                    val audioSource = progressiveFactory.createMediaSource(audioItem)
                    MergingMediaSource(true, videoSource, audioSource)
                } else {
                    Log.d(TAG, "Creating single MediaSource for ${mediaItem.localConfiguration?.uri?.host}")
                    defaultFactory.createMediaSource(mediaItem)
                }
            }
        }

        // Fast initial start with deeper forward buffer and 15s back buffer to prevent rebuffering.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                30_000, // minBufferMs
                90_000, // maxBufferMs
                600,    // bufferForPlaybackMs (fast initial start)
                1_500,  // bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(15_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mergingFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(pendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        runCatching { simpleCache?.release() }
        simpleCache = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ObsiPipeBuffer"
        const val EXTRA_AUDIO_URL = "obsipipe_extra_audio_url"
    }
}
