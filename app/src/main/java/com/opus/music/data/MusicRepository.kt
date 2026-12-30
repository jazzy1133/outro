package com.opus.music.data

import com.opus.music.network.Album
import com.opus.music.network.AlbumDetail
import com.opus.music.network.Artist
import com.opus.music.network.ArtistDetail
import com.opus.music.network.Payload
import com.opus.music.network.Playlist
import com.opus.music.network.PlaylistDetail
import com.opus.music.network.PlayQueueState
import com.opus.music.network.SearchResult3
import com.opus.music.network.Song
import com.opus.music.network.Starred
import com.opus.music.network.SubsonicClient
import com.opus.music.network.SubsonicResponse
import kotlinx.coroutines.sync.withPermit

class SubsonicException(
    message: String,
    val kind: ServerErrorKind = ServerErrorKind.UNKNOWN,
    cause: Throwable? = null
) : Exception(message, cause)

class MusicRepository(private val client: SubsonicClient) {
    private val api get() = client.api()

    // Cap concurrent API calls: Home+Library fire ~8 at once and a
    // Funnel link saturates, turning slow into false "unreachable".
    private val gate = kotlinx.coroutines.sync.Semaphore(4)

    private suspend fun <T> call(
        retryable: Boolean = true,
        block: suspend () -> SubsonicResponse,
        extract: (Payload) -> T
    ): T {
        var attempt = 0
        while (true) {
            attempt++
            try {
                val res = gate.withPermit { block() }.response
                if (res.status != "ok") {
                    val code = res.error?.code
                    val kind = if (code == 40 || code == 41)
                        ServerErrorKind.AUTH else ServerErrorKind.SERVER
                    throw SubsonicException(
                        res.error?.message?.ifBlank { null }
                            ?: "Server error (${code ?: "?"})", kind)
                }
                return extract(res)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SubsonicException) {
                throw e // server answered: auth/server errors don't retry here
            } catch (e: Exception) {
                val kind = ServerRetry.classify(e)
                if (!retryable || attempt >= ServerRetry.MAX_ATTEMPTS ||
                    !ServerRetry.isRetryable(e)) {
                    throw SubsonicException(
                        ServerRetry.userMessage(kind), kind, e)
                }
                kotlinx.coroutines.delay(
                    ServerRetry.BACKOFF_MS.getOrElse(attempt - 1) { 1800L })
            }
        }
    }

    suspend fun ping() = call(block = { api.ping() }) { }

    suspend fun getUser(username: String) = call(block = { api.getUser(username) }) { }

    suspend fun artists(): List<Artist> = call(block = { api.getArtists() }) { res ->
        res.artists?.index?.flatMap { it.artist }.orEmpty().sortedBy { it.name.lowercase() }
    }

    suspend fun artist(id: String): ArtistDetail =
        call(block = { api.getArtist(id) }) { it.artist ?: ArtistDetail() }

    suspend fun album(id: String): AlbumDetail =
        call(block = { api.getAlbum(id) }) { it.album ?: AlbumDetail() }

    /** type: recent | newest | frequent | random | alphabeticalByName |
     * alphabeticalByArtist | starred */
    suspend fun albumList(type: String, size: Int = 30, offset: Int = 0): List<Album> =
        call(block = { api.getAlbumList(type, size, offset) }) {
            (it.albumList ?: it.albumList2)?.album.orEmpty()
        }

    suspend fun playlists(): List<Playlist> =
        call(block = { api.getPlaylists() }) { it.playlists?.playlist.orEmpty() }

    suspend fun playlist(id: String): PlaylistDetail =
        call(block = { api.getPlaylist(id) }) { it.playlist ?: PlaylistDetail() }

    suspend fun search(query: String): SearchResult3 =
        call(block = { api.search3(query) }) { it.searchResult3 ?: SearchResult3() }

    /** One page of ALL songs via search3 with an empty query (Navidrome
     * returns the whole library this way). The old Songs screen called
     * search("") with the default songCount=25 — hence exactly 25. */
    suspend fun songsPage(offset: Int, size: Int = 500): List<Song> =
        call(block = {
            api.search3("", artistCount = 0, albumCount = 0,
                songCount = size, songOffset = offset)
        }) { it.searchResult3?.song.orEmpty() }

    suspend fun randomSongs(size: Int = 50): List<Song> =
        call(block = { api.getRandomSongs(size) }) { it.randomSongs?.song.orEmpty() }

    suspend fun starred(): Starred =
        call(block = { api.getStarred() }) { it.starred ?: Starred() }

    suspend fun star(id: String) = call(retryable = false, block = { api.star(id) }) { }
    suspend fun unstar(id: String) = call(retryable = false, block = { api.unstar(id) }) { }

    suspend fun scrobble(id: String, timeMs: Long) =
        call(retryable = false, block = { api.scrobble(id, timeMs) }) { }

    /** Similar songs (getSimilarSongs2); empty when the server has no
     * similarity data (Navidrome needs Last.fm configured). */
    suspend fun updatePlaylist(id: String, name: String? = null, add: List<String>? = null, removeIndexes: List<Int>? = null) =
        call(retryable = false, block = { api.updatePlaylist(id, name, add, removeIndexes) }) { }
    suspend fun deletePlaylist(id: String) = call(retryable = false, block = { api.deletePlaylist(id) }) { }
    suspend fun createPlaylist(name: String, songIds: List<String>) = call(retryable = false, block = { api.createPlaylist(name, songIds) }) { }

    suspend fun similarSongs(id: String, count: Int = 20): List<Song> =
        call(block = { api.getSimilarSongs2(id, count) }) { it.similarSongs2?.song.orEmpty() }

    suspend fun songsByGenre(genre: String, count: Int = 50): List<Song> =
        call(block = { api.getSongsByGenre(genre, count) }) { it.songsByGenre?.song.orEmpty() }

    /** Server play-queue (continuity across clients). */
    suspend fun getPlayQueue(): PlayQueueState? =
        call(block = { api.getPlayQueue() }) { it.playQueue }

    suspend fun savePlayQueue(ids: List<String>, currentId: String?, positionMs: Long) =
        call(retryable = false, block = { api.savePlayQueue(ids, currentId, positionMs.coerceAtLeast(0)) }) { }

    suspend fun setRating(id: String, rating: Int) =
        call(retryable = false, block = { api.setRating(id, rating.coerceIn(0, 5)) }) { }

    @Volatile private var sonicProbed = false
    @Volatile private var sonicAvailable = false

    /** True when the server advertises OpenSubsonic sonicSimilarity. */
    suspend fun hasSonicSimilarity(): Boolean {
        if (sonicProbed) return sonicAvailable
        sonicAvailable = try {
            call(block = { api.getOpenSubsonicExtensions() }) { res ->
                res.openSubsonicExtensions.any { it.name == "sonicSimilarity" }
            }
        } catch (_: Exception) { false }
        sonicProbed = true
        return sonicAvailable
    }

    suspend fun sonicSimilar(id: String, count: Int = 50): List<Song> =
        call(block = { api.getSonicSimilarTracks(id, count) }) {
            it.sonicSimilarTracks?.song.orEmpty()
        }
}
