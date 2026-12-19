package com.metrolist.android.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.Player
import com.metrolist.android.di.appModule
import com.metrolist.android.ui.GlobalPlaybackNetworkMonitor
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.PlaybackFailure
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.state.coreModule
import com.metrolist.shared.youtube.di.sharedModule
import com.metrolist.shared.youtube.playback.AndroidContextProvider
import com.metrolist.shared.youtube.playback.StreamResolver
import java.io.File
import java.io.IOException
import java.util.function.BiFunction
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttp
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.setResourceReaderAndroidContext
import org.json.JSONArray
import org.json.JSONObject
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

private typealias Bridge = BiFunction<String, Any?, Any?>

@OptIn(ExperimentalResourceApi::class)
class MeridianEngine(private val context: Context) : Bridge {
    init {
        AndroidContextProvider.applicationContext = context
        setResourceReaderAndroidContext(context)
        OkHttp.initialize(context)
        Settings.shared.playAlongsideOtherApps = true
        GlobalPlaybackNetworkMonitor(context).start()
    }

    private val koin = startKoin {
        androidContext(context)
        modules(coreModule, sharedModule, appModule)
    }.koin
    private val resolver by lazy { koin.get<StreamResolver>() }
    private val cache by lazy { koin.get<AudioCacheManager>() }
    private val repo = GlobalYouTubeRepository.instance
    private val recent = android.util.LruCache<String, SongItem>(256)

    init {
        val locale = java.util.Locale.getDefault()
        GlobalYouTube.applyContentRegion(locale.country.ifEmpty { "VN" }, locale.language.ifEmpty { "vi" },
            locale.country, locale.language)
    }

    @Suppress("UNCHECKED_CAST")
    override fun apply(command: String, input: Any?): Any {
        if (command == "session") return Session(input as Consumer<String>)
        return runBlocking(Dispatchers.IO) {
            withTimeout(if (command == "save") 180000L else if (command == "playlist") 45000L else 18000L) {
                val query = input as String
                when (command) {
                    "songs" -> songs(repo.searchFiltered(query, SearchFilter.SONG, allowOfflineFallback = false)
                        .items.filterIsInstance<SongItem>())
                    "lists" -> playlists(query)
                    "playlist" -> songs(repo.completePlaylistPage(repo.getPlaylistPageData(query)).songs)
                    "cache", "save" -> localFile(song(query), command == "save")
                    else -> error("Unknown catalog operation")
                }
            }
        }
    }

    private fun songs(items: List<SongItem>): String {
        val output = JSONArray()
        for (item in items) {
            if (item.isUnavailable || item.isLocal || item.isUploaded) continue
            recent.put(item.id, item)
            output.put(JSONObject().put("id", item.id).put("title", item.title)
                .put("artist", item.artists.joinToString(", ") { it.name })
                .put("duration", item.duration ?: 0L).put("image", item.thumbnail.orEmpty()))
        }
        return output.toString()
    }

    private suspend fun playlists(query: String): String = coroutineScope {
        val groups = listOf(SearchFilter.FEATURED_PLAYLIST, SearchFilter.COMMUNITY_PLAYLIST).map { filter ->
            async {
                try {
                    repo.searchFiltered(query, filter, allowOfflineFallback = false).items.filterIsInstance<PlaylistItem>()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.map { it.await() }
        val result = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until groups.maxOf { it.size }) {
            for (group in groups) {
                val item = group.getOrNull(index) ?: continue
                if (!seen.add(item.id) || item.isLocal) continue
                result.put(JSONObject().put("id", item.id).put("title", item.title)
                    .put("artist", item.author.orEmpty()).put("image", item.thumbnail.orEmpty())
                    .put("count", item.songCount.orEmpty().filter { it.isDigit() }.toLongOrNull() ?: 0L))
            }
        }
        result.toString()
    }

    private fun song(input: String): SongItem {
        val meta = JSONObject(input)
        val id = meta.getString("id")
        return recent.get(id) ?: SongItem(id, meta.optString("title", id), null,
            listOf(ArtistTiny(null, meta.optString("artist"))), null,
            meta.optLong("duration").takeIf { it > 0L })
    }

    private suspend fun localFile(song: SongItem, save: Boolean): String {
        suspend fun cached(): File? {
            val uri = Uri.parse(cache.getCachedPlaybackResource(song)?.url ?: return null)
            if (uri.scheme != "file") return null
            return File(uri.path ?: return null).takeIf { it.isFile && it.length() > 4096L }
        }
        cached()?.let { return it.absolutePath }
        val source = resolver.resolve(song.id, sourceSong = song)
        if (save) cache.downloadSong(song, source) else cache.cacheSong(song, source)
        return cached()?.absolutePath ?: throw IOException("No complete cached audio")
    }

    private inner class Session(private val event: Consumer<String>) : Bridge {
        private val scope = MainScope()
        private val ready = CompletableDeferred<Unit>()
        @Volatile private var closed = false
        private var player: AndroidPlaybackPlayer? = null

        private fun failure(error: PlaybackFailure) {
            if (closed) return
            val detail = error.category.toString() + " HTTP " + (error.httpStatusCode ?: 0)
            if (!ready.completeExceptionally(IOException(detail))) event.accept(detail)
        }

        private suspend fun prepare(item: SongItem) {
            val source = resolver.resolve(item.id, sourceSong = item)
            withContext(Dispatchers.Main.immediate) {
                check(!closed)
                val p: AndroidPlaybackPlayer = ExoPlaybackPlayer(context)
                player = p
                scope.launch {
                    p.onEOFPlaybackInstance.collect {
                        if (!closed && it == p.currentPlaybackInstanceId) event.accept("")
                    }
                }
                scope.launch { p.streamFailure.collect { failure(it.failure) } }
                scope.launch {
                    p.playbackStateFlow.collect { if (it == Player.STATE_READY) ready.complete(Unit) }
                }
                p.setQueue(listOf(item), preparePlayback = false)
                p.prepareAndPlay(item, source, resumePlayback = false, shouldCommit = { !closed },
                    onPrepareFailure = { failure(PlaybackFailure("prepare", "", it)) })
            }
            ready.await()
        }

        override fun apply(command: String, input: Any?): Any? {
            if (closed) return null
            val p = player
            return when (command) {
                "prepare" -> runBlocking(Dispatchers.IO) {
                    try {
                        withTimeout(32000L) { prepare(song(input as String)) }
                        ""
                    } catch (e: IOException) {
                        if (ready.isCancelled) e.message.orEmpty().ifEmpty { "prepare" }
                        else describe(e)
                    } catch (e: Exception) {
                        describe(e)
                    }
                }
                "start" -> checkNotNull(p).resume()
                "pause" -> p?.pause()
                "seek" -> p?.seekTo((input as Number).toLong())
                "position" -> p?.getRealtimePositionMs()
                "duration" -> p?.duration?.value
                "playing" -> p?.isPlaying?.value
                "volume" -> p?.setVolume(input as Float)
                "device" -> p?.setPreferredDevice(input)
                "audioSession" -> p?.getAudioSessionId()
                "release" -> {
                    closed = true
                    ready.cancel()
                    scope.cancel()
                    player = null
                    p?.release()
                }
                else -> error("Unknown playback operation")
            }
        }

        private fun describe(error: Exception): String {
            val failure = PlaybackFailure("prepare", "", error)
            return error.javaClass.simpleName + " " + failure.category + " HTTP " + (failure.httpStatusCode ?: 0)
        }
    }
}
