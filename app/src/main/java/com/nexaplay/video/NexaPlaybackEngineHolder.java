package com.nexaplay.video;

import android.content.Context;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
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
    @Nullable public android.os.ParcelFileDescriptor activeVaultPfd;
    @Nullable public File tempSubFile;
    @Nullable public File tempAudioFile;
    @Nullable public File tempIntentVideoFile;

    @Nullable public AttachedPlayerCallbacks attachedCallbacks;

    public void setActiveVaultPfd(@Nullable android.os.ParcelFileDescriptor pfd) {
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
        AttachedPlayerCallbacks cb = attachedCallbacks;
        if (cb != null) {
            cb.onServicePlayPause();
            return;
        }
        if (isPlaybackRunning() || !isPausedByUser) {
            isPausedByUser = true;
            try {
                if (activeEngine == ENGINE_EXO && exoPlayer != null) exoPlayer.pause();
                else if (vlcPlayer != null && vlcPlayer.isPlaying()) vlcPlayer.pause();
            } catch (Exception ignored) {}
            if (activeEngine == ENGINE_VLC) abandonAudioFocusCompat(context);
            updateSessionState(PlaybackState.STATE_PAUSED);
        } else {
            isPausedByUser = false;
            isEnded = false;
            syncHeadlessAudioFocus(context, true);
            try {
                if (activeEngine == ENGINE_EXO && exoPlayer != null) exoPlayer.play();
                else if (vlcPlayer != null) vlcPlayer.play();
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

    private void playHeadlessCurrentIndex(Context context) {
        VideoItem item = getCurrentPlaylistItem();
        if (item == null) return;
        boolean isVault = item.isVaultItem && item.vaultFileName != null && !item.vaultFileName.isEmpty();
        if (!isVault && (item.path == null || item.path.isEmpty())) return;

        closeActiveVaultPfd();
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
        PlaylistHolder.lastPlayedPath = item.path;
        PrefsManager pm = new PrefsManager(context.getApplicationContext());
        long startPos = 0L;
        if (!isVault) {
            pm.addHistory(item.path, item.title);
            pm.markWatched(item.path);
            startPos = pm.isResumeEnabled() ? PrefsManager.computeResumeBackstepMs(pm.getPosition(item.path), item.duration) : 0L;
        }

        syncHeadlessAudioFocus(context, true);
        try {
            if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                Uri uri = (isVault || playPath.startsWith("content://")) ? Uri.parse(playPath) : Uri.fromFile(new File(playPath));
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
                exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed));
                exoPlayer.setVolume(isMuted ? 0f : 1f);
                exoPlayer.setPlayWhenReady(true);
                updateSessionState(PlaybackState.STATE_PLAYING);
            } else if (activeEngine == ENGINE_VLC && libVLC != null && vlcPlayer != null) {
                if (vlcCurrentMedia != null) {
                    try { vlcCurrentMedia.release(); } catch (Exception ignored) {}
                    vlcCurrentMedia = null;
                }
                Media m;
                if (isVault) {
                    VaultManager vm = new VaultManager(context.getApplicationContext());
                    android.os.ParcelFileDescriptor pfd = vm.openStreamingPipe(item);
                    if (pfd == null) return;
                    setActiveVaultPfd(pfd);
                    m = new Media(libVLC, pfd.getFileDescriptor());
                } else {
                    m = playPath.startsWith("content://")
                            ? new Media(libVLC, Uri.parse(playPath))
                            : new Media(libVLC, playPath);
                    if (startPos >= 2000L && !playPath.startsWith("content://")) {
                        m.addOption(":start-time=" + (startPos / 1000.0));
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
        audioFxHelper.release();
        if (exoPlayer != null) {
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
