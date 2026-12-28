package app.personal.obsipipe

import android.app.Application
import app.personal.obsipipe.data.backup.BackupManager
import app.personal.obsipipe.data.download.DownloadController
import app.personal.obsipipe.data.extractor.OkHttpDownloader
import app.personal.obsipipe.data.extractor.YouTubeRepository
import app.personal.obsipipe.data.local.ObsiPipeDatabase
import app.personal.obsipipe.data.settings.AppPreferences
import app.personal.obsipipe.data.sponsorblock.SponsorBlockClient
import app.personal.obsipipe.player.PlayerController
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import uniffi.obsipipe_core.DownloaderEngine
import uniffi.obsipipe_core.MetadataCache

class ObsiPipeApp : Application() {
    lateinit var database: ObsiPipeDatabase
        private set
    lateinit var metadataCache: MetadataCache
        private set
    lateinit var downloaderEngine: DownloaderEngine
        private set
    lateinit var youtubeRepository: YouTubeRepository
        private set
    lateinit var sponsorBlockClient: SponsorBlockClient
        private set
    lateinit var downloadController: DownloadController
        private set
    lateinit var backupManager: BackupManager
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var playerController: PlayerController
        private set

    override fun onCreate() {
        super.onCreate()

        NewPipe.init(
            OkHttpDownloader(),
            Localization("id", "ID"),
            ContentCountry("ID"),
        )

        database = ObsiPipeDatabase.getInstance(this)
        // 8 MiB in-memory LRU/TTL cache managed by Rust core.
        metadataCache = MetadataCache(
            maxBytes = (8L * 1024L * 1024L).toULong(),
            maxEntries = 256UL,
        )
        downloaderEngine = DownloaderEngine()
        youtubeRepository = YouTubeRepository(metadataCache)
        sponsorBlockClient = SponsorBlockClient(metadataCache)
        downloadController = DownloadController(this, database.downloadDao(), downloaderEngine)
        backupManager = BackupManager(database)
        preferences = AppPreferences(this)
        playerController = PlayerController(this)
    }
}
