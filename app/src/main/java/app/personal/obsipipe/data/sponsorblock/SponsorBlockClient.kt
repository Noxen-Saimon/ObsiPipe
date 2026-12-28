package app.personal.obsipipe.data.sponsorblock

import app.personal.obsipipe.data.extractor.OkHttpDownloader
import app.personal.obsipipe.data.model.SkipSegmentUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import uniffi.obsipipe_core.MetadataCache
import uniffi.obsipipe_core.SkipSegment
import uniffi.obsipipe_core.mergeSkipSegments
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
private data class RawSponsorSegment(
    val category: String,
    val segment: List<Double>,
    @SerialName("UUID") val uuid: String = "",
)

class SponsorBlockClient(
    private val cache: MetadataCache,
    private val httpClient: OkHttpClient = OkHttpDownloader.sharedClient().newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchSegments(
        videoId: String,
        enabledCategories: Set<String>,
    ): List<SkipSegmentUi> = withContext(Dispatchers.IO) {
        if (videoId.length != 11 || enabledCategories.isEmpty()) return@withContext emptyList()

        val sortedCats = enabledCategories.sorted()
        val cacheKey = "sb:$videoId:${sortedCats.joinToString(",")}"
        val rawJson = cache.get(cacheKey) ?: run {
            val catsJson = json.encodeToString(sortedCats)
            val encodedCats = URLEncoder.encode(catsJson, Charsets.UTF_8.name())
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=$encodedCats"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()

            val body = runCatching {
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use null
                    res.body?.string()
                }
            }.getOrNull() ?: return@withContext emptyList()

            cache.put(cacheKey, body, ttlSeconds = 1800UL)
            body
        }

        val parsed = runCatching {
            json.decodeFromString<List<RawSponsorSegment>>(rawJson)
        }.getOrDefault(emptyList())

        val rustSegments = parsed.mapNotNull { raw ->
            if (raw.segment.size < 2) return@mapNotNull null
            SkipSegment(
                startMs = (raw.segment[0] * 1000.0).toLong().coerceAtLeast(0L).toULong(),
                endMs = (raw.segment[1] * 1000.0).toLong().coerceAtLeast(0L).toULong(),
                category = raw.category,
                uuid = raw.uuid,
            )
        }

        mergeSkipSegments(rustSegments, sortedCats).map { s ->
            SkipSegmentUi(
                startMs = s.startMs.toLong(),
                endMs = s.endMs.toLong(),
                category = s.category,
                uuid = s.uuid,
            )
        }
    }

    companion object {
        val DEFAULT_CATEGORIES = setOf("sponsor", "intro", "outro", "selfpromo", "interaction")

        fun categoryLabel(category: String): String = when (category) {
            "sponsor" -> "Sponsor"
            "intro" -> "Intro"
            "outro" -> "Outro"
            "selfpromo" -> "Promosi diri"
            "interaction" -> "Ajakan interaksi"
            "music_offtopic" -> "Non-musik"
            else -> category
        }
    }
}
