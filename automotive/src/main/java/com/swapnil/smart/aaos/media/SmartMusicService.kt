package com.swapnil.smart.aaos.media

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media.MediaBrowserServiceCompat
import androidx.media.session.MediaButtonReceiver
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.swapnil.smart.aaos.ui.NavigationCallback
import com.swapnil.smart.aaos.vehicle.CarAudioInfo

class SmartMusicService : MediaBrowserServiceCompat() {

    private lateinit var session: MediaSessionCompat
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var carAudioInfo: CarAudioInfo
    private lateinit var audioManager: AudioManager
    private var currentIndex = 0

    /**
     * Set when playback should start (or resume) as soon as focus arrives:
     * after a transient loss (call, assistant) or a DELAYED grant. Without it,
     * every AUDIOFOCUS_GAIN would start playback - including after the user
     * paused during a call.
     */
    private var resumeOnFocusGain = false

    companion object {
        const val CHANNEL_ID = "smart_aaos_channel"
        const val NOTIFICATION_ID = 1
        private const val TAG = "SmartAAOS"
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                exoPlayer.volume = 1f
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    startPlayback()
                    Log.d(TAG, "Audio focus gained - resuming")
                } else {
                    Log.d(TAG, "Audio focus gained - volume restored")
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                // Another app took over for good - stop and let it be.
                resumeOnFocusGain = false
                pausePlayback()
                abandonAudioFocus()
                Log.d(TAG, "Audio focus lost - pausing")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Phone call, assistant - pause, and resume afterwards only if
                // we were actually playing.
                resumeOnFocusGain = exoPlayer.playWhenReady
                pausePlayback()
                Log.d(TAG, "Audio focus lost transient - pausing")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Navigation prompt, notification - lower volume instead of pausing
                exoPlayer.volume = 0.2f
                Log.d(TAG, "Audio focus duck - lowering volume")
            }
        }
    }

    /**
     * Built once: abandonAudioFocusRequest must receive the same request that
     * was granted, so re-creating it on every play would leak the old one.
     */
    private val audioFocusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
    }

    /** Returns one of AUDIOFOCUS_REQUEST_GRANTED / _DELAYED / _FAILED. */
    private fun requestAudioFocus(): Int {
        val result = audioManager.requestAudioFocus(audioFocusRequest)
        Log.d(TAG, "Audio focus request result: $result")
        return result
    }

    private fun abandonAudioFocus() {
        audioManager.abandonAudioFocusRequest(audioFocusRequest)
        Log.d(TAG, "Audio focus abandoned")
    }

    /**
     * The single path into "playing". Only reports STATE_PLAYING when focus
     * was granted; a DELAYED grant (e.g. during a call) is remembered and
     * acted on in AUDIOFOCUS_GAIN.
     *
     * Order matters: startForeground() comes BEFORE requestAudioFocus().
     *  - Android 15 audio hardening denies focus to a process that is not in
     *    the foreground ("AS.HardeningEnforcer: Focus request DENIED"). A
     *    service started by voice or a media button has no visible activity,
     *    so becoming a foreground service is what makes the request legal.
     *  - A service started with startForegroundService() must call
     *    startForeground() within seconds or the app is killed
     *    (ForegroundServiceDidNotStartInTimeException), whatever focus says.
     */
    private fun startPlayback() {
        startForegroundService()
        when (requestAudioFocus()) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                // An active session is what the system routes media keys and
                // the media centre to. Inactive sessions are ignored.
                session.isActive = true
                exoPlayer.play()
                updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)
                startForegroundService() // refresh: the button now reads Pause
                startProgressTimer()
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                session.isActive = true
                resumeOnFocusGain = true
                updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
                Log.d(TAG, "Focus delayed - will start when granted")
            }
            else -> {
                updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                Log.w(TAG, "Focus denied - not playing")
            }
        }
    }

    /** Pauses without releasing focus or the session (used for transient loss too). */
    // MediaStyle notifications attached to a MediaSession are exempt from the
    // Android 13 POST_NOTIFICATIONS requirement; lint cannot see that.
    @SuppressLint("MissingPermission", "NotificationPermission")
    private fun pausePlayback() {
        exoPlayer.pause()
        stopProgressTimer()
        updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
        // Leave the foreground but keep the notification, now showing "Play",
        // so the user can resume - and can swipe it away.
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification())
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not update notification: ${e.message}")
        }
    }

    private val callback = object : MediaSessionCompat.Callback() {

        override fun onPlay() {
            startPlayback()
        }

        override fun onPause() {
            resumeOnFocusGain = false
            pausePlayback()
            abandonAudioFocus()
        }

        override fun onStop() {
            resumeOnFocusGain = false
            exoPlayer.stop()
            stopProgressTimer()
            abandonAudioFocus()
            updatePlaybackState(PlaybackStateCompat.STATE_STOPPED)
            session.isActive = false
            ServiceCompat.stopForeground(this@SmartMusicService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }

        override fun onSkipToNext() = skipToNext()

        override fun onSkipToPrevious() {
            currentIndex = if (currentIndex - 1 < 0)
                SongRepository.songs.size - 1
            else currentIndex - 1
            playSong(currentIndex)
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            val index = SongRepository.songs.indexOfFirst { it.id == mediaId }
            if (index != -1) {
                currentIndex = index
                playSong(currentIndex)
            }
        }

        override fun onSeekTo(position: Long) {
            exoPlayer.seekTo(position)
            // Seeking must not change play/pause: report whatever we were in.
            val state = if (exoPlayer.playWhenReady) PlaybackStateCompat.STATE_PLAYING
                        else PlaybackStateCompat.STATE_PAUSED
            updatePlaybackState(state)
        }

        override fun onSkipToQueueItem(queueId: Long) {}
        override fun onCustomAction(action: String?, extras: Bundle?) {}

        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            Log.d(TAG, "onPlayFromSearch: $query")
            playFromQuery(query)
        }
    }

    /** Empty query = "play some music": start from the top. */
    private fun playFromQuery(query: String?) {
        val index = if (query.isNullOrBlank()) 0 else findSongByQuery(query)
        currentIndex = if (index != -1) index else 0
        playSong(currentIndex)
    }

    // ✅ Smart search — matches title, artist or album
    private fun findSongByQuery(query: String): Int {
        val lowerQuery = query.lowercase().trim()

        Log.d(TAG, "Searching for: $lowerQuery")
        Log.d(TAG, "Available songs: ${SongRepository.songs.map { it.title }}")

        // First try exact title match
        var index = SongRepository.songs.indexOfFirst {
            it.title.lowercase() == lowerQuery
        }
        if (index != -1) return index

        // Then try title contains
        index = SongRepository.songs.indexOfFirst {
            it.title.lowercase().contains(lowerQuery)
        }
        if (index != -1) return index

        // Then try artist match
        index = SongRepository.songs.indexOfFirst {
            it.artist.lowercase().contains(lowerQuery)
        }
        if (index != -1) return index

        // Then try album match
        index = SongRepository.songs.indexOfFirst {
            it.album.lowercase().contains(lowerQuery)
        }
        if (index != -1) return index

        // No match found
        return -1
    }

    override fun onCreate() {
        super.onCreate()

        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager

        // 0. Populate the song list first - everything below indexes into it.
        SongRepository.load(this)

        // 1. Create ExoPlayer.
        //
        // The audio attributes matter more on AAOS than on a phone: the car's
        // audio policy routes each AudioAttributes.USAGE_* onto a different
        // bus, zone and volume group, so an unlabelled stream is at the mercy
        // of the default route. USAGE_MEDIA + CONTENT_TYPE_MUSIC puts this on
        // the media bus, which is what the volume knob for media controls.
        //
        // handleAudioFocus = false on purpose: focus is requested explicitly
        // in requestAudioFocus() so the duck/pause/resume behaviour is visible
        // and testable. Letting the player manage focus as well would mean two
        // components fighting over the same AudioFocusRequest.
        exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(
                Media3AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false
            )
            // Pause instead of playing to nobody when the audio route drops.
            .setHandleAudioBecomingNoisy(true)
            .build()

        carAudioInfo = CarAudioInfo(this)
        carAudioInfo.logCapabilities()
        carAudioInfo.startObservingVolume()

        // 2. Listen for ExoPlayer state changes
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        if (exoPlayer.playWhenReady) {
                            updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)
                        }
                    }
                    Player.STATE_ENDED -> skipToNext()
                    else -> {}
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Log.e(TAG, "Player error: ${error.message}")
                // skip to next song automatically on any error
                skipToNext()
            }
        })

        // 3. Create MediaSession
        session = MediaSessionCompat(this, "SmartMusicService")
        sessionToken = session.sessionToken
        session.setCallback(callback)
        session.setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
        )

        // 4. Create notification channel
        createNotificationChannel()

        // 5. Set first song ready
        updateMetadata(currentIndex)
        updatePlaybackState(PlaybackStateCompat.STATE_NONE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand called action: ${intent?.action}")

        when (intent?.action) {
            // Notification buttons arrive here: MediaButtonReceiver turns the
            // PendingIntent into a MEDIA_BUTTON intent for this service, and
            // handleIntent dispatches its KeyEvent to the session callback.
            Intent.ACTION_MEDIA_BUTTON -> MediaButtonReceiver.handleIntent(session, intent)

            "android.media.action.MEDIA_PLAY_FROM_SEARCH" -> {
                val query = intent.getStringExtra("query")
                Log.d(TAG, "Voice query received: $query")
                playFromQuery(query)

                // Move the car UI to the player screen for the chosen song.
                val song = SongRepository.songs[currentIndex]
                handler.post { NavigationCallback.onPlaySong?.invoke(song) }
            }
        }

        return super.onStartCommand(intent, flags, startId)
    }

    // ✅ Core function — loads and plays a song
    private fun playSong(index: Int) {
        val song = SongRepository.songs[index]
        exoPlayer.setMediaItem(MediaItem.fromUri(song.url))
        exoPlayer.prepare()
        updateMetadata(index)
        startPlayback()
    }

    override fun onDestroy() {
        if (::carAudioInfo.isInitialized) carAudioInfo.release()
        stopProgressTimer()
        abandonAudioFocus()
        exoPlayer.release()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            // ✅ This runs on main thread — ExoPlayer is happy
            if (::exoPlayer.isInitialized && exoPlayer.isPlaying) {
                updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)
            }
            // Schedule next update in 1 second
            handler.postDelayed(this, 1000L)
        }
    }
    private fun startProgressTimer() {
        stopProgressTimer()
        handler.post(progressRunnable)
    }

    private fun stopProgressTimer() {
        handler.removeCallbacks(progressRunnable)
    }

    private fun skipToNext() {
        currentIndex = (currentIndex + 1) % SongRepository.songs.size
        playSong(currentIndex)
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot {
        return BrowserRoot("root", null)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<MediaBrowserCompat.MediaItem>>
    ) {
        val items = SongRepository.songs.map { song ->
            val desc = MediaDescriptionCompat.Builder()
                .setMediaId(song.id)
                .setTitle(song.title)
                .setSubtitle(song.artist)
                .build()
            MediaBrowserCompat.MediaItem(
                desc,
                MediaBrowserCompat.MediaItem.FLAG_PLAYABLE
            )
        }.toMutableList()

        result.sendResult(items)
    }

    private fun updateMetadata(index: Int) {
        val song = SongRepository.songs[index]
        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, song.id)
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song.album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, song.durationMs)
            .build()
        session.setMetadata(metadata)
    }

    private fun updatePlaybackState(state: Int) {
        val position = if (::exoPlayer.isInitialized)
            exoPlayer.currentPosition else 0L

        val playbackState = PlaybackStateCompat.Builder()
            .setState(state, position, 1.0f)  // ✅ position sent here
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
                        // Without this the Assistant does not route
                        // "play <song>" to this session.
                        PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
                        PlaybackStateCompat.ACTION_SEEK_TO
            )
            .build()
        session.setPlaybackState(playbackState)
    }

    private fun buildNotification(): android.app.Notification {
        val song = SongRepository.songs[currentIndex]

        // playWhenReady, not isPlaying: right after play() the player is still
        // buffering, isPlaying is false, and the button would wrongly say Play.
        val playPauseAction = if (exoPlayer.playWhenReady) {
            NotificationCompat.Action(
                android.R.drawable.ic_media_pause,
                "Pause",
                MediaButtonReceiver.buildMediaButtonPendingIntent(
                    this,
                    PlaybackStateCompat.ACTION_PAUSE
                )
            )
        } else {
            NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Play",
                MediaButtonReceiver.buildMediaButtonPendingIntent(
                    this,
                    PlaybackStateCompat.ACTION_PLAY
                )
            )
        }

        val prevAction = NotificationCompat.Action(
            android.R.drawable.ic_media_previous,
            "Previous",
            MediaButtonReceiver.buildMediaButtonPendingIntent(
                this,
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            )
        )

        val nextAction = NotificationCompat.Action(
            android.R.drawable.ic_media_next,
            "Next",
            MediaButtonReceiver.buildMediaButtonPendingIntent(
                this,
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT
            )
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(song.title)
            .setContentText(song.artist)
            .setSubText(song.album)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(exoPlayer.playWhenReady)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    // ✅ Foreground service keeps music playing in background
    private fun startForegroundService() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Smart AAOS Playback",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }
}
