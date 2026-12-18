package com.nexaplay.video;

import android.content.ContentUris;
import android.content.Context;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import java.io.File;

@OptIn(markerClass = UnstableApi.class)
public final class NexaPlaybackEngineHolder {

    public interface AttachedPlayerCallbacks {
        void onServicePlayPause();
        void onServiceNext();
        void onServicePrev();
        void onServiceCloseRequested();
    }

    public static final int ENGINE_EXO = 0;
    public static final int ENGINE_VLC = 1;

    private static final NexaPlaybackEngineHolder INSTANCE = new NexaPlaybackEngineHolder();

    public static NexaPlaybackEngineHolder get() {
        return INSTANCE;
    }

    private NexaPlaybackEngineHolder() {}

    public int activeEngine = ENGINE_EXO;
    @Nullable public ExoPlayer exoPlayer;
    @Nullable public DefaultTrackSelector exoTrackSelector;
    public final NexaAudioFxHelper audioFxHelper = new NexaAudioFxHelper();
    @Nullable public LibVLC libVLC;
    @Nullable public MediaPlayer vlcPlayer;
    @Nullable public IMedia vlcCurrentMedia;
    @Nullable public MediaSession mediaSession;
    @Nullable public AudioManager.OnAudioFocusChangeListener focusListener;
    @Nullable public Object audioFocusRequestObj;

    public boolean bgServiceActive = false;
    public boolean hasActiveSession = false;
    public boolean hasAudioFocus = false;
    public boolean isPausedByUser = false;
    public boolean isMuted = false;
    public boolean isEnded = false;

    @Nullable public String activePlayPath;
    @Nullable public String activeKeyPath;
    @Nullable public String activeTitle;
    @Nullable public String activeFolderName;

    public int volumeBoost = 100;
    public int eqPresetIndex = 0;
    public int activeDecoder = 0;
    public int repeatMode = 0;
    public int ratioMode = 0;
    public int videoRotationDeg = 0;
    public boolean isMirrored = false;
    public float zoomScale = 1.0f;
    public float currentSpeed = 1.0f;
    public long audioDelayMs = 0L;
    public long subDelayMs = 0L;
    public int subSpeedPercent = 100;
    public long totalLen = 0L;
    public int exoVideoWidth = 0;
    public int exoVideoHeight = 0;
    public float exoPixelRatio = 1.0f;
    public boolean usingExternalSubtitle = false;
    @Nullable public String externalSubtitleName;
    @Nullable public java.util.List<SubtitleCueParser.Cue> activeExternalCues;

    public boolean activeIsVaultItem = false;
    @Nullable public ParcelFileDescriptor activeVaultPfd;
    @Nullable public ParcelFileDescriptor activeContentPfd;
    @Nullable public File tempSubFile;
    @Nullable public File tempAudioFile;
    @Nullable public File tempIntentVideoFile;

    @Nullable public AttachedPlayerCallbacks attachedCallbacks;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable private Context appContext;
    private boolean headlessMode = false;
    private boolean headlessExoEnded = false;
    @Nullable private Player.Listener headlessExoListener;

    public void setHeadlessMode(@Nullable Context context, boolean enabled) {
        if (context != null) appContext = context.getApplicationContext();
        headlessMode = enabled;
        if (exoPlayer != null && headlessExoListener != null) {
            try { exoPlayer.removeListener(headlessExoListener); } catch (Exception ignored) {}
        }
        if (enabled && attachedCallbacks == null) {
            if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                attachHeadlessExoListener();
            } else if (activeEngine == ENGINE_VLC && vlcPlayer != null) {
                attachHeadlessVlcListener();
            }
        }
    }

    private void attachHeadlessExoListener() {
        if (exoPlayer == null) return;
        if (headlessExoListener == null) {
            headlessExoListener = new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    if (!headlessMode || attachedCallbacks != null || activeEngine != ENGINE_EXO) return;
                    if (playbackState == Player.STATE_ENDED && !headlessExoEnded) {
                        headlessExoEnded = true;
                        handleHeadlessPlaybackEnded();
                    } else if (playbackState == Player.STATE_READY && exoPlayer != null) {
                        headlessExoEnded = false;
                        long dur = exoPlayer.getDuration();
                        if (dur > 0 && dur != C.TIME_UNSET) totalLen = dur;
                        applyAudioFxForExoSession(appContext, exoPlayer.getAudioSessionId());
                    }
                }

                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (!headlessMode || attachedCallbacks != null || activeEngine != ENGINE_EXO || exoPlayer == null) return;
                    if (isPlaying) {
                        isEnded = false;
                        headlessExoEnded = false;
                        isPausedByUser = false;
                        updateSessionState(PlaybackState.STATE_PLAYING);
                    } else if (exoPlayer.getPlaybackState() != Player.STATE_BUFFERING && !isEnded) {
                        updateSessionState(PlaybackState.STATE_PAUSED);
                    }
                    if (appContext != null) NexaPlaybackService.updateIfRunning(appContext);
                }

                @Override
                public void onAudioSessionIdChanged(int audioSessionId) {
                    if (!headlessMode || attachedCallbacks != null || activeEngine != ENGINE_EXO) return;
                    applyAudioFxForExoSession(appContext, audioSessionId);
                }

                @Override
                public void onPlayerError(@NonNull androidx.media3.common.PlaybackException error) {
                    if (!headlessMode || attachedCallbacks != null) return;
                    isPausedByUser = true;
                    updateSessionState(PlaybackState.STATE_ERROR);
                    if (appContext != null) NexaPlaybackService.updateIfRunning(appContext);
                }
            };
        }
        try { exoPlayer.removeListener(headlessExoListener); } catch (Exception ignored) {}
        exoPlayer.addListener(headlessExoListener);
    }

    private void attachHeadlessVlcListener() {
        if (vlcPlayer == null) return;
        vlcPlayer.setEventListener(ev -> {
            if (ev == null) return;
            mainHandler.post(() -> {
                if (!headlessMode || attachedCallbacks != null || activeEngine != ENGINE_VLC || vlcPlayer == null) return;
                if (ev.type == MediaPlayer.Event.LengthChanged) {
                    long len = ev.getLengthChanged();
                    if (len > 0) {
                        totalLen = len;
                        updateSessionMetadata(getCurrentPlaylistItem());
                        updateSessionState(isPlaybackRunning() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
                    }
                } else if (ev.type == MediaPlayer.Event.Playing) {
                    isEnded = false;
                    isPausedByUser = false;
                    updateSessionState(PlaybackState.STATE_PLAYING);
                    if (appContext != null) NexaPlaybackService.updateIfRunning(appContext);
                } else if (ev.type == MediaPlayer.Event.Paused) {
                    isPausedByUser = true;
                    updateSessionState(PlaybackState.STATE_PAUSED);
                    if (appContext != null) NexaPlaybackService.updateIfRunning(appContext);
                } else if (ev.type == MediaPlayer.Event.EndReached) {
                    handleHeadlessPlaybackEnded();
                } else if (ev.type == MediaPlayer.Event.EncounteredError) {
                    isPausedByUser = true;
                    updateSessionState(PlaybackState.STATE_ERROR);
                    if (appContext != null) NexaPlaybackService.updateIfRunning(appContext);
                }
            });
        });
    }

    public void applyAudioFxForExoSession(@Nullable Context context, int sid) {
        if (sid <= 0 || context == null) return;
        PrefsManager pm = new PrefsManager(context.getApplicationContext());
        int preset = pm.getEqPresetIndex();
        eqPresetIndex = preset;
        audioFxHelper.applyBoost(sid, volumeBoost, isMuted);
        if (preset == 0) {
            audioFxHelper.applyEqualizer(sid, 0, 12f, null);
            return;
        }
        int bandCount = NexaAudioFxHelper.safeEqBandCount();
        float[] amps;
        float[] preOut = {12f};
        if (preset > 0 && preset <= NexaAudioFxHelper.safeEqPresetCount()) {
            amps = NexaAudioFxHelper.safeEqPresetBands(preset - 1, bandCount, preOut);
        } else {
            amps = pm.getEqBandAmps(bandCount);
            preOut[0] = pm.getEqPreAmp();
        }
        audioFxHelper.applyEqualizer(sid, preset, preOut[0], amps);
    }

    private void handleHeadlessPlaybackEnded() {
        Context ctx = appContext;
        if (ctx == null) return;
        PrefsManager pm = new PrefsManager(ctx.getApplicationContext());
        VideoItem finished = getCurrentPlaylistItem();
        if (finished != null && !finished.isVaultItem && finished.path != null) {
            pm.savePosition(finished.path, 0L);
            pm.setCompleted(finished.path, true);
        }
        boolean hasList = PlaylistHolder.currentList != null && !PlaylistHolder.currentList.isEmpty();
        boolean hasNext = hasList && PlaylistHolder.currentIndex + 1 < PlaylistHolder.currentList.size();
        if (repeatMode == 1 && hasList) {
            playHeadlessCurrentIndex(ctx);
        } else if (hasNext && (pm.isAutoNext() || repeatMode == 2)) {
            PlaylistHolder.currentIndex++;
            playHeadlessCurrentIndex(ctx);
        } else if (repeatMode == 2 && hasList) {
            PlaylistHolder.currentIndex = 0;
            playHeadlessCurrentIndex(ctx);
        } else {
            isEnded = true;
            isPausedByUser = true;
            updateSessionState(PlaybackState.STATE_STOPPED);
            NexaPlaybackService.updateIfRunning(ctx);
        }
    }

    public void setActiveVaultPfd(@Nullable ParcelFileDescriptor pfd) {
        if (activeVaultPfd != null && activeVaultPfd != pfd) {
            try { activeVaultPfd.close(); } catch (Exception ignored) {}
        }
        activeVaultPfd = pfd;
    }

    public void closeActiveVaultPfd() {
        if (activeVaultPfd != null) {
            try { activeVaultPfd.close(); } catch (Exception ignored) {}
            activeVaultPfd = null;
        }
    }

    public void setActiveContentPfd(@Nullable ParcelFileDescriptor pfd) {
        if (activeContentPfd != null && activeContentPfd != pfd) {
            try { activeContentPfd.close(); } catch (Exception ignored) {}
        }
        activeContentPfd = pfd;
    }

    public void closeActiveContentPfd() {
        if (activeContentPfd != null) {
            try { activeContentPfd.close(); } catch (Exception ignored) {}
            activeContentPfd = null;
        }
    }

    @Nullable
    public static Uri resolveMediaStoreUri(@Nullable VideoItem item) {
        if (item == null || item.isVaultItem) return null;
        if (item.path != null && item.path.startsWith("content://")) {
            return Uri.parse(item.path);
        }
        if (item.id == null || item.id.trim().isEmpty()) return null;
        try {
            long mediaId = Long.parseLong(item.id.trim());
            if (mediaId <= 0L) return null;
            return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, mediaId);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public void replaceTempSubFile(@Nullable File f) {
        if (tempSubFile != null && !tempSubFile.equals(f) && tempSubFile.exists()) {
            tempSubFile.delete();
        }
        tempSubFile = f;
    }

    public void replaceTempAudioFile(@Nullable File f) {
        if (tempAudioFile != null && !tempAudioFile.equals(f) && tempAudioFile.exists()) {
            tempAudioFile.delete();
        }
        tempAudioFile = f;
    }

    public void replaceTempIntentVideoFile(@Nullable File f) {
        if (tempIntentVideoFile != null && !tempIntentVideoFile.equals(f) && tempIntentVideoFile.exists()) {
            tempIntentVideoFile.delete();
        }
        tempIntentVideoFile = f;
    }

    public void cleanupTempFiles() {
        closeActiveVaultPfd();
        closeActiveContentPfd();
        if (tempSubFile != null && tempSubFile.exists()) tempSubFile.delete();
        tempSubFile = null;
        if (tempAudioFile != null && tempAudioFile.exists()) tempAudioFile.delete();
        tempAudioFile = null;
        if (tempIntentVideoFile != null && tempIntentVideoFile.exists()) tempIntentVideoFile.delete();
        tempIntentVideoFile = null;
    }

    public boolean isSessionAliveFor(@Nullable String keyPath) {
        if (!hasActiveSession || keyPath == null || activeKeyPath == null) return false;
        if (!keyPath.equals(activeKeyPath)) return false;
        if (activeEngine == ENGINE_EXO) return exoPlayer != null;
        return vlcPlayer != null;
    }

    public boolean isPlaybackRunning() {
        try {
            if (activeEngine == ENGINE_EXO) {
                return exoPlayer != null && exoPlayer.isPlaying();
            }
            return vlcPlayer != null && vlcPlayer.isPlaying();
        } catch (Exception ignored) {
            return false;
        }
    }

    public long getCurrentPositionMs() {
        try {
            if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                return Math.max(0L, exoPlayer.getCurrentPosition());
            }
            if (activeEngine == ENGINE_VLC && vlcPlayer != null) {
                return Math.max(0L, vlcPlayer.getTime());
            }
        } catch (Exception ignored) {}
        return 0L;
    }

    public long getTotalDurationMs() {
        try {
            if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                long d = exoPlayer.getDuration();
                if (d > 0 && d != C.TIME_UNSET) return d;
            } else if (activeEngine == ENGINE_VLC && vlcPlayer != null) {
                long d = vlcPlayer.getLength();
                if (d > 0) return d;
            }
        } catch (Exception ignored) {}
        return Math.max(0L, totalLen);
    }

    public void savePositionIfPossible(Context context) {
        if (context == null || activeKeyPath == null || activeIsVaultItem) return;
        VideoItem item = getCurrentPlaylistItem();
        if (item != null && item.isVaultItem) return;
        long pos = getCurrentPositionMs();
        long dur = getTotalDurationMs();
        PrefsManager pm = new PrefsManager(context.getApplicationContext());
        if (dur > 0 && pos >= Math.max(0, dur - 1500L)) {
            pm.savePosition(activeKeyPath, 0L);
            pm.setCompleted(activeKeyPath, true);
        } else if (pos > 0L) {
            pm.savePosition(activeKeyPath, pos);
        }
    }

    @Nullable
    public VideoItem getCurrentPlaylistItem() {
        if (PlaylistHolder.currentList != null
                && PlaylistHolder.currentIndex >= 0
                && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
            return PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        }
        return null;
    }

    public void handlePlayPauseFromService(Context context) {
        if (context != null) appContext = context.getApplicationContext();
        AttachedPlayerCallbacks cb = attachedCallbacks;
        if (cb != null) {
            cb.onServicePlayPause();
            return;
        }
        if (isPlaybackRunning() || (!isPausedByUser && !isEnded)) {
            isPausedByUser = true;
            try {
                if (activeEngine == ENGINE_EXO && exoPlayer != null) exoPlayer.pause();
                else if (vlcPlayer != null && vlcPlayer.isPlaying()) vlcPlayer.pause();
            } catch (Exception ignored) {}
            if (activeEngine == ENGINE_VLC) abandonAudioFocusCompat(context);
            updateSessionState(PlaybackState.STATE_PAUSED);
        } else {
            boolean wasEnded = isEnded;
            isPausedByUser = false;
            isEnded = false;
            headlessExoEnded = false;
            if (wasEnded && activeEngine == ENGINE_VLC && vlcPlayer != null) {
                playHeadlessCurrentIndex(context);
                return;
            }
            syncHeadlessAudioFocus(context, true);
            try {
                if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                    if (wasEnded) exoPlayer.seekTo(0L);
                    exoPlayer.play();
                } else if (vlcPlayer != null) {
                    vlcPlayer.play();
                }
            } catch (Exception ignored) {}
            updateSessionState(PlaybackState.STATE_PLAYING);
        }
        savePositionIfPossible(context);
        NexaPlaybackService.updateIfRunning(context);
    }

    public void handleNextFromService(Context context) {
        AttachedPlayerCallbacks cb = attachedCallbacks;
        if (cb != null) {
            cb.onServiceNext();
            return;
        }
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentList.isEmpty()) return;
        if (PlaylistHolder.currentIndex + 1 < PlaylistHolder.currentList.size()) {
            savePositionIfPossible(context);
            PlaylistHolder.currentIndex++;
            playHeadlessCurrentIndex(context);
        }
    }

    public void handlePrevFromService(Context context) {
        AttachedPlayerCallbacks cb = attachedCallbacks;
        if (cb != null) {
            cb.onServicePrev();
            return;
        }
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentList.isEmpty()) return;
        if (PlaylistHolder.currentIndex > 0) {
            savePositionIfPossible(context);
            PlaylistHolder.currentIndex--;
            playHeadlessCurrentIndex(context);
        }
    }

    private void updateSessionMetadata(VideoItem item) {
        if (mediaSession == null || item == null) return;
        try {
            String title = item.isVaultItem ? "Private Video" : (item.title != null ? item.title : "Media");
            String artist = item.isVaultItem ? "Private Vault" : (item.folderName != null ? item.folderName : "Zynk Player");
            MediaMetadata md = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(totalLen, item.duration))
                    .build();
            mediaSession.setMetadata(md);
        } catch (Exception ignored) {}
    }

    private void playHeadlessCurrentIndex(Context context) {
        if (context != null) appContext = context.getApplicationContext();
        VideoItem item = getCurrentPlaylistItem();
        if (item == null) return;
        boolean isVault = item.isVaultItem && item.vaultFileName != null && !item.vaultFileName.isEmpty();
        if (!isVault && (item.path == null || item.path.isEmpty())) return;

        closeActiveVaultPfd();
        closeActiveContentPfd();
        activeIsVaultItem = isVault;
        String playPath = isVault
                ? VaultCipherDataSource.buildUri(item.vaultFileName).toString()
                : item.path;
        String keyPath = (item.path != null && !item.path.isEmpty()) ? item.path : playPath;
        activeKeyPath = keyPath;
        activePlayPath = playPath;
        activeTitle = item.title != null ? item.title : "Media";
        activeFolderName = item.folderName;
        totalLen = Math.max(0L, item.duration);
        isPausedByUser = false;
        isEnded = false;
        headlessExoEnded = false;
        PlaylistHolder.lastPlayedPath = item.path;
        PrefsManager pm = new PrefsManager(context.getApplicationContext());
        long startPos = 0L;
        if (!isVault) {
            pm.addHistory(item.path, item.title);
            pm.markWatched(item.path);
            startPos = pm.isResumeEnabled() ? PrefsManager.computeResumeBackstepMs(pm.getPosition(item.path), item.duration) : 0L;
        }
        updateSessionMetadata(item);

        syncHeadlessAudioFocus(context, true);
        try {
            if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                attachHeadlessExoListener();
                Uri uri;
                if (isVault || playPath.startsWith("content://")) {
                    uri = Uri.parse(playPath);
                } else {
                    File rawFile = new File(playPath);
                    Uri msUri = (!rawFile.exists() || !rawFile.canRead()) ? resolveMediaStoreUri(item) : null;
                    uri = msUri != null ? msUri : Uri.fromFile(rawFile);
                }
                MediaItem mediaItem = new MediaItem.Builder().setUri(uri).build();
                if (isVault) {
                    VaultManager vm = new VaultManager(context.getApplicationContext());
                    exoPlayer.setMediaSource(
                            new ProgressiveMediaSource.Factory(new VaultCipherDataSource.Factory(vm)).createMediaSource(mediaItem),
                            0L);
                } else {
                    exoPlayer.setMediaItem(mediaItem, startPos);
                }
                exoPlayer.prepare();
                float pitch = pm.isPitchPreserveSpeed() ? 1.0f : currentSpeed;
                exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed, pitch));
                exoPlayer.setVolume(isMuted ? 0f : 1f);
                applyAudioFxForExoSession(context, exoPlayer.getAudioSessionId());
                exoPlayer.setPlayWhenReady(true);
                updateSessionState(PlaybackState.STATE_PLAYING);
            } else if (activeEngine == ENGINE_VLC && libVLC != null && vlcPlayer != null) {
                attachHeadlessVlcListener();
                try {
                    vlcPlayer.setVolume(0);
                    vlcPlayer.stop();
                } catch (Exception ignored) {}
                if (vlcCurrentMedia != null) {
                    try { vlcCurrentMedia.release(); } catch (Exception ignored) {}
                    vlcCurrentMedia = null;
                }
                Media m;
                if (isVault) {
                    VaultManager vm = new VaultManager(context.getApplicationContext());
                    ParcelFileDescriptor pfd = vm.openSeekableVaultFd(item);
                    if (pfd == null) return;
                    setActiveVaultPfd(pfd);
                    m = new Media(libVLC, pfd.getFileDescriptor());
                } else {
                    Uri contentUri = playPath.startsWith("content://") ? Uri.parse(playPath) : null;
                    if (contentUri == null) {
                        File rawFile = new File(playPath);
                        if (!rawFile.exists() || !rawFile.canRead()) {
                            contentUri = resolveMediaStoreUri(item);
                        }
                    }
                    if (contentUri != null) {
                        ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(contentUri, "r");
                        if (pfd == null) return;
                        setActiveContentPfd(pfd);
                        m = new Media(libVLC, pfd.getFileDescriptor());
                    } else {
                        m = new Media(libVLC, playPath);
                        if (startPos >= 2000L) {
                            m.addOption(":start-time=" + (startPos / 1000.0));
                        }
                    }
                }
                vlcCurrentMedia = m;
                vlcPlayer.setMedia(m);
                vlcPlayer.setRate(currentSpeed);
                vlcPlayer.setVolume(isMuted ? 0 : volumeBoost);
                vlcPlayer.play();
                updateSessionState(PlaybackState.STATE_PLAYING);
            }
        } catch (Exception ignored) {}
        NexaPlaybackService.updateIfRunning(context);
    }

    private void syncHeadlessAudioFocus(@Nullable Context context, boolean playing) {
        if (context == null) return;
        boolean wantFocus = new PrefsManager(context.getApplicationContext()).isAudioFocus();
        if (activeEngine == ENGINE_EXO) {
            abandonAudioFocusCompat(context);
            if (exoPlayer != null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build();
                exoPlayer.setAudioAttributes(attrs, wantFocus);
            }
        } else if (wantFocus && playing) {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (focusListener == null) {
                focusListener = focusChange -> {
                    if (activeEngine != ENGINE_VLC) return;
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                            || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (vlcPlayer != null) {
                            try { if (vlcPlayer.isPlaying()) vlcPlayer.pause(); } catch (Exception ignored) {}
                        }
                        isPausedByUser = true;
                        updateSessionState(PlaybackState.STATE_PAUSED);
                        NexaPlaybackService.updateIfRunning(context.getApplicationContext());
                    }
                };
            }
            int res;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!(audioFocusRequestObj instanceof AudioFocusRequest)) {
                    android.media.AudioAttributes sysAttrs = new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build();
                    audioFocusRequestObj = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(sysAttrs)
                            .setAcceptsDelayedFocusGain(false)
                            .setWillPauseWhenDucked(false)
                            .setOnAudioFocusChangeListener(focusListener)
                            .build();
                }
                res = am.requestAudioFocus((AudioFocusRequest) audioFocusRequestObj);
            } else {
                res = am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
            hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        } else if (!wantFocus) {
            abandonAudioFocusCompat(context);
        }
    }

    private void abandonAudioFocusCompat(@Nullable Context context) {
        if (context == null) return;
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequestObj instanceof AudioFocusRequest) {
                    am.abandonAudioFocusRequest((AudioFocusRequest) audioFocusRequestObj);
                } else if (focusListener != null) {
                    am.abandonAudioFocus(focusListener);
                }
            } catch (Exception ignored) {}
        }
        hasAudioFocus = false;
    }

    public void updateSessionState(int state) {
        if (mediaSession == null) return;
        try {
            PlaybackState ps = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_SEEK_TO)
                    .setState(state, getCurrentPositionMs(), currentSpeed)
                    .build();
            mediaSession.setPlaybackState(ps);
        } catch (Exception ignored) {}
    }

    public void handleCloseFromService(Context context) {
        savePositionIfPossible(context);
        AttachedPlayerCallbacks cb = attachedCallbacks;
        if (cb != null) {
            cb.onServiceCloseRequested();
            return;
        }
        stopAndReleaseAll(context);
    }

    public void stopAndReleasePlayerOnly() {
        headlessMode = false;
        mainHandler.removeCallbacksAndMessages(null);
        audioFxHelper.release();
        if (exoPlayer != null) {
            if (headlessExoListener != null) {
                try { exoPlayer.removeListener(headlessExoListener); } catch (Exception ignored) {}
            }
            try { exoPlayer.stop(); } catch (Exception ignored) {}
            try { exoPlayer.release(); } catch (Exception ignored) {}
            exoPlayer = null;
        }
        exoTrackSelector = null;
        if (vlcPlayer != null) {
            try {
                vlcPlayer.setVolume(0);
                vlcPlayer.stop();
                if (vlcPlayer.getVLCVout().areViewsAttached()) vlcPlayer.detachViews();
                vlcPlayer.release();
            } catch (Exception ignored) {}
            vlcPlayer = null;
        }
        if (vlcCurrentMedia != null) {
            try { vlcCurrentMedia.release(); } catch (Exception ignored) {}
            vlcCurrentMedia = null;
        }
        if (libVLC != null) {
            try { libVLC.release(); } catch (Exception ignored) {}
            libVLC = null;
        }
        hasActiveSession = false;
        activeIsVaultItem = false;
        activePlayPath = null;
        activeKeyPath = null;
        activeExternalCues = null;
        externalSubtitleName = null;
        usingExternalSubtitle = false;
        cleanupTempFiles();
    }

    public void stopAndReleaseAll(@Nullable Context context) {
        if (context != null) {
            savePositionIfPossible(context);
            NexaPlaybackService.stopService(context);
            abandonAudioFocusCompat(context);
            focusListener = null;
            audioFocusRequestObj = null;
        }
        if (mediaSession != null) {
            try { mediaSession.setActive(false); mediaSession.release(); } catch (Exception ignored) {}
            mediaSession = null;
        }
        stopAndReleasePlayerOnly();
        bgServiceActive = false;
    }
}
