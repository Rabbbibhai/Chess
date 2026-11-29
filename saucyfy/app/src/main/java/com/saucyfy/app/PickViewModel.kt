package com.saucyfy.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.saucyfy.app.data.Http
import com.saucyfy.app.data.MediaType
import com.saucyfy.app.data.Pick
import com.saucyfy.app.data.RandomApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.random.Random

data class PickState(
    val type: MediaType = MediaType.MOVIE,
    val lo: Int = 1,
    val hi: Int = 100,
    val busy: Boolean = false,
    val status: String? = null,
    val pick: Pick? = null,
    val message: String? = null
)

/** "Surprise me": picks a random title from a rank window of the top-rated charts. */
class PickViewModel(app: Application) : AndroidViewModel(app) {
    private val api = RandomApi(Http(null))
    private var moviePool: List<Pick> = emptyList()
    private val seen = HashSet<String>()

    private val _state = MutableStateFlow(PickState())
    val state: StateFlow<PickState> = _state.asStateFlow()

    fun cap(t: MediaType): Int = if (t == MediaType.MOVIE) 1000 else 3000

    fun setType(t: MediaType) {
        val c = cap(t)
        _state.update { it.copy(type = t, lo = 1, hi = minOf(100, c), pick = null, message = null) }
    }

    fun setRange(lo: Int, hi: Int) {
        val c = cap(_state.value.type)
        _state.update { it.copy(lo = lo.coerceIn(1, c), hi = hi.coerceIn(1, c)) }
    }

    private fun key(p: Pick) = p.item.type.key + ":" + p.item.externalId

    fun roll() {
        if (_state.value.busy) return
        viewModelScope.launch {
            val st = _state.value
            _state.update { it.copy(busy = true, message = null, status = null) }
            try {
                val lo = minOf(st.lo, st.hi)
                val hi = maxOf(st.lo, st.hi)
                val p = if (st.type == MediaType.MOVIE) pickMovie(lo, hi) else pickRanked(st.type == MediaType.MANGA, lo, hi)
                if (p != null) {
                    seen += key(p)
                    _state.update { it.copy(pick = p) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = e.message ?: "Couldn't pick right now") }
            } finally {
                _state.update { it.copy(busy = false, status = null) }
            }
        }
    }

    private suspend fun pickMovie(lo: Int, hi: Int): Pick? {
        if (moviePool.isEmpty()) {
            _state.update { it.copy(status = "Loading the movie chart (first time only)...") }
            moviePool = api.movieChart()
        }
        if (moviePool.isEmpty()) throw IOException("Couldn't load the movie chart")
        if (lo > moviePool.size) throw IOException("Only ${moviePool.size} films are ranked right now - try a lower range")
        val window = moviePool.subList(lo - 1, minOf(hi, moviePool.size))
        val fresh = window.filter { key(it) !in seen }
        return if (fresh.isEmpty()) {
            seen.clear() // you've seen everything in this range, start over
            window.random()
        } else {
            fresh.random()
        }
    }

    private suspend fun pickRanked(manga: Boolean, lo: Int, hi: Int): Pick? {
        var fallback: Pick? = null
        for (attempt in 0 until 4) {
            val r = Random.nextInt(lo, hi + 1)
            val p = runCatching { api.jikanRank(manga, r) }.getOrNull()
                ?: runCatching { api.kitsuRank(manga, r) }.getOrNull()
            if (p != null) {
                if (key(p) !in seen) return p
                fallback = p
            }
        }
        return fallback ?: throw IOException("Couldn't reach the rating chart right now - try again")
    }
}
