package com.saucyfy.app.data

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.Request
import java.io.IOException

/** A title together with its rank by rating. */
data class Pick(val item: MediaResult, val rank: Int)

/**
 * Rating-ranked lists for the "Surprise me" button (all keyless):
 *  - movies: IMDb rating (via Cinemeta), among the 1000 most popular films
 *  - anime / manga: the MyAnimeList rating chart (Jikan), Kitsu as backup
 */
class RandomApi(private val http: Http) {
    private val cinemetaLimit = RateLimiter(250)
    private val jikanLimit = RateLimiter(450)
    private val kitsuLimit = RateLimiter(300)
    private val kitsuAccept = "application/vnd.api+json"

    private suspend fun get(url: HttpUrl, limiter: RateLimiter, accept: String? = null): String {
        var res: Pair<Int, String>? = null
        for (attempt in 0..1) {
            limiter.acquire()
            val req = Request.Builder().url(url).apply { if (accept != null) header("Accept", accept) }.build()
            res = http.call(req)
            if (res.first != 429) break
            delay(1200)
        }
        val (code, body) = res ?: throw IOException("No response")
        if (code !in 200..299) throw IOException("HTTP $code")
        return body
    }

    /** Up to ~1000 popular films, best IMDb rating first (rank 1 = highest rated). */
    suspend fun movieChart(): List<Pick> {
        val seen = HashSet<String>()
        val all = ArrayList<MediaResult>()
        for (page in 0 until 10) {
            val url = HttpUrl.Builder().scheme("https").host("v3-cinemeta.strem.io")
                .addPathSegments("catalog/movie/top")
                .addPathSegment("skip=${page * 100}.json")
                .build()
            val body = try {
                get(url, cinemetaLimit)
            } catch (e: IOException) {
                if (page == 0) throw e else break
            }
            val metas = JSON.parseToJsonElement(body).jsonObject["metas"] as? JsonArray ?: break
            if (metas.isEmpty()) break
            var added = 0
            for (el in metas) {
                val o = el as? JsonObject ?: continue
                val id = o.str("imdb_id") ?: o.str("id") ?: continue
                val title = o.str("name") ?: continue
                val score = o.str("imdbRating")?.toDoubleOrNull() ?: continue
                if (!seen.add(id)) continue
                added++
                all += MediaResult(
                    externalId = id,
                    type = MediaType.MOVIE,
                    title = title,
                    year = (o.str("releaseInfo") ?: o.str("year") ?: "").take(4),
                    posterUrl = o.str("poster"),
                    overview = o.str("description") ?: "",
                    score = score
                )
            }
            if (added == 0) break // the server ignored the page offset
        }
        return all.sortedByDescending { it.score }.mapIndexed { i, m -> Pick(m, i + 1) }
    }

    private fun parseJikan(o: JsonObject, type: MediaType): MediaResult? {
        val id = o.str("mal_id") ?: return null
        val title = o.str("title_english") ?: o.str("title") ?: return null
        val jpg = (o["images"] as? JsonObject)?.get("jpg") as? JsonObject
        val span = (o["aired"] ?: o["published"]) as? JsonObject
        return MediaResult(
            externalId = id,
            type = type,
            title = title,
            year = o.str("year") ?: span?.str("from")?.take(4) ?: "",
            posterUrl = jpg?.str("large_image_url") ?: jpg?.str("image_url"),
            overview = o.str("synopsis") ?: "",
            score = o.str("score")?.toDoubleOrNull(),
            episodes = o.str(if (type == MediaType.MANGA) "chapters" else "episodes")?.toIntOrNull()
        )
    }

    /** The title at exactly [rank] on MyAnimeList's top chart. */
    suspend fun jikanRank(manga: Boolean, rank: Int): Pick? {
        val page = (rank - 1) / 25 + 1
        val url = HttpUrl.Builder().scheme("https").host("api.jikan.moe")
            .addPathSegments("v4/top/${if (manga) "manga" else "anime"}")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "25")
            .addQueryParameter("sfw", "true")
            .build()
        val arr = JSON.parseToJsonElement(get(url, jikanLimit)).jsonObject["data"] as? JsonArray ?: return null
        if (arr.isEmpty()) return null
        val idx = ((rank - 1) % 25).coerceAtMost(arr.size - 1)
        val o = arr[idx] as? JsonObject ?: return null
        val item = parseJikan(o, if (manga) MediaType.MANGA else MediaType.ANIME) ?: return null
        return Pick(item, (page - 1) * 25 + idx + 1)
    }

    /** Backup source: Kitsu's own rating rank. */
    suspend fun kitsuRank(manga: Boolean, rank: Int): Pick? {
        val type = if (manga) MediaType.MANGA else MediaType.ANIME
        val url = HttpUrl.Builder().scheme("https").host("kitsu.io")
            .addPathSegments("api/edge/${if (manga) "manga" else "anime"}")
            .addQueryParameter("sort", "ratingRank")
            .addQueryParameter("page[limit]", "1")
            .addQueryParameter("page[offset]", (rank - 1).toString())
            .build()
        val arr = JSON.parseToJsonElement(get(url, kitsuLimit, kitsuAccept)).jsonObject["data"] as? JsonArray ?: return null
        val o = arr.firstOrNull() as? JsonObject ?: return null
        val id = o.str("id") ?: return null
        val a = o["attributes"] as? JsonObject ?: return null
        val title = (a["titles"] as? JsonObject)?.str("en") ?: a.str("canonicalTitle") ?: return null
        val poster = a["posterImage"] as? JsonObject
        val countKey = if (manga) "chapterCount" else "episodeCount"
        val item = MediaResult(
            externalId = "k$id",
            type = type,
            title = title,
            year = (a.str("startDate") ?: "").take(4),
            posterUrl = poster?.str("medium") ?: poster?.str("small"),
            overview = a.str("synopsis") ?: "",
            score = a.str("averageRating")?.toDoubleOrNull()?.div(10),
            episodes = a.str(countKey)?.toIntOrNull()
        )
        return Pick(item, rank)
    }
}
