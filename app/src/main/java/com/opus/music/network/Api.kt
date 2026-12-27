package com.opus.music.network

import retrofit2.http.GET
import retrofit2.http.Query

interface SubsonicApi {
    @GET("rest/ping.view")
    suspend fun ping(): SubsonicResponse

    @GET("rest/getUser.view")
    suspend fun getUser(@Query("username") username: String): SubsonicResponse

    @GET("rest/getArtists.view")
    suspend fun getArtists(): SubsonicResponse

    @GET("rest/getArtist.view")
    suspend fun getArtist(@Query("id") id: String): SubsonicResponse

    @GET("rest/getAlbum.view")
    suspend fun getAlbum(@Query("id") id: String): SubsonicResponse

    @GET("rest/getAlbumList.view")
    suspend fun getAlbumList(
        @Query("type") type: String,
        @Query("size") size: Int = 30,
        @Query("offset") offset: Int = 0,
        @Query("genre") genre: String? = null,
        @Query("fromYear") fromYear: Int? = null,
        @Query("toYear") toYear: Int? = null
    ): SubsonicResponse

    @GET("rest/getPlaylists.view")
    suspend fun getPlaylists(): SubsonicResponse

    @GET("rest/getPlaylist.view")
    suspend fun getPlaylist(@Query("id") id: String): SubsonicResponse

    /** Create a playlist from song ids (repeated songId params). */
    @GET("rest/createPlaylist.view")
    suspend fun createPlaylist(
        @Query("name") name: String,
        @Query("songId") songIds: List<String>
    ): SubsonicResponse

    @GET("rest/updatePlaylist.view")
    suspend fun updatePlaylist(
        @Query("playlistId") playlistId: String,
        @Query("name") name: String? = null,
        @Query("songIdToAdd") songIdToAdd: List<String>? = null,
        @Query("songIndexToRemove") songIndexToRemove: List<Int>? = null
    ): SubsonicResponse

    @GET("rest/deletePlaylist.view")
    suspend fun deletePlaylist(@Query("id") id: String): SubsonicResponse

    @GET("rest/search3.view")
    suspend fun search3(
        @Query("query") query: String,
        @Query("artistCount") artistCount: Int = 8,
        @Query("albumCount") albumCount: Int = 8,
        @Query("songCount") songCount: Int = 25,
        @Query("artistOffset") artistOffset: Int = 0,
        @Query("albumOffset") albumOffset: Int = 0,
        @Query("songOffset") songOffset: Int = 0
    ): SubsonicResponse

    @GET("rest/getRandomSongs.view")
    suspend fun getRandomSongs(@Query("size") size: Int = 50): SubsonicResponse

    @GET("rest/getStarred.view")
    suspend fun getStarred(): SubsonicResponse

    @GET("rest/star.view")
    suspend fun star(@Query("id") id: String): SubsonicResponse

    @GET("rest/unstar.view")
    suspend fun unstar(@Query("id") id: String): SubsonicResponse

    @GET("rest/scrobble.view")
    suspend fun scrobble(
        @Query("id") id: String,
        @Query("time") timeMs: Long,
        @Query("submission") submission: Boolean = true
    ): SubsonicResponse

    // ---- Phase 4: library smarts ----

    /** Plain lyrics from the server (Navidrome: embedded tags + external files). */
    @GET("rest/getLyrics.view")
    suspend fun getLyrics(
        @Query("artist") artist: String? = null,
        @Query("title") title: String? = null
    ): SubsonicResponse

    /** Artist biography + similar artists. Navidrome requires Last.fm integration. */
    @GET("rest/getArtistInfo2.view")
    suspend fun getArtistInfo2(@Query("id") id: String): SubsonicResponse

    @GET("rest/getInternetRadioStations.view")
    suspend fun getInternetRadioStations(): SubsonicResponse

    @GET("rest/getBookmarks.view")
    suspend fun getBookmarks(): SubsonicResponse

    @GET("rest/createBookmark.view")
    suspend fun createBookmark(
        @Query("id") id: String,
        @Query("position") positionMs: Long,
        @Query("comment") comment: String? = null
    ): SubsonicResponse

    @GET("rest/deleteBookmark.view")
    suspend fun deleteBookmark(@Query("id") id: String): SubsonicResponse

    @GET("rest/getSongsByGenre.view")
    suspend fun getSongsByGenre(
        @Query("genre") genre: String,
        @Query("count") count: Int = 50,
        @Query("offset") offset: Int = 0
    ): SubsonicResponse

    @GET("rest/getGenres.view")
    suspend fun getGenres(): SubsonicResponse

    /** Sonically/editorially similar songs. Navidrome requires Last.fm integration. */
    @GET("rest/getSimilarSongs2.view")
    suspend fun getSimilarSongs2(
        @Query("id") id: String,
        @Query("count") count: Int = 50
    ): SubsonicResponse

    @GET("rest/getPlayQueue.view")
    suspend fun getPlayQueue(): SubsonicResponse

    @GET("rest/setRating.view")
    suspend fun setRating(
        @Query("id") id: String,
        @Query("rating") rating: Int
    ): SubsonicResponse

    /** OpenSubsonic extension probe (sonicSimilarity etc.). */
    @GET("rest/getOpenSubsonicExtensions.view")
    suspend fun getOpenSubsonicExtensions(): SubsonicResponse

    /** OpenSubsonic sonicSimilarity extension (Navidrome + AudioMuse-AI). */
    @GET("rest/getSonicSimilarTracks.view")
    suspend fun getSonicSimilarTracks(
        @Query("id") id: String,
        @Query("count") count: Int = 50
    ): SubsonicResponse

    @GET("rest/savePlayQueue.view")
    suspend fun savePlayQueue(
        @Query("id") ids: List<String>,
        @Query("current") currentId: String? = null,
        @Query("position") positionMs: Long? = null
    ): SubsonicResponse
}
