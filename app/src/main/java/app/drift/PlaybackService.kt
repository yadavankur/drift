package app.drift

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var localPlayer: Player? = null
    private var castPlayer: androidx.media3.cast.CastPlayer? = null
    private var lastCastId: String? = null
    private lateinit var car: CarLibrary
    private lateinit var store: PlaylistStore
    private var profileListener: (() -> Unit)? = null

    private val back10 = SessionCommand("drift.BACK10", Bundle.EMPTY)
    private val fwd10 = SessionCommand("drift.FWD10", Bundle.EMPTY)
    private val favCmd = SessionCommand("drift.FAV", Bundle.EMPTY)
    private val flagCmd = SessionCommand("drift.FLAG", Bundle.EMPTY)
    private val shuffleCmd = SessionCommand("drift.SHUFFLE", Bundle.EMPTY)
    private val repeatCmd = SessionCommand("drift.REPEAT", Bundle.EMPTY)
    private val profileCmd = SessionCommand("drift.PROFILE", Bundle.EMPTY)
    private val resumeCmd = SessionCommand("drift.RESUME", Bundle.EMPTY)
    private val sleepCmd = SessionCommand(Timers.SLEEP_CMD, Bundle.EMPTY)
    private val reloadCmd = SessionCommand("drift.RELOAD", Bundle.EMPTY)
    private var exoRef: ExoPlayer? = null
    private val timerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var sleepAfterSong = false

    private fun currentTrack(): Track? {
        val id = session?.player?.currentMediaItem?.mediaId?.toLongOrNull() ?: return null
        return Catalog.byId(this)[id]
    }

    /**
     * Remote control (#67): another paired Drift phone controls this one. Same paths as the car and
     * the notification, so a remote skip teaches the shuffle exactly like a skip here. Main thread.
     */
    private val remoteControls = object : RemoteHost.Controls {
        private val audio get() = getSystemService(android.media.AudioManager::class.java)

        override fun state(): org.json.JSONObject {
            val o = org.json.JSONObject().put("listener", Profiles.label())
            val am = audio
            if (am != null) {
                o.put("vol", am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
                o.put("volMax", am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC))
            }
            val p = session?.player ?: return o.put("idle", true)
            val item = p.currentMediaItem ?: return o.put("idle", true)
            val md = p.mediaMetadata
            val t = currentTrack()
            return o.put("idle", false)
                .put("title", md.title?.toString() ?: t?.title.orEmpty())
                .put("sub", (md.artist ?: md.subtitle)?.toString() ?: t?.subtitle.orEmpty())
                .put("art", t?.id ?: -1L)
                .put("key", item.mediaId)
                .put("playing", p.isPlaying)
                .put("pos", p.currentPosition.coerceAtLeast(0L))
                .put("dur", p.duration.takeIf { it > 0 } ?: 0L)
                .put("shuffle", p.shuffleModeEnabled)
                .put("repeat", p.repeatMode)
                .put("fav", t?.let { store.isFavourite(it) } == true)
                .put("source", LastQueue.playing.value.orEmpty())
        }

        override fun command(action: String, value: Long): Boolean {
            val p = session?.player ?: return false
            when (action) {
                "play" -> play(p)
                "pause" -> p.pause()
                "toggle" -> if (p.isPlaying) p.pause() else play(p)
                "next" -> p.seekToNext()
                "prev" -> p.seekToPrevious()
                "seek" -> {
                    val d = p.duration
                    p.seekTo(if (d > 0) value.coerceIn(0L, d - 500) else value.coerceAtLeast(0L))
                }
                "back10" -> p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0))
                "fwd10" -> {
                    val d = p.duration
                    val target = p.currentPosition + 10_000
                    p.seekTo(if (d > 0) target.coerceAtMost(d - 500) else target)
                }
                "shuffle" -> p.shuffleModeEnabled = !p.shuffleModeEnabled
                "repeat" -> p.repeatMode = when (p.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                "fav" -> currentTrack()?.let { store.toggleFavourite(it) }
                "vol" -> audio?.let { am ->
                    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, value.toInt().coerceIn(0, max), 0)
                }
                else -> return false
            }
            refreshLayout()
            return true
        }

        /** Play; with nothing loaded, carry on with the saved queue (like the car). */
        private fun play(p: Player) {
            if (p.mediaItemCount == 0) {
                (localPlayer as? LoopAwarePlayer)?.let { resumeSaved(it) }
                return
            }
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }

        override fun browse(id: String): org.json.JSONArray {
            val a = org.json.JSONArray()
            car.children(id).take(500).forEach { m ->
                val md = m.mediaMetadata
                a.put(org.json.JSONObject()
                    .put("id", m.mediaId)
                    .put("t", md.title?.toString().orEmpty())
                    .put("s", (md.artist ?: md.subtitle)?.toString().orEmpty())
                    .put("b", md.isBrowsable == true)
                    .put("p", md.isPlayable == true))
            }
            return a
        }

        override fun play(id: String): Boolean {
            val p = session?.player ?: return false
            val plan = car.plan(id) ?: return false
            LastQueue.setSource(this@PlaybackService, plan.name)
            // Only the 🔀 button turns shuffle off; a tap keeps your setting (as in the car).
            plan.shuffle?.let { p.shuffleModeEnabled = it }
            val items = plan.tracks.map { it.toMediaItem() }
            val lp = localPlayer as? LoopAwarePlayer
            val start = when {
                plan.shuffle == true -> lp?.weightedStart(items) ?: 0
                plan.start < 0 -> if (p.shuffleModeEnabled) lp?.weightedStart(items) ?: 0 else 0
                else -> plan.start
            }
            p.setMediaItems(items, start, C.TIME_UNSET)
            p.prepare()
            p.play()
            return true
        }
    }

    /**
     * The car's heart button: during a seasonal look (#59) it carries a small festive mark
     * (star, crescent, flame, lantern, pumpkin, egg, splash), still clearly a heart (#58).
     */
    private fun favIcon(fav: Boolean): Int {
        val f = SkinStore.festival?.takeIf { SkinStore.seasonal.value != null && SkinStore.shown() == SkinStore.seasonal.value }
        return when (f) {
            Festival.Christmas, Festival.NewYear -> if (fav) R.drawable.ic_fav_star else R.drawable.ic_fav_border_star
            Festival.Eid -> if (fav) R.drawable.ic_fav_crescent else R.drawable.ic_fav_border_crescent
            Festival.Diwali, Festival.LightsSpirits -> if (fav) R.drawable.ic_fav_flame else R.drawable.ic_fav_border_flame
            Festival.LunarNewYear, Festival.MidAutumn -> if (fav) R.drawable.ic_fav_lantern else R.drawable.ic_fav_border_lantern
            Festival.Halloween -> if (fav) R.drawable.ic_fav_pumpkin else R.drawable.ic_fav_border_pumpkin
            Festival.Easter -> if (fav) R.drawable.ic_fav_egg else R.drawable.ic_fav_border_egg
            Festival.Holi -> if (fav) R.drawable.ic_fav_splash else R.drawable.ic_fav_border_splash
            null -> if (fav) R.drawable.ic_fav else R.drawable.ic_fav_border
            // Fun days: a little star.
            else -> if (fav) R.drawable.ic_fav_star else R.drawable.ic_fav_border_star
        }
    }

    private fun layout(): ImmutableList<CommandButton> {
        val p = session?.player
        val fav = currentTrack()?.let { store.isFavourite(it) } == true
        val flagged = currentTrack()?.let { Flags.isFlagged(this, it.key) } == true
        val shuffle = p?.shuffleModeEnabled == true
        val repeat = p?.repeatMode ?: Player.REPEAT_MODE_OFF
        fun button(cmd: SessionCommand, name: String, icon: Int) =
            CommandButton.Builder().setSessionCommand(cmd).setDisplayName(name).setIconResId(icon).build()
        return ImmutableList.of(
            button(back10, "Back 10 seconds", R.drawable.ic_back10),
            button(fwd10, "Forward 10 seconds", R.drawable.ic_fwd10),
            button(favCmd, if (fav) "Remove from Favourites" else "Add to Favourites", favIcon(fav)),
            button(shuffleCmd, if (shuffle) "Shuffle on" else "Shuffle off",
                if (shuffle) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle_off),
            button(repeatCmd,
                when (repeat) {
                    Player.REPEAT_MODE_ONE -> "Repeat one"
                    Player.REPEAT_MODE_ALL -> "Repeat all"
                    else -> "Repeat off"
                },
                when (repeat) {
                    Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
                    Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_all
                    else -> R.drawable.ic_repeat_off
                }),
            // (No listener button: the Profiles tab does that now, #55.)
            // Last, so on most car screens it lands in the ⋯ overflow (#54).
            button(flagCmd, if (flagged) "Unflag" else "Flag for later",
                if (flagged) R.drawable.ic_flag else R.drawable.ic_flag_border),
        )
    }

    private fun refreshLayout() {
        session?.setCustomLayout(layout())
        updateWidgets()
    }

    /** Home-screen widgets (#68): what's playing, for them to draw. Main thread. */
    private fun updateWidgets(stopping: Boolean = false) {
        runCatching {
            val p = session?.player
            val item = p?.currentMediaItem
            val t = currentTrack()
            Widgets.publish(this, Widgets.Snap(
                active = item != null,
                title = p?.mediaMetadata?.title?.toString() ?: t?.title.orEmpty(),
                sub = (p?.mediaMetadata?.artist ?: p?.mediaMetadata?.subtitle)?.toString() ?: t?.subtitle.orEmpty(),
                playing = p?.isPlaying == true && !stopping,
                fav = t?.let { store.isFavourite(it) } == true,
                art = p?.mediaMetadata?.artworkUri?.toString() ?: item?.mediaMetadata?.artworkUri?.toString().orEmpty(),
                listener = Profiles.label(),
            ))
        }
    }

    /** Turns whatever a controller sent into playable items (the car only sends ids). */
    private fun resolve(items: List<MediaItem>): MutableList<MediaItem> =
        items.mapNotNull { item ->
            when {
                item.localConfiguration != null -> item
                // A file opened from another app ("Open with Drift").
                item.mediaId.startsWith("uri:") ->
                    item.buildUpon().setUri(android.net.Uri.parse(item.mediaId.removePrefix("uri:"))).build()
                else -> car.plan(item.mediaId)?.let { it.tracks[it.start.coerceAtLeast(0)].toMediaItem() }
                    ?: item.mediaId.toLongOrNull()?.let { Catalog.byId(this)[it]?.toMediaItem() }
            }
        }.toMutableList()

    override fun onCreate() {
        super.onCreate()
        PlayStats.init(this)
        Scores.init(this)
        SkinStore.init(this) // the car's cover tiles carry the skin's or season's emblem (#58)
        store = PlaylistStore.get(this)
        car = CarLibrary(this)

        // Decode with a tap that measures loudness for the Now Playing glow.
        val sink = DefaultAudioSink.Builder(this)
            .setAudioProcessors(arrayOf<AudioProcessor>(TeeAudioProcessor(Loudness)))
            .build()
        val renderers = RenderersFactory { handler, _, audioListener, _, _ ->
            arrayOf(MediaCodecAudioRenderer(this, MediaCodecSelector.DEFAULT, handler, audioListener, sink))
        }
        val exo = ExoPlayer.Builder(this, renderers)
            // Phone songs as before; server songs through Drift's secure, cached path (#56).
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(Streams.factory(this)))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Back within the first 5 s goes to the previous track, later it restarts.
            .setMaxSeekToPreviousPositionMs(4_999)
            .build()
        // Drift shuffles unless you switch it off; a saved queue brings back your own setting.
        exo.shuffleModeEnabled = true
        val lastPrefs = getSharedPreferences("drift", Context.MODE_PRIVATE)
        fun saveLast() {
            val id = exo.currentMediaItem?.mediaId ?: return
            lastPrefs.edit().putString("last_id", id).putLong("last_pos", exo.currentPosition).apply()
            LastQueue.save(
                this, (0 until exo.mediaItemCount).map { exo.getMediaItemAt(it).mediaId },
                exo.currentMediaItemIndex, exo.currentPosition, exo.shuffleModeEnabled, exo.repeatMode,
            )
        }
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = saveLast()
        })
        exoRef = exo
        // A server song that can't play (no signal, not kept offline): quietly go to the next one (#56).
        var failures = 0
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val remote = (exo.currentMediaItem?.mediaId?.toLongOrNull() ?: 0L) < 0
                if (remote && failures < 8 && exo.hasNextMediaItem()) {
                    failures++
                    exo.seekToNextMediaItem()
                    exo.prepare()
                    exo.play()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) failures = 0
            }
        })
        exo.addListener(object : Player.Listener {
            // Sleep timer set to "after this song": stop when the next one starts.
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (sleepAfterSong && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    session?.player?.pause()
                    endSleep()
                }
            }
        })
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                saveLast()
                refreshLayout()
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                saveLast()
                refreshLayout()
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveLast()
            }
            override fun onRepeatModeChanged(repeatMode: Int) = refreshLayout()
        })
        store.onChange = { refreshLayout() }
        val prefs = getSharedPreferences("drift", Context.MODE_PRIVATE)
        val player = LoopAwarePlayer(
            exo,
            weights = { items ->
                val fav = store.favouriteKeys()
                val inList = store.playlistKeys()
                DoubleArray(items.size) { i ->
                    val k = items[i].driftKey()
                    Scores.weight(k, k in fav, k in inList)
                }
            },
            luckyKeys = { Scores.luckyKeys() },
            plain = { Scores.rules.plain },
        )
        exo.addListener(PlayTracker(exo))
        exo.addListener(ScoreTracker(player, this))
        SweetFades(this, exo)

        val callback = object : MediaLibrarySession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                    .add(back10).add(fwd10).add(favCmd).add(flagCmd).add(shuffleCmd).add(repeatCmd).add(profileCmd).add(resumeCmd).add(sleepCmd).add(reloadCmd)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(commands)
                    .setCustomLayout(layout())
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                val p = session.player
                when (customCommand.customAction) {
                    back10.customAction -> p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0))
                    fwd10.customAction -> {
                        val d = p.duration
                        val target = p.currentPosition + 10_000
                        p.seekTo(if (d > 0) target.coerceAtMost(d - 500) else target)
                    }
                    favCmd.customAction -> currentTrack()?.let { store.toggleFavourite(it) }
                    flagCmd.customAction -> currentTrack()?.let { Flags.toggle(this@PlaybackService, it.key); refreshLayout() }
                    shuffleCmd.customAction -> p.shuffleModeEnabled = !p.shuffleModeEnabled
                    profileCmd.customAction -> Profiles.next(this@PlaybackService)
                    resumeCmd.customAction -> (localPlayer as? LoopAwarePlayer)?.let { resumeSaved(it) }
                    reloadCmd.customAction -> reload(args.getString("id"), args.getLong("shift"))
                    sleepCmd.customAction -> startSleep(args.getString("list"), args.getString("name"), args.getInt("minutes", Timers.CANCEL))
                    repeatCmd.customAction -> p.repeatMode = when (p.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
                refreshLayout()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: LibraryParams?,
            ): ListenableFuture<LibraryResult<MediaItem>> =
                Futures.immediateFuture(
                    LibraryResult.ofItem(car.root(), LibraryParams.Builder().setExtras(CarLibrary.rootExtras()).build())
                )

            override fun onGetItem(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                mediaId: String,
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val item = car.item(mediaId)
                return Futures.immediateFuture(
                    if (item != null) LibraryResult.ofItem(item, null)
                    else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                )
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?,
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
                Futures.immediateFuture(LibraryResult.ofItemList(paged(car.children(parentId), page, pageSize), params))

            override fun onSearch(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                params: LibraryParams?,
            ): ListenableFuture<LibraryResult<Void>> {
                session.notifySearchResultChanged(browser, query, car.search(query).size.coerceAtMost(100), params)
                return Futures.immediateFuture(LibraryResult.ofVoid())
            }

            override fun onGetSearchResult(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                query: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?,
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
                Futures.immediateFuture(LibraryResult.ofItemList(paged(car.searchItems(query), page, pageSize), params))

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(resolve(mediaItems))

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long,
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                if (mediaItems.size == 1) {
                    val item = mediaItems[0]
                    // Voice: "Hey Google, play <something> on Drift".
                    val voice = item.requestMetadata.searchQuery
                    if (voice != null) {
                        val hits = car.search(voice)
                        val list = hits.ifEmpty { Catalog.base(this@PlaybackService) }
                        if (hits.isEmpty()) mediaSession.player.shuffleModeEnabled = true
                        val items = list.map { it.toMediaItem() }
                        val start = if (hits.isEmpty()) player.weightedStart(items) else 0
                        return Futures.immediateFuture(
                            MediaSession.MediaItemsWithStartPosition(items, start, C.TIME_UNSET)
                        )
                    }
                    // A tap in the car: play the whole list the item belongs to.
                    if (item.localConfiguration == null) {
                        car.plan(item.mediaId)?.let { plan ->
                            LastQueue.setSource(this@PlaybackService, plan.name)
                            // Only the 🔀 button turns shuffle off; a tap keeps your setting.
                            plan.shuffle?.let { mediaSession.player.shuffleModeEnabled = it }
                            val items = plan.tracks.map { it.toMediaItem() }
                            val shuffling = mediaSession.player.shuffleModeEnabled
                            val start = when {
                                plan.shuffle == true -> player.weightedStart(items)
                                plan.start < 0 -> if (shuffling) player.weightedStart(items) else 0
                                else -> plan.start
                            }
                            return Futures.immediateFuture(
                                MediaSession.MediaItemsWithStartPosition(items, start, C.TIME_UNSET)
                            )
                        }
                    }
                }
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(resolve(mediaItems), startIndex, startPositionMs)
                )
            }

            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                // Plugging into the car with nothing loaded: carry on with the exact queue you had.
                // Nothing saved (e.g. a fresh install): play nothing rather than guess.
                val r = restoreItems() ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
                player.restoring = r.saved
                return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(r.items, r.index, r.pos))
            }
        }

        session = MediaLibrarySession.Builder(this, player, callback).build()

        // A new listener: their own shuffle from here on, and the car's lists and buttons catch up.
        profileListener = {
            player.reshuffle()
            // Swap the cover art so the car shows the new listener's badge (metadata only, no interruption).
            runCatching {
                val byId = Catalog.byId(this)
                val n = exo.mediaItemCount
                val fresh = (0 until n).map { i ->
                    val it = exo.getMediaItemAt(i)
                    val t = it.mediaId.toLongOrNull()?.let { id -> byId[id] }
                    if (t == null) it else it.buildUpon()
                        .setMediaMetadata(it.mediaMetadata.buildUpon().setArtworkUri(ArtProvider.uriForPlayer(t)).build())
                        .build()
                }
                if (n > 0) exo.replaceMediaItems(0, n, fresh)
            }
            refreshLayout()
            session?.let { s ->
                for (id in listOf("root", "tab:profiles", "tab:foryou", "tab:playlists")) {
                    s.notifyChildrenChanged(id, Int.MAX_VALUE, null)
                }
            }
            Unit
        }
        profileListener?.let { Profiles.addListener(it) }
        localPlayer = player
        // Remote control (#67): listens only if switched on in the settings for the bold.
        RemoteHost.attach(this, remoteControls)
        // Home-screen widgets (#68) follow what's playing.
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = updateWidgets()
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = updateWidgets()
            override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = updateWidgets()
        })

        // Chromecast: when a cast session starts (Cast button or Android's output switcher),
        // the music moves to the TV; when it ends, it comes back to the phone where it left off.
        runCatching {
            val ctx = com.google.android.gms.cast.framework.CastContext.getSharedInstance(this)
            val cp = androidx.media3.cast.CastPlayer(ctx)
            val bridge = CastBridge(this, cp)
            cp.addListener(PlayTracker(cp))
            cp.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    mediaItem?.mediaId?.let { lastCastId = it }
                }
            })
            cp.setSessionAvailabilityListener(object : androidx.media3.cast.SessionAvailabilityListener {
                override fun onCastSessionAvailable() = toCast(player, bridge)
                override fun onCastSessionUnavailable() = toLocal(player, bridge)
            })
            castPlayer = cp
            if (cp.isCastSessionAvailable) toCast(player, bridge)
        }
    }

    private fun paged(list: List<MediaItem>, page: Int, pageSize: Int): List<MediaItem> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return list
        val from = (page * pageSize).coerceAtMost(list.size)
        return list.subList(from, (from + pageSize).coerceAtMost(list.size))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** The playing song's file was just rewritten (tags or trim): load it again at the same spot. */
    private fun reload(id: String?, shiftMs: Long) {
        val p = localPlayer ?: return
        val i = p.currentMediaItemIndex
        if (id == null || i < 0 || p.getMediaItemAt(i).mediaId != id) return
        val item = id.toLongOrNull()?.let { Catalog.byId(this)[it] }?.toMediaItem() ?: return
        val pos = (p.currentPosition - shiftMs).coerceAtLeast(0L)
        val wasQuiet = Timers.quiet
        Timers.quiet = true // swapping the item isn't a finish or a skip
        p.addMediaItem(i + 1, item)
        p.seekTo(i + 1, pos)
        p.removeMediaItem(i)
        Timers.quiet = wasQuiet
    }

    // ---------- Sleep timer (#14) and wake-up (#30) ----------

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val r = super.onStartCommand(intent, flags, startId)
        if (intent?.action == Timers.ACTION_WAKE) {
            val w = Timers.load(this)
            Timers.fired(this)
            if (w != null) playQuiet(w.listId, w.listName, fadeIn = true)
        }
        return r
    }

    /** Shuffles a list without teaching the shuffle (sleep and wake-up queues). */
    private fun playQuiet(listId: String, name: String?, fadeIn: Boolean) {
        val p = localPlayer as? LoopAwarePlayer ?: return
        val exo = exoRef ?: return
        val plan = car.plan("shuffle:$listId") ?: car.plan("shuffle:all") ?: return
        LastQueue.setSource(this, name ?: plan.name)
        p.shuffleModeEnabled = true
        val items = plan.tracks.map { it.toMediaItem() }
        p.setMediaItems(items, p.weightedStart(items), 0L)
        Timers.quiet = true
        p.prepare()
        if (fadeIn) {
            // Wake gently: from almost silent to full over 45 seconds.
            exo.volume = 0.03f
            val steps = 90
            for (i in 1..steps) timerHandler.postDelayed({ exo.volume = maxOf(exo.volume, i / steps.toFloat()) }, i * 500L)
        }
        p.play()
    }

    private val sleepFade = Runnable {
        val exo = exoRef ?: return@Runnable
        val steps = 20
        for (i in 1..steps) {
            timerHandler.postDelayed({
                exo.volume = 1f - i / steps.toFloat()
                if (i == steps) {
                    session?.player?.pause()
                    exo.volume = 1f
                    endSleep()
                }
            }, i * 500L)
        }
    }

    private fun startSleep(listId: String?, name: String?, minutes: Int) {
        cancelSleep()
        if (minutes == Timers.CANCEL || listId == null) return
        playQuiet(listId, name, fadeIn = false)
        if (minutes == Timers.AFTER_SONG) {
            sleepAfterSong = true
            Timers.sleepEnds.value = Timers.AFTER_SONG.toLong()
        } else {
            val ms = minutes * 60_000L
            Timers.sleepEnds.value = System.currentTimeMillis() + ms
            timerHandler.postDelayed(sleepFade, (ms - 10_000L).coerceAtLeast(0L)) // fade over the last 10 s
        }
    }

    private fun cancelSleep() {
        timerHandler.removeCallbacksAndMessages(null)
        exoRef?.volume = 1f
        endSleep()
    }

    private fun endSleep() {
        sleepAfterSong = false
        Timers.sleepEnds.value = null
        Timers.quiet = false
    }

    private class Restore(val saved: LastQueue.Saved, val items: List<MediaItem>, val index: Int, val pos: Long)

    /** The saved queue as playable items (songs since deleted are left out). */
    private fun restoreItems(): Restore? {
        val saved = LastQueue.load(this) ?: return null
        val byId = Catalog.byId(this)
        val keep = saved.ids.mapNotNull { id -> id.toLongOrNull()?.let { byId[it] } }
        if (keep.isEmpty()) return null
        val i = keep.indexOfFirst { it.id.toString() == saved.currentId }
        return Restore(saved, keep.map { it.toMediaItem() }, i.coerceAtLeast(0), if (i >= 0) saved.positionMs else 0L)
    }

    /** "Pick up where you left off" from the app. */
    private fun resumeSaved(player: LoopAwarePlayer) {
        val r = restoreItems() ?: return
        player.restoring = r.saved
        player.setMediaItems(r.items, r.index, r.pos)
        player.prepare()
        player.play()
    }

    private fun toCast(local: Player, cast: CastBridge) {
        CastServer.start(this)
        val n = local.mediaItemCount
        val i = local.currentMediaItemIndex.coerceAtLeast(0)
        // The TV gets the current song and the next 99 (a Cast queue can't hold a whole library).
        val items = (i until minOf(n, i + 100)).map { local.getMediaItemAt(it) }
        val pos = local.currentPosition
        val play = local.playWhenReady
        local.pause()
        if (items.isNotEmpty()) {
            cast.setMediaItems(items.toMutableList(), 0, pos)
            cast.repeatMode = local.repeatMode
            cast.playWhenReady = play
            cast.prepare()
        }
        session?.player = cast
    }

    private fun toLocal(local: Player, cast: CastBridge) {
        val id = cast.currentMediaItem?.mediaId ?: lastCastId
        val pos = cast.currentPosition.takeIf { cast.currentMediaItem != null } ?: 0L
        val play = cast.playWhenReady
        session?.player = local
        if (id != null) {
            val idx = (0 until local.mediaItemCount).firstOrNull { local.getMediaItemAt(it).mediaId == id }
            if (idx != null) {
                local.seekTo(idx, pos)
            } else {
                id.toLongOrNull()?.let { Catalog.byId(this)[it] }?.let { local.setMediaItem(it.toMediaItem(), pos) }
            }
            local.prepare()
            local.playWhenReady = play
        }
        CastServer.stop()
    }

    override fun onDestroy() {
        RemoteHost.detach()
        updateWidgets(stopping = true)
        timerHandler.removeCallbacksAndMessages(null)
        Timers.sleepEnds.value = null
        castPlayer?.setSessionAvailabilityListener(null)
        castPlayer?.release()
        CastServer.stop()
        store.onChange = null
        profileListener?.let { Profiles.removeListener(it) }
        session?.release()
        localPlayer?.release()
        session = null
        super.onDestroy()
    }
}

enum class Nav { NONE, NEXT, PREV }

/**
 * Wraps the player to:
 *  - leave repeat-one when you skip (next, or back to the previous track);
 *  - remember whether you last pressed next or back (for skip scoring);
 *  - shuffle by actually reordering the queue using the learned weights
 *    (current song first), so every queue view shows the real play order.
 *    Turning shuffle off restores the original order; the song keeps playing.
 */
class LoopAwarePlayer(
    private val exo: ExoPlayer,
    private val weights: (List<MediaItem>) -> DoubleArray,
    private val luckyKeys: () -> Set<String>,
    private val plain: () -> Boolean,
) : ForwardingPlayer(exo) {
    private var original: List<MediaItem>? = null
    private var nav = Nav.NONE
    private var navFraction = 1.0

    init {
        // Keep the player's internal shuffle order identical to the queue order.
        exo.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(exo.mediaItemCount))
    }

    fun takeNav(): Pair<Nav, Double> {
        val r = nav to navFraction
        nav = Nav.NONE
        navFraction = 1.0
        return r
    }

    private fun mark(n: Nav) {
        nav = n
        val d = duration
        navFraction = if (d > 0) currentPosition.toDouble() / d else 1.0
    }

    /** Weighted shuffle: heavier songs tend to come first; lucky picks land in the top 10. */
    private fun order(items: List<MediaItem>): List<MediaItem> {
        if (items.size < 2) return items
        if (plain()) return items.shuffled()
        val w = weights(items)
        val rnd = java.util.Random()
        val sorted = items.indices
            .map { i -> i to (-kotlin.math.ln(1.0 - rnd.nextDouble()) / w[i].coerceAtLeast(0.01)) }
            .sortedBy { it.second }
            .map { items[it.first] }
        val lk = luckyKeys()
        if (lk.isEmpty()) return sorted
        val luckies = sorted.filter { it.driftKey() in lk }
        if (luckies.isEmpty()) return sorted
        val rest = sorted.filter { it.driftKey() !in lk }.toMutableList()
        luckies.forEach { rest.add(rnd.nextInt(minOf(10, rest.size + 1)), it) }
        return rest
    }

    /** Index of the song a weighted shuffle of [items] would start with. */
    fun weightedStart(items: List<MediaItem>): Int {
        if (items.isEmpty()) return 0
        return items.indexOf(order(items).first()).coerceAtLeast(0)
    }

    private fun items(): List<MediaItem> = (0 until mediaItemCount).map { getMediaItemAt(it) }

    /** Keep only the current song, then put [before] ahead of it and [after] behind it. */
    private fun rebuildAround(before: List<MediaItem>, after: List<MediaItem>) {
        val k = currentMediaItemIndex
        val n = mediaItemCount
        if (k < 0) return
        if (k + 1 < n) removeMediaItems(k + 1, n)
        if (k > 0) removeMediaItems(0, k)
        if (after.isNotEmpty()) addMediaItems(1, after)
        if (before.isNotEmpty()) addMediaItems(0, before)
    }

    /** Re-deal the songs after the current one with the current weights (e.g. after switching listener). */
    fun reshuffle() {
        if (!shuffleModeEnabled || mediaItemCount < 2 || currentMediaItemIndex < 0) return
        val now = items()
        val k = currentMediaItemIndex
        rebuildAround(now.subList(0, k), order(now.filterIndexed { i, _ -> i > k }))
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (shuffleModeEnabled == this.shuffleModeEnabled) return
        val now = items()
        val k = currentMediaItemIndex
        if (now.size > 1 && k >= 0) {
            if (shuffleModeEnabled) {
                original = now
                rebuildAround(emptyList(), order(now.filterIndexed { i, _ -> i != k }))
            } else {
                val orig = original
                if (orig != null) {
                    val present = now.map { it.mediaId }.toSet()
                    val known = orig.map { it.mediaId }.toSet()
                    val restored = orig.filter { it.mediaId in present } + now.filter { it.mediaId !in known }
                    val p = restored.indexOfFirst { it.mediaId == now[k].mediaId }
                    if (p >= 0) rebuildAround(restored.subList(0, p), restored.subList(p + 1, restored.size))
                }
            }
        }
        if (!shuffleModeEnabled) original = null
        super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    /** Set just before a saved queue is loaded: its order and shuffle state are used as they are. */
    var restoring: LastQueue.Saved? = null

    private fun restoreNow(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long, saved: LastQueue.Saved) {
        restoring = null
        nav = Nav.NONE
        original = null
        exo.shuffleModeEnabled = saved.shuffle
        exo.repeatMode = saved.repeat
        exo.setMediaItems(mediaItems, startIndex, startPositionMs)
        exo.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(exo.mediaItemCount))
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        Timers.quiet = false // a new queue counts again (sleep/wake set it back after)
        restoring?.let { return restoreNow(mediaItems, startIndex, startPositionMs, it) }
        nav = Nav.NONE
        if (shuffleModeEnabled && mediaItems.size > 1) {
            val s = if (startIndex in mediaItems.indices) startIndex else weightedStart(mediaItems)
            original = mediaItems.toList()
            val queue = listOf(mediaItems[s]) + order(mediaItems.filterIndexed { i, _ -> i != s })
            super.setMediaItems(queue, 0, startPositionMs)
        } else {
            original = null
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
        }
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        Timers.quiet = false
        if (shuffleModeEnabled && mediaItems.size > 1) {
            original = mediaItems.toList()
            nav = Nav.NONE
            super.setMediaItems(order(mediaItems), 0, C.TIME_UNSET)
        } else {
            original = null
            super.setMediaItems(mediaItems, resetPosition)
        }
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        nav = Nav.NONE
        super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        nav = Nav.NONE
        super.seekTo(mediaItemIndex, positionMs)
    }

    private val fadeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var fadingOut = false

    private fun nextNow() = super.seekToNext()

    override fun seekToNext() {
        // Sweet fades: a soft half-second fade instead of a hard cut (the volume comes back on the next song).
        if (Scores.rules.fades && isPlaying && currentPosition > 1000 && hasNextMediaItem() && !fadingOut) {
            mark(Nav.NEXT)
            exitLoopOne()
            fadingOut = true
            val v0 = exo.volume
            val start = android.os.SystemClock.uptimeMillis()
            fadeHandler.post(object : Runnable {
                override fun run() {
                    val f = ((android.os.SystemClock.uptimeMillis() - start) / 500f).coerceIn(0f, 1f)
                    exo.volume = v0 * (1 - f)
                    if (f >= 1f) {
                        fadingOut = false
                        nextNow()
                    } else {
                        fadeHandler.postDelayed(this, 25)
                    }
                }
            })
            return
        }
        mark(Nav.NEXT)
        exitLoopOne()
        super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        mark(Nav.NEXT)
        exitLoopOne()
        super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        if (hasPreviousMediaItem() && currentPosition <= maxSeekToPreviousPosition) {
            mark(Nav.PREV)
            exitLoopOne()
        }
        super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        mark(Nav.PREV)
        exitLoopOne()
        super.seekToPreviousMediaItem()
    }

    private fun exitLoopOne() {
        if (repeatMode == Player.REPEAT_MODE_ONE) repeatMode = Player.REPEAT_MODE_ALL
    }
}
