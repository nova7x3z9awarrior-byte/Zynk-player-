package com.nexaplay.video;

import android.Manifest;
import android.app.Dialog;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Rational;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.ScaleGestureDetector;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;
import org.videolan.libvlc.util.VLCVideoLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends AppCompatActivity implements PlayerOverlayHelper.Host {

    private static final int ENGINE_EXO = 0;
    private static final int ENGINE_VLC = 1;

    private static final String ACTION_PIP_CONTROL = "com.nexaplay.video.PIP_CONTROL";
    private static final String EXTRA_PIP_CMD = "pip_cmd";
    private static final int PIP_CMD_PLAY_PAUSE = 1;
    private static final int PIP_CMD_PREV = 2;
    private static final int PIP_CMD_NEXT = 3;
    private static final double SCRUBBING_TOLERANCE_DP = 2.0;
    private static final int REQ_POST_NOTIF_BG = 501;
    private static final int REQ_WRITE_SCREENSHOT = 502;

    // Engines
    private int activeEngine = ENGINE_EXO;
    private ExoPlayer exoPlayer;
    private Player.Listener exoPlayerListener;
    private AnalyticsListener exoAnalyticsListener;
    private DefaultTrackSelector exoTrackSelector;
    private final NexaAudioFxHelper audioFxHelper = NexaPlaybackEngineHolder.get().audioFxHelper;
    private LibVLC mLibVLC;
    private MediaPlayer mMediaPlayer;
    private IMedia mCurrentMedia;

    // Views
    private FrameLayout videoStageContainer;
    private SurfaceView exoSurfaceView;
    private TextureView exoTextureView;
    private VLCVideoLayout mVideoLayout;
    private PrefsManager prefs;
    private VaultManager vaultManager;

    private RelativeLayout controlsOverlay, lockOverlay, topActionsRow, bottomTransportRow;
    private LinearLayout topArea, topTitleRow, topHudPill, seekHudContainer, floatingActionsRow, centerTransportGroup, timeRow;
    private LinearLayout btnStartOver, btnStartOverMain, bottomControls, btnFloatSpeed;
    private FrameLayout seekBarRow;
    private View nightOverlay;
    private SubtitleOverlayView subtitleOverlay;
    private TextView tvPlayerTitle, tvDecoderBadge, tvSpeedLabel, tvCurrentTime, tvRemainingTime, tvGestureHud, tvFastBadge, tvAbBadge;
    private TextView tvTopHudPercent, tvSeekTarget, tvSeekDelta, tvLeftSeekHud, tvRightSeekHud, tvResumeFromTime;
    private ImageView btnPlayPause, btnLockScreen, btnUnlock, ivTopHudIcon, ivStartOverRefresh;
    private ImageView btnPrevVideo, btnNextVideo, btnFullscreen;
    private ImageView btnPlayerBack, btnPlayerQueue, btnScreenshot, btnPlayerMute, btnPlayerRotate;
    private ImageView btnFloatAudio, btnFloatSub, btnFloatBgPlay, btnFloatPip, ivFloatSpeedIcon, btnFloatTools;
    private ImageView btnResumeSettings, btnDismissStartOver;
    private SeekBar seekBar;

    // Playback & UI state
    private boolean isLocked = false, kidsLock = false, isBgPlay = false, isNightMode = false, isMirrored = false;
    private boolean isMuted = false, isDraggingSeek = false, isSwipeSeeking = false, isLongPressing = false, pendingResumeApplied = false;
    private boolean sleepAtEnd = false, sleepAtQueueEnd = false, launchedFromResume = false;
    private boolean isModalOpen = false, hasStartedPlayback = false, surfacesCreated = false;
    private boolean resumeSeekPending = false, startOverAvailable = false;
    private boolean voutReceived = false, fallbackAttempted = false, autoLangApplied = false;
    private boolean isPausedByUser = false, videoDisplayEnabled = true, shortcutsEnabled = true;
    private boolean pausedByTransientFocus = false, isEnded = false;
    private boolean hasAudioFocus = false;
    private boolean leftToBackground = false, resumeAfterBackground = false, pendingPausedFrameRefresh = false;
    private boolean exoMediaEnded = false, exoScrubbingEnabled = false, exoTextureAttached = false, exoSurfaceAttached = false;
    private boolean exoBufferingWatchdogExtended = false;
    private boolean wasInPipMode = false, pendingPipExitCheck = false, detachedToBgService = false;
    private boolean pipSessionActive = false, showControlsAfterPipExpand = false, savedExoTracksApplied = false;
    private boolean hudControlsShowing = false;
    private boolean wasBgPlayBeforePip = false;
    private boolean forcedVlcForAudioDelay = false;
    private boolean bgNotifPromptedThisLaunch = false;
    @Nullable private View.OnLayoutChangeListener vlcLayoutChangeListener = null;
    private final ArrayList<WeakReference<Dialog>> activeDialogs = new ArrayList<>();
    private android.animation.ObjectAnimator startOverAlphaAnim = null, startOverTransYAnim = null;
    private int exoVideoWidth = 0, exoVideoHeight = 0;
    private float exoPixelRatio = 1.0f;
    private String activePlayPath = null;
    private String activeKeyPath = null;
    private int modalToken = 0, lastTopInset = 0, lastBottomInset = 0, lastLeftInset = 0, lastRightInset = 0;
    private long pendingResumeMs = 0, audioDelayMs = 0, subDelayMs = 0, totalLen = 0;
    private long abStartMs = -1L, abEndMs = -1L;
    private long lastSwitchAtMs = 0, dblTapAccumMs = 0, dblTapExpireAt = 0;
    private long lastDragSeekDispatchMs = 0L;
    private int dblTapDir = 0, playbackSeq = 0, subSpeedPercent = 100;
    private int decoderMode = 0, activeDecoder = 0, activeEngineSlot = MediaProbeHelper.SLOT_EXO_HW, triedDecoderSlotsMask = 0;
    private int repeatMode = 0, ratioMode = 0, volumeBoost = 100, eqPresetIndex = 0, videoRotationDeg = 0;
    private float zoomScale = 1.0f, currentSpeed = 1.0f;
    private VideoItem activeVaultItem = null;
    private MediaProbeHelper.ProbeInfo currentProbe = null;
    private List<SubtitleCueParser.Cue> activeExternalCues = null;
    private String externalSubtitleName = null;
    private boolean usingExternalSubtitle = false;
    private PreloadedSubtitles lastPreloadedSubs = null;
    @Nullable private EmbeddedSubtitleExtractor.ExtractionHandle subExtractionHandle = null;
    private List<EmbeddedSubtitleExtractor.ExtractedTrack> extractedEmbeddedSubTracks = Collections.emptyList();
    @Nullable private EmbeddedSubtitleExtractor.ExtractedTrack activeEmbeddedSubTrack = null;
    private int overlayEmbeddedSpuId = -1;
    @Nullable private String extractedEmbeddedPath = null;

    private static final class PreloadedSubtitles {
        final ArrayList<File> files;
        @Nullable final File primaryFile;
        @Nullable final List<SubtitleCueParser.Cue> primaryCues;

        PreloadedSubtitles(ArrayList<File> files, @Nullable File primaryFile, @Nullable List<SubtitleCueParser.Cue> primaryCues) {
            this.files = files;
            this.primaryFile = primaryFile;
            this.primaryCues = primaryCues;
        }
    }

    private static final class RestoreContext {
        final long posMs;
        final boolean autoPlay;
        final int ratioMode;
        final float zoomScale;
        final int rotationDeg;
        final boolean mirrored;
        final long audioDelayMs;
        final long subDelayMs;
        final boolean startOverAvailable;
        final int forcedDecoder;
        @Nullable final List<SubtitleCueParser.Cue> externalCues;
        @Nullable final String externalSubtitleName;
        final boolean usingExternalSubtitle;
        @Nullable final PreloadedSubtitles preloadedSubs;
        @Nullable final Uri pendingAudioSlaveUri;

        RestoreContext(long posMs, boolean autoPlay, int ratioMode, float zoomScale, int rotationDeg,
                       boolean mirrored, long audioDelayMs, long subDelayMs, boolean startOverAvailable,
                       int forcedDecoder, @Nullable List<SubtitleCueParser.Cue> externalCues,
                       @Nullable String externalSubtitleName, boolean usingExternalSubtitle,
                       @Nullable PreloadedSubtitles preloadedSubs) {
            this(posMs, autoPlay, ratioMode, zoomScale, rotationDeg, mirrored, audioDelayMs, subDelayMs,
                    startOverAvailable, forcedDecoder, externalCues, externalSubtitleName, usingExternalSubtitle,
                    preloadedSubs, null);
        }

        RestoreContext(long posMs, boolean autoPlay, int ratioMode, float zoomScale, int rotationDeg,
                       boolean mirrored, long audioDelayMs, long subDelayMs, boolean startOverAvailable,
                       int forcedDecoder, @Nullable List<SubtitleCueParser.Cue> externalCues,
                       @Nullable String externalSubtitleName, boolean usingExternalSubtitle,
                       @Nullable PreloadedSubtitles preloadedSubs, @Nullable Uri pendingAudioSlaveUri) {
            this.posMs = posMs;
            this.autoPlay = autoPlay;
            this.ratioMode = ratioMode;
            this.zoomScale = zoomScale;
            this.rotationDeg = rotationDeg;
            this.mirrored = mirrored;
            this.audioDelayMs = audioDelayMs;
            this.subDelayMs = subDelayMs;
            this.startOverAvailable = startOverAvailable;
            this.forcedDecoder = forcedDecoder;
            this.externalCues = externalCues;
            this.externalSubtitleName = externalSubtitleName;
            this.usingExternalSubtitle = usingExternalSubtitle;
            this.preloadedSubs = preloadedSubs;
            this.pendingAudioSlaveUri = pendingAudioSlaveUri;
        }
    }

    private AudioManager.OnAudioFocusChangeListener focusListener;
    @Nullable private AudioFocusRequest audioFocusRequestObj;
    private MediaSession mediaSession;
    private boolean noisyReceiverRegistered = false;
    private boolean pipReceiverRegistered = false;

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent != null ? intent.getAction() : null)) {
                if (prefs != null && prefs.isPauseOnNoisy() && isPlaybackRunning()) {
                    pausePlayback();
                    showHud("Headphones disconnected — Paused");
                }
            }
        }
    };

    private final BroadcastReceiver pipControlReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_PIP_CONTROL.equals(intent.getAction())) return;
            int cmd = intent.getIntExtra(EXTRA_PIP_CMD, 0);
            if (cmd == PIP_CMD_PLAY_PAUSE) {
                if (isPlaybackRunning() || (!isPausedByUser && !isEnded)) pausePlayback();
                else resumePlayback();
            } else if (cmd == PIP_CMD_PREV) {
                switchPrevVideo();
            } else if (cmd == PIP_CMD_NEXT) {
                switchNextVideo();
            }
        }
    };

    private final ExecutorService playerBgExec = Executors.newSingleThreadExecutor();
    private final SeekCoordinator seekCoordinator = new SeekCoordinator();
    private Runnable pendingPlayStartRun = null;
    private Runnable pendingPausedFramePauseRun = null;
    private final Runnable seekFlushRun = this::flushPendingSeek;
    private final Runnable hwFallbackWatchdogRun = this::checkHwFallbackWatchdog;
    private final Runnable audioFallbackWatchdogRun = this::checkAudioFallbackWatchdog;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final NexaPlaybackEngineHolder.AttachedPlayerCallbacks holderCallbacks =
            new NexaPlaybackEngineHolder.AttachedPlayerCallbacks() {
                @Override public void onServicePlayPause() {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || !hasActivePlayer()) return;
                        if (isPlaybackRunning() || (!isPausedByUser && !isEnded)) pausePlayback();
                        else resumePlayback();
                    });
                }
                @Override public void onServiceNext() { runOnUiThread(PlayerActivity.this::switchNextVideo); }
                @Override public void onServicePrev() { runOnUiThread(PlayerActivity.this::switchPrevVideo); }
                @Override public void onServiceCloseRequested() {
                    runOnUiThread(() -> {
                        detachedToBgService = false;
                        NexaPlaybackEngineHolder.get().stopAndReleaseAll(PlayerActivity.this);
                        finishAndRemoveTask();
                    });
                }
            };

    private final Runnable progressTickRun = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed() || activeEngine != ENGINE_EXO || exoPlayer == null) return;
            long pos = Math.max(0L, exoPlayer.getCurrentPosition());
            long dur = exoPlayer.getDuration();
            if (dur > 0 && dur != C.TIME_UNSET && dur != totalLen) {
                totalLen = dur;
                seekBar.setMax((int) dur);
            }
            if (abStartMs >= 0L && abEndMs > abStartMs + 500L && pos >= abEndMs) {
                requestSeek(abStartMs, true, true, true);
                pos = abStartMs;
            }
            boolean overlaySubActive = (usingExternalSubtitle && activeExternalCues != null)
                    || ((subDelayMs != 0L || subSpeedPercent != 100)
                    && activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap);
            if (overlaySubActive && subtitleOverlay != null) {
                updateOverlaySubtitleAt(pos);
            }
            long now = SystemClock.elapsedRealtime();
            if (!isDraggingSeek && !isSwipeSeeking && !seekCoordinator.shouldIgnoreTimeChanged(pos, now)) {
                seekBar.setProgress((int) pos);
                tvCurrentTime.setText(fmt(pos));
                tvRemainingTime.setText(formatEndTime(pos, totalLen));
            }
            if (exoPlayer.isPlaying()) {
                handler.postDelayed(this, 50L);
            }
        }
    };

    private final Runnable vlcSubtitleTickRun = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed() || activeEngine != ENGINE_VLC || mMediaPlayer == null) return;
            boolean overlayActive = (usingExternalSubtitle && activeExternalCues != null)
                    || (activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap);
            if (!overlayActive) return;
            long pos = Math.max(0L, mMediaPlayer.getTime());
            long now = SystemClock.elapsedRealtime();
            if (!seekCoordinator.shouldIgnoreTimeChanged(pos, now)) {
                updateOverlaySubtitleAt(pos);
            }
            if (mMediaPlayer.isPlaying()) {
                handler.postDelayed(this, 60L);
            }
        }
    };

    private final IVLCVout.Callback vlcVoutCallback = new IVLCVout.Callback() {
        @Override public void onSurfacesCreated(IVLCVout vlcVout) {
            surfacesCreated = true;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || mMediaPlayer == null || activeEngine != ENGINE_VLC) return;
                if (mVideoLayout != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.getVLCVout().setWindowSize(mVideoLayout.getWidth(), mVideoLayout.getHeight());
                    mMediaPlayer.updateVideoSurfaces();
                    applyRatioMode();
                    applyVideoTransform();
                }
                if (pendingPlayStartRun != null) {
                    pendingPlayStartRun.run();
                } else if (hasStartedPlayback && leftToBackground) {
                    handleVlcSurfacesRestoredFromBackground();
                }
            });
        }

        @Override public void onSurfacesDestroyed(IVLCVout vlcVout) {
            surfacesCreated = false;
        }
    };

    private final Runnable hideUnlockRun = () -> {
        if (!isFinishing() && !isDestroyed() && btnUnlock != null && isLocked) {
            btnUnlock.setVisibility(View.GONE);
        }
    };
    private final Runnable hideStartOverRun = () -> hideStartOverPill(true);
    private final Runnable pipDismissCleanupRun = () -> {
        if (isFinishing() || isDestroyed() || isChangingConfigurations()) return;
        boolean pip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        boolean isStarted = getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED);
        if (!pip && !isStarted && (pendingPipExitCheck || pipSessionActive || wasInPipMode)) {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
            boolean screenOn = pm == null || pm.isInteractive();
            if (screenOn) {
                terminatePipSessionAndAudio();
            }
        }
    };
    private final Runnable hideRun = () -> {
        if (!isFinishing() && !isDestroyed() && !isModalOpen && controlsOverlay != null && isPlaybackRunning()) {
            hudControlsShowing = false;
            controlsOverlay.animate().cancel();
            controlsOverlay.setAlpha(1f);
            controlsOverlay.setVisibility(View.GONE);
            updateStartOverPosition(true);
            updateSubtitleHudClearanceForState(false, true);
            hideSystemUI();
        }
    };
    private final Runnable hideHudRun = () -> {
        if (!isDestroyed()) {
            topHudPill.setVisibility(View.GONE);
            seekHudContainer.setVisibility(View.GONE);
            tvGestureHud.setVisibility(View.GONE);
            tvLeftSeekHud.setVisibility(View.GONE);
            tvRightSeekHud.setVisibility(View.GONE);
        }
    };
    private final Runnable sleepStopRun = () -> {
        if (isPlaybackRunning()) {
            pausePlayback();
        }
        if (prefs != null && prefs.getSleepTimerAction() == 1) {
            finish();
        } else {
            showHud("Sleep Timer Paused Playback");
            showControls();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new PrefsManager(this);
        applyInitialLaunchOrientation(getIntent());
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        setContentView(R.layout.activity_player);

        vaultManager = new VaultManager(this);
        decoderMode = prefs.getDecoderMode();
        volumeBoost = Math.min(prefs.getDefaultVolumeBoost(), prefs.getMaxVolumeLimit());
        eqPresetIndex = prefs.getEqPresetIndex();
        isBgPlay = prefs.isBgAudioDefault() || PlaylistHolder.startInBg;
        currentSpeed = prefs.getDefaultSpeed();
        if (prefs.isKidLockDefault()) {
            isLocked = true;
            kidsLock = true;
        }

        videoStageContainer = findViewById(R.id.videoStageContainer);
        exoSurfaceView = findViewById(R.id.exoSurfaceView);
        exoTextureView = findViewById(R.id.exoTextureView);
        mVideoLayout = findViewById(R.id.vlcVideoLayout);
        nightOverlay = findViewById(R.id.nightOverlay);
        subtitleOverlay = findViewById(R.id.subtitleOverlay);
        controlsOverlay = findViewById(R.id.controlsOverlay);
        lockOverlay = findViewById(R.id.lockOverlay);
        topArea = findViewById(R.id.topArea);
        topTitleRow = findViewById(R.id.topTitleRow);
        topActionsRow = findViewById(R.id.topActionsRow);
        tvDecoderBadge = findViewById(R.id.tvDecoderBadge);
        tvPlayerTitle = findViewById(R.id.tvPlayerTitle);
        btnPlayerBack = findViewById(R.id.btnPlayerBack);
        btnPlayerQueue = findViewById(R.id.btnPlayerQueue);
        btnScreenshot = findViewById(R.id.btnScreenshot);
        btnPlayerMute = findViewById(R.id.btnPlayerMute);
        btnPlayerRotate = findViewById(R.id.btnPlayerRotate);
        topHudPill = findViewById(R.id.topHudPill);
        tvTopHudPercent = findViewById(R.id.tvTopHudPercent);
        ivTopHudIcon = findViewById(R.id.ivTopHudIcon);
        seekHudContainer = findViewById(R.id.seekHudContainer);
        tvSeekTarget = findViewById(R.id.tvSeekTarget);
        tvSeekDelta = findViewById(R.id.tvSeekDelta);
        tvLeftSeekHud = findViewById(R.id.tvLeftSeekHud);
        tvRightSeekHud = findViewById(R.id.tvRightSeekHud);
        tvCurrentTime = findViewById(R.id.tvCurrentTime);
        tvRemainingTime = findViewById(R.id.tvRemainingTime);
        timeRow = findViewById(R.id.timeRow);
        tvGestureHud = findViewById(R.id.tvGestureHud);
        tvFastBadge = findViewById(R.id.tvFastBadge);
        tvAbBadge = findViewById(R.id.tvAbBadge);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        btnLockScreen = findViewById(R.id.btnLockScreen);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnStartOver = findViewById(R.id.btnStartOver);
        btnStartOverMain = findViewById(R.id.btnStartOverMain);
        ivStartOverRefresh = findViewById(R.id.ivStartOverRefresh);
        tvResumeFromTime = findViewById(R.id.tvResumeFromTime);
        btnResumeSettings = findViewById(R.id.btnResumeSettings);
        btnDismissStartOver = findViewById(R.id.btnDismissStartOver);
        bottomControls = findViewById(R.id.bottomControls);
        floatingActionsRow = findViewById(R.id.floatingActionsRow);
        btnFloatAudio = findViewById(R.id.btnFloatAudio);
        btnFloatSub = findViewById(R.id.btnFloatSub);
        btnFloatBgPlay = findViewById(R.id.btnFloatBgPlay);
        btnFloatPip = findViewById(R.id.btnFloatPip);
        btnFloatSpeed = findViewById(R.id.btnFloatSpeed);
        ivFloatSpeedIcon = findViewById(R.id.ivFloatSpeedIcon);
        tvSpeedLabel = findViewById(R.id.tvSpeedLabel);
        btnFloatTools = findViewById(R.id.btnFloatTools);
        seekBarRow = findViewById(R.id.seekBarRow);
        bottomTransportRow = findViewById(R.id.bottomTransportRow);
        centerTransportGroup = findViewById(R.id.centerTransportGroup);
        btnPrevVideo = findViewById(R.id.btnPrevVideo);
        btnNextVideo = findViewById(R.id.btnNextVideo);
        btnFullscreen = findViewById(R.id.btnFullscreen);
        seekBar = findViewById(R.id.seekBar);

        applyPlayerThemeColors();
        if (btnStartOver != null) btnStartOver.bringToFront();
        if (videoStageContainer != null) {
            videoStageContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                    if (activeEngine == ENGINE_EXO) {
                        resizeExoTextureView();
                        applyVideoTransform();
                    }
                    if (subtitleOverlay != null) {
                        boolean pipNow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
                        subtitleOverlay.setDisplayScaleContext(pipNow, r - l, b - t);
                    }
                    updatePipParams();
                }
            });
        }
        if (subtitleOverlay != null) {
            subtitleOverlay.attachPrefs(prefs, new SubtitleOverlayView.Listener() {
                @Override public void onSubtitleSizePinched(int newSizeSp) {
                    showHud("Subtitle Size: " + newSizeSp + "sp");
                }
                @Override public void onSubtitlePositionChanged(float xNorm, float yNorm) {}
                @Override public void onSubtitleTapped() {
                    handleSingleTapSurface();
                }
            });
        }
        if (bottomControls != null) {
            bottomControls.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (hudControlsShowing && controlsOverlay != null && controlsOverlay.getVisibility() == View.VISIBLE
                        && ((b - t) != (ob - ot) || t != ot)) {
                    updateSubtitleHudClearance(false);
                    updateStartOverPosition(false);
                }
            });
        }
        if (seekBar != null) {
            seekBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (hudControlsShowing && controlsOverlay != null && controlsOverlay.getVisibility() == View.VISIBLE
                        && ((b - t) != (ob - ot) || t != ot)) {
                    updateSubtitleHudClearance(false);
                }
                if (exoPlayer != null && (r - l) != (or - ol)) {
                    updateExoScrubbingTolerance(r - l);
                }
            });
        }

        tvFastBadge.setTextColor(prefs.getAccentColor());
        if (tvAbBadge != null) tvAbBadge.setVisibility(View.GONE);

        applyTransparentPlayerSystemBars();

        View rootView = controlsOverlay.getParent() instanceof View ? (View) controlsOverlay.getParent() : controlsOverlay;
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets sys = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            lastTopInset = sys.top;
            lastBottomInset = sys.bottom;
            lastLeftInset = sys.left;
            lastRightInset = sys.right;

            int lPad = sys.left > 0 ? sys.left + UiHelper.dp(this, 6) : UiHelper.dp(this, 14);
            int rPad = sys.right > 0 ? sys.right + UiHelper.dp(this, 4) : UiHelper.dp(this, 14);
            if (topArea != null) {
                topArea.setPadding(lPad, Math.max(UiHelper.dp(this, 10), sys.top + UiHelper.dp(this, 4)), rPad, UiHelper.dp(this, 4));
            }
            int lockMarginStart = lPad;
            int lockMarginBottom = sys.bottom + UiHelper.dp(this, 4);
            if (bottomControls != null) {
                int bPad = lockMarginBottom + getResources().getDimensionPixelSize(R.dimen.player_bottom_controls_padding_bottom);
                bottomControls.setPadding(lPad, 0, rPad, bPad);
            }
            if (btnUnlock != null && btnUnlock.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams ulp = (RelativeLayout.LayoutParams) btnUnlock.getLayoutParams();
                ulp.setMarginStart(lockMarginStart);
                ulp.bottomMargin = Math.max(UiHelper.dp(this, 14), lockMarginBottom + UiHelper.dp(this, 8));
                btnUnlock.setLayoutParams(ulp);
            }
            if (btnStartOver != null && btnStartOver.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams slp = (RelativeLayout.LayoutParams) btnStartOver.getLayoutParams();
                slp.setMarginStart(lPad);
                slp.bottomMargin = sys.bottom + UiHelper.dp(this, 18);
                btnStartOver.setLayoutParams(slp);
            }
            updateTopHudPosition();
            applyOrientationHudLayout();
            applyResponsivePlayerPanelLayout();
            updateSubtitleHudClearance(false);
            return insets;
        });
        hideControlsImmediately();

        boolean reattachIntent = getIntent() != null && getIntent().getBooleanExtra("reattach_bg_session", false);
        if (getIntent() != null) getIntent().removeExtra("reattach_bg_session");
        handleLaunchIntent(getIntent());
        setupButtons();
        registerNoisyReceiver();
        registerPipControlReceiver();
        setupGestures();

        NexaPlaybackEngineHolder.get().attachedCallbacks = holderCallbacks;

        if (tryAttachExistingBackgroundSession(reattachIntent)) {
            updateBgPlayTint();
            applyControlCustomizations();
            applyOrientationHudLayout();
            applyResponsivePlayerPanelLayout();
            if (isBgPlay) ensureBgNotificationPermissionIfNeeded();
            if (isLocked) {
                hideControlsImmediately();
                hideStartOverPill(false);
                showUnlockBtnTemporarily();
            }
            return;
        }

        NexaPlaybackEngineHolder.get().stopAndReleaseAll(this);
        createExoEngine();
        setupMediaSession();
        updateBgPlayTint();
        applyControlCustomizations();
        applyOrientationHudLayout();
        applyResponsivePlayerPanelLayout();
        if (isBgPlay) ensureBgNotificationPermissionIfNeeded();

        if (isLocked) {
            hideControlsImmediately();
            hideStartOverPill(false);
            showUnlockBtnTemporarily();
        }

        playCurrentIndex();
    }

    // --- EXOPLAYER PRIMARY ENGINE ---

    private void createExoEngine() {
        if (exoPlayer != null) return;
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER);
        exoTrackSelector = new DefaultTrackSelector(this);
        applyExoPreferredLanguages();

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(1500, 15000, 50, 150)
                .build();

        exoPlayer = new ExoPlayer.Builder(this, renderersFactory)
                .setTrackSelector(exoTrackSelector)
                .setLoadControl(loadControl)
                .build();

        exoPlayer.setAudioAttributes(buildExoAudioAttributes(), prefs.isAudioFocus());
        exoPlayer.setHandleAudioBecomingNoisy(prefs.isPauseOnNoisy());
        exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC);
        attachActiveExoOutputSurface();
        attachExoListener();
        syncStateToEngineHolder();
    }

    @Nullable
    private View getActiveExoOutputView() {
        boolean useSurface = PlayerTransformHelper.shouldUseExoSurfaceView(videoRotationDeg, isMirrored);
        if (useSurface && exoSurfaceView != null) return exoSurfaceView;
        return exoTextureView;
    }

    private void attachActiveExoOutputSurface() {
        if (exoPlayer == null) return;
        boolean useSurface = PlayerTransformHelper.shouldUseExoSurfaceView(videoRotationDeg, isMirrored);
        if (useSurface && exoSurfaceView != null) {
            if (exoTextureAttached && exoTextureView != null) {
                try { exoPlayer.clearVideoTextureView(exoTextureView); } catch (Exception ignored) {}
                exoTextureAttached = false;
            }
            if (exoTextureView != null) exoTextureView.setVisibility(View.GONE);
            exoSurfaceView.setVisibility(videoDisplayEnabled ? View.VISIBLE : View.INVISIBLE);
            if (!exoSurfaceAttached) {
                exoPlayer.setVideoSurfaceView(exoSurfaceView);
                exoSurfaceAttached = true;
            }
        } else if (exoTextureView != null) {
            if (exoSurfaceAttached && exoSurfaceView != null) {
                try { exoPlayer.clearVideoSurfaceView(exoSurfaceView); } catch (Exception ignored) {}
                exoSurfaceAttached = false;
            }
            if (exoSurfaceView != null) exoSurfaceView.setVisibility(View.GONE);
            exoTextureView.setVisibility(videoDisplayEnabled ? View.VISIBLE : View.INVISIBLE);
            if (!exoTextureAttached) {
                exoPlayer.setVideoTextureView(exoTextureView);
                exoTextureAttached = true;
            }
        }
    }

    private void clearExoOutputSurfaces() {
        if (exoPlayer != null) {
            if (exoSurfaceAttached && exoSurfaceView != null) {
                try { exoPlayer.clearVideoSurfaceView(exoSurfaceView); } catch (Exception ignored) {}
            }
            if (exoTextureAttached && exoTextureView != null) {
                try { exoPlayer.clearVideoTextureView(exoTextureView); } catch (Exception ignored) {}
            }
        }
        exoSurfaceAttached = false;
        exoTextureAttached = false;
    }

    private void attachExoListener() {
        if (exoPlayer == null) return;
        if (exoPlayerListener != null) {
            try { exoPlayer.removeListener(exoPlayerListener); } catch (Exception ignored) {}
        }
        exoPlayerListener = new Player.Listener() {
            @Override public void onPlaybackStateChanged(int playbackState) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                if (playbackState == Player.STATE_READY) {
                    long len = exoPlayer.getDuration();
                    if (len > 0 && len != C.TIME_UNSET && len != totalLen) {
                        totalLen = len;
                        seekBar.setMax((int) len);
                    }
                    if (!pendingResumeApplied && pendingResumeMs > 0L) {
                        pendingResumeApplied = true;
                        resumeSeekPending = false;
                        long curP = Math.max(0L, exoPlayer.getCurrentPosition());
                        if (Math.abs(curP - pendingResumeMs) > 2500L && (len <= 0 || pendingResumeMs < len - 1000L)) {
                            exoPlayer.seekTo(pendingResumeMs);
                        }
                    } else {
                        pendingResumeApplied = true;
                        resumeSeekPending = false;
                    }
                    syncExoAudioEffects();
                    syncStateToEngineHolder();
                    updatePipParams();
                } else if (playbackState == Player.STATE_ENDED) {
                    if (!exoMediaEnded) {
                        exoMediaEnded = true;
                        handlePlaybackEnded();
                    }
                }
            }

            @Override public void onIsPlayingChanged(boolean isPlaying) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                if (isPlaying) {
                    isEnded = false;
                    exoMediaEnded = false;
                    isPausedByUser = false;
                    if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_pause);
                    updateMediaSessionState(PlaybackState.STATE_PLAYING);
                    handler.removeCallbacks(progressTickRun);
                    handler.post(progressTickRun);
                } else {
                    handler.removeCallbacks(progressTickRun);
                    if (exoPlayer.getPlaybackState() != Player.STATE_BUFFERING) {
                        if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_play);
                        updateMediaSessionState(PlaybackState.STATE_PAUSED);
                    }
                }
                syncStateToEngineHolder();
                if (NexaPlaybackEngineHolder.get().bgServiceActive) {
                    NexaPlaybackService.updateIfRunning(PlayerActivity.this);
                }
                updatePipParams();
            }

            @Override public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                if (videoSize.width > 0 && videoSize.height > 0) {
                    exoVideoWidth = videoSize.width;
                    exoVideoHeight = videoSize.height;
                    exoPixelRatio = videoSize.pixelWidthHeightRatio > 0f ? videoSize.pixelWidthHeightRatio : 1.0f;
                    updateItemDimensionsFromEngine(videoSize.width, videoSize.height);
                    resizeExoTextureView();
                    applyVideoTransform();
                    syncStateToEngineHolder();
                    updatePipParams();
                }
            }

            @Override public void onRenderedFirstFrame() {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                voutReceived = true;
                handler.removeCallbacks(hwFallbackWatchdogRun);
                if (pendingPausedFrameRefresh) {
                    pendingPausedFrameRefresh = false;
                    exoPlayer.pause();
                    isPausedByUser = true;
                    if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_play);
                    updateMediaSessionState(PlaybackState.STATE_PAUSED);
                }
            }

            @Override public void onCues(@NonNull CueGroup cueGroup) {
                if (activeEngine != ENGINE_EXO || usingExternalSubtitle || subtitleOverlay == null) return;
                if ((subDelayMs != 0L || subSpeedPercent != 100)
                        && activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap) {
                    return;
                }
                StringBuilder sb = new StringBuilder();
                for (Cue c : cueGroup.cues) {
                    if (c.text != null && c.text.length() > 0) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(c.text);
                    }
                }
                subtitleOverlay.setSubtitleText(sb.toString());
            }

            @Override public void onTracksChanged(@NonNull Tracks tracks) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                applySavedOrPreferredExoTracks(tracks);
                if (!usingExternalSubtitle && (subDelayMs != 0L || subSpeedPercent != 100)) {
                    syncActiveExoEmbeddedOverlay(tracks);
                }
                if (!isCurrentMediaAudioOnly()) {
                    boolean hasVideoGroup = false;
                    boolean hasSupportedVideoTrack = false;
                    for (Tracks.Group grp : tracks.getGroups()) {
                        if (grp.getType() == C.TRACK_TYPE_VIDEO) {
                            hasVideoGroup = true;
                            if (grp.isSupported()) {
                                hasSupportedVideoTrack = true;
                                break;
                            }
                        }
                    }
                    if (hasVideoGroup && !hasSupportedVideoTrack) {
                        triggerNextDecoderFallback("exo_unsupported_video");
                        return;
                    }
                }
                String savedAud = activeKeyPath != null ? prefs.getSavedAudioTrackSpec(activeKeyPath) : null;
                boolean userDisabledAudio = "DISABLE".equals(savedAud);
                if (!userDisabledAudio) {
                    boolean hasAudioGroup = false;
                    boolean hasSupportedAudioTrack = false;
                    for (Tracks.Group grp : tracks.getGroups()) {
                        if (grp.getType() == C.TRACK_TYPE_AUDIO) {
                            hasAudioGroup = true;
                            if (grp.isSupported()) {
                                hasSupportedAudioTrack = true;
                                break;
                            }
                        }
                    }
                    if ((hasAudioGroup && !hasSupportedAudioTrack)
                            || (!hasAudioGroup && currentProbe != null && currentProbe.hasAudio && !tracks.getGroups().isEmpty())) {
                        if (triggerNextDecoderFallback("exo_unsupported_audio")) {
                            return;
                        }
                    }
                }
            }

            @Override public void onAudioSessionIdChanged(int audioSessionId) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                syncExoAudioEffects();
            }

            @Override public void onPlayerError(@NonNull PlaybackException error) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                if (!triggerNextDecoderFallback("exo_error")) {
                    Toast.makeText(PlayerActivity.this, "Playback error — format not supported", Toast.LENGTH_SHORT).show();
                }
            }
        };
        exoPlayer.addListener(exoPlayerListener);
        if (exoAnalyticsListener != null) {
            try { exoPlayer.removeAnalyticsListener(exoAnalyticsListener); } catch (Exception ignored) {}
        }
        exoAnalyticsListener = new AnalyticsListener() {
            @Override public void onAudioCodecError(@NonNull EventTime eventTime, @NonNull Exception audioCodecError) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                handler.post(() -> {
                    if (activeEngine == ENGINE_EXO && !isFinishing() && !isDestroyed()) {
                        triggerNextDecoderFallback("exo_audio_codec_error");
                    }
                });
            }

            @Override public void onAudioSinkError(@NonNull EventTime eventTime, @NonNull Exception audioSinkError) {
                if (activeEngine != ENGINE_EXO || isFinishing() || isDestroyed()) return;
                handler.post(() -> {
                    if (activeEngine == ENGINE_EXO && !isFinishing() && !isDestroyed()) {
                        triggerNextDecoderFallback("exo_audio_sink_error");
                    }
                });
            }
        };
        exoPlayer.addAnalyticsListener(exoAnalyticsListener);
    }

    private void applyExoPreferredLanguages() {
        if (exoTrackSelector == null || prefs == null) return;
        DefaultTrackSelector.Parameters.Builder pb = exoTrackSelector.buildUponParameters();
        pb.clearOverridesOfType(C.TRACK_TYPE_AUDIO);
        pb.clearOverridesOfType(C.TRACK_TYPE_TEXT);

        String savedAud = activeKeyPath != null ? prefs.getSavedAudioTrackSpec(activeKeyPath) : null;
        if ("DISABLE".equals(savedAud)) {
            pb.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true);
        } else {
            pb.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false);
            if (savedAud == null || savedAud.isEmpty()) {
                String alang = prefs.getPreferredAudioLang().trim();
                if (!alang.isEmpty()) pb.setPreferredAudioLanguage(alang);
                else pb.setPreferredAudioLanguages();
            }
        }

        String savedSub = activeKeyPath != null ? prefs.getSavedSubTrackSpec(activeKeyPath) : null;
        if (usingExternalSubtitle || "DISABLE".equals(savedSub)) {
            pb.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
        } else {
            pb.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
            if (savedSub == null || savedSub.isEmpty()) {
                String slang = prefs.getPreferredSubLang().trim();
                if (!slang.isEmpty()) pb.setPreferredTextLanguage(slang);
                else pb.setPreferredTextLanguages();
            }
        }
        exoTrackSelector.setParameters(pb);
    }

    private void applySavedOrPreferredExoTracks(@NonNull Tracks tracks) {
        if (savedExoTracksApplied || exoTrackSelector == null || prefs == null) return;
        savedExoTracksApplied = true;
        String savedAud = activeKeyPath != null ? prefs.getSavedAudioTrackSpec(activeKeyPath) : null;
        String savedSub = activeKeyPath != null ? prefs.getSavedSubTrackSpec(activeKeyPath) : null;
        if ((savedAud == null || "DISABLE".equals(savedAud))
                && (usingExternalSubtitle || savedSub == null || "DISABLE".equals(savedSub) || savedSub.startsWith("EXT_"))) {
            return;
        }
        DefaultTrackSelector.Parameters.Builder pb = exoTrackSelector.buildUponParameters();
        boolean changed = false;
        if (savedAud != null && !"DISABLE".equals(savedAud)) {
            TrackSelectionOverride ov = findMatchingExoTrackOverride(tracks, C.TRACK_TYPE_AUDIO, savedAud);
            if (ov != null) {
                pb.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false);
                pb.setOverrideForType(ov);
                changed = true;
            }
        }
        if (!usingExternalSubtitle && savedSub != null && !"DISABLE".equals(savedSub) && !savedSub.startsWith("EXT_")) {
            TrackSelectionOverride ov = findMatchingExoTrackOverride(tracks, C.TRACK_TYPE_TEXT, savedSub);
            if (ov != null) {
                pb.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
                pb.setOverrideForType(ov);
                changed = true;
            }
        }
        if (changed) exoTrackSelector.setParameters(pb);
    }

    @Nullable
    private static TrackSelectionOverride findMatchingExoTrackOverride(@NonNull Tracks tracks, int trackType, @NonNull String spec) {
        String[] parts = spec.split("\\|", -1);
        com.google.common.collect.ImmutableList<Tracks.Group> groups = tracks.getGroups();
        if (spec.startsWith("EXO|") && parts.length >= 6) {
            String wantLang = parts[1];
            String wantLabel = parts[2];
            String wantFmtId = parts[3];
            String wantDisplay = parts[5];
            for (int g = 0; g < groups.size(); g++) {
                Tracks.Group grp = groups.get(g);
                if (grp.getType() != trackType) continue;
                for (int t = 0; t < grp.length; t++) {
                    Format f = grp.getTrackFormat(t);
                    String lang = f.language != null ? f.language.trim() : "";
                    String lbl = f.label != null ? f.label.trim() : "";
                    String fid = f.id != null ? f.id.trim() : "";
                    if (!wantFmtId.isEmpty() && wantFmtId.equals(fid)) {
                        return new TrackSelectionOverride(grp.getMediaTrackGroup(), t);
                    }
                    if (!wantLabel.isEmpty() && wantLabel.equals(lbl) && (wantLang.isEmpty() || wantLang.equalsIgnoreCase(lang))) {
                        return new TrackSelectionOverride(grp.getMediaTrackGroup(), t);
                    }
                    if (!wantLang.isEmpty() && wantLang.equalsIgnoreCase(lang) && wantLabel.equals(lbl)) {
                        return new TrackSelectionOverride(grp.getMediaTrackGroup(), t);
                    }
                }
            }
            if (!wantDisplay.isEmpty()) {
                for (int g = 0; g < groups.size(); g++) {
                    Tracks.Group grp = groups.get(g);
                    if (grp.getType() != trackType) continue;
                    for (int t = 0; t < grp.length; t++) {
                        Format f = grp.getTrackFormat(t);
                        String lang = f.language != null ? f.language.trim() : "";
                        if (!lang.isEmpty() && wantDisplay.toLowerCase(Locale.US).contains(lang.toLowerCase(Locale.US))) {
                            return new TrackSelectionOverride(grp.getMediaTrackGroup(), t);
                        }
                    }
                }
            }
        } else if (spec.startsWith("VLC|") && parts.length >= 3) {
            String wantName = parts[2].toLowerCase(Locale.US);
            for (int g = 0; g < groups.size(); g++) {
                Tracks.Group grp = groups.get(g);
                if (grp.getType() != trackType) continue;
                for (int t = 0; t < grp.length; t++) {
                    Format f = grp.getTrackFormat(t);
                    String lang = f.language != null ? f.language.trim().toLowerCase(Locale.US) : "";
                    String lbl = f.label != null ? f.label.trim().toLowerCase(Locale.US) : "";
                    if ((!lbl.isEmpty() && wantName.contains(lbl)) || (!lang.isEmpty() && wantName.contains(lang))) {
                        return new TrackSelectionOverride(grp.getMediaTrackGroup(), t);
                    }
                }
            }
        }
        return null;
    }

    private void updateExoScrubbingTolerance(int widthPx) {
        if (exoPlayer == null || widthPx <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        if (density <= 0f) return;
        double tolPx = SCRUBBING_TOLERANCE_DP * density;
        double frac = Math.min(1.0, Math.max(0.0, tolPx / widthPx));
        try {
            exoPlayer.setScrubbingModeParameters(
                    exoPlayer.getScrubbingModeParameters()
                            .buildUpon()
                            .setFractionalSeekTolerance(frac, frac)
                            .build());
        } catch (Exception ignored) {}
    }

    private void setExoScrubbingActive(boolean enabled) {
        if (exoPlayer == null || activeEngine != ENGINE_EXO) return;
        if (exoScrubbingEnabled == enabled) return;
        exoScrubbingEnabled = enabled;
        try {
            if (enabled) {
                int w = seekBar != null && seekBar.getWidth() > 0 ? seekBar.getWidth()
                        : (videoStageContainer != null ? videoStageContainer.getWidth() : 0);
                updateExoScrubbingTolerance(w);
            }
            exoPlayer.setScrubbingModeEnabled(enabled);
        } catch (Exception ignored) {}
    }

    private void syncExoAudioEffects() {
        if (exoPlayer == null || activeEngine != ENGINE_EXO) return;
        exoPlayer.setVolume((isMuted || pendingPausedFrameRefresh) ? 0f : 1.0f);
        int sid = exoPlayer.getAudioSessionId();
        if (sid > 0) {
            audioFxHelper.applyBoost(sid, volumeBoost, isMuted || pendingPausedFrameRefresh);
            applySavedOrBoostedEqExo(sid);
        }
    }

    private void applySavedOrBoostedEqExo(int sid) {
        if (sid <= 0 || prefs == null) return;
        int preset = prefs.getEqPresetIndex();
        eqPresetIndex = preset;
        if (preset == 0) {
            audioFxHelper.applyEqualizer(sid, 0, 12f, null);
            return;
        }
        int bandCount = Math.max(10, MediaPlayer.Equalizer.getBandCount());
        float[] amps = new float[bandCount];
        float pre = 12f;
        if (preset > 0 && preset <= MediaPlayer.Equalizer.getPresetCount()) {
            MediaPlayer.Equalizer peq = MediaPlayer.Equalizer.createFromPreset(preset - 1);
            pre = peq.getPreAmp();
            for (int i = 0; i < bandCount; i++) amps[i] = peq.getAmp(i);
        } else {
            amps = prefs.getEqBandAmps(bandCount);
            pre = prefs.getEqPreAmp();
        }
        audioFxHelper.applyEqualizer(sid, preset, pre, amps);
    }

    private void switchToEngine(int targetEngine) {
        if (activeEngine == targetEngine) return;
        activeEngine = targetEngine;
        handler.removeCallbacks(progressTickRun);
        handler.removeCallbacks(vlcSubtitleTickRun);
        handler.removeCallbacks(hwFallbackWatchdogRun);
        handler.removeCallbacks(audioFallbackWatchdogRun);
        if (targetEngine == ENGINE_EXO) {
            cancelEmbeddedSubtitleExtraction(true);
            if (mMediaPlayer != null) {
                try { mMediaPlayer.setVolume(0); mMediaPlayer.stop(); } catch (Exception ignored) {}
            }
            if (mVideoLayout != null) mVideoLayout.setVisibility(View.GONE);
            createExoEngine();
            attachActiveExoOutputSurface();
        } else {
            if (exoPlayer != null) {
                setExoScrubbingActive(false);
                try { exoPlayer.stop(); } catch (Exception ignored) {}
            }
            clearExoOutputSurfaces();
            audioFxHelper.release();
            if (exoSurfaceView != null) exoSurfaceView.setVisibility(View.GONE);
            if (exoTextureView != null) exoTextureView.setVisibility(View.GONE);
            if (mVideoLayout != null) {
                mVideoLayout.setVisibility(videoDisplayEnabled ? View.VISIBLE : View.INVISIBLE);
            }
            ensureVlcEngineCreated();
        }
    }

    private boolean shouldUseExoEngine(String playPath, int resolvedDecoder) {
        if (resolvedDecoder == MediaProbeHelper.DECODER_SW || resolvedDecoder == MediaProbeHelper.DECODER_HW_PLUS) {
            return false;
        }
        if (prefs.hasActiveVideoFilters() || prefs.isStereoMono() || prefs.isSwAudioDecoder() || audioDelayMs != 0L) {
            return false;
        }
        String checkTarget = playPath;
        if (playPath != null && playPath.startsWith(VaultCipherDataSource.SCHEME + "://")) {
            VideoItem cur = getCurrentItem();
            if (cur != null && cur.title != null && !cur.title.isEmpty()) checkTarget = cur.title;
        }
        String low = checkTarget != null ? checkTarget.toLowerCase(Locale.US) : "";
        if (low.endsWith(".avi") || low.endsWith(".flv") || low.endsWith(".wmv") || low.endsWith(".rmvb")
                || low.endsWith(".vob") || low.endsWith(".mpg") || low.endsWith(".mpeg") || low.endsWith(".asf")
                || low.endsWith(".m2ts") || low.endsWith(".ts") || low.endsWith(".divx")) {
            return false;
        }
        return true;
    }

    // --- LIBVLC FALLBACK ENGINE ---

    private ArrayList<String> buildLibVlcOptions() {
        ArrayList<String> opts = new ArrayList<>();
        int aout = prefs.getAudioOutputMode();
        if (aout == 1) opts.add("--aout=opensles");
        else opts.add("--aout=android_audiotrack");
        opts.add("--file-caching=500");
        opts.add("--network-caching=800");
        opts.add("--input-fast-seek");
        opts.add("--no-stats");
        opts.add("--no-video-title-show");
        opts.add("--subsdec-encoding=" + prefs.getSubEncoding());
        if (prefs.isStereoMono()) opts.add("--stereo-mode=4");
        if (prefs.isSwAudioDecoder()) opts.add("--no-spdif");

        opts.add("--freetype-fontsize=" + prefs.getSubSize());
        opts.add("--freetype-color=" + prefs.getSubColor());
        opts.add("--freetype-background-color=0");
        opts.add("--freetype-background-opacity=" + prefs.getSubBgOpacity());
        opts.add("--freetype-outline-thickness=" + prefs.getSubOutlineThickness());
        opts.add("--freetype-shadow-opacity=" + (prefs.isSubShadowEnabled() ? 160 : 0));
        if (prefs.isSubBold()) opts.add("--freetype-bold");
        opts.add("--sub-margin=" + prefs.getSubBottomMargin());

        String alang = prefs.getPreferredAudioLang().trim();
        if (!alang.isEmpty()) opts.add("--audio-language=" + alang);
        String slang = prefs.getPreferredSubLang().trim();
        if (!slang.isEmpty()) opts.add("--sub-language=" + slang);

        boolean hasColor = Math.abs(prefs.getVideoBrightness() - 1.0f) > 0.02f
                || Math.abs(prefs.getVideoContrast() - 1.0f) > 0.02f
                || Math.abs(prefs.getVideoSaturation() - 1.0f) > 0.02f
                || Math.abs(prefs.getVideoHue()) > 1.0f
                || Math.abs(prefs.getVideoGamma() - 1.0f) > 0.02f;
        if (hasColor) {
            opts.add("--video-filter=adjust");
            opts.add("--brightness=" + String.format(Locale.US, "%.2f", prefs.getVideoBrightness()));
            opts.add("--contrast=" + String.format(Locale.US, "%.2f", prefs.getVideoContrast()));
            opts.add("--saturation=" + String.format(Locale.US, "%.2f", prefs.getVideoSaturation()));
            opts.add("--hue=" + String.format(Locale.US, "%.0f", prefs.getVideoHue()));
            opts.add("--gamma=" + String.format(Locale.US, "%.2f", prefs.getVideoGamma()));
        }
        int deint = prefs.getDeinterlaceMode();
        if (deint == 1) opts.add("--deinterlace=-1");
        else if (deint == 2) opts.add("--deinterlace=1");
        return opts;
    }

    private boolean ensureVlcEngineCreated() {
        if (mLibVLC != null && mMediaPlayer != null) return true;
        try {
            mLibVLC = new LibVLC(this, buildLibVlcOptions());
            mMediaPlayer = new MediaPlayer(mLibVLC);
            mMediaPlayer.getVLCVout().addCallback(vlcVoutCallback);
            mMediaPlayer.attachViews(mVideoLayout, null, true, true);
            if (mVideoLayout != null) {
                if (vlcLayoutChangeListener != null) {
                    mVideoLayout.removeOnLayoutChangeListener(vlcLayoutChangeListener);
                }
                vlcLayoutChangeListener = (v, l, t, r, b, ol, ot, or, ob) -> {
                    if (activeEngine != ENGINE_VLC) return;
                    int newW = r - l, newH = b - t;
                    if (newW != (or - ol) || newH != (ob - ot)) {
                        if (mMediaPlayer != null && surfacesCreated) {
                            if (newW > 0 && newH > 0) mMediaPlayer.getVLCVout().setWindowSize(newW, newH);
                            mMediaPlayer.updateVideoSurfaces();
                            if (ratioMode == 7 && newW > 0 && newH > 0) {
                                mMediaPlayer.setAspectRatio(newW + ":" + newH);
                            }
                            applyVideoTransform();
                        }
                        if (pendingPlayStartRun != null) {
                            pendingPlayStartRun.run();
                        } else if (hasStartedPlayback && leftToBackground && surfacesCreated && newW > 0 && newH > 0) {
                            handleVlcSurfacesRestoredFromBackground();
                        }
                    }
                };
                mVideoLayout.addOnLayoutChangeListener(vlcLayoutChangeListener);
            }
            return true;
        } catch (Throwable t) {
            Toast.makeText(this, "Fallback player error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void rebuildActiveEngineAndResume(String hudNotice) {
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentList.isEmpty()) return;
        VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        long savedPos = getCurrentPositionMs();
        RestoreContext ctx = captureCurrentRestoreContext(savedPos, !isPausedByUser, -1);

        if (activeEngine == ENGINE_VLC || prefs.hasActiveVideoFilters() || prefs.isStereoMono() || prefs.isSwAudioDecoder() || audioDelayMs != 0L) {
            if (mMediaPlayer != null) {
                try {
                    mMediaPlayer.setVolume(0);
                    mMediaPlayer.stop();
                    mMediaPlayer.getVLCVout().removeCallback(vlcVoutCallback);
                    if (mMediaPlayer.getVLCVout().areViewsAttached()) mMediaPlayer.detachViews();
                    mMediaPlayer.release();
                } catch (Exception ignored) {}
                mMediaPlayer = null;
            }
            if (mCurrentMedia != null) {
                try { mCurrentMedia.release(); } catch (Exception ignored) {}
                mCurrentMedia = null;
            }
            if (mLibVLC != null) {
                try { mLibVLC.release(); } catch (Exception ignored) {}
                mLibVLC = null;
            }
            surfacesCreated = false;
        }

        String p = resolvePlayPath(cur);
        String keyP = resolveKeyPath(cur);
        Boolean dp = applyResolvedOrientation(cur);
        startMediaInternal(p, keyP, cur, currentProbe, ++playbackSeq, dp, null, lastPreloadedSubs, ctx);
        if (hudNotice != null && !hudNotice.isEmpty()) showHud(hudNotice);
    }

    // --- MEDIA SESSION & RECEIVERS ---

    private void setupMediaSession() {
        try {
            mediaSession = new MediaSession(this, "ZynkPlayerSession");
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { resumePlayback(); }
                @Override public void onPause() { pausePlayback(); }
                @Override public void onSkipToNext() { switchNextVideo(); }
                @Override public void onSkipToPrevious() { switchPrevVideo(); }
                @Override public void onFastForward() { stepSeekBy(prefs.getSeekSec() * 1000L); }
                @Override public void onRewind() { stepSeekBy(-prefs.getSeekSec() * 1000L); }
                @Override public void onSeekTo(long pos) { seekToPosition(pos); }
            });
            mediaSession.setActive(true);
            NexaPlaybackEngineHolder.get().mediaSession = mediaSession;
        } catch (Exception ignored) {}
    }

    private void updateMediaSessionState(int state) {
        if (mediaSession == null) return;
        try {
            long pos = getCurrentPositionMs();
            PlaybackState ps = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_SEEK_TO)
                    .setState(state, pos, currentSpeed)
                    .build();
            mediaSession.setPlaybackState(ps);
        } catch (Exception ignored) {}
    }

    private void updateMediaSessionMetadata(VideoItem item) {
        if (mediaSession == null || item == null) return;
        try {
            MediaMetadata md = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, item.title != null ? item.title : "Media")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, item.folderName != null ? item.folderName : "Zynk Player")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(totalLen, item.duration))
                    .build();
            mediaSession.setMetadata(md);
        } catch (Exception ignored) {}
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        try {
            IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(noisyReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(noisyReceiver, f);
            }
            noisyReceiverRegistered = true;
        } catch (Exception ignored) {}
    }

    private void registerPipControlReceiver() {
        if (pipReceiverRegistered) return;
        try {
            IntentFilter f = new IntentFilter(ACTION_PIP_CONTROL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(pipControlReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(pipControlReceiver, f);
            }
            pipReceiverRegistered = true;
        } catch (Exception ignored) {}
    }

    // --- LAUNCH & ORIENTATION ---

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        boolean reattachIntent = intent != null && intent.getBooleanExtra("reattach_bg_session", false);
        if (intent != null) intent.removeExtra("reattach_bg_session");
        handleLaunchIntent(intent);
        if (tryAttachExistingBackgroundSession(reattachIntent)) {
            updateBgPlayTint();
            applyControlCustomizations();
            applyOrientationHudLayout();
            applyResponsivePlayerPanelLayout();
            return;
        }
        playCurrentIndex();
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        launchedFromResume = intent.getBooleanExtra("from_resume", false);
        Uri data = intent.getData();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && data != null) {
            VideoItem ext = new VideoItem();
            ext.title = resolveDisplayName(data);
            if ("file".equalsIgnoreCase(data.getScheme()) && data.getPath() != null) {
                ext.path = data.getPath();
            } else {
                ext.path = data.toString();
            }
            PlaylistHolder.currentList = new ArrayList<>();
            PlaylistHolder.currentList.add(ext);
            PlaylistHolder.currentIndex = 0;
        } else if (PlaylistHolder.currentList.isEmpty() && intent.hasExtra("fallback_path")) {
            VideoItem fb = new VideoItem();
            fb.path = intent.getStringExtra("fallback_path");
            fb.title = intent.getStringExtra("fallback_title");
            PlaylistHolder.currentList.add(fb);
            PlaylistHolder.currentIndex = 0;
        }
    }

    private String resolveDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {}
        String last = uri.getLastPathSegment();
        return last != null && !last.isEmpty() ? last : "Media";
    }

    private File copyUriToCache(Uri uri, String fileName) {
        File out = new File(getCacheDir(), fileName.replaceAll("[^a-zA-Z0-9._-]", "_"));
        try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) return null;
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
            return out;
        } catch (Exception e) {
            out.delete();
            return null;
        }
    }

    private void applyPlayerThemeColors() {
        if (prefs == null) return;
        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        if (btnPlayPause != null) {
            btnPlayPause.setBackground(NexaTheme.roundedStrokeShape(
                    accent, 0x33FFFFFF, UiHelper.dp(this, 1), UiHelper.dp(this, 14)));
            btnPlayPause.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        }
        if (btnUnlock != null) {
            btnUnlock.setBackground(NexaTheme.ovalShape(accent));
            btnUnlock.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        }
        if (tvFastBadge != null) tvFastBadge.setTextColor(accent);
        if (tvAbBadge != null) tvAbBadge.setTextColor(accent);
        if (ivStartOverRefresh != null) ivStartOverRefresh.setImageTintList(ColorStateList.valueOf(accent));
        if (seekBar != null) {
            android.graphics.drawable.GradientDrawable trackBg = NexaTheme.roundedShape(0x40FFFFFF, UiHelper.dp(this, 3));
            android.graphics.drawable.GradientDrawable progFill = NexaTheme.roundedShape(accent, UiHelper.dp(this, 3));
            android.graphics.drawable.ClipDrawable clipProg = new android.graphics.drawable.ClipDrawable(
                    progFill, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
            android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{trackBg, clipProg});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            seekBar.setProgressDrawable(layers);
            int thumbSizePx = UiHelper.dp(this, 16);
            int sidePadPx = UiHelper.dp(this, 11);
            seekBar.setPadding(sidePadPx, 0, sidePadPx, 0);
            seekBar.setThumb(NexaTheme.ovalStrokeShape(accent, 0xFFF8F8F8, UiHelper.dp(this, 2.5f), thumbSizePx));
            seekBar.setThumbOffset(thumbSizePx / 2);
        }
        updateDecoderBadgeUi();
        updateSpeedBadgeUi();
        updateBgPlayTint();
        syncMuteUiOnly();
    }

    private void updateDecoderBadgeUi() {
        if (tvDecoderBadge == null || prefs == null) return;
        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        String[] decNames = {"Auto", "HW", "HW+", "SW"};
        int d = getActiveDecoderMode();
        String lbl = (d >= 0 && d < decNames.length) ? decNames[d] : "HW";
        tvDecoderBadge.setText(lbl);
        tvDecoderBadge.setTextColor(accent);
        tvDecoderBadge.setBackground(NexaTheme.roundedShape(accentSoft, UiHelper.dp(this, 4)));
    }

    private void updateSpeedBadgeUi() {
        if (tvSpeedLabel == null || prefs == null) return;
        tvSpeedLabel.setTextColor(prefs.getAccentColor());
        String s = Math.abs(currentSpeed - Math.round(currentSpeed)) < 0.02f
                ? (Math.round(currentSpeed) + "x")
                : (String.format(Locale.US, "%.2fx", currentSpeed).replaceAll("0+x$", "x"));
        tvSpeedLabel.setText(s);
        tvSpeedLabel.setVisibility(View.GONE);
    }

    private void updateTitleUi(@Nullable String title) {
        String safe = (title != null && !title.isEmpty()) ? title : "Media";
        if (tvPlayerTitle != null) tvPlayerTitle.setText(safe);
    }

    private void updateBgPlayTint() {
        int accent = prefs != null ? prefs.getAccentColor() : NexaTheme.accent(PrefsManager.ACCENT_ORANGE);
        int color = isBgPlay ? accent : 0xE6F8F8F8;
        if (btnFloatBgPlay != null) {
            btnFloatBgPlay.setImageTintList(ColorStateList.valueOf(color));
        }
    }

    private void syncMuteUiOnly() {
        int accent = prefs != null ? prefs.getAccentColor() : NexaTheme.accent(PrefsManager.ACCENT_ORANGE);
        int res = isMuted ? R.drawable.ic_mute : R.drawable.ic_volume;
        int tint = isMuted ? accent : 0xFFF8F8F8;
        if (btnPlayerMute != null) {
            btnPlayerMute.setImageResource(res);
            btnPlayerMute.setImageTintList(ColorStateList.valueOf(tint));
        }
    }

    private void syncStateToEngineHolder() {
        NexaPlaybackEngineHolder h = NexaPlaybackEngineHolder.get();
        h.activeEngine = activeEngine;
        h.exoPlayer = exoPlayer;
        h.exoTrackSelector = exoTrackSelector;
        h.libVLC = mLibVLC;
        h.vlcPlayer = mMediaPlayer;
        h.vlcCurrentMedia = mCurrentMedia;
        if (mediaSession != null) h.mediaSession = mediaSession;
        h.focusListener = focusListener;
        h.audioFocusRequestObj = audioFocusRequestObj;
        h.hasAudioFocus = hasAudioFocus;
        h.hasActiveSession = hasActivePlayer();
        h.isPausedByUser = isPausedByUser;
        h.isMuted = isMuted;
        h.isEnded = isEnded;
        h.volumeBoost = volumeBoost;
        h.eqPresetIndex = eqPresetIndex;
        h.activeDecoder = activeDecoder;
        h.repeatMode = repeatMode;
        h.ratioMode = ratioMode;
        h.videoRotationDeg = videoRotationDeg;
        h.isMirrored = isMirrored;
        h.zoomScale = zoomScale;
        h.currentSpeed = currentSpeed;
        h.audioDelayMs = audioDelayMs;
        h.subDelayMs = subDelayMs;
        h.subSpeedPercent = subSpeedPercent;
        h.totalLen = totalLen;
        h.exoVideoWidth = exoVideoWidth;
        h.exoVideoHeight = exoVideoHeight;
        h.exoPixelRatio = exoPixelRatio;
        h.activePlayPath = activePlayPath;
        h.usingExternalSubtitle = usingExternalSubtitle;
        h.externalSubtitleName = externalSubtitleName;
        h.activeExternalCues = activeExternalCues;
        VideoItem cur = getCurrentItem();
        if (cur != null) {
            h.activeIsVaultItem = cur.isVaultItem;
            h.activeKeyPath = cur.path;
            h.activeTitle = cur.title;
            h.activeFolderName = resolveFolderName(cur);
        } else {
            h.activeIsVaultItem = false;
        }
    }

    private void updateVaultSecurityFlagsByFlag(boolean isVaultItem) {
        if (isVaultItem) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    private void ensureBgNotificationPermissionIfNeeded() {
        if (bgNotifPromptedThisLaunch || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            bgNotifPromptedThisLaunch = true;
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_POST_NOTIF_BG);
        }
    }

    private boolean tryAttachExistingBackgroundSession(boolean fromNotifIntent) {
        NexaPlaybackEngineHolder h = NexaPlaybackEngineHolder.get();
        if (!h.hasActiveSession) return false;
        VideoItem cur = getCurrentItem();
        String keyPath = cur != null ? cur.path : h.activeKeyPath;
        if (!fromNotifIntent && !h.isSessionAliveFor(keyPath)) return false;

        if (h.activeEngine == ENGINE_EXO && h.exoPlayer == null) return false;
        if (h.activeEngine == ENGINE_VLC && (h.libVLC == null || h.vlcPlayer == null)) return false;

        activeEngine = h.activeEngine;
        exoPlayer = h.exoPlayer;
        exoTrackSelector = h.exoTrackSelector;
        mLibVLC = h.libVLC;
        mMediaPlayer = h.vlcPlayer;
        mCurrentMedia = h.vlcCurrentMedia;
        mediaSession = h.mediaSession;
        focusListener = h.focusListener;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && h.audioFocusRequestObj instanceof AudioFocusRequest) {
            audioFocusRequestObj = (AudioFocusRequest) h.audioFocusRequestObj;
        }
        hasAudioFocus = h.hasAudioFocus;
        isPausedByUser = h.isPausedByUser;
        isMuted = h.isMuted;
        isEnded = h.isEnded;
        volumeBoost = h.volumeBoost;
        eqPresetIndex = h.eqPresetIndex;
        activeDecoder = h.activeDecoder;
        activeEngineSlot = MediaProbeHelper.slotForDecoder(activeDecoder, activeEngine == ENGINE_EXO);
        repeatMode = h.repeatMode;
        ratioMode = h.ratioMode;
        videoRotationDeg = h.videoRotationDeg;
        isMirrored = h.isMirrored;
        zoomScale = h.zoomScale;
        currentSpeed = h.currentSpeed;
        audioDelayMs = h.audioDelayMs;
        subDelayMs = h.subDelayMs;
        subSpeedPercent = h.subSpeedPercent;
        totalLen = Math.max(h.totalLen, h.getTotalDurationMs());
        exoVideoWidth = h.exoVideoWidth;
        exoVideoHeight = h.exoVideoHeight;
        exoPixelRatio = h.exoPixelRatio;
        activePlayPath = h.activePlayPath;
        usingExternalSubtitle = h.usingExternalSubtitle;
        externalSubtitleName = h.externalSubtitleName;
        activeExternalCues = h.activeExternalCues;
        hasStartedPlayback = true;
        detachedToBgService = false;
        isBgPlay = h.bgServiceActive || (prefs != null && prefs.isBgAudioDefault());

        updateVaultSecurityFlagsByFlag(cur != null ? cur.isVaultItem : h.activeIsVaultItem);
        if (mediaSession == null) setupMediaSession();
        String displayTitle = cur != null && cur.title != null ? cur.title : h.activeTitle;
        updateTitleUi(displayTitle);
        if (cur != null) applyResolvedOrientation(cur);

        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            if (mVideoLayout != null) mVideoLayout.setVisibility(View.GONE);
            attachActiveExoOutputSurface();
            attachExoListener();
            resizeExoTextureView();
            applyVideoTransform();
            long pos = Math.max(0L, exoPlayer.getCurrentPosition());
            long dur = getTotalLengthMs();
            totalLen = dur;
            if (seekBar != null) {
                seekBar.setMax((int) Math.max(1000L, dur));
                seekBar.setProgress((int) pos);
            }
            if (tvCurrentTime != null) tvCurrentTime.setText(fmt(pos));
            if (tvRemainingTime != null) tvRemainingTime.setText(formatEndTime(pos, dur));
            boolean playing = exoPlayer.isPlaying();
            isPausedByUser = !playing;
            if (btnPlayPause != null) btnPlayPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            handler.removeCallbacks(progressTickRun);
            if (playing) handler.post(progressTickRun);
        } else if (mMediaPlayer != null) {
            if (exoSurfaceView != null) exoSurfaceView.setVisibility(View.GONE);
            if (exoTextureView != null) exoTextureView.setVisibility(View.GONE);
            if (mVideoLayout != null) {
                mVideoLayout.setVisibility(videoDisplayEnabled ? View.VISIBLE : View.INVISIBLE);
                if (!mMediaPlayer.getVLCVout().areViewsAttached()) {
                    mMediaPlayer.attachViews(mVideoLayout, null, true, true);
                }
                if (mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.getVLCVout().setWindowSize(mVideoLayout.getWidth(), mVideoLayout.getHeight());
                    mMediaPlayer.updateVideoSurfaces();
                }
            }
            attachVlcListener(++playbackSeq);
            applyRatioMode();
            applyVideoTransform();
            long pos = Math.max(0L, mMediaPlayer.getTime());
            long dur = getTotalLengthMs();
            totalLen = dur;
            if (seekBar != null) {
                seekBar.setMax((int) Math.max(1000L, dur));
                seekBar.setProgress((int) pos);
            }
            if (tvCurrentTime != null) tvCurrentTime.setText(fmt(pos));
            if (tvRemainingTime != null) tvRemainingTime.setText(formatEndTime(pos, dur));
            boolean playing = mMediaPlayer.isPlaying();
            isPausedByUser = !playing;
            if (btnPlayPause != null) btnPlayPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            if (activePlayPath != null) {
                startEmbeddedSubtitleExtractionForVlc(activePlayPath, playbackSeq);
            }
            scheduleVlcSubtitleTickIfNeeded();
        }
        syncAudioFocusPolicy(isPlaybackRunning());
        syncMuteUiOnly();
        updateBgPlayTint();
        updatePipParams();
        return true;
    }

    // --- AUDIO FOCUS POLICY ---

    private AudioAttributes buildExoAudioAttributes() {
        return new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();
    }

    private void ensureAudioFocusListener() {
        if (focusListener != null) return;
        focusListener = focusChange -> {
            if (isFinishing() || isDestroyed()) return;
            if (activeEngine != ENGINE_VLC) return;
            if (prefs != null && !prefs.isAudioFocus()) return;
            if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                pausedByTransientFocus = false;
                hasAudioFocus = false;
                if (isPlaybackRunning() || !isPausedByUser) {
                    pausePlayback();
                }
            } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                    || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                if (isPlaybackRunning()) {
                    pausedByTransientFocus = true;
                    pausePlayback();
                }
            } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                hasAudioFocus = true;
                if (pausedByTransientFocus && isPausedByUser) {
                    pausedByTransientFocus = false;
                    resumePlayback();
                }
            }
        };
    }

    private void requestVlcAudioFocusIfEnabled() {
        boolean wantFocus = prefs == null || prefs.isAudioFocus();
        if (!wantFocus) {
            abandonManualAudioFocus();
            return;
        }
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        ensureAudioFocusListener();
        int res;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (audioFocusRequestObj == null) {
                android.media.AudioAttributes sysAttrs = new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build();
                audioFocusRequestObj = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(sysAttrs)
                        .setAcceptsDelayedFocusGain(false)
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener(focusListener, handler)
                        .build();
            }
            res = am.requestAudioFocus(audioFocusRequestObj);
        } else {
            res = am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        NexaPlaybackEngineHolder.get().focusListener = focusListener;
        NexaPlaybackEngineHolder.get().audioFocusRequestObj = audioFocusRequestObj;
        NexaPlaybackEngineHolder.get().hasAudioFocus = hasAudioFocus;
    }

    private void abandonManualAudioFocus() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequestObj != null) {
                    am.abandonAudioFocusRequest(audioFocusRequestObj);
                } else if (focusListener != null) {
                    am.abandonAudioFocus(focusListener);
                }
            } catch (Exception ignored) {}
        }
        hasAudioFocus = false;
        NexaPlaybackEngineHolder.get().hasAudioFocus = false;
    }

    private void syncAudioFocusPolicy(boolean currentlyStartingOrPlaying) {
        boolean wantFocus = prefs == null || prefs.isAudioFocus();
        if (activeEngine == ENGINE_EXO) {
            // ExoPlayer manages internal audio focus via AudioAttributes; keep manual focus abandoned to avoid conflict.
            abandonManualAudioFocus();
            if (exoPlayer != null) {
                exoPlayer.setAudioAttributes(buildExoAudioAttributes(), wantFocus);
            }
        } else {
            if (wantFocus && currentlyStartingOrPlaying) {
                requestVlcAudioFocusIfEnabled();
            } else if (!wantFocus) {
                abandonManualAudioFocus();
            }
        }
    }

    // --- PLAY / PAUSE / RESUME ---

    private boolean isPlaybackRunning() {
        if (activeEngine == ENGINE_EXO) return exoPlayer != null && exoPlayer.isPlaying();
        return mMediaPlayer != null && mMediaPlayer.isPlaying();
    }

    private void pausePlayback() {
        isPausedByUser = true;
        pendingPausedFrameRefresh = false;
        handler.removeCallbacks(pendingPausedFramePauseRun);
        handler.removeCallbacks(progressTickRun);
        handler.removeCallbacks(hideRun);
        if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_play);
        updateMediaSessionState(PlaybackState.STATE_PAUSED);
        if (activeEngine == ENGINE_EXO) {
            if (exoPlayer != null) {
                try { exoPlayer.pause(); } catch (Exception ignored) {}
            }
        } else if (mMediaPlayer != null) {
            try { if (mMediaPlayer.isPlaying()) mMediaPlayer.pause(); } catch (Exception ignored) {}
            if (!pausedByTransientFocus) {
                abandonManualAudioFocus();
            }
        }
        if (NexaPlaybackEngineHolder.get().bgServiceActive) {
            NexaPlaybackService.updateIfRunning(this);
        }
        updatePipParams();
    }

    private void resumePlayback() {
        if (isEnded) {
            isEnded = false;
            exoMediaEnded = false;
            if (activeEngine == ENGINE_EXO && exoPlayer != null) {
                syncAudioFocusPolicy(true);
                exoPlayer.seekTo(0);
                exoPlayer.play();
                isPausedByUser = false;
                if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_pause);
                updateMediaSessionState(PlaybackState.STATE_PLAYING);
                syncStateToEngineHolder();
                updatePipParams();
                return;
            }
            playCurrentIndex();
            return;
        }
        isPausedByUser = false;
        pausedByTransientFocus = false;
        pendingPausedFrameRefresh = false;
        handler.removeCallbacks(pendingPausedFramePauseRun);
        syncAudioFocusPolicy(true);
        if (activeEngine == ENGINE_EXO) {
            if (exoPlayer != null) {
                syncExoAudioEffects();
                exoPlayer.play();
            }
        } else if (mMediaPlayer != null) {
            applyVlcBoostAndEqualizer();
            try { mMediaPlayer.setVolume((isMuted || isDraggingSeek || isSwipeSeeking) ? 0 : volumeBoost); } catch (Exception ignored) {}
            try { mMediaPlayer.play(); } catch (Exception ignored) {}
        }
        if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_pause);
        updateMediaSessionState(PlaybackState.STATE_PLAYING);
        syncStateToEngineHolder();
        if (NexaPlaybackEngineHolder.get().bgServiceActive) {
            NexaPlaybackService.updateIfRunning(this);
        }
        updatePipParams();
    }

    private void applyMuteState() {
        if (activeEngine == ENGINE_EXO) {
            syncExoAudioEffects();
        } else if (mMediaPlayer != null) {
            if (!isMuted && !isPausedByUser) applyVlcBoostAndEqualizer();
            try { mMediaPlayer.setVolume((isMuted || isPausedByUser) ? 0 : volumeBoost); } catch (Exception ignored) {}
        }
        syncMuteUiOnly();
        syncStateToEngineHolder();
    }

    private void applyVlcBoostAndEqualizer() {
        if (mMediaPlayer == null) return;
        int preset = prefs.getEqPresetIndex();
        eqPresetIndex = preset;
        int bandCount = Math.max(10, MediaPlayer.Equalizer.getBandCount());
        if (volumeBoost <= 100 && preset == 0) {
            mMediaPlayer.setEqualizer(null);
            return;
        }
        float boostNorm = Math.max(0f, Math.min(1f, (volumeBoost - 100) / 100f));
        MediaPlayer.Equalizer eq = MediaPlayer.Equalizer.create();
        float basePre = 12f;
        float[] baseAmps = new float[bandCount];
        if (preset > 0 && preset <= MediaPlayer.Equalizer.getPresetCount()) {
            MediaPlayer.Equalizer peq = MediaPlayer.Equalizer.createFromPreset(preset - 1);
            basePre = peq.getPreAmp();
            for (int i = 0; i < bandCount; i++) baseAmps[i] = peq.getAmp(i);
        } else if (preset < 0) {
            basePre = prefs.getEqPreAmp();
            float[] saved = prefs.getEqBandAmps(bandCount);
            System.arraycopy(saved, 0, baseAmps, 0, Math.min(bandCount, saved.length));
        }
        eq.setPreAmp(Math.min(20f, basePre + boostNorm * 8f));
        float extraGain = boostNorm * 4.5f;
        for (int i = 0; i < bandCount; i++) {
            eq.setAmp(i, Math.max(-20f, Math.min(20f, baseAmps[i] + extraGain)));
        }
        mMediaPlayer.setEqualizer(eq);
    }

    private void applyInitialLaunchOrientation(@Nullable Intent intent) {
        if (prefs == null) return;
        VideoItem item = null;
        if (PlaylistHolder.currentList != null && PlaylistHolder.currentIndex >= 0
                && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
            item = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        }
        if (item == null && intent != null) {
            int kw = intent.getIntExtra("known_width", 0);
            int kh = intent.getIntExtra("known_height", 0);
            if (kw > 0 && kh > 0) {
                VideoItem temp = new VideoItem();
                temp.width = kw;
                temp.height = kh;
                item = temp;
            }
        } else if (item != null && (item.width <= 0 || item.height <= 0) && intent != null) {
            int kw = intent.getIntExtra("known_width", 0);
            int kh = intent.getIntExtra("known_height", 0);
            if (kw > 0 && kh > 0) {
                item.width = kw;
                item.height = kh;
            }
        }
        applyResolvedOrientation(item);
    }

    private String resolveFolderName(VideoItem item) {
        if (item == null) return null;
        if (item.folderName != null && !item.folderName.isEmpty()) return item.folderName;
        if (item.path == null || item.path.startsWith("content://")) return null;
        File parent = new File(item.path).getParentFile();
        return parent != null ? parent.getName() : null;
    }

    private Boolean applyResolvedOrientation(VideoItem item) {
        int om = prefs.getOrientationMode();
        if (om == 1) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }
            return Boolean.FALSE;
        }
        if (om == 2) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            }
            return Boolean.TRUE;
        }
        if (om == 3) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
            }
            return null;
        }
        if (item != null && item.width > 0 && item.height > 0) {
            boolean portrait = item.height > item.width;
            int targetOrient = portrait
                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            if (getRequestedOrientation() != targetOrient) {
                setRequestedOrientation(targetOrient);
            }
            return portrait;
        }
        return null;
    }

    private void updateItemDimensionsFromEngine(int vw, int vh) {
        if (vw <= 0 || vh <= 0) return;
        if (prefs.getOrientationMode() == 0 && PlaylistHolder.currentList != null
                && PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
            VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
            if (cur.width <= 0 || cur.height <= 0) {
                cur.width = vw;
                cur.height = vh;
                cur.orientationVerified = true;
                int targetOrient = vh > vw
                        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
                if (getRequestedOrientation() != targetOrient) {
                    setRequestedOrientation(targetOrient);
                }
            }
        }
    }

    // --- HUD & LAYOUT HELPERS ---

    private void applyOrientationHudLayout() {
        boolean isPortrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        if (floatingActionsRow != null) {
            floatingActionsRow.setVisibility(shortcutsEnabled ? View.VISIBLE : View.GONE);
            int iconSz = UiHelper.dp(this, isPortrait ? 34 : 38);
            int gap = UiHelper.dp(this, isPortrait ? 8 : 14);
            for (int i = 0; i < floatingActionsRow.getChildCount(); i++) {
                View c = floatingActionsRow.getChildAt(i);
                if (c.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) c.getLayoutParams();
                    lp.width = iconSz;
                    lp.height = iconSz;
                    lp.setMarginStart(i == 0 ? 0 : gap);
                    c.setLayoutParams(lp);
                }
            }
        }
        int topIconSz = UiHelper.dp(this, isPortrait ? 34 : 38);
        int topIconGap = UiHelper.dp(this, isPortrait ? 8 : 12);
        ImageView[] topRightIcons = {btnScreenshot, btnPlayerMute, btnPlayerRotate};
        for (int i = 0; i < topRightIcons.length; i++) {
            ImageView iv = topRightIcons[i];
            if (iv != null && iv.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) iv.getLayoutParams();
                lp.width = topIconSz;
                lp.height = topIconSz;
                lp.setMarginStart(i == 0 ? 0 : topIconGap);
                iv.setLayoutParams(lp);
            }
        }
        applyTransportButtonSpacing(isPortrait);
        updateTopHudPosition();
        updateBgPlayTint();
        syncMuteUiOnly();
        updateDecoderBadgeUi();
        updateSpeedBadgeUi();
    }

    private void updateTopHudPosition() {
        if (topHudPill == null) return;
        ViewGroup.LayoutParams rawLp = topHudPill.getLayoutParams();
        if (!(rawLp instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) rawLp;
        int baseTop = Math.max(UiHelper.dp(this, 10), lastTopInset + UiHelper.dp(this, 4));
        int titleBottom = (topArea != null && topTitleRow != null && topTitleRow.getHeight() > 0)
                ? (topArea.getTop() + topTitleRow.getTop() + topTitleRow.getHeight())
                : (baseTop + UiHelper.dp(this, 20));
        int desiredTop = titleBottom + UiHelper.dp(this, 6);
        if (lp.topMargin != desiredTop) {
            lp.topMargin = desiredTop;
            topHudPill.setLayoutParams(lp);
        }
    }

    private void applyTransportButtonSpacing(boolean isPortrait) {
        int playGap = UiHelper.dp(this, isPortrait ? 22 : 28);
        if (btnPlayPause != null && btnPlayPause.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) btnPlayPause.getLayoutParams();
            lp.setMarginStart(playGap);
            lp.setMarginEnd(playGap);
            btnPlayPause.setLayoutParams(lp);
        }
    }

    private void applyResponsivePlayerPanelLayout() { updateStartOverPosition(false); }

    private void cancelStartOverAlphaAnim() {
        if (startOverAlphaAnim != null) {
            startOverAlphaAnim.cancel();
            startOverAlphaAnim = null;
        }
    }

    private void cancelStartOverTransYAnim() {
        if (startOverTransYAnim != null) {
            startOverTransYAnim.cancel();
            startOverTransYAnim = null;
        }
    }

    private void showStartOverPillIfNeeded() {
        handler.removeCallbacks(hideStartOverRun);
        if (btnStartOver == null) return;
        if (!startOverAvailable || isLocked || isModalOpen
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())) {
            cancelStartOverAlphaAnim();
            cancelStartOverTransYAnim();
            btnStartOver.setVisibility(View.GONE);
            btnStartOver.setTranslationY(0f);
            return;
        }
        if (tvResumeFromTime != null) {
            boolean isLand = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            if (pendingResumeMs > 0L) {
                tvResumeFromTime.setText(isLand ? ("from " + fmt(pendingResumeMs)) : fmt(pendingResumeMs));
                tvResumeFromTime.setVisibility(View.VISIBLE);
            } else {
                tvResumeFromTime.setVisibility(View.GONE);
            }
        }
        cancelStartOverAlphaAnim();
        cancelStartOverTransYAnim();
        btnStartOver.setTranslationY(0f);
        btnStartOver.setAlpha(0f);
        btnStartOver.setVisibility(View.VISIBLE);
        btnStartOver.bringToFront();
        startOverAlphaAnim = android.animation.ObjectAnimator.ofFloat(btnStartOver, View.ALPHA, 0f, 1f);
        startOverAlphaAnim.setDuration(180L);
        startOverAlphaAnim.start();
        updateStartOverPosition(false);
        handler.postDelayed(hideStartOverRun, 5000L);
    }

    private void hideStartOverPill(boolean animate) {
        handler.removeCallbacks(hideStartOverRun);
        if (btnStartOver == null || btnStartOver.getVisibility() != View.VISIBLE) return;
        cancelStartOverAlphaAnim();
        if (animate) {
            startOverAlphaAnim = android.animation.ObjectAnimator.ofFloat(btnStartOver, View.ALPHA, btnStartOver.getAlpha(), 0f);
            startOverAlphaAnim.setDuration(180L);
            startOverAlphaAnim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (btnStartOver != null && btnStartOver.getAlpha() <= 0.05f) {
                        btnStartOver.setVisibility(View.GONE);
                        btnStartOver.setAlpha(1f);
                        btnStartOver.setTranslationY(0f);
                    }
                }
            });
            startOverAlphaAnim.start();
        } else {
            cancelStartOverTransYAnim();
            btnStartOver.setVisibility(View.GONE);
            btnStartOver.setAlpha(1f);
            btnStartOver.setTranslationY(0f);
        }
    }

    private void updateStartOverPosition(boolean animate) {
        if (btnStartOver == null || btnStartOver.getVisibility() != View.VISIBLE) return;
        if (!hudControlsShowing || controlsOverlay == null || controlsOverlay.getVisibility() != View.VISIBLE) {
            cancelStartOverTransYAnim();
            if (animate && Math.abs(btnStartOver.getTranslationY()) > 0.5f) {
                startOverTransYAnim = android.animation.ObjectAnimator.ofFloat(btnStartOver, View.TRANSLATION_Y, btnStartOver.getTranslationY(), 0f);
                startOverTransYAnim.setDuration(130L);
                startOverTransYAnim.start();
            } else {
                btnStartOver.setTranslationY(0f);
            }
            return;
        }
        btnStartOver.post(() -> {
            if (isFinishing() || isDestroyed() || btnStartOver == null || btnStartOver.getVisibility() != View.VISIBLE) return;
            if (!hudControlsShowing || controlsOverlay == null || controlsOverlay.getVisibility() != View.VISIBLE) {
                cancelStartOverTransYAnim();
                btnStartOver.setTranslationY(0f);
                return;
            }
            int[] startLoc = new int[2];
            btnStartOver.getLocationInWindow(startLoc);
            float restingBottomY = (startLoc[1] - btnStartOver.getTranslationY()) + btnStartOver.getHeight();
            int gap = UiHelper.dp(this, 10);
            float targetBottomY = restingBottomY;

            boolean needClearFloat = floatingActionsRow != null
                    && floatingActionsRow.getVisibility() == View.VISIBLE
                    && floatingActionsRow.getHeight() > 0
                    && (btnStartOver.getWidth() + floatingActionsRow.getWidth() + UiHelper.dp(this, 44) > controlsOverlay.getWidth());

            if (needClearFloat) {
                int[] fLoc = new int[2];
                floatingActionsRow.getLocationInWindow(fLoc);
                targetBottomY = fLoc[1] - gap;
            } else if (seekBarRow != null && seekBarRow.getHeight() > 0) {
                int[] seekLoc = new int[2];
                seekBarRow.getLocationInWindow(seekLoc);
                targetBottomY = seekLoc[1] - gap;
            }
            float desiredTransY = Math.min(0f, targetBottomY - restingBottomY);
            cancelStartOverTransYAnim();
            if (animate) {
                startOverTransYAnim = android.animation.ObjectAnimator.ofFloat(btnStartOver, View.TRANSLATION_Y, btnStartOver.getTranslationY(), desiredTransY);
                startOverTransYAnim.setDuration(180L);
                startOverTransYAnim.start();
            } else {
                btnStartOver.setTranslationY(desiredTransY);
            }
        });
    }

    private void updateSubtitleHudClearance(boolean animate) {
        updateSubtitleHudClearanceForState(hudControlsShowing, animate);
    }

    private void updateSubtitleHudClearanceForState(boolean hudShown, boolean animate) {
        if (subtitleOverlay == null) return;
        if (hudShown && seekBar != null && subtitleOverlay.getParent() instanceof View) {
            View parent = (View) subtitleOverlay.getParent();
            int pw = parent.getWidth();
            int ph = parent.getHeight();
            boolean layoutValid = seekBar.getHeight() > 0 && ph > 0 && seekBar.isLaidOut()
                    && bottomControls != null && bottomControls.isShown() && !bottomControls.isLayoutRequested();
            if (layoutValid) {
                int[] pLoc = new int[2];
                int[] sLoc = new int[2];
                parent.getLocationInWindow(pLoc);
                seekBar.getLocationInWindow(sLoc);
                int topObstacle = sLoc[1] - pLoc[1];
                if (seekBarRow != null && seekBarRow.getHeight() > 0) {
                    int[] rLoc = new int[2];
                    seekBarRow.getLocationInWindow(rLoc);
                    topObstacle = Math.min(topObstacle, rLoc[1] - pLoc[1]);
                }
                if (floatingActionsRow != null && floatingActionsRow.getVisibility() == View.VISIBLE && floatingActionsRow.getHeight() > 0) {
                    int[] fLoc = new int[2];
                    floatingActionsRow.getLocationInWindow(fLoc);
                    topObstacle = Math.min(topObstacle, fLoc[1] - pLoc[1]);
                }
                if (topObstacle > ph * 0.25f && topObstacle < ph) {
                    subtitleOverlay.updateHudClearance(topObstacle, true, animate);
                    return;
                }
            }
            if (pw > 0 && ph > 0 && bottomControls != null) {
                bottomControls.measure(
                        View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.AT_MOST));
                int measuredBottomH = bottomControls.getMeasuredHeight();
                int predictedTop = Math.max(0, ph - measuredBottomH + bottomControls.getPaddingTop());
                subtitleOverlay.updateHudClearance(predictedTop, true, animate);
            }
            seekBar.post(() -> {
                if (isFinishing() || isDestroyed() || subtitleOverlay == null) return;
                if (!hudControlsShowing || controlsOverlay == null || controlsOverlay.getVisibility() != View.VISIBLE) {
                    subtitleOverlay.updateHudClearance(-1, false, true);
                    return;
                }
                View p = (View) subtitleOverlay.getParent();
                if (p != null && seekBar.getHeight() > 0) {
                    int[] pLoc = new int[2];
                    int[] sLoc = new int[2];
                    p.getLocationInWindow(pLoc);
                    seekBar.getLocationInWindow(sLoc);
                    int topObstacle = sLoc[1] - pLoc[1];
                    if (seekBarRow != null && seekBarRow.getHeight() > 0) {
                        int[] rLoc = new int[2];
                        seekBarRow.getLocationInWindow(rLoc);
                        topObstacle = Math.min(topObstacle, rLoc[1] - pLoc[1]);
                    }
                    if (floatingActionsRow != null && floatingActionsRow.getVisibility() == View.VISIBLE && floatingActionsRow.getHeight() > 0) {
                        int[] fLoc = new int[2];
                        floatingActionsRow.getLocationInWindow(fLoc);
                        topObstacle = Math.min(topObstacle, fLoc[1] - pLoc[1]);
                    }
                    if (topObstacle > p.getHeight() * 0.25f && topObstacle < p.getHeight()) {
                        subtitleOverlay.updateHudClearance(topObstacle, true, false);
                    }
                }
            });
        } else {
            subtitleOverlay.updateHudClearance(-1, false, animate);
        }
    }

    private void hideControlsImmediately() {
        handler.removeCallbacks(hideRun);
        hudControlsShowing = false;
        if (controlsOverlay != null) {
            controlsOverlay.animate().cancel();
            controlsOverlay.setAlpha(1f);
            controlsOverlay.setVisibility(View.GONE);
        }
        updateStartOverPosition(false);
        updateSubtitleHudClearanceForState(false, true);
        hideSystemUI();
    }

    private void hideControlsOnTap() {
        handler.removeCallbacks(hideRun);
        hudControlsShowing = false;
        updateSubtitleHudClearanceForState(false, true);
        updateStartOverPosition(true);
        if (controlsOverlay != null && controlsOverlay.getVisibility() == View.VISIBLE) {
            controlsOverlay.animate().cancel();
            controlsOverlay.animate()
                    .alpha(0f)
                    .setDuration(130L)
                    .withEndAction(() -> {
                        if (!isFinishing() && !isDestroyed() && controlsOverlay != null) {
                            if (!hudControlsShowing) {
                                controlsOverlay.setVisibility(View.GONE);
                                controlsOverlay.setAlpha(1f);
                                updateSubtitleHudClearanceForState(false, false);
                                updateStartOverPosition(false);
                            }
                        }
                    })
                    .start();
        }
        hideSystemUI();
    }

    private void applyTransparentPlayerSystemBars() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setNavigationBarContrastEnforced(false);
            getWindow().setStatusBarContrastEnforced(false);
        }
        WindowInsetsControllerCompat ic = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (ic != null) {
            ic.setAppearanceLightStatusBars(false);
            ic.setAppearanceLightNavigationBars(false);
        }
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    private void showSystemBars() {
        applyTransparentPlayerSystemBars();
        boolean showClock = prefs == null || prefs.isShowPlayerClock();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                if (showClock) c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                else {
                    c.hide(WindowInsets.Type.statusBars());
                    c.show(WindowInsets.Type.navigationBars());
                }
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            if (!showClock) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    @Override
    public int beginModal() {
        handler.removeCallbacks(hideRun);
        handler.removeCallbacks(hideHudRun);
        isModalOpen = true;
        hudControlsShowing = false;
        if (controlsOverlay != null) {
            controlsOverlay.animate().cancel();
            controlsOverlay.setAlpha(1f);
            controlsOverlay.setVisibility(View.GONE);
        }
        hideStartOverPill(false);
        updateSubtitleHudClearanceForState(false, false);
        if (topHudPill != null) topHudPill.setVisibility(View.GONE);
        if (seekHudContainer != null) seekHudContainer.setVisibility(View.GONE);
        if (tvGestureHud != null) tvGestureHud.setVisibility(View.GONE);
        if (tvLeftSeekHud != null) tvLeftSeekHud.setVisibility(View.GONE);
        if (tvRightSeekHud != null) tvRightSeekHud.setVisibility(View.GONE);
        hideSystemUI();
        int tok = ++modalToken;
        updatePipParams();
        return tok;
    }

    @Override
    public void endModal(int token) {
        if (token != modalToken) return;
        isModalOpen = false;
        if (isFinishing() || isDestroyed()) return;
        if (!isPlaybackRunning() && !isLocked) showControls();
        else {
            hudControlsShowing = false;
            if (controlsOverlay != null) {
                controlsOverlay.animate().cancel();
                controlsOverlay.setAlpha(1f);
                controlsOverlay.setVisibility(View.GONE);
            }
            updateSubtitleHudClearanceForState(false, true);
            hideSystemUI();
        }
        updatePipParams();
    }

    @Override
    public void registerActiveDialog(Dialog dialog) {
        if (dialog == null) return;
        for (int i = activeDialogs.size() - 1; i >= 0; i--) {
            Dialog existing = activeDialogs.get(i).get();
            if (existing == null || !existing.isShowing()) {
                activeDialogs.remove(i);
            }
        }
        activeDialogs.add(new WeakReference<>(dialog));
    }

    private void dismissAllActiveDialogs() {
        modalToken++;
        isModalOpen = false;
        PlayerOverlayHelper.dismissAllOverlays(this, this);
        for (int i = activeDialogs.size() - 1; i >= 0; i--) {
            Dialog d = activeDialogs.get(i).get();
            if (d != null && d.isShowing()) {
                try {
                    d.dismiss();
                } catch (Exception ignored) {}
            }
        }
        activeDialogs.clear();
    }

    // --- MEDIA LOADING & PLAYBACK START ---

    private PreloadedSubtitles preloadSubtitlesForPath(@Nullable String playPath) {
        if (prefs == null || !prefs.isSubAutoLoad() || playPath == null || playPath.startsWith("content://")) return null;
        try {
            ArrayList<File> subs = MediaProbeHelper.findMatchingSubtitles(playPath);
            if (subs.isEmpty()) return null;
            File primarySub = subs.get(0);
            List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(primarySub, prefs.getSubEncoding());
            return new PreloadedSubtitles(subs, primarySub, parsed);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void playCurrentIndex() {
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentList.isEmpty()) { finish(); return; }
        if (PlaylistHolder.currentIndex < 0) PlaylistHolder.currentIndex = 0;
        if (PlaylistHolder.currentIndex >= PlaylistHolder.currentList.size()) PlaylistHolder.currentIndex = 0;

        dismissAllActiveDialogs();
        if (isLocked) hideControlsImmediately();

        final int seq = ++playbackSeq;
        pendingPlayStartRun = null;
        handler.removeCallbacks(seekFlushRun);
        handler.removeCallbacks(hwFallbackWatchdogRun);
        handler.removeCallbacks(audioFallbackWatchdogRun);
        handler.removeCallbacks(pendingPausedFramePauseRun);
        handler.removeCallbacks(progressTickRun);
        seekCoordinator.reset();

        abStartMs = -1L;
        abEndMs = -1L;
        updateAbBadgeUi();

        volumeBoost = prefs != null ? Math.min(prefs.getDefaultVolumeBoost(), prefs.getMaxVolumeLimit()) : 100;
        isEnded = false;
        exoMediaEnded = false;
        pausedByTransientFocus = false;
        voutReceived = false;
        fallbackAttempted = false;
        exoBufferingWatchdogExtended = false;
        activeEngineSlot = MediaProbeHelper.SLOT_EXO_HW;
        triedDecoderSlotsMask = 0;
        autoLangApplied = false;
        currentProbe = null;
        lastPreloadedSubs = null;
        activeExternalCues = null;
        externalSubtitleName = null;
        usingExternalSubtitle = false;
        forcedVlcForAudioDelay = false;
        cancelEmbeddedSubtitleExtraction(true);
        exoVideoWidth = 0;
        exoVideoHeight = 0;
        exoPixelRatio = 1.0f;
        if (subtitleOverlay != null) subtitleOverlay.setSubtitleText("");

        if (exoPlayer != null) {
            setExoScrubbingActive(false);
        }
        if (mMediaPlayer != null) {
            try { mMediaPlayer.setVolume(0); mMediaPlayer.stop(); } catch (Exception ignored) {}
        }

        videoRotationDeg = 0;
        isMirrored = false;
        zoomScale = 1.0f;
        applyVideoTransform();

        VideoItem item = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        updateVaultSecurityFlagsByFlag(item.isVaultItem);
        PlaylistHolder.lastPlayedPath = item.path;
        updateTitleUi(item.title);
        dblTapExpireAt = 0;
        seekHudContainer.setVisibility(View.GONE);
        seekBar.setProgress(0);
        seekBar.setMax((int) Math.max(1000L, item.duration));
        totalLen = Math.max(0L, item.duration);
        tvCurrentTime.setText("00:00");
        tvRemainingTime.setText(formatEndTime(0, totalLen));
        cleanupVaultPlay();

        if (!item.isVaultItem && item.path != null) {
            prefs.addHistory(item.path, item.title);
            String folderKey = resolveFolderName(item);
            if (folderKey != null) prefs.setFolderLastVideo(folderKey, item.path);
            prefs.markWatched(item.path);
        }

        if (item.isVaultItem) {
            final String vaultPlayUri = resolvePlayPath(item);
            final String keyPath = resolveKeyPath(item);
            updateMediaSessionMetadata(item);
            applyResolvedOrientation(item);
            playerBgExec.execute(() -> {
                android.media.MediaDataSource mds = vaultManager.openMediaDataSource(item);
                final boolean readable = mds != null;
                MediaProbeHelper.ProbeInfo probe = null;
                if (mds != null) {
                    try {
                        probe = MediaProbeHelper.probeMediaDataSource(mds);
                    } finally {
                        try { mds.close(); } catch (Exception ignored) {}
                    }
                }
                applyProbeToItem(item, probe);
                final MediaProbeHelper.ProbeInfo finalProbe = probe;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                    if (!readable) {
                        Toast.makeText(this, "Decryption failed", Toast.LENGTH_SHORT).show();
                        finish();
                        return;
                    }
                    activeVaultItem = item;
                    currentProbe = finalProbe;
                    lastPreloadedSubs = null;
                    if (item.duration > 0L) {
                        totalLen = item.duration;
                        seekBar.setMax((int) Math.max(1000L, item.duration));
                        tvRemainingTime.setText(formatEndTime(0, totalLen));
                    }
                    updateMediaSessionMetadata(item);
                    Boolean desiredPortrait = applyResolvedOrientation(item);
                    startMediaInternal(vaultPlayUri, keyPath, item, finalProbe, seq, desiredPortrait, null, null, null);
                });
            });
        } else if (item.path != null) {
            int fileOverride = prefs.getFileDecoderMode(item.path);
            int userMode = fileOverride >= 0 ? fileOverride : decoderMode;
            long rawSavedFast = prefs.getPosition(item.path);
            long backstepFast = PrefsManager.computeResumeBackstepMs(rawSavedFast, item.duration);
            boolean mightAskResume = prefs.getResumeBehavior() == PrefsManager.RESUME_ASK
                    && !launchedFromResume
                    && backstepFast >= 3000L
                    && (item.duration <= 0L || backstepFast < item.duration - 1500L);
            boolean canFastStartExo = !mightAskResume
                    && !item.isAudioOnly
                    && !prefs.hasActiveVideoFilters()
                    && !prefs.isStereoMono()
                    && !prefs.isSwAudioDecoder()
                    && audioDelayMs == 0L
                    && userMode != MediaProbeHelper.DECODER_SW
                    && userMode != MediaProbeHelper.DECODER_HW_PLUS
                    && shouldUseExoEngine(item.path, MediaProbeHelper.DECODER_HW)
                    && !(userMode == MediaProbeHelper.DECODER_AUTO
                            && item.duration > 0L
                            && item.duration <= 15_000L
                            && Math.max(item.width, item.height) > 0
                            && Math.max(item.width, item.height) < 1280);

            if (canFastStartExo) {
                updateMediaSessionMetadata(item);
                applyResolvedOrientation(item);
                startExoMediaInternal(item.path, item.path, item, null, seq, null, null);
                playerBgExec.execute(() -> {
                    MediaProbeHelper.ProbeInfo probe = MediaProbeHelper.probeMedia(this, item.path);
                    applyProbeToItem(item, probe);
                    PreloadedSubtitles preSubs = preloadSubtitlesForPath(item.path);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                        currentProbe = probe;
                        lastPreloadedSubs = preSubs;
                        if (item.duration > 0L && item.duration != totalLen) {
                            totalLen = item.duration;
                            seekBar.setMax((int) Math.max(1000L, item.duration));
                            tvRemainingTime.setText(formatEndTime(getCurrentPositionMs(), totalLen));
                        }
                        updateMediaSessionMetadata(item);
                        if (exoVideoWidth <= 0 || exoVideoHeight <= 0) {
                            applyResolvedOrientation(item);
                        }
                        if (probe != null && probe.isAudioOnly() && userMode == MediaProbeHelper.DECODER_AUTO) {
                            long pos = getCurrentPositionMs();
                            RestoreContext ctx = captureCurrentRestoreContext(pos, !isPausedByUser, MediaProbeHelper.DECODER_SW);
                            Boolean dp = applyResolvedOrientation(item);
                            startVlcMediaInternal(item.path, item.path, item, probe, seq, dp,
                                    MediaProbeHelper.DECODER_SW, preSubs, ctx);
                            return;
                        }
                        applyPreloadedSubtitlesIfNeeded(item.path, preSubs, seq);
                    });
                });
            } else {
                playerBgExec.execute(() -> {
                    MediaProbeHelper.ProbeInfo probe = MediaProbeHelper.probeMedia(this, item.path);
                    applyProbeToItem(item, probe);
                    PreloadedSubtitles preSubs = preloadSubtitlesForPath(item.path);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                        currentProbe = probe;
                        lastPreloadedSubs = preSubs;
                        if (item.duration > 0L) {
                            totalLen = item.duration;
                            seekBar.setMax((int) Math.max(1000L, item.duration));
                            tvRemainingTime.setText(formatEndTime(0, totalLen));
                        }
                        updateMediaSessionMetadata(item);
                        Boolean desiredPortrait = applyResolvedOrientation(item);
                        long itemDur = item.duration > 0L ? item.duration : (probe != null ? probe.durationMs : 0L);
                        long rawSaved = prefs.getPosition(item.path);
                        long backstep = PrefsManager.computeResumeBackstepMs(rawSaved, itemDur);
                        if (prefs.getResumeBehavior() == PrefsManager.RESUME_ASK
                                && !launchedFromResume
                                && backstep >= 3000L
                                && (itemDur <= 0L || backstep < itemDur - 1500L)) {
                            promptResumeDecision(item, probe, seq, desiredPortrait, preSubs, backstep);
                        } else {
                            startMediaInternal(item.path, item.path, item, probe, seq, desiredPortrait, null, preSubs, null);
                        }
                    });
                });
            }
        } else {
            finish();
        }
    }

    private void applyPreloadedSubtitlesIfNeeded(String keyPath, @Nullable PreloadedSubtitles preSubs, int seq) {
        if (preSubs == null || preSubs.files == null || preSubs.files.isEmpty()) return;
        if (usingExternalSubtitle || isFinishing() || isDestroyed() || seq != playbackSeq) return;
        String savedSubSpec = keyPath != null ? prefs.getSavedSubTrackSpec(keyPath) : null;
        if (savedSubSpec != null && !savedSubSpec.startsWith("EXT_PRE:")) return;
        File chosenFile = null;
        if (savedSubSpec != null && savedSubSpec.startsWith("EXT_PRE:")) {
            String wantName = savedSubSpec.substring("EXT_PRE:".length());
            for (File pf : preSubs.files) {
                if (wantName.equals(pf.getName())) { chosenFile = pf; break; }
            }
        }
        if (chosenFile != null && chosenFile != preSubs.primaryFile) {
            final File targetPre = chosenFile;
            playerBgExec.execute(() -> {
                List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(targetPre, prefs.getSubEncoding());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != playbackSeq || usingExternalSubtitle) return;
                    if (!parsed.isEmpty()) {
                        activeExternalCues = parsed;
                        externalSubtitleName = targetPre.getName();
                        usingExternalSubtitle = true;
                        disableEmbeddedSubtitleTrack();
                    }
                });
            });
        } else if (preSubs.primaryCues != null && !preSubs.primaryCues.isEmpty() && preSubs.primaryFile != null) {
            activeExternalCues = preSubs.primaryCues;
            externalSubtitleName = preSubs.primaryFile.getName();
            usingExternalSubtitle = true;
            disableEmbeddedSubtitleTrack();
        }
    }

    private void promptResumeDecision(
            VideoItem item,
            @Nullable MediaProbeHelper.ProbeInfo probe,
            int seq,
            Boolean desiredPortrait,
            @Nullable PreloadedSubtitles preSubs,
            long savedPosMs) {
        final int token = beginModal();
        final boolean[] decided = {false};
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Resume playback?")
                .setMessage("Continue \"" + (item.title != null ? item.title : "Video") + "\" from " + fmt(savedPosMs) + "?")
                .setPositiveButton("Resume", (d, w) -> {
                    decided[0] = true;
                    if (seq != playbackSeq || isFinishing() || isDestroyed()) return;
                    RestoreContext ctx = new RestoreContext(
                            savedPosMs, true, ratioMode, zoomScale, videoRotationDeg, isMirrored,
                            audioDelayMs, subDelayMs, true, -1, null, null, false, preSubs);
                    startMediaInternal(item.path, item.path, item, probe, seq, desiredPortrait, null, preSubs, ctx);
                    showStartOverPillIfNeeded();
                })
                .setNegativeButton("Start over", (d, w) -> {
                    decided[0] = true;
                    if (seq != playbackSeq || isFinishing() || isDestroyed()) return;
                    prefs.savePosition(item.path, 0L);
                    RestoreContext ctx = new RestoreContext(
                            0L, true, ratioMode, zoomScale, videoRotationDeg, isMirrored,
                            audioDelayMs, subDelayMs, false, -1, null, null, false, preSubs);
                    startMediaInternal(item.path, item.path, item, probe, seq, desiredPortrait, null, preSubs, ctx);
                })
                .setOnCancelListener(d -> {
                    if (!decided[0] && seq == playbackSeq && !isFinishing() && !isDestroyed()) {
                        RestoreContext ctx = new RestoreContext(
                                savedPosMs, true, ratioMode, zoomScale, videoRotationDeg, isMirrored,
                                audioDelayMs, subDelayMs, true, -1, null, null, false, preSubs);
                        startMediaInternal(item.path, item.path, item, probe, seq, desiredPortrait, null, preSubs, ctx);
                        showStartOverPillIfNeeded();
                    }
                }));
        registerActiveDialog(dlg);
        dlg.setOnDismissListener(d -> endModal(token));
    }

    private static void applyProbeToItem(VideoItem item, @Nullable MediaProbeHelper.ProbeInfo probe) {
        if (item == null || probe == null) return;
        if (probe.width > 0 && probe.height > 0) {
            item.width = probe.width;
            item.height = probe.height;
        }
        if (probe.durationMs > 0L && item.duration <= 0L) item.duration = probe.durationMs;
        if (!probe.videoCodec.isEmpty()) item.videoCodec = probe.videoCodec;
        if (!probe.audioCodec.isEmpty()) item.audioCodec = probe.audioCodec;
        if (probe.frameRate > 0f) item.frameRate = probe.frameRate;
        if (probe.bitrate > 0) item.bitrate = probe.bitrate;
        if (probe.audioChannels > 0) item.audioChannels = probe.audioChannels;
        if (probe.audioSampleRate > 0) item.audioSampleRate = probe.audioSampleRate;
        item.orientationVerified = true;
    }

    private RestoreContext captureCurrentRestoreContext(long posMs, boolean autoPlay, int forcedDecoder) {
        return new RestoreContext(
                posMs, autoPlay, ratioMode, zoomScale, videoRotationDeg, isMirrored,
                audioDelayMs, subDelayMs, startOverAvailable, forcedDecoder,
                activeExternalCues, externalSubtitleName, usingExternalSubtitle, lastPreloadedSubs);
    }

    private boolean isCurrentMediaAudioOnly() {
        VideoItem cur = getCurrentItem();
        if (cur != null && cur.isAudioOnly) return true;
        return currentProbe != null && currentProbe.isAudioOnly();
    }

    private void startDecoderSlot(int slot, VideoItem cur, String playPath, @Nullable RestoreContext ctx) {
        Boolean dp = applyResolvedOrientation(cur);
        String keyP = resolveKeyPath(cur);
        if (slot == MediaProbeHelper.SLOT_EXO_HW) {
            activeDecoder = MediaProbeHelper.DECODER_HW;
            startExoMediaInternal(playPath, keyP, cur, currentProbe, ++playbackSeq, lastPreloadedSubs, ctx);
        } else {
            int vlcDec = MediaProbeHelper.decoderForSlot(slot);
            activeDecoder = vlcDec;
            startVlcMediaInternal(playPath, keyP, cur, currentProbe, ++playbackSeq, dp, vlcDec, lastPreloadedSubs, ctx);
        }
    }

    private boolean triggerNextDecoderFallback(String reason) {
        if (isFinishing() || isDestroyed()) return false;
        VideoItem cur = getCurrentItem();
        if (cur == null) return false;
        String playPath = resolvePlayPath(cur);
        if (playPath == null || playPath.isEmpty()) return false;

        int nextSlot = MediaProbeHelper.nextFallbackSlot(activeEngineSlot, triedDecoderSlotsMask);
        if (nextSlot < 0) {
            fallbackAttempted = true;
            return false;
        }
        triedDecoderSlotsMask |= (1 << activeEngineSlot);
        fallbackAttempted = true;

        long pos = getCurrentPositionMs();
        if (pos <= 0L && !pendingResumeApplied && pendingResumeMs > 0L) {
            pos = pendingResumeMs;
        }
        boolean wantPlay = !isPausedByUser && !isEnded;
        RestoreContext ctx = captureCurrentRestoreContext(pos, wantPlay, MediaProbeHelper.decoderForSlot(nextSlot));
        startDecoderSlot(nextSlot, cur, playPath, ctx);
        showHud("Switched to " + MediaProbeHelper.slotLabel(nextSlot));
        return true;
    }

    private void startMediaInternal(
            String playPath,
            String keyPath,
            VideoItem item,
            @Nullable MediaProbeHelper.ProbeInfo probe,
            int seq,
            Boolean desiredPortrait,
            @Nullable Integer forcedDecoderOverride,
            @Nullable PreloadedSubtitles preSubs,
            @Nullable RestoreContext restoreCtx) {
        activePlayPath = playPath;
        long itemDuration = item != null ? item.duration : (probe != null ? probe.durationMs : 0L);
        int fileOverride = keyPath != null ? prefs.getFileDecoderMode(keyPath) : -1;
        int userMode = fileOverride >= 0 ? fileOverride : decoderMode;
        int resolvedDecoder;
        if (forcedDecoderOverride != null) resolvedDecoder = forcedDecoderOverride;
        else if (restoreCtx != null && restoreCtx.forcedDecoder > 0) resolvedDecoder = restoreCtx.forcedDecoder;
        else resolvedDecoder = MediaProbeHelper.resolveAutoDecoderDecision(userMode, probe, itemDuration, prefs.hasActiveVideoFilters());
        activeDecoder = resolvedDecoder;

        if (shouldUseExoEngine(playPath, resolvedDecoder) && forcedDecoderOverride == null) {
            startExoMediaInternal(playPath, keyPath, item, probe, seq, preSubs, restoreCtx);
        } else {
            startVlcMediaInternal(playPath, keyPath, item, probe, seq, desiredPortrait, forcedDecoderOverride, preSubs, restoreCtx);
        }
    }

    private void startExoMediaInternal(
            String playPath,
            String keyPath,
            VideoItem item,
            @Nullable MediaProbeHelper.ProbeInfo probe,
            int seq,
            @Nullable PreloadedSubtitles preSubs,
            @Nullable RestoreContext restoreCtx) {
        switchToEngine(ENGINE_EXO);
        if (exoPlayer == null) return;
        activeDecoder = MediaProbeHelper.DECODER_HW;
        activeEngineSlot = MediaProbeHelper.SLOT_EXO_HW;
        triedDecoderSlotsMask |= (1 << MediaProbeHelper.SLOT_EXO_HW);
        exoBufferingWatchdogExtended = false;

        handler.removeCallbacks(pendingPausedFramePauseRun);
        handler.removeCallbacks(seekFlushRun);
        handler.removeCallbacks(hwFallbackWatchdogRun);
        handler.removeCallbacks(audioFallbackWatchdogRun);
        seekCoordinator.reset();
        isEnded = false;
        exoMediaEnded = false;
        leftToBackground = false;
        resumeAfterBackground = false;
        activeKeyPath = keyPath;
        savedExoTracksApplied = false;
        voutReceived = false;
        autoLangApplied = false;

        if (restoreCtx != null) {
            isPausedByUser = !restoreCtx.autoPlay;
            pendingPausedFrameRefresh = !restoreCtx.autoPlay;
            ratioMode = restoreCtx.ratioMode;
            zoomScale = restoreCtx.zoomScale;
            videoRotationDeg = restoreCtx.rotationDeg;
            isMirrored = restoreCtx.mirrored;
            audioDelayMs = restoreCtx.audioDelayMs;
            subDelayMs = restoreCtx.subDelayMs;
            startOverAvailable = restoreCtx.startOverAvailable;
            activeExternalCues = restoreCtx.externalCues;
            externalSubtitleName = restoreCtx.externalSubtitleName;
            usingExternalSubtitle = restoreCtx.usingExternalSubtitle;
            if (preSubs == null) preSubs = restoreCtx.preloadedSubs;
        } else {
            isPausedByUser = false;
            pendingPausedFrameRefresh = false;
            activeExternalCues = null;
            externalSubtitleName = null;
            usingExternalSubtitle = false;
            if (subtitleOverlay != null) subtitleOverlay.setSubtitleText("");
        }

        String savedSubSpec = keyPath != null ? prefs.getSavedSubTrackSpec(keyPath) : null;
        if (restoreCtx == null && savedSubSpec != null && savedSubSpec.startsWith("EXT_FILE:")) {
            restoreSavedExternalSubFileAsync(savedSubSpec.substring("EXT_FILE:".length()), seq);
        } else if (preSubs != null && preSubs.files != null && !preSubs.files.isEmpty()) {
            boolean allowAutoPreSub = savedSubSpec == null || savedSubSpec.startsWith("EXT_PRE:");
            if (allowAutoPreSub && (restoreCtx == null || !restoreCtx.usingExternalSubtitle)) {
                File chosenFile = null;
                if (savedSubSpec != null && savedSubSpec.startsWith("EXT_PRE:")) {
                    String wantName = savedSubSpec.substring("EXT_PRE:".length());
                    for (File pf : preSubs.files) {
                        if (wantName.equals(pf.getName())) { chosenFile = pf; break; }
                    }
                }
                if (chosenFile != null && chosenFile != preSubs.primaryFile) {
                    final File targetPre = chosenFile;
                    playerBgExec.execute(() -> {
                        List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(targetPre, prefs.getSubEncoding());
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                            if (!parsed.isEmpty()) {
                                activeExternalCues = parsed;
                                externalSubtitleName = targetPre.getName();
                                usingExternalSubtitle = true;
                                disableEmbeddedSubtitleTrack();
                            }
                        });
                    });
                } else if (preSubs.primaryCues != null && !preSubs.primaryCues.isEmpty() && preSubs.primaryFile != null) {
                    activeExternalCues = preSubs.primaryCues;
                    externalSubtitleName = preSubs.primaryFile.getName();
                    usingExternalSubtitle = true;
                }
            }
        }

        long itemDuration = item != null ? item.duration : (probe != null ? probe.durationMs : 0L);
        if (restoreCtx != null) {
            pendingResumeApplied = false;
            pendingResumeMs = Math.max(0L, restoreCtx.posMs);
            resumeSeekPending = pendingResumeMs > 0L && (itemDuration <= 0L || pendingResumeMs < itemDuration - 1000L);
        } else {
            boolean allowResume = prefs.getResumeBehavior() != PrefsManager.RESUME_START_OVER;
            long rawSaved = (allowResume && keyPath != null) ? prefs.getPosition(keyPath) : 0L;
            pendingResumeApplied = false;
            pendingResumeMs = PrefsManager.computeResumeBackstepMs(rawSaved, itemDuration);
            resumeSeekPending = pendingResumeMs > 0L && (itemDuration <= 0L || pendingResumeMs < itemDuration - 1500L);
            startOverAvailable = resumeSeekPending;
        }

        hasStartedPlayback = true;
        applyExoPreferredLanguages();

        boolean isVaultStream = playPath.startsWith(VaultCipherDataSource.SCHEME + "://");
        Uri mediaUri = (isVaultStream || playPath.startsWith("content://"))
                ? Uri.parse(playPath) : Uri.fromFile(new File(playPath));
        MediaItem mediaItem = new MediaItem.Builder().setUri(mediaUri).build();
        long initStartPos = (resumeSeekPending && pendingResumeMs > 0L) ? pendingResumeMs : 0L;
        if (initStartPos > 0L) {
            pendingResumeApplied = true;
            resumeSeekPending = false;
            updateSeekUi(initStartPos, Math.max(totalLen, itemDuration));
        }

        if (item != null && item.width > 0 && item.height > 0) {
            exoVideoWidth = item.width;
            exoVideoHeight = item.height;
            exoPixelRatio = 1.0f;
            resizeExoTextureView();
        }
        attachActiveExoOutputSurface();
        applyVideoTransform();
        applySpeedToActiveEngine();
        syncMuteUiOnly();
        updateDecoderBadgeUi();
        updateSpeedBadgeUi();

        if (isVaultStream) {
            MediaSource vaultSource = new ProgressiveMediaSource.Factory(new VaultCipherDataSource.Factory(vaultManager))
                    .createMediaSource(mediaItem);
            exoPlayer.setMediaSource(vaultSource, initStartPos);
        } else {
            exoPlayer.setMediaItem(mediaItem, initStartPos);
        }
        exoPlayer.prepare();
        syncAudioFocusPolicy(!isPausedByUser);
        syncExoAudioEffects();
        exoPlayer.setPlayWhenReady(!isPausedByUser || pendingPausedFrameRefresh);
        if (btnPlayPause != null) btnPlayPause.setImageResource(isPausedByUser ? R.drawable.ic_play : R.drawable.ic_pause);
        updateMediaSessionState(isPausedByUser ? PlaybackState.STATE_PAUSED : PlaybackState.STATE_PLAYING);
        syncStateToEngineHolder();

        if (!isPausedByUser && !pendingPausedFrameRefresh) {
            if (!isCurrentMediaAudioOnly()) {
                handler.removeCallbacks(hwFallbackWatchdogRun);
                handler.postDelayed(hwFallbackWatchdogRun, 2200L);
            }
            handler.removeCallbacks(audioFallbackWatchdogRun);
            handler.postDelayed(audioFallbackWatchdogRun, 2400L);
        }

        if (restoreCtx == null) {
            if (!isModalOpen) hideControlsImmediately();
            showStartOverPillIfNeeded();
        }
    }

    private void startVlcMediaInternal(
            String playPath,
            String keyPath,
            VideoItem item,
            @Nullable MediaProbeHelper.ProbeInfo probe,
            int seq,
            Boolean desiredPortrait,
            @Nullable Integer forcedDecoderOverride,
            @Nullable PreloadedSubtitles preSubs,
            @Nullable RestoreContext restoreCtx) {
        switchToEngine(ENGINE_VLC);
        if (forcedDecoderOverride != null) activeDecoder = forcedDecoderOverride;
        int vlcSlot = MediaProbeHelper.slotForDecoder(activeDecoder, false);
        activeEngineSlot = vlcSlot;
        triedDecoderSlotsMask |= (1 << vlcSlot);
        if (mLibVLC == null || mMediaPlayer == null) {
            if (!triggerNextDecoderFallback("vlc_init_failed")) {
                Toast.makeText(this, "Cannot open media", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        try {
            handler.removeCallbacks(pendingPausedFramePauseRun);
            handler.removeCallbacks(seekFlushRun);
            handler.removeCallbacks(hwFallbackWatchdogRun);
            handler.removeCallbacks(audioFallbackWatchdogRun);
            seekCoordinator.reset();
            isEnded = false;
            leftToBackground = false;
            resumeAfterBackground = false;
            resumeSeekPending = false;
            activeKeyPath = keyPath;
            savedExoTracksApplied = false;
            voutReceived = false;
            autoLangApplied = false;

            if (restoreCtx != null) {
                isPausedByUser = !restoreCtx.autoPlay;
                pendingPausedFrameRefresh = !restoreCtx.autoPlay;
                ratioMode = restoreCtx.ratioMode;
                zoomScale = restoreCtx.zoomScale;
                videoRotationDeg = restoreCtx.rotationDeg;
                isMirrored = restoreCtx.mirrored;
                audioDelayMs = restoreCtx.audioDelayMs;
                subDelayMs = restoreCtx.subDelayMs;
                startOverAvailable = restoreCtx.startOverAvailable;
                activeExternalCues = restoreCtx.externalCues;
                externalSubtitleName = restoreCtx.externalSubtitleName;
                usingExternalSubtitle = restoreCtx.usingExternalSubtitle;
                if (preSubs == null) preSubs = restoreCtx.preloadedSubs;
            } else {
                isPausedByUser = false;
                pendingPausedFrameRefresh = false;
                activeExternalCues = null;
                externalSubtitleName = null;
                usingExternalSubtitle = false;
                if (subtitleOverlay != null) subtitleOverlay.setSubtitleText("");
            }

            if (hasStartedPlayback && mMediaPlayer.isPlaying()) {
                try { mMediaPlayer.setVolume(0); mMediaPlayer.stop(); } catch (Exception ignored) {}
            }
            hasStartedPlayback = true;
            if (mCurrentMedia != null) {
                try { mCurrentMedia.release(); } catch (Exception ignored) {}
                mCurrentMedia = null;
            }
            if (!mMediaPlayer.getVLCVout().areViewsAttached() && mVideoLayout != null) {
                mMediaPlayer.attachViews(mVideoLayout, null, true, true);
            }

            boolean isVaultStream = playPath.startsWith(VaultCipherDataSource.SCHEME + "://");
            Media media;
            if (isVaultStream && item != null && item.isVaultItem) {
                NexaPlaybackEngineHolder.get().closeActiveVaultPfd();
                android.os.ParcelFileDescriptor pfd = vaultManager.openStreamingPipe(item);
                if (pfd == null) {
                    if (!triggerNextDecoderFallback("vault_pipe_failed")) {
                        Toast.makeText(this, "Cannot decrypt private video", Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                NexaPlaybackEngineHolder.get().setActiveVaultPfd(pfd);
                media = new Media(mLibVLC, pfd.getFileDescriptor());
            } else {
                media = playPath.startsWith("content://")
                        ? new Media(mLibVLC, Uri.parse(playPath))
                        : new Media(mLibVLC, playPath);
            }
            media.addOption(":file-caching=250");
            media.addOption(":network-caching=600");
            media.addOption(":input-fast-seek");
            if (prefs.isPitchPreserveSpeed() && Math.abs(currentSpeed - 1.0f) >= 0.01f) media.addOption(":audio-time-stretch");
            else media.addOption(":no-audio-time-stretch");

            long itemDuration = item != null ? item.duration : (probe != null ? probe.durationMs : 0L);
            if (activeDecoder == MediaProbeHelper.DECODER_SW) {
                media.setHWDecoderEnabled(false, false);
                media.addOption(":avcodec-threads=4");
            } else if (activeDecoder == MediaProbeHelper.DECODER_HW_PLUS) {
                media.setHWDecoderEnabled(true, true);
            } else {
                media.setHWDecoderEnabled(true, false);
            }
            updateDecoderBadgeUi();

            if (restoreCtx != null) {
                pendingResumeApplied = false;
                pendingResumeMs = Math.max(0L, restoreCtx.posMs);
                resumeSeekPending = pendingResumeMs > 0L && (itemDuration <= 0L || pendingResumeMs < itemDuration - 1000L);
            } else {
                boolean allowResume = prefs.getResumeBehavior() != PrefsManager.RESUME_START_OVER;
                long rawSaved = (allowResume && keyPath != null) ? prefs.getPosition(keyPath) : 0L;
                pendingResumeApplied = false;
                pendingResumeMs = PrefsManager.computeResumeBackstepMs(rawSaved, itemDuration);
                resumeSeekPending = pendingResumeMs > 0L && (itemDuration <= 0L || pendingResumeMs < itemDuration - 1500L);
                startOverAvailable = resumeSeekPending;
            }
            if (resumeSeekPending && pendingResumeMs >= 2000L && playPath != null
                    && !playPath.startsWith("content://") && !isVaultStream) {
                media.addOption(":start-time=" + String.format(Locale.US, "%.3f", pendingResumeMs / 1000.0));
            }

            mCurrentMedia = media;
            mMediaPlayer.setMedia(media);
            if (restoreCtx != null && restoreCtx.pendingAudioSlaveUri != null) {
                try {
                    mMediaPlayer.addSlave(Media.Slave.Type.Audio, restoreCtx.pendingAudioSlaveUri, true);
                } catch (Exception ignored) {}
            }

            String savedSubSpec = keyPath != null ? prefs.getSavedSubTrackSpec(keyPath) : null;
            if (restoreCtx == null && savedSubSpec != null && savedSubSpec.startsWith("EXT_FILE:")) {
                restoreSavedExternalSubFileAsync(savedSubSpec.substring("EXT_FILE:".length()), seq);
            } else if (preSubs != null && preSubs.files != null && !preSubs.files.isEmpty()) {
                boolean allowAutoPreSub = savedSubSpec == null || savedSubSpec.startsWith("EXT_PRE:");
                if (allowAutoPreSub && (restoreCtx == null || !restoreCtx.usingExternalSubtitle)) {
                    File chosenFile = null;
                    if (savedSubSpec != null && savedSubSpec.startsWith("EXT_PRE:")) {
                        String wantName = savedSubSpec.substring("EXT_PRE:".length());
                        for (File pf : preSubs.files) {
                            if (wantName.equals(pf.getName())) { chosenFile = pf; break; }
                        }
                    }
                    if (chosenFile != null && chosenFile != preSubs.primaryFile) {
                        final File targetPre = chosenFile;
                        playerBgExec.execute(() -> {
                            List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(targetPre, prefs.getSubEncoding());
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                                if (!parsed.isEmpty()) {
                                    activeExternalCues = parsed;
                                    externalSubtitleName = targetPre.getName();
                                    usingExternalSubtitle = true;
                                    disableEmbeddedSubtitleTrack();
                                    updateOverlaySubtitleAt(getCurrentPositionMs());
                                    scheduleVlcSubtitleTickIfNeeded();
                                }
                            });
                        });
                    } else if (preSubs.primaryCues != null && !preSubs.primaryCues.isEmpty() && preSubs.primaryFile != null) {
                        activeExternalCues = preSubs.primaryCues;
                        externalSubtitleName = preSubs.primaryFile.getName();
                        usingExternalSubtitle = true;
                    }
                }
            }

            attachVlcListener(seq);
            startEmbeddedSubtitleExtractionForVlc(playPath, seq);
            applyRatioMode();
            applyVideoTransform();
            applySpeedToActiveEngine();
            if (audioDelayMs != 0L) try { mMediaPlayer.setAudioDelay(audioDelayMs * 1000L); } catch (Exception ignored) {}
            if (subDelayMs != 0L) try { mMediaPlayer.setSpuDelay(subDelayMs * 1000L); } catch (Exception ignored) {}

            applyVlcBoostAndEqualizer();
            try { mMediaPlayer.setVolume((pendingPausedFrameRefresh || isMuted) ? 0 : volumeBoost); } catch (Exception ignored) {}
            syncMuteUiOnly();
            syncStateToEngineHolder();
            if (resumeSeekPending && pendingResumeMs > 0L) updateSeekUi(pendingResumeMs, Math.max(totalLen, itemDuration));

            scheduleVlcPlayWhenSurfaceReady(seq, desiredPortrait);
            if (restoreCtx == null) {
                if (!isModalOpen) hideControlsImmediately();
                showStartOverPillIfNeeded();
            }
        } catch (Exception e) {
            if (!triggerNextDecoderFallback("vlc_open_error")) {
                Toast.makeText(this, "Cannot open media", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void scheduleVlcPlayWhenSurfaceReady(final int seq, final Boolean desiredPortrait) {
        final long startedWaitingAt = SystemClock.elapsedRealtime();
        final boolean[] started = {false};
        pendingPlayStartRun = new Runnable() {
            @Override public void run() {
                if (started[0] || isFinishing() || isDestroyed() || mMediaPlayer == null
                        || seq != playbackSeq || activeEngine != ENGINE_VLC) return;
                boolean attached = mMediaPlayer.getVLCVout().areViewsAttached();
                int lw = mVideoLayout != null ? mVideoLayout.getWidth() : 0;
                int lh = mVideoLayout != null ? mVideoLayout.getHeight() : 0;
                long waited = SystemClock.elapsedRealtime() - startedWaitingAt;
                boolean orientationMatches = desiredPortrait == null
                        || (desiredPortrait ? lh >= lw : lw >= lh)
                        || waited >= 120L;
                if ((attached && surfacesCreated && lw > 0 && lh > 0 && orientationMatches) || waited >= 220L) {
                    started[0] = true;
                    if (pendingPlayStartRun == this) pendingPlayStartRun = null;
                    if (!attached && mVideoLayout != null) mMediaPlayer.attachViews(mVideoLayout, null, true, true);
                    if (lw > 0 && lh > 0) mMediaPlayer.getVLCVout().setWindowSize(lw, lh);
                    mMediaPlayer.updateVideoSurfaces();
                    if (!pendingPausedFrameRefresh && !isPausedByUser) {
                        syncAudioFocusPolicy(true);
                    }
                    mMediaPlayer.play();
                    if (!isPausedByUser && !pendingPausedFrameRefresh) {
                        if (!isCurrentMediaAudioOnly()) {
                            handler.removeCallbacks(hwFallbackWatchdogRun);
                            handler.postDelayed(hwFallbackWatchdogRun, 1600L);
                        }
                        handler.removeCallbacks(audioFallbackWatchdogRun);
                        handler.postDelayed(audioFallbackWatchdogRun, 2400L);
                    }
                } else {
                    handler.postDelayed(this, 16L);
                }
            }
        };
        if (mVideoLayout != null) mVideoLayout.post(pendingPlayStartRun);
        else pendingPlayStartRun.run();
    }

    private void checkHwFallbackWatchdog() {
        if (isFinishing() || isDestroyed() || voutReceived || isPausedByUser || isEnded) return;
        if (isCurrentMediaAudioOnly()) return;
        if (activeEngine == ENGINE_EXO) {
            if (exoPlayer == null) return;
            Tracks currentTracks = exoPlayer.getCurrentTracks();
            if (exoVideoWidth == 0 && exoVideoHeight == 0 && !currentTracks.getGroups().isEmpty()) {
                boolean hasVideoTrack = false;
                for (Tracks.Group g : currentTracks.getGroups()) {
                    if (g.getType() == C.TRACK_TYPE_VIDEO) {
                        hasVideoTrack = true;
                        break;
                    }
                }
                if (!hasVideoTrack) return;
            }
            if (exoPlayer.getPlaybackState() == Player.STATE_BUFFERING && !exoBufferingWatchdogExtended) {
                exoBufferingWatchdogExtended = true;
                handler.postDelayed(hwFallbackWatchdogRun, 1500L);
                return;
            }
            triggerNextDecoderFallback("exo_no_vout");
            return;
        }
        if (mMediaPlayer == null) return;
        try {
            if (mMediaPlayer.getVideoTracksCount() <= 0 && (currentProbe == null || !currentProbe.hasVideo)) {
                return;
            }
        } catch (Exception ignored) {}
        triggerNextDecoderFallback("vlc_no_vout");
    }

    private void checkAudioFallbackWatchdog() {
        if (isFinishing() || isDestroyed() || isPausedByUser || isEnded || isMuted) return;
        String savedAud = activeKeyPath != null ? prefs.getSavedAudioTrackSpec(activeKeyPath) : null;
        if ("DISABLE".equals(savedAud)) return;
        boolean expectedAudio = currentProbe != null && currentProbe.hasAudio;
        if (activeEngine == ENGINE_EXO) {
            if (exoPlayer == null) return;
            if (exoPlayer.getPlaybackState() == Player.STATE_BUFFERING) {
                handler.postDelayed(audioFallbackWatchdogRun, 1500L);
                return;
            }
            Tracks currentTracks = exoPlayer.getCurrentTracks();
            boolean hasAudioGroup = false;
            boolean hasSupportedAudio = false;
            for (Tracks.Group g : currentTracks.getGroups()) {
                if (g.getType() == C.TRACK_TYPE_AUDIO) {
                    hasAudioGroup = true;
                    if (g.isSupported()) {
                        hasSupportedAudio = true;
                        break;
                    }
                }
            }
            if ((hasAudioGroup && !hasSupportedAudio)
                    || ((expectedAudio || hasAudioGroup) && exoPlayer.getAudioFormat() == null)) {
                triggerNextDecoderFallback("exo_no_audio");
            }
            return;
        }
        if (mMediaPlayer == null) return;
        try {
            int aCount = mMediaPlayer.getAudioTracksCount();
            IMedia.Stats st = mCurrentMedia != null ? mCurrentMedia.getStats() : null;
            if (expectedAudio && (aCount <= 0 || (st != null && st.decodedVideo > 15 && st.decodedAudio == 0))) {
                triggerNextDecoderFallback("vlc_no_audio");
            }
        } catch (Exception ignored) {}
    }

    private void attachVlcListener(final int seq) {
        if (mMediaPlayer == null) return;
        mMediaPlayer.setEventListener(ev -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || mMediaPlayer == null || seq != playbackSeq || activeEngine != ENGINE_VLC) return;
            if (ev.type == MediaPlayer.Event.LengthChanged) {
                long len = ev.getLengthChanged();
                if (len > 0) {
                    totalLen = len;
                    seekBar.setMax((int) len);
                    tvRemainingTime.setText(formatEndTime(0, len));
                }
            } else if (ev.type == MediaPlayer.Event.TimeChanged) {
                long t = ev.getTimeChanged();
                long now = SystemClock.elapsedRealtime();
                if (abStartMs >= 0L && abEndMs > abStartMs + 500L && t >= abEndMs) {
                    requestSeek(abStartMs, true, true, true);
                    t = abStartMs;
                }
                if ((usingExternalSubtitle && activeExternalCues != null)
                        || (activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap)) {
                    updateOverlaySubtitleAt(t);
                }
                if (seekCoordinator.shouldIgnoreTimeChanged(t, now)) return;
                if (!isDraggingSeek) {
                    seekBar.setProgress((int) t);
                    tvCurrentTime.setText(fmt(t));
                    tvRemainingTime.setText(formatEndTime(t, totalLen));
                }
            } else if (ev.type == MediaPlayer.Event.Playing) {
                isEnded = false;
                if (!pendingPausedFrameRefresh) {
                    isPausedByUser = false;
                    syncAudioFocusPolicy(true);
                    btnPlayPause.setImageResource(R.drawable.ic_pause);
                    updateMediaSessionState(PlaybackState.STATE_PLAYING);
                }
                applyVlcPreferredLanguages();
                long len = Math.max(totalLen, mMediaPlayer.getLength());
                if (len > 0 && len != totalLen) {
                    totalLen = len;
                    seekBar.setMax((int) len);
                }
                if (!pendingResumeApplied && pendingResumeMs > 0L && (len <= 0 || pendingResumeMs < len - 1000L)) {
                    pendingResumeApplied = true;
                    resumeSeekPending = false;
                    long curT = Math.max(0L, mMediaPlayer.getTime());
                    if (Math.abs(curT - pendingResumeMs) > 2500L) {
                        mMediaPlayer.setTime(pendingResumeMs, true);
                    }
                }
                scheduleVlcSubtitleTickIfNeeded();
                syncStateToEngineHolder();
                updatePipParams();
            } else if (ev.type == MediaPlayer.Event.Paused) {
                handler.removeCallbacks(vlcSubtitleTickRun);
                isPausedByUser = true;
                btnPlayPause.setImageResource(R.drawable.ic_play);
                updateMediaSessionState(PlaybackState.STATE_PAUSED);
                syncStateToEngineHolder();
                updatePipParams();
            } else if (ev.type == MediaPlayer.Event.EndReached) {
                handlePlaybackEnded();
            } else if (ev.type == MediaPlayer.Event.Vout && ev.getVoutCount() > 0) {
                voutReceived = true;
                handler.removeCallbacks(hwFallbackWatchdogRun);
                if (pendingPausedFrameRefresh) {
                    pendingPausedFrameRefresh = false;
                    try { mMediaPlayer.pause(); } catch (Exception ignored) {}
                    isPausedByUser = true;
                    if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_play);
                    updateMediaSessionState(PlaybackState.STATE_PAUSED);
                }
                Media.VideoTrack vt = mMediaPlayer.getCurrentVideoTrack();
                if (vt != null && vt.width > 0 && vt.height > 0) {
                    int vw = vt.width, vh = vt.height;
                    if (vt.orientation == Media.VideoTrack.Orientation.LeftTop
                            || vt.orientation == Media.VideoTrack.Orientation.LeftBottom
                            || vt.orientation == Media.VideoTrack.Orientation.RightTop
                            || vt.orientation == Media.VideoTrack.Orientation.RightBottom) {
                        int tmp = vw; vw = vh; vh = tmp;
                    }
                    updateItemDimensionsFromEngine(vw, vh);
                    updatePipParams();
                }
            } else if (ev.type == MediaPlayer.Event.EncounteredError) {
                handler.removeCallbacks(hwFallbackWatchdogRun);
                if (!triggerNextDecoderFallback("vlc_error")) {
                    Toast.makeText(this, "Playback error — format not supported", Toast.LENGTH_SHORT).show();
                }
            }
        }));
    }

    private void applyVlcPreferredLanguages() {
        if (autoLangApplied || mMediaPlayer == null) return;
        autoLangApplied = true;
        String savedAud = activeKeyPath != null ? prefs.getSavedAudioTrackSpec(activeKeyPath) : null;
        if ("DISABLE".equals(savedAud)) {
            try { mMediaPlayer.setAudioTrack(-1); } catch (Exception ignored) {}
        } else if (savedAud != null) {
            MediaPlayer.TrackDescription[] tracks = mMediaPlayer.getAudioTracks();
            int matchId = findMatchingVlcTrackId(tracks, savedAud);
            if (matchId >= 0 && mMediaPlayer.getAudioTrack() != matchId) {
                mMediaPlayer.setAudioTrack(matchId);
            }
        } else {
            String alang = prefs.getPreferredAudioLang().trim().toLowerCase(Locale.US);
            if (!alang.isEmpty()) {
                int curAudioId = mMediaPlayer.getAudioTrack();
                MediaPlayer.TrackDescription[] tracks = mMediaPlayer.getAudioTracks();
                if (tracks != null) {
                    for (MediaPlayer.TrackDescription td : tracks) {
                        if (td.id >= 0 && td.name != null && td.name.toLowerCase(Locale.US).contains(alang)) {
                            if (curAudioId != td.id) mMediaPlayer.setAudioTrack(td.id);
                            break;
                        }
                    }
                }
            }
        }

        String savedSub = activeKeyPath != null ? prefs.getSavedSubTrackSpec(activeKeyPath) : null;
        if (usingExternalSubtitle || "DISABLE".equals(savedSub)) {
            activeEmbeddedSubTrack = null;
            overlayEmbeddedSpuId = -1;
            try { mMediaPlayer.setSpuTrack(-1); } catch (Exception ignored) {}
            return;
        }
        int chosenSpuId = mMediaPlayer.getSpuTrack();
        if (savedSub != null && !savedSub.startsWith("EXT_")) {
            MediaPlayer.TrackDescription[] tracks = mMediaPlayer.getSpuTracks();
            int matchId = findMatchingVlcTrackId(tracks, savedSub);
            if (matchId >= 0) {
                chosenSpuId = matchId;
            }
        } else {
            String slang = prefs.getPreferredSubLang().trim().toLowerCase(Locale.US);
            if (!slang.isEmpty()) {
                MediaPlayer.TrackDescription[] tracks = mMediaPlayer.getSpuTracks();
                if (tracks != null) {
                    for (MediaPlayer.TrackDescription td : tracks) {
                        if (td.id >= 0 && td.name != null && td.name.toLowerCase(Locale.US).contains(slang)) {
                            chosenSpuId = td.id;
                            break;
                        }
                    }
                }
            }
        }
        if (chosenSpuId >= 0) {
            activateVlcSpuTrackForOverlayOrNative(chosenSpuId);
        }
    }

    private void cancelEmbeddedSubtitleExtraction(boolean clearTracks) {
        handler.removeCallbacks(vlcSubtitleTickRun);
        if (subExtractionHandle != null) {
            subExtractionHandle.cancel();
            subExtractionHandle = null;
        }
        activeEmbeddedSubTrack = null;
        overlayEmbeddedSpuId = -1;
        if (clearTracks) {
            extractedEmbeddedSubTracks = Collections.emptyList();
            extractedEmbeddedPath = null;
        }
    }

    private void startEmbeddedSubtitleExtractionForVlc(@Nullable String playPath, int seq) {
        startEmbeddedSubtitleExtractionForActiveEngine(playPath, seq);
    }

    private void startEmbeddedSubtitleExtractionForActiveEngine(@Nullable String playPath, int seq) {
        if (playPath == null || playPath.isEmpty() || playPath.startsWith(VaultCipherDataSource.SCHEME + "://")) return;
        if (playPath.equals(extractedEmbeddedPath) && (!extractedEmbeddedSubTracks.isEmpty() || subExtractionHandle != null)) {
            if (activeEngine == ENGINE_VLC) syncActiveVlcEmbeddedOverlay();
            else if (exoPlayer != null) syncActiveExoEmbeddedOverlay(exoPlayer.getCurrentTracks());
            return;
        }
        cancelEmbeddedSubtitleExtraction(true);
        extractedEmbeddedPath = playPath;
        subExtractionHandle = EmbeddedSubtitleExtractor.extractAsync(this, playPath, new EmbeddedSubtitleExtractor.Listener() {
            @Override public void onTracksDiscovered(@NonNull List<EmbeddedSubtitleExtractor.ExtractedTrack> textTracks) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                    extractedEmbeddedSubTracks = textTracks;
                    if (activeEngine == ENGINE_VLC) syncActiveVlcEmbeddedOverlay();
                    else if (exoPlayer != null) syncActiveExoEmbeddedOverlay(exoPlayer.getCurrentTracks());
                });
            }
            @Override public void onExtractionCompleted(@NonNull List<EmbeddedSubtitleExtractor.ExtractedTrack> textTracks) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                    extractedEmbeddedSubTracks = textTracks;
                    if (activeEngine == ENGINE_VLC) syncActiveVlcEmbeddedOverlay();
                    else if (exoPlayer != null) syncActiveExoEmbeddedOverlay(exoPlayer.getCurrentTracks());
                    updateOverlaySubtitleAt(getCurrentPositionMs());
                });
            }
        });
    }

    private void syncActiveExoEmbeddedOverlay(@Nullable Tracks tracks) {
        if (activeEngine != ENGINE_EXO || exoPlayer == null || usingExternalSubtitle) return;
        if (subDelayMs == 0L && subSpeedPercent == 100) {
            activeEmbeddedSubTrack = null;
            return;
        }
        if (tracks == null) tracks = exoPlayer.getCurrentTracks();
        int selectedOrdinal = -1;
        String selLang = "";
        String selLbl = "";
        int seen = 0;
        for (Tracks.Group grp : tracks.getGroups()) {
            if (grp.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int t = 0; t < grp.length; t++) {
                if (grp.isTrackSelected(t)) {
                    selectedOrdinal = seen;
                    Format f = grp.getTrackFormat(t);
                    selLang = f.language != null ? f.language.trim().toLowerCase(Locale.US) : "";
                    selLbl = f.label != null ? f.label.trim().toLowerCase(Locale.US) : "";
                    break;
                }
                seen++;
            }
            if (selectedOrdinal >= 0) break;
        }
        if (selectedOrdinal < 0) {
            activeEmbeddedSubTrack = null;
            return;
        }
        if (extractedEmbeddedSubTracks == null || extractedEmbeddedSubTracks.isEmpty()) {
            startEmbeddedSubtitleExtractionForActiveEngine(activePlayPath, playbackSeq);
            return;
        }
        EmbeddedSubtitleExtractor.ExtractedTrack match = null;
        if (selectedOrdinal < extractedEmbeddedSubTracks.size()) {
            match = extractedEmbeddedSubTracks.get(selectedOrdinal);
        }
        if (match == null && (!selLbl.isEmpty() || !selLang.isEmpty())) {
            for (EmbeddedSubtitleExtractor.ExtractedTrack et : extractedEmbeddedSubTracks) {
                String tl = et.label.toLowerCase(Locale.US);
                String tLang = et.language.toLowerCase(Locale.US);
                if ((!selLbl.isEmpty() && tl.contains(selLbl)) || (!selLang.isEmpty() && tLang.equals(selLang))) {
                    match = et;
                    break;
                }
            }
        }
        activeEmbeddedSubTrack = (match != null && !match.isBitmap) ? match : null;
    }

    private void syncActiveVlcEmbeddedOverlay() {
        if (activeEngine != ENGINE_VLC || mMediaPlayer == null) return;
        String savedSub = activeKeyPath != null ? prefs.getSavedSubTrackSpec(activeKeyPath) : null;
        if (usingExternalSubtitle || "DISABLE".equals(savedSub)) {
            activeEmbeddedSubTrack = null;
            overlayEmbeddedSpuId = -1;
            try { if (mMediaPlayer.getSpuTrack() >= 0) mMediaPlayer.setSpuTrack(-1); } catch (Exception ignored) {}
            return;
        }
        int targetSpu = overlayEmbeddedSpuId >= 0 ? overlayEmbeddedSpuId : mMediaPlayer.getSpuTrack();
        if (targetSpu >= 0) {
            activateVlcSpuTrackForOverlayOrNative(targetSpu);
        }
    }

    @Nullable
    private EmbeddedSubtitleExtractor.ExtractedTrack resolveExtractedTrackForVlcSpu(int spuId) {
        if (mMediaPlayer == null || extractedEmbeddedSubTracks == null || extractedEmbeddedSubTracks.isEmpty()) return null;
        MediaPlayer.TrackDescription[] descs = mMediaPlayer.getSpuTracks();
        if (descs == null) return null;
        int ordinal = -1;
        int seen = 0;
        String spuName = "";
        for (MediaPlayer.TrackDescription td : descs) {
            if (td.id < 0) continue;
            if (td.id == spuId) {
                ordinal = seen;
                spuName = td.name != null ? td.name.trim().toLowerCase(Locale.US) : "";
                break;
            }
            seen++;
        }
        if (ordinal >= 0 && ordinal < extractedEmbeddedSubTracks.size()) {
            return extractedEmbeddedSubTracks.get(ordinal);
        }
        if (!spuName.isEmpty()) {
            for (EmbeddedSubtitleExtractor.ExtractedTrack t : extractedEmbeddedSubTracks) {
                String lbl = t.label.toLowerCase(Locale.US);
                String lang = t.language.toLowerCase(Locale.US);
                if ((!lbl.isEmpty() && spuName.contains(lbl)) || (!lang.isEmpty() && spuName.contains(lang))) {
                    return t;
                }
            }
        }
        return null;
    }

    private void activateVlcSpuTrackForOverlayOrNative(int spuId) {
        if (mMediaPlayer == null) return;
        if (spuId < 0) {
            activeEmbeddedSubTrack = null;
            overlayEmbeddedSpuId = -1;
            if (subtitleOverlay != null && !usingExternalSubtitle) subtitleOverlay.setSubtitleText("");
            try { mMediaPlayer.setSpuTrack(-1); } catch (Exception ignored) {}
            return;
        }
        EmbeddedSubtitleExtractor.ExtractedTrack matched = resolveExtractedTrackForVlcSpu(spuId);
        if (matched != null && !matched.isBitmap) {
            activeEmbeddedSubTrack = matched;
            overlayEmbeddedSpuId = spuId;
            try { if (mMediaPlayer.getSpuTrack() >= 0) mMediaPlayer.setSpuTrack(-1); } catch (Exception ignored) {}
            updateOverlaySubtitleAt(getCurrentPositionMs());
            scheduleVlcSubtitleTickIfNeeded();
        } else {
            activeEmbeddedSubTrack = null;
            overlayEmbeddedSpuId = -1;
            if (subtitleOverlay != null && !usingExternalSubtitle) subtitleOverlay.setSubtitleText("");
            try { mMediaPlayer.setSpuTrack(spuId); } catch (Exception ignored) {}
        }
    }

    private void updateOverlaySubtitleAt(long mediaTimeMs) {
        if (subtitleOverlay == null) return;
        long subTimeMs = Math.round((mediaTimeMs - subDelayMs) * (subSpeedPercent / 100.0));
        if (usingExternalSubtitle && activeExternalCues != null) {
            subtitleOverlay.setSubtitleText(SubtitleCueParser.findActiveText(activeExternalCues, subTimeMs));
        } else if (activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap
                && (activeEngine == ENGINE_VLC || subDelayMs != 0L || subSpeedPercent != 100)) {
            subtitleOverlay.setSubtitleText(activeEmbeddedSubTrack.findActiveText(subTimeMs));
        }
    }

    private void scheduleVlcSubtitleTickIfNeeded() {
        handler.removeCallbacks(vlcSubtitleTickRun);
        if (activeEngine != ENGINE_VLC || mMediaPlayer == null) return;
        boolean overlayActive = (usingExternalSubtitle && activeExternalCues != null)
                || (activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap);
        if (overlayActive && mMediaPlayer.isPlaying()) {
            handler.postDelayed(vlcSubtitleTickRun, 60L);
        }
    }

    private static int findMatchingVlcTrackId(@Nullable MediaPlayer.TrackDescription[] tracks, @NonNull String spec) {
        if (tracks == null) return -1;
        String[] parts = spec.split("\\|", -1);
        if (spec.startsWith("VLC|") && parts.length >= 3) {
            int wantId = -1;
            try { wantId = Integer.parseInt(parts[1]); } catch (Exception ignored) {}
            String wantName = parts[2].toLowerCase(Locale.US);
            for (MediaPlayer.TrackDescription td : tracks) {
                if (td.id >= 0 && !wantName.isEmpty() && td.name != null && td.name.trim().toLowerCase(Locale.US).equals(wantName)) {
                    return td.id;
                }
            }
            for (MediaPlayer.TrackDescription td : tracks) {
                if (td.id >= 0 && td.id == wantId) return td.id;
            }
        } else if (spec.startsWith("EXO|") && parts.length >= 6) {
            String wantLang = parts[1].toLowerCase(Locale.US);
            String wantLabel = parts[2].toLowerCase(Locale.US);
            for (MediaPlayer.TrackDescription td : tracks) {
                if (td.id < 0 || td.name == null) continue;
                String nm = td.name.toLowerCase(Locale.US);
                if ((!wantLabel.isEmpty() && nm.contains(wantLabel)) || (!wantLang.isEmpty() && nm.contains(wantLang))) {
                    return td.id;
                }
            }
        }
        return -1;
    }

    private void restoreSavedExternalSubFileAsync(@NonNull String filePath, int seq) {
        File saved = new File(filePath);
        if (!saved.exists() || !saved.canRead()) return;
        playerBgExec.execute(() -> {
            List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(saved, prefs.getSubEncoding());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !hasActivePlayer() || seq != playbackSeq) return;
                if (!parsed.isEmpty()) {
                    activeExternalCues = parsed;
                    externalSubtitleName = saved.getName();
                    usingExternalSubtitle = true;
                    activeEmbeddedSubTrack = null;
                    overlayEmbeddedSpuId = -1;
                    disableEmbeddedSubtitleTrack();
                    updateOverlaySubtitleAt(getCurrentPositionMs());
                    scheduleVlcSubtitleTickIfNeeded();
                }
            });
        });
    }

    private void handlePlaybackEnded() {
        isPausedByUser = true;
        btnPlayPause.setImageResource(R.drawable.ic_play);
        updateMediaSessionState(PlaybackState.STATE_STOPPED);
        if (PlaylistHolder.currentList != null && PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
            VideoItem fin = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
            if (!fin.isVaultItem && fin.path != null) {
                prefs.savePosition(fin.path, 0L);
                prefs.setCompleted(fin.path, true);
            }
        }
        if (sleepAtEnd) {
            sleepAtEnd = false;
            isEnded = true;
            sleepStopRun.run();
            return;
        }
        boolean hasNext = PlaylistHolder.currentIndex + 1 < PlaylistHolder.currentList.size();
        if (repeatMode == 1) {
            playCurrentIndex();
        } else if (hasNext && (prefs.isAutoNext() || repeatMode == 2)) {
            PlaylistHolder.currentIndex++;
            playCurrentIndex();
        } else if (repeatMode == 2) {
            PlaylistHolder.currentIndex = 0;
            playCurrentIndex();
        } else if (sleepAtQueueEnd) {
            sleepAtQueueEnd = false;
            isEnded = true;
            sleepStopRun.run();
        } else {
            isEnded = true;
            updatePipParams();
        }
    }

    // --- FAST SEEKING ---

    private String formatEndTime(long posMs, long totalMs) {
        if (prefs != null && !prefs.isShowRemainingTime()) return fmt(Math.max(0, totalMs));
        return "-" + fmt(Math.max(0, totalMs - posMs));
    }

    private void updateSeekUi(long targetMs, long lengthMs) {
        if (!isDraggingSeek) seekBar.setProgress((int) targetMs);
        tvCurrentTime.setText(fmt(targetMs));
        tvRemainingTime.setText(formatEndTime(targetMs, lengthMs));
    }

    private void dispatchSeekDirect(long targetMs) {
        isEnded = false;
        exoMediaEnded = false;
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            exoPlayer.seekTo(targetMs);
        } else if (mMediaPlayer != null) {
            try { mMediaPlayer.setTime(targetMs, true); } catch (Exception ignored) {}
            updateOverlaySubtitleAt(targetMs);
        }
    }

    private void requestSeek(long positionMs, boolean updateUi, boolean fastSeek, boolean fromRelease) {
        if (!hasActivePlayer()) return;
        long length = getTotalLengthMs();
        long now = SystemClock.elapsedRealtime();
        SeekCoordinator.SeekAction action = seekCoordinator.requestSeek(positionMs, length, now, fromRelease);
        if (updateUi) updateSeekUi(action.targetMs, length);
        if (action.dispatchNow) {
            handler.removeCallbacks(seekFlushRun);
            dispatchSeekDirect(action.targetMs);
        } else if (action.scheduleFlushDelayMs > 0L) {
            handler.removeCallbacks(seekFlushRun);
            handler.postDelayed(seekFlushRun, action.scheduleFlushDelayMs);
        }
    }

    private void flushPendingSeek() {
        if (isFinishing() || isDestroyed() || !hasActivePlayer()) return;
        SeekCoordinator.SeekAction action = seekCoordinator.popPendingFlush(SystemClock.elapsedRealtime());
        if (action.dispatchNow && action.targetMs >= 0L) {
            updateSeekUi(action.targetMs, getTotalLengthMs());
            dispatchSeekDirect(action.targetMs);
        }
    }

    private void seekToPosition(long positionMs) {
        requestSeek(positionMs, true, true, false);
    }

    private void stepSeekBy(long deltaMs) {
        if (!hasActivePlayer()) return;
        long max = getTotalLengthMs();
        long cur = getCurrentPositionMs();
        long t = max > 0 ? Math.max(0L, Math.min(max, cur + deltaMs)) : Math.max(0L, cur + deltaMs);
        seekToPosition(t);
        showSeekHud(t, deltaMs);
    }

    private void switchPrevVideo() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSwitchAtMs < 160L) return;
        lastSwitchAtMs = now;
        if (PlaylistHolder.currentIndex > 0) {
            launchedFromResume = false;
            saveCurrentPos();
            PlaylistHolder.currentIndex--;
            playCurrentIndex();
        } else {
            showHud("First item in queue");
        }
    }

    private void switchNextVideo() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSwitchAtMs < 160L) return;
        lastSwitchAtMs = now;
        if (PlaylistHolder.currentIndex + 1 < PlaylistHolder.currentList.size()) {
            launchedFromResume = false;
            saveCurrentPos();
            PlaylistHolder.currentIndex++;
            playCurrentIndex();
        } else {
            showHud("Last item in queue");
        }
    }

    // --- BUTTONS & CONTROLS ---

    private void setupButtons() {
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean u) {
                if (u) {
                    tvCurrentTime.setText(fmt(p));
                    tvRemainingTime.setText(formatEndTime(p, totalLen));
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastDragSeekDispatchMs >= 75L) {
                        lastDragSeekDispatchMs = now;
                        requestSeek(p, false, true, false);
                    }
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {
                isDraggingSeek = true;
                lastDragSeekDispatchMs = 0L;
                setExoScrubbingActive(true);
                handler.removeCallbacks(hideRun);
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                isDraggingSeek = false;
                requestSeek(sb.getProgress(), true, true, true);
                setExoScrubbingActive(false);
                scheduleHide();
            }
        });

        if (tvDecoderBadge != null) tvDecoderBadge.setOnClickListener(v -> PlayerOverlayHelper.showDecoderSheet(this, this));
        if (btnPlayerBack != null) btnPlayerBack.setOnClickListener(v -> handleBackNavigation());
        if (btnPlayerQueue != null) btnPlayerQueue.setOnClickListener(v -> PlayerOverlayHelper.showPlayingQueueSheet(this, this));
        if (btnScreenshot != null) btnScreenshot.setOnClickListener(v -> onScreenshotClicked());
        if (btnPlayerMute != null) btnPlayerMute.setOnClickListener(v -> onMuteClicked());
        if (btnPlayerRotate != null) btnPlayerRotate.setOnClickListener(v -> onRotateClicked());

        if (btnFloatAudio != null) btnFloatAudio.setOnClickListener(v -> PlayerOverlayHelper.showAudioSheet(this, this));
        if (btnFloatSub != null) btnFloatSub.setOnClickListener(v -> PlayerOverlayHelper.showSubtitleSheet(this, this));
        if (btnFloatBgPlay != null) btnFloatBgPlay.setOnClickListener(v -> onBgPlayClicked());
        if (btnFloatPip != null) btnFloatPip.setOnClickListener(v -> enterPipSmoothly());
        if (btnFloatSpeed != null) btnFloatSpeed.setOnClickListener(v -> PlayerOverlayHelper.showSpeedSheet(this, this));
        if (btnFloatTools != null) btnFloatTools.setOnClickListener(v -> PlayerOverlayHelper.showPlaybackToolsSheet(this, this));

        btnPlayPause.setOnClickListener(v -> {
            if (hasActivePlayer()) {
                if (!isPausedByUser) pausePlayback();
                else {
                    resumePlayback();
                    scheduleHide();
                }
            }
        });

        btnFullscreen.setOnClickListener(v -> {
            cycleAspectRatio();
            scheduleHide();
        });
        btnFullscreen.setOnLongClickListener(v -> {
            toggleOrientation();
            scheduleHide();
            return true;
        });

        btnPrevVideo.setOnClickListener(v -> { switchPrevVideo(); scheduleHide(); });
        btnNextVideo.setOnClickListener(v -> { switchNextVideo(); scheduleHide(); });

        View.OnClickListener toggleTimeMode = v -> {
            boolean showRem = !prefs.isShowRemainingTime();
            prefs.setShowRemainingTime(showRem);
            long cur = getCurrentPositionMs();
            long len = getTotalLengthMs();
            tvRemainingTime.setText(formatEndTime(cur, len));
            showHud(showRem ? "Showing remaining time" : "Showing total duration");
            scheduleHide();
        };
        tvCurrentTime.setOnClickListener(toggleTimeMode);
        tvRemainingTime.setOnClickListener(toggleTimeMode);

        View.OnClickListener startOverAction = v -> {
            startOverAvailable = false;
            pendingResumeMs = 0L;
            pendingResumeApplied = true;
            resumeSeekPending = false;
            hideStartOverPill(true);
            requestSeek(0L, true, true, true);
            showHud("Started from beginning");
            if (controlsOverlay.getVisibility() == View.VISIBLE) scheduleHide();
        };
        if (btnStartOverMain != null) btnStartOverMain.setOnClickListener(startOverAction);
        if (btnResumeSettings != null) {
            btnResumeSettings.setOnClickListener(v -> {
                hideStartOverPill(true);
                PlayerOverlayHelper.showResumeModeSheet(this, this);
            });
        }
        if (btnDismissStartOver != null) {
            btnDismissStartOver.setOnClickListener(v -> {
                startOverAvailable = false;
                hideStartOverPill(true);
            });
        }
        View.OnTouchListener holdPillTouch = (v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                handler.removeCallbacks(hideStartOverRun);
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(hideStartOverRun);
                handler.postDelayed(hideStartOverRun, 5000L);
            }
            return false;
        };
        if (btnStartOver != null) btnStartOver.setOnTouchListener(holdPillTouch);
        if (btnStartOverMain != null) btnStartOverMain.setOnTouchListener(holdPillTouch);
        if (btnResumeSettings != null) btnResumeSettings.setOnTouchListener(holdPillTouch);
        if (btnDismissStartOver != null) btnDismissStartOver.setOnTouchListener(holdPillTouch);

        btnLockScreen.setOnClickListener(v -> {
            isLocked = true;
            kidsLock = false;
            hideControlsImmediately();
            hideStartOverPill(false);
            showUnlockBtnTemporarily();
        });
        btnLockScreen.setOnLongClickListener(v -> {
            isLocked = true;
            kidsLock = true;
            hideControlsImmediately();
            hideStartOverPill(false);
            showUnlockBtnTemporarily();
            showHud("Kids Lock Active (Long-press to unlock)");
            return true;
        });

        btnUnlock.setOnClickListener(v -> {
            if (!kidsLock) {
                isLocked = false;
                handler.removeCallbacks(hideUnlockRun);
                btnUnlock.setVisibility(View.GONE);
                showControls();
            } else {
                showHud("Long-press lock to exit");
                showUnlockBtnTemporarily();
            }
        });
        btnUnlock.setOnLongClickListener(v -> {
            isLocked = false;
            kidsLock = false;
            handler.removeCallbacks(hideUnlockRun);
            btnUnlock.setVisibility(View.GONE);
            showControls();
            return true;
        });
    }

    // --- PICTURE IN PICTURE ---

    private PictureInPictureParams buildPipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null;
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
        int w = 16, h = 9;
        if (exoVideoWidth > 0 && exoVideoHeight > 0) {
            w = exoVideoWidth;
            h = exoVideoHeight;
        } else {
            VideoItem cur = getCurrentItem();
            if (cur != null && cur.width > 0 && cur.height > 0) {
                w = cur.width;
                h = cur.height;
            }
        }
        if (videoRotationDeg == 90 || videoRotationDeg == 270) {
            int tmp = w; w = h; h = tmp;
        }
        float ratio = w / (float) Math.max(1, h);
        if (ratio < 0.4184f) builder.setAspectRatio(new Rational(4184, 10000));
        else if (ratio > 2.39f) builder.setAspectRatio(new Rational(239, 100));
        else builder.setAspectRatio(new Rational(w, h));

        if (videoStageContainer != null && videoStageContainer.isLaidOut()) {
            Rect sourceRect = new Rect();
            videoStageContainer.getGlobalVisibleRect(sourceRect);
            if (!sourceRect.isEmpty()) builder.setSourceRectHint(sourceRect);
        }

        ArrayList<RemoteAction> actions = new ArrayList<>();
        actions.add(makePipAction(R.drawable.ic_prev, "Previous", PIP_CMD_PREV));
        boolean playing = isPlaybackRunning() || (!isPausedByUser && !isEnded);
        actions.add(makePipAction(playing ? R.drawable.ic_pause : R.drawable.ic_play, playing ? "Pause" : "Play", PIP_CMD_PLAY_PAUSE));
        actions.add(makePipAction(R.drawable.ic_next, "Next", PIP_CMD_NEXT));
        builder.setActions(actions);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setSeamlessResizeEnabled(true);
            builder.setAutoEnterEnabled(!isBgPlay && !isModalOpen && playing && !isLocked && hasStartedPlayback);
        }
        return builder.build();
    }

    private RemoteAction makePipAction(int iconRes, String title, int cmd) {
        Intent i = new Intent(ACTION_PIP_CONTROL).setPackage(getPackageName());
        i.putExtra(EXTRA_PIP_CMD, cmd);
        PendingIntent pi = PendingIntent.getBroadcast(
                this, cmd, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new RemoteAction(Icon.createWithResource(this, iconRes), title, title, pi);
    }

    private void updatePipParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
                && !isFinishing() && !isDestroyed()) {
            try {
                PictureInPictureParams params = buildPipParams();
                if (params != null) setPictureInPictureParams(params);
            } catch (Exception ignored) {}
        }
    }

    private void enterPipSmoothly() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            try {
                // Entering PiP is a floating video window mode, never background audio mode
                wasBgPlayBeforePip = isBgPlay;
                isBgPlay = false;
                updateBgPlayTint();
                pipSessionActive = true;
                handler.removeCallbacks(pipDismissCleanupRun);
                hidePipIncompatibleOverlays();
                PictureInPictureParams params = buildPipParams();
                if (params != null) enterPictureInPictureMode(params);
            } catch (Exception e) {
                isBgPlay = wasBgPlayBeforePip;
                wasBgPlayBeforePip = false;
                updateBgPlayTint();
                pipSessionActive = false;
                showHud("PiP unavailable");
            }
        } else {
            showHud("PiP not supported");
        }
    }

    private void hidePipIncompatibleOverlays() {
        dismissAllActiveDialogs();
        hudControlsShowing = false;
        if (controlsOverlay != null) {
            controlsOverlay.animate().cancel();
            controlsOverlay.setVisibility(View.GONE);
        }
        hideStartOverPill(false);
        updateSubtitleHudClearanceForState(false, false);
        if (topHudPill != null) topHudPill.setVisibility(View.GONE);
        if (seekHudContainer != null) seekHudContainer.setVisibility(View.GONE);
        if (tvGestureHud != null) tvGestureHud.setVisibility(View.GONE);
        if (tvFastBadge != null) tvFastBadge.setVisibility(View.GONE);
        if (tvAbBadge != null) tvAbBadge.setVisibility(View.GONE);
        if (tvLeftSeekHud != null) tvLeftSeekHud.setVisibility(View.GONE);
        if (tvRightSeekHud != null) tvRightSeekHud.setVisibility(View.GONE);
        if (btnUnlock != null) btnUnlock.setVisibility(View.GONE);
    }

    private void terminatePipSessionAndAudio() {
        handler.removeCallbacks(pipDismissCleanupRun);
        pipSessionActive = false;
        wasInPipMode = false;
        pendingPipExitCheck = false;
        showControlsAfterPipExpand = false;
        wasBgPlayBeforePip = false;
        isBgPlay = false;
        resumeAfterBackground = false;
        detachedToBgService = false;
        isPausedByUser = true;
        try {
            if (exoPlayer != null) {
                exoPlayer.setVolume(0f);
                exoPlayer.pause();
                exoPlayer.stop();
            }
            if (mMediaPlayer != null) {
                mMediaPlayer.setVolume(0);
                mMediaPlayer.pause();
                mMediaPlayer.stop();
            }
        } catch (Exception ignored) {}
        NexaPlaybackEngineHolder.get().stopAndReleaseAll(this);
        finishAndRemoveTask();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            if (!isBgPlay && !isLocked && !isPausedByUser && isPlaybackRunning() && !isModalOpen && !isFinishing()) {
                enterPipSmoothly();
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        wasInPipMode = isInPictureInPictureMode;
        pendingPipExitCheck = !isInPictureInPictureMode;
        if (isInPictureInPictureMode) {
            handler.removeCallbacks(pipDismissCleanupRun);
            if (!pipSessionActive) {
                wasBgPlayBeforePip = wasBgPlayBeforePip || isBgPlay;
            }
            pipSessionActive = true;
            showControlsAfterPipExpand = false;
            isBgPlay = false;
            updateBgPlayTint();
            hidePipIncompatibleOverlays();
            applyVideoTransformForPip(true);
            if (subtitleOverlay != null) {
                int sw = videoStageContainer != null ? videoStageContainer.getWidth() : 0;
                int sh = videoStageContainer != null ? videoStageContainer.getHeight() : 0;
                subtitleOverlay.setDisplayScaleContext(true, sw, sh);
            }
        } else {
            showControlsAfterPipExpand = !isLocked;
            if (getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                isBgPlay = wasBgPlayBeforePip;
                wasBgPlayBeforePip = false;
                updateBgPlayTint();
            }
            if (subtitleOverlay != null) {
                int sw = videoStageContainer != null ? videoStageContainer.getWidth() : 0;
                int sh = videoStageContainer != null ? videoStageContainer.getHeight() : 0;
                subtitleOverlay.setDisplayScaleContext(false, sw, sh);
            }
            applyOrientationHudLayout();
            applyResponsivePlayerPanelLayout();
            applyVideoTransform();
            if (activeEngine == ENGINE_EXO) resizeExoTextureView();
            else if (mMediaPlayer != null && mVideoLayout != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                mMediaPlayer.getVLCVout().setWindowSize(mVideoLayout.getWidth(), mVideoLayout.getHeight());
                mMediaPlayer.updateVideoSurfaces();
            }
            handler.removeCallbacks(pipDismissCleanupRun);
            if (!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                boolean screenOn = pm == null || pm.isInteractive();
                if (screenOn && !isChangingConfigurations()) {
                    terminatePipSessionAndAudio();
                }
            }
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyOrientationHudLayout();
        applyResponsivePlayerPanelLayout();
        applyControlCustomizations();
        if (activeEngine == ENGINE_EXO) {
            if (videoStageContainer != null) {
                videoStageContainer.post(() -> {
                    resizeExoTextureView();
                    applyVideoTransform();
                });
            }
        } else if (ratioMode == 7 && mMediaPlayer != null && mVideoLayout != null) {
            mVideoLayout.post(() -> {
                if (mMediaPlayer != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.setAspectRatio(mVideoLayout.getWidth() + ":" + mVideoLayout.getHeight());
                }
            });
        }
        applyVideoTransform();
        updatePipParams();
    }

    // --- CUSTOMIZATION & SHEETS ---

    private void applyControlCustomizations() {
        float s = 1.0f;
        View[] centerBottom = {bottomTransportRow, seekBarRow, timeRow};
        for (View v : centerBottom) {
            if (v == null) continue;
            v.setPivotX(v.getWidth() * 0.5f);
            v.setPivotY(v.getHeight());
            v.setScaleX(s);
            v.setScaleY(s);
        }
        if (floatingActionsRow != null) {
            floatingActionsRow.setPivotX(floatingActionsRow.getWidth());
            floatingActionsRow.setPivotY(floatingActionsRow.getHeight());
            floatingActionsRow.setScaleX(s);
            floatingActionsRow.setScaleY(s);
        }
        if (topArea != null) {
            topArea.setPivotX(topArea.getWidth() * 0.5f);
            topArea.setPivotY(0f);
            topArea.setScaleX(s);
            topArea.setScaleY(s);
        }
        if (btnUnlock != null) {
            btnUnlock.setScaleX(s);
            btnUnlock.setScaleY(s);
        }

        updateStartOverPosition(false);
        updateSubtitleHudClearance(false);
    }

    private void showQueueDialog() {
        if (PlaylistHolder.currentList.isEmpty()) return;
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        registerActiveDialog(bs);
        View root = getLayoutInflater().inflate(R.layout.sheet_queue, null);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        MaxHeightScrollView queueScroll = root.findViewById(R.id.queueScroll);
        UiHelper.capScrollHeight(queueScroll, 0.40f);

        TextView tvQTitle = root.findViewById(R.id.tvQueueTitle);
        ImageView btnQShuffle = root.findViewById(R.id.btnQueueShuffle);
        ImageView btnQLoop = root.findViewById(R.id.btnQueueLoop);
        TextView btnQClear = root.findViewById(R.id.btnQueueClear);
        LinearLayout container = root.findViewById(R.id.queueListContainer);

        int accent = prefs.getAccentColor();
        GradientDrawable activeChipBg = new GradientDrawable();
        activeChipBg.setColor(accent);
        activeChipBg.setCornerRadius(UiHelper.dp(this, 14));

        tvQTitle.setText("Playing Queue (" + (PlaylistHolder.currentIndex + 1) + "/" + PlaylistHolder.currentList.size() + ")");
        btnQLoop.setImageTintList(repeatMode > 0 ? ColorStateList.valueOf(accent) : null);

        TypedValue tvSel = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvSel, true);
        int rowPadH = UiHelper.dp(this, 8), rowPadV = UiHelper.dp(this, 6);
        int numW = UiHelper.dp(this, 24), rowGap = UiHelper.dp(this, 3);
        int thumbW = UiHelper.dp(this, 60), thumbH = UiHelper.dp(this, 36), thumbGap = UiHelper.dp(this, 10);
        final float thumbRadius = UiHelper.dp(this, 6);

        final View[] activeRowHolder = new View[1];
        final Runnable[] rebuildHolder = new Runnable[1];
        rebuildHolder[0] = () -> {
            container.removeAllViews();
            activeRowHolder[0] = null;
            tvQTitle.setText("Playing Queue (" + (PlaylistHolder.currentIndex + 1) + "/" + PlaylistHolder.currentList.size() + ")");
            for (int i = 0; i < PlaylistHolder.currentList.size(); i++) {
                final int idx = i;
                VideoItem vi = PlaylistHolder.currentList.get(i);
                boolean active = (i == PlaylistHolder.currentIndex);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(UiHelper.dp(this, 52));
                row.setPadding(rowPadH, rowPadV, rowPadH, rowPadV);
                if (active) {
                    row.setBackground(activeChipBg.getConstantState().newDrawable());
                    activeRowHolder[0] = row;
                } else {
                    row.setBackgroundResource(tvSel.resourceId);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, rowGap, 0, rowGap);
                row.setLayoutParams(lp);

                TextView num = new TextView(this);
                num.setText(active ? "▶" : String.valueOf(i + 1));
                num.setTextColor(active ? Color.WHITE : 0xFF858992);
                num.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                num.setTypeface(Typeface.DEFAULT_BOLD);
                num.setGravity(Gravity.CENTER);
                row.addView(num, new LinearLayout.LayoutParams(numW, ViewGroup.LayoutParams.WRAP_CONTENT));

                FrameLayout thumbBox = new FrameLayout(this);
                thumbBox.setBackgroundColor(0xFF1B1D22);
                thumbBox.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), thumbRadius);
                    }
                });
                thumbBox.setClipToOutline(true);
                ImageView ivThumb = new ImageView(this);
                ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivThumb.setContentDescription(null);
                thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(thumbW, thumbH);
                tlp.setMargins(UiHelper.dp(this, 4), 0, thumbGap, 0);
                row.addView(thumbBox, tlp);
                VideoAdapter.loadThumbnail(this, vi, ivThumb);

                LinearLayout textCol = new LinearLayout(this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                TextView title = new TextView(this);
                title.setText(vi.title != null ? vi.title : "Video");
                title.setTextColor(active ? Color.WHITE : 0xFFF2F3F5);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                title.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                textCol.addView(title);
                if (vi.duration > 0) {
                    TextView dur = new TextView(this);
                    dur.setText(fmt(vi.duration));
                    dur.setTextColor(active ? 0xFFF2F3F5 : 0xFFA1A4AC);
                    dur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    textCol.addView(dur);
                }
                row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (PlaylistHolder.currentList.size() > 1) {
                    TextView btnUp = makeQueueMiniBtn("▲", active ? Color.WHITE : 0xFFA1A4AC);
                    btnUp.setEnabled(i > 0);
                    btnUp.setAlpha(i > 0 ? 1f : 0.3f);
                    btnUp.setOnClickListener(v -> {
                        if (PlaylistHolder.moveItem(idx, idx - 1)) rebuildHolder[0].run();
                    });
                    row.addView(btnUp);

                    TextView btnDown = makeQueueMiniBtn("▼", active ? Color.WHITE : 0xFFA1A4AC);
                    btnDown.setEnabled(i < PlaylistHolder.currentList.size() - 1);
                    btnDown.setAlpha(i < PlaylistHolder.currentList.size() - 1 ? 1f : 0.3f);
                    btnDown.setOnClickListener(v -> {
                        if (PlaylistHolder.moveItem(idx, idx + 1)) rebuildHolder[0].run();
                    });
                    row.addView(btnDown);

                    if (!active) {
                        TextView btnRem = makeQueueMiniBtn("✕", 0xFFF04444);
                        btnRem.setOnClickListener(v -> {
                            if (PlaylistHolder.removeItem(idx)) rebuildHolder[0].run();
                        });
                        row.addView(btnRem);
                    }
                }

                row.setOnClickListener(v -> {
                    bs.dismiss();
                    if (idx != PlaylistHolder.currentIndex) {
                        saveCurrentPos();
                        PlaylistHolder.currentIndex = idx;
                        playCurrentIndex();
                    }
                });
                container.addView(row);
            }
        };
        rebuildHolder[0].run();

        if (queueScroll != null) {
            queueScroll.post(() -> {
                if (activeRowHolder[0] != null) {
                    int y = Math.max(0, activeRowHolder[0].getTop() - UiHelper.dp(this, 48));
                    queueScroll.scrollTo(0, y);
                }
            });
        }

        btnQShuffle.setOnClickListener(v -> {
            if (PlaylistHolder.currentList.size() > 1) {
                VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                Collections.shuffle(PlaylistHolder.currentList);
                PlaylistHolder.currentIndex = Math.max(0, PlaylistHolder.currentList.indexOf(cur));
                rebuildHolder[0].run();
                showHud("Queue Shuffled");
            }
        });
        btnQLoop.setOnClickListener(v -> {
            repeatMode = (repeatMode + 1) % 3;
            btnQLoop.setImageTintList(repeatMode > 0 ? ColorStateList.valueOf(accent) : null);
            showHud("Loop: " + new String[]{"Off", "One", "All"}[repeatMode]);
        });
        if (btnQClear != null) {
            btnQClear.setOnClickListener(v -> {
                if (PlaylistHolder.currentList.size() > 1) {
                    VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                    PlaylistHolder.currentList.clear();
                    PlaylistHolder.currentList.add(cur);
                    PlaylistHolder.currentIndex = 0;
                    rebuildHolder[0].run();
                    showHud("Cleared Upcoming Queue");
                }
            });
        }

        bs.setOnDismissListener(d -> endModal(token));
        bs.show();
    }

    private TextView makeQueueMiniBtn(String txt, int color) {
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setGravity(Gravity.CENTER);
        tv.setMinimumWidth(UiHelper.dp(this, 30));
        tv.setMinimumHeight(UiHelper.dp(this, 36));
        return tv;
    }

    private void applyDecoderMode(int mode, boolean onlyThisFile) {
        if (!hasActivePlayer() || PlaylistHolder.currentList.isEmpty()) return;
        VideoItem it = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        if (onlyThisFile && it.path != null) {
            prefs.setFileDecoderMode(it.path, mode);
        } else {
            decoderMode = mode;
            prefs.setDecoderMode(mode);
            if (it.path != null) prefs.setFileDecoderMode(it.path, -1);
        }
        triedDecoderSlotsMask = 0;
        fallbackAttempted = false;
        long pos = getCurrentPositionMs();
        String p = resolvePlayPath(it);
        String keyP = resolveKeyPath(it);
        Boolean desiredPortrait = applyResolvedOrientation(it);
        RestoreContext ctx = captureCurrentRestoreContext(pos, !isPausedByUser, -1);
        startMediaInternal(p, keyP, it, currentProbe, ++playbackSeq, desiredPortrait, null, lastPreloadedSubs, ctx);
        showHud((onlyThisFile ? "File Decoder: " : "Decoder: ") + new String[]{"Auto", "HW", "HW+", "SW"}[mode]);
    }

    private void toggleOrientation() {
        setRequestedOrientation(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private CheckBox makeDialogCheck(String text, boolean checked, View.OnClickListener click) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(0xFFF2F3F5);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        cb.setButtonTintList(ColorStateList.valueOf(prefs.getAccentColor()));
        cb.setChecked(checked);
        cb.setMinimumHeight(UiHelper.dp(this, 44));
        int pH = UiHelper.dp(this, 8), pV = UiHelper.dp(this, 8);
        cb.setPadding(pH, pV, pH, pV);
        cb.setOnClickListener(click);
        return cb;
    }

    private void showAudioEffectDialog() {
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        registerActiveDialog(bs);
        View root = getLayoutInflater().inflate(R.layout.dialog_tracks, null);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        UiHelper.capScrollHeight(root.findViewById(R.id.trackScrollView), 0.55f);

        ((TextView) root.findViewById(R.id.tvDialogTitle)).setText("Audio Boost & Sync");
        root.findViewById(R.id.rowOpenExternal).setVisibility(View.GONE);
        LinearLayout list = root.findViewById(R.id.trackListContainer);

        int maxLimit = prefs.getMaxVolumeLimit();
        int[] boosts = {100, 125, 150, 175, 200};
        String[] bNames = {"Volume 100% (Normal)", "Volume Boost 125%", "Volume Boost 150%", "Volume Boost 175%", "Volume Boost 200% (Max)"};
        for (int i = 0; i < boosts.length; i++) {
            final int bv = boosts[i];
            boolean allowed = bv <= maxLimit;
            String label = allowed ? bNames[i] : (bNames[i] + " — Locked in Settings");
            CheckBox cb = makeDialogCheck(label, volumeBoost == bv, v -> {
                if (!allowed) {
                    showHud("Max Volume locked at " + maxLimit + "% (Raise in Settings)");
                    return;
                }
                setVolumeBoost(bv);
                bs.dismiss();
                showHud("Volume: " + volumeBoost + "%");
            });
            if (!allowed) {
                cb.setAlpha(0.45f);
                cb.setChecked(false);
            }
            list.addView(cb);
        }

        TextView syncLabel = root.findViewById(R.id.tvTrackSyncLabel);
        View btnMinus = root.findViewById(R.id.btnTrackSyncMinus);
        View btnPlus = root.findViewById(R.id.btnTrackSyncPlus);
        syncLabel.setText("Audio Sync: " + audioDelayMs + " ms");
        btnMinus.setOnClickListener(v -> {
            setAudioDelayMs(audioDelayMs - 100L);
            syncLabel.setText("Audio Sync: " + audioDelayMs + " ms");
            showHud("Audio Delay: " + audioDelayMs + " ms");
        });
        btnPlus.setOnClickListener(v -> {
            setAudioDelayMs(audioDelayMs + 100L);
            syncLabel.setText("Audio Sync: " + audioDelayMs + " ms");
            showHud("Audio Delay: " + audioDelayMs + " ms");
        });
        syncLabel.setOnClickListener(v -> {
            setAudioDelayMs(0L);
            syncLabel.setText("Audio Sync: 0 ms");
            showHud("Audio Sync Reset");
        });

        ((TextView) root.findViewById(R.id.tvTrackSettings)).setText("Equalizer & Volume Limit Settings");
        root.findViewById(R.id.rowTrackSettings).setOnClickListener(v -> {
            bs.dismiss();
            PlayerDialogsHelper.showEqualizerSheet(this, this);
        });
        bs.setOnDismissListener(d -> endModal(token));
        bs.show();
    }

    private void showSpeedDialog() {
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        registerActiveDialog(bs);
        View root = getLayoutInflater().inflate(R.layout.sheet_speed, null);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);

        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        GradientDrawable activeChipBg = new GradientDrawable();
        activeChipBg.setColor(accent);
        activeChipBg.setCornerRadius(UiHelper.dp(this, 14));

        TextView tvVal = root.findViewById(R.id.tvSpeedValue);
        SeekBar sb = root.findViewById(R.id.speedSeekBar);
        LinearLayout presetsRow = root.findViewById(R.id.speedPresetsRow);
        Switch swPitch = root.findViewById(R.id.swSpeedPitch);
        View btnMinus = root.findViewById(R.id.btnSpeedMinus);
        View btnPlus = root.findViewById(R.id.btnSpeedPlus);
        View btnClose = root.findViewById(R.id.btnSpeedClose);

        tvVal.setTextColor(accent);
        if (btnClose != null) btnClose.setOnClickListener(v -> bs.dismiss());

        if (swPitch != null) {
            boolean pOn = prefs.isPitchPreserveSpeed();
            swPitch.setChecked(pOn);
            swPitch.setThumbTintList(ColorStateList.valueOf(pOn ? Color.WHITE : 0xFFE4E7EE));
            swPitch.setTrackTintList(ColorStateList.valueOf(pOn ? accent : NexaTheme.pillBg(true)));
            swPitch.setOnCheckedChangeListener((b, chk) -> {
                swPitch.setThumbTintList(ColorStateList.valueOf(chk ? Color.WHITE : 0xFFE4E7EE));
                swPitch.setTrackTintList(ColorStateList.valueOf(chk ? accent : NexaTheme.pillBg(true)));
                prefs.raw().edit().putBoolean("pitch_preserve", chk).apply();
                applySpeedToActiveEngine();
                showHud(chk ? "Pitch Preservation: ON" : "Pitch Preservation: OFF");
            });
        }

        final float[] presetVals = {0.5f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f};
        final TextView[] chips = new TextView[presetVals.length];
        Runnable syncSpeedUi = () -> {
            sb.setProgress(Math.max(0, Math.min(75, Math.round((currentSpeed - 0.25f) / 0.05f))));
            tvVal.setText(String.format(Locale.US, "%.2fx", currentSpeed));
            for (int i = 0; i < chips.length; i++) {
                if (chips[i] == null) continue;
                boolean isCur = Math.abs(currentSpeed - presetVals[i]) < 0.03f;
                if (isCur) chips[i].setBackground(activeChipBg.getConstantState().newDrawable());
                else chips[i].setBackgroundResource(R.drawable.bg_chip_pill);
            }
        };

        for (int i = 0; i < presetVals.length; i++) {
            float pv = presetVals[i];
            TextView chip = new TextView(this);
            chip.setText(String.format(Locale.US, "%.2gx", pv));
            chip.setTextColor(0xFFF1F3F7);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiHelper.dp(this, 32), 1f);
            int marginH = UiHelper.dp(this, 2);
            lp.setMargins(marginH, 0, marginH, 0);
            chip.setOnClickListener(v -> {
                currentSpeed = pv;
                applySpeedToActiveEngine();
                prefs.setDefaultSpeed(pv);
                syncSpeedUi.run();
            });
            chips[i] = chip;
            presetsRow.addView(chip, lp);
        }
        syncSpeedUi.run();

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                currentSpeed = 0.25f + (progress * 0.05f);
                tvVal.setText(String.format(Locale.US, "%.2fx", currentSpeed));
                if (fromUser) applySpeedToActiveEngine();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                prefs.setDefaultSpeed(currentSpeed);
                syncSpeedUi.run();
            }
        });

        if (btnMinus != null) {
            btnMinus.setOnClickListener(v -> {
                currentSpeed = Math.max(0.25f, Math.round((currentSpeed - 0.05f) * 20f) / 20f);
                applySpeedToActiveEngine();
                prefs.setDefaultSpeed(currentSpeed);
                syncSpeedUi.run();
            });
        }
        if (btnPlus != null) {
            btnPlus.setOnClickListener(v -> {
                currentSpeed = Math.min(4.0f, Math.round((currentSpeed + 0.05f) * 20f) / 20f);
                applySpeedToActiveEngine();
                prefs.setDefaultSpeed(currentSpeed);
                syncSpeedUi.run();
            });
        }

        root.findViewById(R.id.btnSpeedReset).setOnClickListener(v -> {
            currentSpeed = 1.0f;
            applySpeedToActiveEngine();
            prefs.setDefaultSpeed(1.0f);
            syncSpeedUi.run();
        });

        bs.setOnDismissListener(d2 -> endModal(token));
        bs.show();
    }

    private void applySpeedToActiveEngine() {
        applySpecificSpeedToActiveEngine(currentSpeed);
        updateSpeedBadgeUi();
    }

    private void applySpecificSpeedToActiveEngine(float speed) {
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            float pitch = (prefs == null || prefs.isPitchPreserveSpeed()) ? 1.0f : speed;
            try { exoPlayer.setPlaybackParameters(new PlaybackParameters(speed, pitch)); } catch (Exception ignored) {}
        } else if (mMediaPlayer != null) {
            try { mMediaPlayer.setRate(speed); } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onActivityResult(int req, int res, @Nullable Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null || !hasActivePlayer()) return;
        final Uri uri = data.getData();
        final int seq = playbackSeq;
        if (req == 202) {
            playerBgExec.execute(() -> {
                String name = resolveDisplayName(uri);
                if (!name.contains(".")) name += ".srt";
                final String finalName = name;
                final File copied = copyUriToCache(uri, "ext_sub_" + System.currentTimeMillis() + "_" + finalName);
                if (copied == null) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) showHud("Failed to open subtitle file");
                    });
                    return;
                }
                NexaPlaybackEngineHolder.get().replaceTempSubFile(copied);
                final List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(copied, prefs.getSubEncoding());
                if (!parsed.isEmpty()) {
                    savePersistentExternalSubtitle(copied, finalName);
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !hasActivePlayer() || seq != playbackSeq) return;
                    if (!parsed.isEmpty()) {
                        activeExternalCues = parsed;
                        externalSubtitleName = finalName;
                        usingExternalSubtitle = true;
                        activeEmbeddedSubTrack = null;
                        overlayEmbeddedSpuId = -1;
                        disableEmbeddedSubtitleTrack();
                        updateOverlaySubtitleAt(getCurrentPositionMs());
                        scheduleVlcSubtitleTickIfNeeded();
                        showHud("Subtitle loaded");
                    } else if (activeEngine == ENGINE_VLC && mMediaPlayer != null) {
                        activeExternalCues = null;
                        usingExternalSubtitle = false;
                        activeEmbeddedSubTrack = null;
                        overlayEmbeddedSpuId = -1;
                        if (subtitleOverlay != null) subtitleOverlay.setSubtitleText("");
                        mMediaPlayer.addSlave(Media.Slave.Type.Subtitle, Uri.fromFile(copied), true);
                        showHud("Subtitle loaded");
                    } else {
                        showHud("Unsupported subtitle file");
                    }
                });
            });
        } else if (req == 203) {
            playerBgExec.execute(() -> {
                String name = resolveDisplayName(uri);
                final File copied = copyUriToCache(uri, "ext_aud_" + System.currentTimeMillis() + "_" + name);
                if (copied != null) {
                    NexaPlaybackEngineHolder.get().replaceTempAudioFile(copied);
                }
                final Uri slaveUri = copied != null ? Uri.fromFile(copied) : uri;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !hasActivePlayer() || seq != playbackSeq) return;
                    if (activeEngine == ENGINE_EXO) {
                        VideoItem cur = getCurrentItem();
                        if (cur != null && activePlayPath != null) {
                            long pos = getCurrentPositionMs();
                            RestoreContext ctx = new RestoreContext(
                                    pos, !isPausedByUser, ratioMode, zoomScale, videoRotationDeg, isMirrored,
                                    audioDelayMs, subDelayMs, startOverAvailable, MediaProbeHelper.DECODER_HW,
                                    activeExternalCues, externalSubtitleName, usingExternalSubtitle,
                                    lastPreloadedSubs, slaveUri);
                            Boolean dp = applyResolvedOrientation(cur);
                            startVlcMediaInternal(activePlayPath, resolveKeyPath(cur), cur, currentProbe, ++playbackSeq, dp,
                                    MediaProbeHelper.DECODER_HW, lastPreloadedSubs, ctx);
                            showHud("Audio track loaded");
                        }
                    } else if (mMediaPlayer != null) {
                        try {
                            mMediaPlayer.addSlave(Media.Slave.Type.Audio, slaveUri, true);
                            showHud("Audio track loaded");
                        } catch (Exception ignored) {
                            showHud("Unable to add audio track");
                        }
                    }
                });
            });
        }
    }

    // --- ASPECT RATIO, TRANSFORM & SCREENSHOT ---

    private static final String[] ASPECT_NAMES = {"Best Fit", "16:9", "4:3", "1:1", "21:9 Cinema", "18:9", "Crop (Fill)", "Stretch"};

    private void resizeExoTextureView() {
        if (videoStageContainer == null || activeEngine != ENGINE_EXO) return;
        PlayerTransformHelper.applyResize(getActiveExoOutputView(), videoStageContainer, exoVideoWidth, exoVideoHeight, exoPixelRatio, ratioMode);
    }

    private void applyRatioMode() {
        if (activeEngine == ENGINE_EXO) {
            resizeExoTextureView();
            applyVideoTransform();
            return;
        }
        if (mMediaPlayer == null) return;
        switch (ratioMode) {
            case 0: mMediaPlayer.setAspectRatio(null); mMediaPlayer.setScale(0); break;
            case 1: mMediaPlayer.setAspectRatio("16:9"); mMediaPlayer.setScale(0); break;
            case 2: mMediaPlayer.setAspectRatio("4:3"); mMediaPlayer.setScale(0); break;
            case 3: mMediaPlayer.setAspectRatio("1:1"); mMediaPlayer.setScale(0); break;
            case 4: mMediaPlayer.setAspectRatio("21:9"); mMediaPlayer.setScale(0); break;
            case 5: mMediaPlayer.setAspectRatio("18:9"); mMediaPlayer.setScale(0); break;
            case 6: mMediaPlayer.setAspectRatio(null); mMediaPlayer.setScale(0); break;
            case 7:
            default:
                if (mVideoLayout != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.setAspectRatio(mVideoLayout.getWidth() + ":" + mVideoLayout.getHeight());
                }
                mMediaPlayer.setScale(0);
                break;
        }
        applyVideoTransform();
    }

    private void cycleAspectRatio() {
        if (!hasActivePlayer()) return;
        ratioMode = (ratioMode + 1) % ASPECT_NAMES.length;
        zoomScale = 1.0f;
        applyRatioMode();
        showHud("Ratio: " + ASPECT_NAMES[ratioMode]);
    }

    private void applyVideoTransform() {
        applyVideoTransformForPip(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode());
    }

    private void applyVideoTransformForPip(boolean inPip) {
        View target = activeEngine == ENGINE_EXO ? getActiveExoOutputView() : mVideoLayout;
        PlayerTransformHelper.applyTransform(target, videoStageContainer, videoRotationDeg, isMirrored,
                zoomScale, activeEngine == ENGINE_VLC, ratioMode, inPip);
    }

    private TextureView findVideoTextureView(View v) {
        if (v instanceof TextureView) {
            TextureView tv = (TextureView) v;
            if (tv.getWidth() > 0 && tv.isAvailable()) return tv;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                TextureView t = findVideoTextureView(vg.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private SurfaceView findVideoSurfaceView(View v) {
        if (v instanceof SurfaceView) {
            SurfaceView sv = (SurfaceView) v;
            if (sv.getWidth() > 0 && sv.getHolder().getSurface().isValid()) return sv;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                SurfaceView s = findVideoSurfaceView(vg.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    private void saveScreenshotBitmap(Bitmap bmp) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, "ZynkPlayer_" + System.currentTimeMillis() + ".jpg");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ZynkPlayer");
            }
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri != null) {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os != null) {
                        bmp.compress(Bitmap.CompressFormat.JPEG, 95, os);
                        Toast.makeText(this, "Saved to Pictures/ZynkPlayer", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        } catch (Exception ignored) {
            Toast.makeText(this, "Screenshot failed", Toast.LENGTH_SHORT).show();
        }
    }

    private void takeScreenshot() {
        VideoItem cur = getCurrentItem();
        if (cur != null && cur.isVaultItem) {
            Toast.makeText(this, "Screenshots are disabled for Private Vault videos", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQ_WRITE_SCREENSHOT);
            return;
        }
        try {
            if (activeEngine == ENGINE_EXO) {
                if (exoSurfaceView != null && exoSurfaceAttached && exoSurfaceView.getVisibility() == View.VISIBLE
                        && exoSurfaceView.getWidth() > 0 && exoSurfaceView.getHolder().getSurface().isValid()) {
                    Bitmap bmp = Bitmap.createBitmap(exoSurfaceView.getWidth(), exoSurfaceView.getHeight(), Bitmap.Config.ARGB_8888);
                    PixelCopy.request(exoSurfaceView, bmp, res -> {
                        if (res == PixelCopy.SUCCESS) saveScreenshotBitmap(bmp);
                        else Toast.makeText(this, "Screenshot failed", Toast.LENGTH_SHORT).show();
                    }, handler);
                    return;
                }
                if (exoTextureView != null && exoTextureView.isAvailable()) {
                    Bitmap bmp = exoTextureView.getBitmap();
                    if (bmp != null) {
                        saveScreenshotBitmap(bmp);
                        return;
                    }
                }
            }
            TextureView vlcTv = findVideoTextureView(mVideoLayout);
            if (vlcTv != null && vlcTv.isAvailable()) {
                Bitmap bmp = vlcTv.getBitmap();
                if (bmp != null) {
                    saveScreenshotBitmap(bmp);
                    return;
                }
            }
            SurfaceView sv = findVideoSurfaceView(mVideoLayout);
            if (sv == null || sv.getWidth() <= 0 || !sv.getHolder().getSurface().isValid()) {
                Toast.makeText(this, "Screenshot unavailable", Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap bmp = Bitmap.createBitmap(sv.getWidth(), sv.getHeight(), Bitmap.Config.ARGB_8888);
            PixelCopy.request(sv, bmp, res -> {
                if (res == PixelCopy.SUCCESS) saveScreenshotBitmap(bmp);
                else Toast.makeText(this, "Screenshot failed", Toast.LENGTH_SHORT).show();
            }, handler);
        } catch (Exception e) {
            Toast.makeText(this, "Screenshot failed", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_POST_NOTIF_BG) {
            if (granted && NexaPlaybackEngineHolder.get().bgServiceActive) {
                NexaPlaybackService.updateIfRunning(this);
            }
        } else if (requestCode == REQ_WRITE_SCREENSHOT) {
            if (granted) {
                takeScreenshot();
            } else {
                showHud("Storage permission needed to save screenshot");
            }
        }
    }

    static int resolveDoubleTapZone(float x, float width) {
        if (width <= 0f) return 0;
        float third = width / 3f;
        if (x < third) return -1;
        if (x > third * 2f) return 1;
        return 0;
    }

    // --- TOUCH GESTURES (WITH MAX VOLUME LIMIT ENFORCED) ---

    private void setupGestures() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        ScaleGestureDetector sgd = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                if (!prefs.isGesturePinch() || isLocked || !hasActivePlayer()) return false;
                float sens = prefs.getPinchSensitivity();
                float adjFactor = Math.max(0.5f, 1.0f + (d.getScaleFactor() - 1.0f) * sens);
                zoomScale = Math.max(0.5f, Math.min(4.0f, zoomScale * adjFactor));
                applyVideoTransform();
                showHud("Zoom: " + Math.round(zoomScale * 100f) + "%");
                return true;
            }
        });
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                handleSingleTapSurface();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (isLocked || !prefs.isGestureDblTap() || !hasActivePlayer()) return true;
                float x = e.getX(), w = Math.max(1, findViewById(R.id.touchOverlay).getWidth());
                int zone = resolveDoubleTapZone(x, w);
                long step = prefs.getSeekSec() * 1000L;
                long now = SystemClock.elapsedRealtime();
                long basePos = getCurrentPositionMs();
                if (zone < 0) {
                    if (now < dblTapExpireAt && dblTapDir == -1) dblTapAccumMs += step;
                    else { dblTapDir = -1; dblTapAccumMs = step; }
                    dblTapExpireAt = now + 750L;
                    long tgt = Math.max(0, basePos - step);
                    seekToPosition(tgt);
                    showSideSeekHud(false, "-" + (dblTapAccumMs / 1000L) + "s");
                } else if (zone > 0) {
                    if (now < dblTapExpireAt && dblTapDir == 1) dblTapAccumMs += step;
                    else { dblTapDir = 1; dblTapAccumMs = step; }
                    dblTapExpireAt = now + 750L;
                    long maxL = getTotalLengthMs();
                    long tgt = maxL > 0 ? Math.min(maxL, basePos + step) : basePos + step;
                    seekToPosition(tgt);
                    showSideSeekHud(true, "+" + (dblTapAccumMs / 1000L) + "s");
                } else {
                    dblTapDir = 0;
                    dblTapAccumMs = 0L;
                    dblTapExpireAt = 0L;
                    if (isPlaybackRunning() || !isPausedByUser) {
                        pausePlayback();
                        showHud("Pause");
                    } else {
                        resumePlayback();
                        showHud("Play");
                        if (controlsOverlay != null && controlsOverlay.getVisibility() == View.VISIBLE) {
                            scheduleHide();
                        }
                    }
                }
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (!isLocked && prefs.isGestureLongPress() && hasActivePlayer()) {
                    isLongPressing = true;
                    float lpSpeed = prefs.getLongPressSpeed();
                    applySpecificSpeedToActiveEngine(lpSpeed);
                    tvFastBadge.setText(String.format(Locale.US, "%.2gx Fast Play", lpSpeed));
                    tvFastBadge.setVisibility(View.VISIBLE);
                }
            }
        });

        findViewById(R.id.touchOverlay).setOnTouchListener(new View.OnTouchListener() {
            float sx, sy, sb, startVolPct;
            int mode = 0;
            long startTimePos = 0, lastSwipeTarget = 0;
            boolean wasPinching = false;

            @Override public boolean onTouch(View v, MotionEvent e) {
                sgd.onTouchEvent(e);
                if (e.getPointerCount() > 1 || sgd.isInProgress()) {
                    wasPinching = true;
                    mode = 0;
                    if (isLongPressing) {
                        isLongPressing = false;
                        applySpeedToActiveEngine();
                        tvFastBadge.setVisibility(View.GONE);
                    }
                    return true;
                }
                gd.onTouchEvent(e);
                if (e.getAction() == MotionEvent.ACTION_UP && isLongPressing) {
                    isLongPressing = false;
                    applySpeedToActiveEngine();
                    tvFastBadge.setVisibility(View.GONE);
                }
                if (isLocked || !hasActivePlayer()) return true;
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    wasPinching = false;
                    sx = e.getX(); sy = e.getY(); mode = 0;
                    int maxLimit = prefs != null ? prefs.getMaxVolumeLimit() : 100;
                    int mv = am != null ? Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) : 15;
                    int sv = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                    startVolPct = Math.min(maxLimit, Math.round((sv / (float) mv) * 100f) + Math.max(0, volumeBoost - 100));
                    float b = getWindow().getAttributes().screenBrightness;
                    if (b < 0f) {
                        try {
                            int sysB = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                            sb = Math.max(0.01f, Math.min(1f, sysB / 255f));
                        } catch (Exception ignored) { sb = 0.5f; }
                    } else sb = b;
                    startTimePos = getCurrentPositionMs();
                    lastSwipeTarget = startTimePos;
                    return true;
                }
                if (wasPinching) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) wasPinching = false;
                    return true;
                }
                int w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
                long spanMs = prefs.getSwipeSeekSpanSec() * 1000L;
                float sens = prefs.getVerticalSensitivity();
                if (action == MotionEvent.ACTION_MOVE) {
                    float dx = e.getX() - sx, dy = sy - e.getY();
                    if (mode == 0 && (Math.abs(dx) > 28 || Math.abs(dy) > 22)) {
                        if (Math.abs(dy) > Math.abs(dx)) {
                            int touchSide = sx < w / 2f ? 0 : 1;
                            if (prefs.isGestureVol() && touchSide == prefs.getVolumeSide()) mode = 2;
                            else if (prefs.isGestureBright() && touchSide == prefs.getBrightSide()) mode = 1;
                        } else if (prefs.isGestureSwipeSeek()) {
                            mode = 3;
                            isSwipeSeeking = true;
                            lastDragSeekDispatchMs = 0L;
                            setExoScrubbingActive(true);
                        }
                    }
                    if (mode == 1) {
                        float nb = Math.max(0.01f, Math.min(1f, sb + (dy / h) * sens));
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = nb;
                        getWindow().setAttributes(lp);
                        showTopHud(false, Math.round(nb * 100));
                    } else if (mode == 2 && am != null) {
                        if (isMuted) {
                            isMuted = false;
                            applyMuteState();
                        }
                        int maxLimit = prefs != null ? prefs.getMaxVolumeLimit() : 100;
                        int mv = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                        int effPct = Math.max(0, Math.min(maxLimit, Math.round(startVolPct + (dy / h) * sens * 140f)));
                        if (effPct <= 100) {
                            int nv = Math.max(0, Math.min(mv, Math.round((effPct / 100f) * mv)));
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0);
                            if (volumeBoost != 100) {
                                volumeBoost = 100;
                                applyMuteState();
                            }
                        } else {
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, mv, 0);
                            if (volumeBoost != effPct) {
                                volumeBoost = effPct;
                                if (activeEngine == ENGINE_EXO) syncExoAudioEffects();
                                else if (mMediaPlayer != null) {
                                    applyVlcBoostAndEqualizer();
                                    mMediaPlayer.setVolume(effPct);
                                }
                            }
                        }
                        showTopHud(true, effPct);
                    } else if (mode == 3) {
                        long maxL = getTotalLengthMs();
                        long dt = (long) ((dx / w) * spanMs);
                        lastSwipeTarget = maxL > 0 ? Math.max(0, Math.min(maxL, startTimePos + dt)) : Math.max(0, startTimePos + dt);
                        showSeekHud(lastSwipeTarget, lastSwipeTarget - startTimePos);
                        updateSeekUi(lastSwipeTarget, maxL);
                        long now = SystemClock.elapsedRealtime();
                        if (now - lastDragSeekDispatchMs >= 75L) {
                            lastDragSeekDispatchMs = now;
                            requestSeek(lastSwipeTarget, false, true, false);
                        }
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (mode == 3) {
                        isSwipeSeeking = false;
                        requestSeek(lastSwipeTarget, true, true, true);
                        setExoScrubbingActive(false);
                    }
                    if (mode != 0) {
                        handler.removeCallbacks(hideHudRun);
                        handler.postDelayed(hideHudRun, 450);
                        if (controlsOverlay != null && controlsOverlay.getVisibility() == View.VISIBLE) scheduleHide();
                    }
                }
                return true;
            }
        });
    }

    private void showSideSeekHud(boolean right, String text) {
        handler.removeCallbacks(hideHudRun);
        topHudPill.setVisibility(View.GONE);
        seekHudContainer.setVisibility(View.GONE);
        tvGestureHud.setVisibility(View.GONE);
        if (right) {
            tvLeftSeekHud.setVisibility(View.GONE);
            tvRightSeekHud.setText(text);
            tvRightSeekHud.setVisibility(View.VISIBLE);
        } else {
            tvRightSeekHud.setVisibility(View.GONE);
            tvLeftSeekHud.setText(text);
            tvLeftSeekHud.setVisibility(View.VISIBLE);
        }
        handler.postDelayed(hideHudRun, 750);
    }

    private void showTopHud(boolean isVol, int pct) {
        handler.removeCallbacks(hideHudRun);
        int maxPct = isVol ? (prefs != null ? prefs.getMaxVolumeLimit() : 100) : 100;
        int clamped = Math.max(0, Math.min(maxPct, pct));
        updateTopHudPosition();
        topHudPill.setVisibility(View.VISIBLE);
        topHudPill.bringToFront();
        seekHudContainer.setVisibility(View.GONE);
        tvGestureHud.setVisibility(View.GONE);
        tvLeftSeekHud.setVisibility(View.GONE);
        tvRightSeekHud.setVisibility(View.GONE);
        tvTopHudPercent.setText(clamped + "%");
        ivTopHudIcon.setImageResource(isVol ? (clamped == 0 ? R.drawable.ic_mute : R.drawable.ic_volume) : R.drawable.ic_brightness);
        handler.postDelayed(hideHudRun, 700);
    }

    private void showSeekHud(long targetMs, long deltaMs) {
        handler.removeCallbacks(hideHudRun);
        seekHudContainer.setVisibility(View.VISIBLE);
        topHudPill.setVisibility(View.GONE);
        tvGestureHud.setVisibility(View.GONE);
        tvLeftSeekHud.setVisibility(View.GONE);
        tvRightSeekHud.setVisibility(View.GONE);
        tvSeekTarget.setText(fmt(targetMs));
        tvSeekDelta.setText("[" + (deltaMs >= 0 ? "+" : "-") + fmt(Math.abs(deltaMs)) + "]");
        handler.postDelayed(hideHudRun, 800);
    }

    private void handleSingleTapSurface() {
        if (PlayerOverlayHelper.isAnyOverlayOpen(this)) {
            PlayerOverlayHelper.dismissAllOverlays(this, this);
            return;
        }
        if (isLocked) {
            if (btnUnlock.getVisibility() == View.VISIBLE) {
                handler.removeCallbacks(hideUnlockRun);
                btnUnlock.setVisibility(View.GONE);
            } else showUnlockBtnTemporarily();
            return;
        }
        if (!prefs.isGestureTap()) return;
        if (controlsOverlay.getVisibility() == View.VISIBLE) hideControlsOnTap();
        else showControls();
    }

    private void showUnlockBtnTemporarily() {
        handler.removeCallbacks(hideUnlockRun);
        btnUnlock.setVisibility(View.VISIBLE);
        handler.postDelayed(hideUnlockRun, 3000L);
    }

    private void showControls() {
        if (isModalOpen || isLocked || PlayerOverlayHelper.isAnyOverlayOpen(this)) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) return;
        handler.removeCallbacks(hideRun);
        hudControlsShowing = true;
        showSystemBars();
        if (controlsOverlay != null) {
            controlsOverlay.animate().cancel();
            controlsOverlay.setAlpha(0f);
            controlsOverlay.setVisibility(View.VISIBLE);
        }
        updateSubtitleHudClearanceForState(true, true);
        updateStartOverPosition(true);
        if (controlsOverlay != null) {
            controlsOverlay.animate().alpha(1f).setDuration(130L).setStartDelay(90L).start();
        }
        if (topHudPill != null && topHudPill.getVisibility() == View.VISIBLE) {
            updateTopHudPosition();
            topHudPill.bringToFront();
        }
        scheduleHide();
    }

    @Override
    public void showHud(String t) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) return;
        handler.removeCallbacks(hideHudRun);
        tvGestureHud.setText(t);
        tvGestureHud.setVisibility(View.VISIBLE);
        topHudPill.setVisibility(View.GONE);
        seekHudContainer.setVisibility(View.GONE);
        tvLeftSeekHud.setVisibility(View.GONE);
        tvRightSeekHud.setVisibility(View.GONE);
        handler.postDelayed(hideHudRun, 800);
    }

    private void scheduleHide() {
        handler.removeCallbacks(hideRun);
        handler.postDelayed(hideRun, prefs.getAutoHideMs());
    }

    private String fmt(long ms) {
        if (ms <= 0) return "00:00";
        long s = ms / 1000, hr = s / 3600, m = (s % 3600) / 60, sc = s % 60;
        return hr > 0 ? String.format(Locale.US, "%d:%02d:%02d", hr, m, sc) : String.format(Locale.US, "%02d:%02d", m, sc);
    }

    private void saveCurrentPos() {
        if (!hasActivePlayer() || PlaylistHolder.currentList == null || PlaylistHolder.currentIndex < 0
                || PlaylistHolder.currentIndex >= PlaylistHolder.currentList.size()) return;
        VideoItem vi = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        if (!vi.isVaultItem && vi.path != null) {
            long t = getCurrentPositionMs();
            long len = Math.max(getTotalLengthMs(), vi.duration);
            if (t <= 0 && activeEngine == ENGINE_VLC && mMediaPlayer != null && mMediaPlayer.getTime() < 0) return;
            if (len > 3000 && t >= len - 1500) {
                prefs.savePosition(vi.path, 0L);
                prefs.setCompleted(vi.path, true);
            } else {
                prefs.savePosition(vi.path, t);
            }
        }
    }

    @Nullable
    private String resolvePlayPath(@Nullable VideoItem item) {
        if (item == null) return null;
        if (item.isVaultItem && item.vaultFileName != null && !item.vaultFileName.isEmpty()) {
            return VaultCipherDataSource.buildUri(item.vaultFileName).toString();
        }
        return item.path;
    }

    @Nullable
    private String resolveKeyPath(@Nullable VideoItem item) {
        if (item == null) return null;
        if (item.path != null && !item.path.isEmpty()) return item.path;
        return resolvePlayPath(item);
    }

    private void cleanupVaultPlay() {
        if (activeVaultItem != null) { vaultManager.reLockIfNeeded(activeVaultItem); activeVaultItem = null; }
        NexaPlaybackEngineHolder.get().closeActiveVaultPfd();
    }

    private void disableEmbeddedSubtitleTrack() {
        if (activeEngine == ENGINE_EXO && exoTrackSelector != null) {
            exoTrackSelector.setParameters(exoTrackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true));
        } else if (mMediaPlayer != null) {
            try { mMediaPlayer.setSpuTrack(-1); } catch (Exception ignored) {}
        }
    }

    // --- PlayerDialogsHelper.Host implementation ---

    @Override public PrefsManager getPrefs() { return prefs; }
    @Override public boolean hasActivePlayer() {
        return (activeEngine == ENGINE_EXO && exoPlayer != null) || (activeEngine == ENGINE_VLC && mMediaPlayer != null);
    }

    @Override public List<PlayerDialogsHelper.TrackEntry> getTrackEntries(boolean isAudio) {
        ArrayList<PlayerDialogsHelper.TrackEntry> entries = new ArrayList<>();
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            int wantType = isAudio ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT;
            Tracks tracks = exoPlayer.getCurrentTracks();
            com.google.common.collect.ImmutableList<Tracks.Group> groups = tracks.getGroups();
            int flatId = 1;
            for (int g = 0; g < groups.size(); g++) {
                Tracks.Group grp = groups.get(g);
                if (grp.getType() != wantType) continue;
                for (int t = 0; t < grp.length; t++) {
                    Format f = grp.getTrackFormat(t);
                    StringBuilder lbl = new StringBuilder();
                    if (f.label != null && !f.label.trim().isEmpty()) lbl.append(f.label.trim());
                    if (f.language != null && !f.language.trim().isEmpty() && !C.LANGUAGE_UNDETERMINED.equals(f.language)) {
                        if (lbl.length() > 0) lbl.append(" (").append(f.language.toUpperCase(Locale.US)).append(')');
                        else lbl.append(new Locale(f.language).getDisplayLanguage());
                    }
                    if (lbl.length() == 0) lbl.append(isAudio ? "Audio Track " : "Subtitle Track ").append(flatId);
                    if (isAudio && f.channelCount > 0) lbl.append(" • ").append(f.channelCount).append("ch");
                    boolean sel = isAudio ? grp.isTrackSelected(t) : (!usingExternalSubtitle && grp.isTrackSelected(t));
                    entries.add(new PlayerDialogsHelper.TrackEntry(flatId++, g, t, lbl.toString(), sel));
                }
            }
            if (!isAudio && lastPreloadedSubs != null && lastPreloadedSubs.files != null) {
                for (int i = 0; i < lastPreloadedSubs.files.size(); i++) {
                    File pf = lastPreloadedSubs.files.get(i);
                    boolean sel = usingExternalSubtitle && pf.getName().equals(externalSubtitleName);
                    entries.add(new PlayerDialogsHelper.TrackEntry(1000 + i, -2, i, pf.getName(), sel));
                }
            }
            return entries;
        }
        if (mMediaPlayer != null) {
            MediaPlayer.TrackDescription[] descs = isAudio ? mMediaPlayer.getAudioTracks() : mMediaPlayer.getSpuTracks();
            int curId = isAudio
                    ? mMediaPlayer.getAudioTrack()
                    : (usingExternalSubtitle ? -1 : (overlayEmbeddedSpuId >= 0 ? overlayEmbeddedSpuId : mMediaPlayer.getSpuTrack()));
            if (descs != null) {
                for (MediaPlayer.TrackDescription td : descs) {
                    if (td.id < 0) continue;
                    String nm = (td.name == null || td.name.trim().isEmpty())
                            ? ((isAudio ? "Audio Track " : "Subtitle Track ") + td.id) : td.name.trim();
                    entries.add(new PlayerDialogsHelper.TrackEntry(td.id, -1, -1, nm, td.id == curId));
                }
            }
            if (!isAudio && lastPreloadedSubs != null && lastPreloadedSubs.files != null) {
                for (int i = 0; i < lastPreloadedSubs.files.size(); i++) {
                    File pf = lastPreloadedSubs.files.get(i);
                    boolean sel = usingExternalSubtitle && pf.getName().equals(externalSubtitleName);
                    entries.add(new PlayerDialogsHelper.TrackEntry(1000 + i, -2, i, pf.getName(), sel));
                }
            }
        }
        return entries;
    }

    @Override public void selectTrackEntry(boolean isAudio, @Nullable PlayerDialogsHelper.TrackEntry entry) {
        if (!isAudio && entry != null && entry.groupIndex == -2
                && lastPreloadedSubs != null && lastPreloadedSubs.files != null
                && entry.trackIndex >= 0 && entry.trackIndex < lastPreloadedSubs.files.size()) {
            final File target = lastPreloadedSubs.files.get(entry.trackIndex);
            final int seq = playbackSeq;
            playerBgExec.execute(() -> {
                List<SubtitleCueParser.Cue> parsed = SubtitleCueParser.parse(target, prefs.getSubEncoding());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !hasActivePlayer() || seq != playbackSeq) return;
                    if (!parsed.isEmpty()) {
                        activeExternalCues = parsed;
                        externalSubtitleName = target.getName();
                        usingExternalSubtitle = true;
                        activeEmbeddedSubTrack = null;
                        overlayEmbeddedSpuId = -1;
                        disableEmbeddedSubtitleTrack();
                        if (activeKeyPath != null && prefs != null) {
                            prefs.saveSubTrackSpec(activeKeyPath, "EXT_PRE:" + target.getName());
                        }
                        updateOverlaySubtitleAt(getCurrentPositionMs());
                        scheduleVlcSubtitleTickIfNeeded();
                    }
                });
            });
            return;
        }
        if (!isAudio) {
            usingExternalSubtitle = false;
            activeEmbeddedSubTrack = null;
            overlayEmbeddedSpuId = -1;
            if (subtitleOverlay != null) subtitleOverlay.setSubtitleText("");
        }
        String savedSpec = "DISABLE";
        if (activeEngine == ENGINE_EXO && exoPlayer != null && exoTrackSelector != null) {
            int wantType = isAudio ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT;
            DefaultTrackSelector.Parameters.Builder pb = exoTrackSelector.buildUponParameters();
            if (entry == null || entry.groupIndex < 0) {
                pb.setTrackTypeDisabled(wantType, true);
                pb.clearOverridesOfType(wantType);
                savedSpec = "DISABLE";
            } else {
                Tracks tracks = exoPlayer.getCurrentTracks();
                if (entry.groupIndex < tracks.getGroups().size()) {
                    Tracks.Group grp = tracks.getGroups().get(entry.groupIndex);
                    TrackGroup tg = grp.getMediaTrackGroup();
                    pb.setTrackTypeDisabled(wantType, false);
                    pb.setOverrideForType(new TrackSelectionOverride(tg, entry.trackIndex));
                    Format fmt = grp.getTrackFormat(entry.trackIndex);
                    String lang = fmt.language != null ? fmt.language.trim() : "";
                    String lbl = fmt.label != null ? fmt.label.trim() : "";
                    String fid = fmt.id != null ? fmt.id.trim() : "";
                    savedSpec = "EXO|" + lang + "|" + lbl + "|" + fid + "|" + entry.id + "|" + (entry.label != null ? entry.label : "");
                }
            }
            exoTrackSelector.setParameters(pb);
        } else if (mMediaPlayer != null) {
            int id = entry == null ? -1 : entry.id;
            if (isAudio) {
                mMediaPlayer.setAudioTrack(id);
            } else {
                activateVlcSpuTrackForOverlayOrNative(id);
            }
            savedSpec = id < 0 ? "DISABLE" : ("VLC|" + id + "|" + (entry.label != null ? entry.label.trim() : ""));
        }
        if (activeKeyPath != null && prefs != null) {
            if (isAudio) prefs.saveAudioTrackSpec(activeKeyPath, savedSpec);
            else prefs.saveSubTrackSpec(activeKeyPath, savedSpec);
        }
    }

    private void savePersistentExternalSubtitle(@NonNull File srcFile, @NonNull String displayName) {
        if (activeKeyPath == null || prefs == null) return;
        try {
            File dir = new File(getFilesDir(), "saved_subs");
            if (!dir.exists()) dir.mkdirs();
            String safeName = displayName.replaceAll("[^A-Za-z0-9._-]", "_");
            File dst = new File(dir, "sub_" + activeKeyPath.hashCode() + "_" + safeName);
            try (java.io.InputStream in = new java.io.FileInputStream(srcFile);
                 java.io.OutputStream out = new java.io.FileOutputStream(dst)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            prefs.saveSubTrackSpec(activeKeyPath, "EXT_FILE:" + dst.getAbsolutePath());
        } catch (Exception ignored) {}
    }

    @Override public long getCurrentPositionMs() {
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            return seekCoordinator.getAnchorTime(Math.max(0L, exoPlayer.getCurrentPosition()), SystemClock.elapsedRealtime());
        }
        return mMediaPlayer != null ? seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime()) : 0L;
    }

    @Override public long getTotalLengthMs() {
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            long d = exoPlayer.getDuration();
            return Math.max(totalLen, d > 0 && d != C.TIME_UNSET ? d : 0L);
        }
        return mMediaPlayer != null ? Math.max(totalLen, mMediaPlayer.getLength()) : totalLen;
    }

    @Override public VideoItem getCurrentItem() {
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentIndex < 0
                || PlaylistHolder.currentIndex >= PlaylistHolder.currentList.size()) return null;
        return PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
    }

    @Override public void seekImmediate(long posMs) {
        requestSeek(posMs, true, true, true);
        showHud("Jumped to " + fmt(posMs));
    }

    @Override public void applyEqualizerConfig(int presetIdx, float preAmp, float[] bandAmps) {
        eqPresetIndex = presetIdx;
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            int sid = exoPlayer.getAudioSessionId();
            if (sid > 0) audioFxHelper.applyEqualizer(sid, presetIdx, preAmp, bandAmps);
        } else if (mMediaPlayer != null) {
            applyVlcBoostAndEqualizer();
        }
    }

    @Override public void onSubtitleStyleChanged() {
        if (subtitleOverlay != null) subtitleOverlay.applyAppearance();
        boolean overlayHandlesSubs = usingExternalSubtitle
                || activeEngine == ENGINE_EXO
                || (activeEmbeddedSubTrack != null && !activeEmbeddedSubTrack.isBitmap);
        if (activeEngine == ENGINE_VLC && !overlayHandlesSubs) {
            rebuildActiveEngineAndResume("Subtitle Style Applied");
        } else {
            showHud("Subtitle Style Applied");
        }
    }

    @Override public void onSubtitlePreviewChanged() {
        if (subtitleOverlay != null) subtitleOverlay.applyAppearance();
    }

    @Override public void onVideoFilterChanged() {
        rebuildActiveEngineAndResume("Picture Filters Updated");
    }

    @Override public void onVideoRotationChanged(int degrees) {
        videoRotationDeg = degrees % 360;
        if (activeEngine == ENGINE_EXO) {
            attachActiveExoOutputSurface();
            resizeExoTextureView();
        }
        applyVideoTransform();
        updatePipParams();
    }

    @Override public void scheduleSleepTimer(long delayMs, boolean atEndOfVideo, boolean atEndOfQueue) {
        handler.removeCallbacks(sleepStopRun);
        sleepAtEnd = atEndOfVideo;
        sleepAtQueueEnd = atEndOfQueue;
        if (!atEndOfVideo && !atEndOfQueue && delayMs > 0L) handler.postDelayed(sleepStopRun, delayMs);
    }

    @Override public void cancelSleepTimer() {
        handler.removeCallbacks(sleepStopRun);
        sleepAtEnd = false;
        sleepAtQueueEnd = false;
    }

    @Override public boolean isSleepAtEnd() { return sleepAtEnd; }
    @Override public boolean isSleepAtQueueEnd() { return sleepAtQueueEnd; }
    @Override public int getVideoRotationDeg() { return videoRotationDeg; }

    @Override public String buildDiagnosticsText() {
        String prefix = activeEngine == ENGINE_EXO
                ? "Engine: Media3 ExoPlayer (Hardware MediaCodec)\n"
                : "Engine: LibVLC Fallback\n";
        return prefix + MediaProbeHelper.buildDiagnosticsText(
                getCurrentItem(), currentProbe, activeEngine == ENGINE_VLC ? mCurrentMedia : null,
                activeDecoder, decoderMode, prefs.getAudioOutputMode(), currentSpeed);
    }

    @Override public String formatTime(long ms) { return fmt(ms); }
    @Override public long getAudioDelayMs() { return audioDelayMs; }
    @Override public void setAudioDelayMs(long ms) {
        audioDelayMs = ms;
        if (activeEngine == ENGINE_EXO && ms != 0L) {
            forcedVlcForAudioDelay = true;
            rebuildActiveEngineAndResume("Audio Sync Enabled (" + ms + " ms)");
            return;
        }
        if (mMediaPlayer != null) mMediaPlayer.setAudioDelay(audioDelayMs * 1000L);
        if (ms == 0L && forcedVlcForAudioDelay) {
            forcedVlcForAudioDelay = false;
            int fileOverride = (activeKeyPath != null && prefs != null) ? prefs.getFileDecoderMode(activeKeyPath) : -1;
            int uMode = fileOverride >= 0 ? fileOverride : decoderMode;
            boolean wantExoUser = uMode == MediaProbeHelper.DECODER_AUTO || uMode == MediaProbeHelper.DECODER_HW;
            if (wantExoUser && prefs != null && !prefs.hasActiveVideoFilters() && !prefs.isStereoMono()
                    && !prefs.isSwAudioDecoder() && shouldUseExoEngine(activePlayPath, MediaProbeHelper.DECODER_HW)) {
                rebuildActiveEngineAndResume("Audio Sync Reset");
            }
        }
    }
    @Override public long getSubDelayMs() { return subDelayMs; }
    @Override public void setSubDelayMs(long ms) {
        subDelayMs = ms;
        if (activeEngine == ENGINE_VLC && mMediaPlayer != null && activeEmbeddedSubTrack == null && !usingExternalSubtitle) {
            mMediaPlayer.setSpuDelay(subDelayMs * 1000L);
        } else if (activeEngine == ENGINE_EXO && !usingExternalSubtitle) {
            syncActiveExoEmbeddedOverlay(exoPlayer != null ? exoPlayer.getCurrentTracks() : null);
        }
        updateOverlaySubtitleAt(getCurrentPositionMs());
    }
    @Override public int getRatioMode() { return ratioMode; }
    @Override public float getZoomScale() { return zoomScale; }
    @Override public void applyRatioAndZoom(int newRatioMode, float newZoomScale) {
        ratioMode = Math.max(0, Math.min(ASPECT_NAMES.length - 1, newRatioMode));
        zoomScale = Math.max(0.5f, Math.min(3.0f, newZoomScale));
        applyRatioMode();
    }
    @Override public String[] getAspectNames() { return ASPECT_NAMES; }
    @Override public void openExternalSubtitlePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, 202);
    }
    @Override public void openAudioEffectDialog() { showAudioEffectDialog(); }

    // --- PlayerOverlayHelper.Host implementation ---

    @Override public void onOverlayDrawerOpened() {
        handler.removeCallbacks(hideRun);
        hudControlsShowing = false;
        if (controlsOverlay != null) {
            controlsOverlay.animate().cancel();
            controlsOverlay.setAlpha(1f);
            controlsOverlay.setVisibility(View.GONE);
        }
        hideStartOverPill(false);
        updateSubtitleHudClearanceForState(false, false);
        hideSystemUI();
    }
    @Override public void onOverlayDrawerClosed() { hideControlsImmediately(); }
    @Override public void onSpeedClicked() { PlayerOverlayHelper.showSpeedSheet(this, this); }
    @Override public void onPlaybackSpeedSelected(float speed) {
        currentSpeed = Math.max(0.25f, Math.min(4.0f, speed));
        applySpeedToActiveEngine();
        prefs.setDefaultSpeed(currentSpeed);
        syncStateToEngineHolder();
    }
    @Override public void onBgPlayClicked() {
        isBgPlay = !isBgPlay;
        if (isBgPlay) ensureBgNotificationPermissionIfNeeded();
        updateBgPlayTint();
        showHud(isBgPlay ? "Background Play: ON" : "Background Play: OFF");
        scheduleHide();
    }
    @Override public void onMuteClicked() {
        isMuted = !isMuted;
        applyMuteState();
        showHud(isMuted ? "Muted" : "Unmuted");
        scheduleHide();
    }
    @Override public void onRotateClicked() { toggleOrientation(); scheduleHide(); }
    @Override public void onScreenshotClicked() { scheduleHide(); takeScreenshot(); }
    @Override public void onNightModeClicked() {
        isNightMode = !isNightMode;
        nightOverlay.setVisibility(isNightMode ? View.VISIBLE : View.GONE);
        showHud(isNightMode ? "Night Mode: ON" : "Night Mode: OFF");
        scheduleHide();
    }
    @Override public void onMirrorClicked() {
        isMirrored = !isMirrored;
        if (activeEngine == ENGINE_EXO) {
            attachActiveExoOutputSurface();
            resizeExoTextureView();
        }
        applyVideoTransform();
        syncStateToEngineHolder();
        showHud(isMirrored ? "Mirror Flip: ON" : "Mirror Flip: OFF");
        scheduleHide();
    }
    @Override public void onQueueClicked() { PlayerOverlayHelper.showPlayingQueueSheet(this, this); }
    @Override public int getRepeatMode() { return repeatMode; }
    @Override public void onToggleRepeatMode() {
        repeatMode = (repeatMode + 1) % 3;
        syncStateToEngineHolder();
        showHud("Loop: " + new String[]{"Off", "One", "All"}[repeatMode]);
    }
    @Override public void onShuffleQueueClicked() {
        if (PlaylistHolder.currentList != null && PlaylistHolder.currentList.size() > 1) {
            VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
            Collections.shuffle(PlaylistHolder.currentList);
            PlaylistHolder.currentIndex = Math.max(0, PlaylistHolder.currentList.indexOf(cur));
            showHud("Queue Shuffled");
        }
    }
    @Override public void onQueueItemSelected(int index) {
        if (PlaylistHolder.currentList == null || index < 0 || index >= PlaylistHolder.currentList.size()) return;
        saveCurrentPos();
        PlaylistHolder.currentIndex = index;
        playCurrentIndex();
    }
    @Override public void onOpenAbRepeat() { showAbRepeatSheet(); }
    @Override public void onOpenBookmarks() { showBookmarksSheet(); }
    @Override public void onOpenSubtitleAppearance() { PlayerDialogsHelper.showSubtitleAppearanceSheet(this, this); }
    @Override public void onShareClicked() {
        VideoItem item = getCurrentItem();
        if (item == null || item.path == null || item.isVaultItem) {
            showHud("Cannot share this item");
            return;
        }
        try {
            Uri uri = item.path.startsWith("content://")
                    ? Uri.parse(item.path)
                    : FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", new File(item.path));
            Intent sh = new Intent(Intent.ACTION_SEND);
            sh.setType("video/*");
            sh.putExtra(Intent.EXTRA_STREAM, uri);
            sh.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(sh, "Share Video"));
        } catch (Exception e) { showHud("Unable to share video"); }
    }
    @Override public void onAddToPlaylistClicked() {
        VideoItem item = getCurrentItem();
        if (item == null || item.path == null) return;
        final int token = beginModal();
        ArrayList<VideoItem> single = new ArrayList<>();
        single.add(item);
        ArrayList<String> existing = prefs.getPlaylistNames();
        if (!existing.isEmpty()) {
            String[] opts = new String[existing.size() + 1];
            for (int i = 0; i < existing.size(); i++) opts[i] = existing.get(i);
            opts[existing.size()] = "+ Create new playlist";
            AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Add to Playlist")
                    .setItems(opts, (d, w) -> {
                        if (w < existing.size()) {
                            prefs.addToPlaylist(existing.get(w), single);
                            showHud("Added to " + existing.get(w));
                        } else promptNewPlaylistForCurrent(single);
                    }));
            registerActiveDialog(dlg);
            dlg.setOnDismissListener(d -> endModal(token));
        } else {
            endModal(token);
            promptNewPlaylistForCurrent(single);
        }
    }
    private void promptNewPlaylistForCurrent(ArrayList<VideoItem> single) {
        final int token = beginModal();
        android.widget.EditText et = UiHelper.styledInput(this, "Playlist name", null);
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("New Playlist")
                .setView(UiHelper.wrapDialogInput(this, et))
                .setPositiveButton("Add", (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (!n.isEmpty()) {
                        prefs.addToPlaylist(n, single);
                        showHud("Added to " + n);
                    }
                })
                .setNegativeButton("Cancel", null));
        registerActiveDialog(dlg);
        dlg.setOnDismissListener(d -> endModal(token));
    }
    @Override public void onToggleFavouriteClicked() {
        VideoItem item = getCurrentItem();
        if (item == null || item.path == null) return;
        prefs.toggleFavorite(item.path);
        boolean fav = prefs.isFavorite(item.path);
        showHud(fav ? "Added to Favourites" : "Removed from Favourites");
    }
    @Override public void onRefreshQuickTools() {
        updateBgPlayTint();
        syncMuteUiOnly();
    }
    @Override public boolean isBgPlayActive() { return isBgPlay; }
    @Override public boolean isMutedActive() { return isMuted; }
    @Override public boolean isNightModeActive() { return isNightMode; }
    @Override public boolean isMirroredActive() { return isMirrored; }
    @Override public int getActiveDecoderMode() { return activeDecoder > 0 ? activeDecoder : decoderMode; }
    @Override public void onDecoderSelected(int mode, boolean fileOnly) { applyDecoderMode(mode, fileOnly); }
    @Override public boolean isVideoDisplayEnabled() { return videoDisplayEnabled; }
    @Override public void setVideoDisplayEnabled(boolean enabled) {
        videoDisplayEnabled = enabled;
        View activeExoView = getActiveExoOutputView();
        if (activeEngine == ENGINE_EXO && activeExoView != null) {
            activeExoView.setVisibility(enabled ? View.VISIBLE : View.INVISIBLE);
        } else if (mVideoLayout != null) {
            mVideoLayout.setVisibility(enabled ? View.VISIBLE : View.INVISIBLE);
        }
        showHud(enabled ? "Video Display: ON" : "Video Display: OFF (Audio Only)");
    }
    @Override public boolean areShortcutsEnabled() { return shortcutsEnabled; }
    @Override public void setShortcutsEnabled(boolean enabled) {
        shortcutsEnabled = enabled;
        if (floatingActionsRow != null) floatingActionsRow.setVisibility(enabled ? View.VISIBLE : View.GONE);
        updateSubtitleHudClearance(false);
        showHud(enabled ? "Shortcuts: ON" : "Shortcuts: OFF");
    }
    @Override public float getCurrentSpeed() { return currentSpeed; }
    @Override public int getVolumeBoost() { return volumeBoost; }
    @Override public void setVolumeBoost(int boost) {
        int limit = prefs != null ? prefs.getMaxVolumeLimit() : 100;
        volumeBoost = Math.max(100, Math.min(limit, boost));
        isMuted = false;
        applyMuteState();
    }
    @Override public void onToggleSwAudioDecoder(boolean enabled) {
        prefs.setSwAudioDecoder(enabled);
        rebuildActiveEngineAndResume(enabled ? "SW Audio Decoder: ON" : "SW Audio Decoder: OFF");
    }
    @Override public void onToggleStereoMono() {
        boolean next = !prefs.isStereoMono();
        prefs.raw().edit().putBoolean("mono_audio", next).apply();
        rebuildActiveEngineAndResume(next ? "Stereo Mode: Mono" : "Stereo Mode: Stereo");
    }
    @Override public void openExternalAudioPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        startActivityForResult(i, 203);
    }
    @Override public @Nullable String getExternalSubtitleName() { return externalSubtitleName; }
    @Override public boolean isUsingExternalSubtitle() { return usingExternalSubtitle; }
    @Override public void selectExternalSubtitle() {
        usingExternalSubtitle = true;
        activeEmbeddedSubTrack = null;
        overlayEmbeddedSpuId = -1;
        disableEmbeddedSubtitleTrack();
        if (activeKeyPath != null && prefs != null && externalSubtitleName != null) {
            prefs.saveSubTrackSpec(activeKeyPath, "EXT_PRE:" + externalSubtitleName);
        }
        updateOverlaySubtitleAt(getCurrentPositionMs());
        scheduleVlcSubtitleTickIfNeeded();
    }
    @Override public int getSubSpeedPercent() { return subSpeedPercent; }
    @Override public void setSubSpeedPercent(int pct) {
        subSpeedPercent = Math.max(50, Math.min(200, pct));
        if (activeEngine == ENGINE_EXO && !usingExternalSubtitle) {
            syncActiveExoEmbeddedOverlay(exoPlayer != null ? exoPlayer.getCurrentTracks() : null);
        }
        updateOverlaySubtitleAt(getCurrentPositionMs());
    }
    @Override public void resetSubtitlePosition() { if (subtitleOverlay != null) subtitleOverlay.resetPosition(); }

    private void updateAbBadgeUi() {
        if (tvAbBadge == null) return;
        if (abStartMs >= 0L && abEndMs > abStartMs + 500L) {
            tvAbBadge.setText("A-B Loop: " + fmt(abStartMs) + " – " + fmt(abEndMs));
            tvAbBadge.setVisibility(View.VISIBLE);
        } else if (abStartMs >= 0L) {
            tvAbBadge.setText("A-B Point A: " + fmt(abStartMs));
            tvAbBadge.setVisibility(View.VISIBLE);
        } else {
            tvAbBadge.setVisibility(View.GONE);
        }
    }

    private void showAbRepeatSheet() {
        if (!hasActivePlayer()) return;
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        registerActiveDialog(bs);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(UiHelper.dp(this, 24), UiHelper.dp(this, 18), UiHelper.dp(this, 24), UiHelper.dp(this, 22));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("A-B Repeat");
        tvTitle.setTextColor(0x99FFFFFF);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        root.addView(tvTitle);

        TextView tvStatus = new TextView(this);
        tvStatus.setTextColor(0xFFFFFFFF);
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tvStatus.setPadding(0, UiHelper.dp(this, 10), 0, UiHelper.dp(this, 16));
        root.addView(tvStatus);

        Runnable syncLabel = () -> {
            String aTxt = abStartMs >= 0L ? fmt(abStartMs) : "Not set";
            String bTxt = abEndMs >= 0L ? fmt(abEndMs) : "Not set";
            boolean active = abStartMs >= 0L && abEndMs > abStartMs + 500L;
            tvStatus.setText("Point A: " + aTxt + "    •    Point B: " + bTxt + (active ? "\nLoop active" : ""));
            updateAbBadgeUi();
        };
        syncLabel.run();

        final int accent = prefs.getAccentColor();
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView btnSetA = UiHelper.makeSheetActionBtn(this, "Set A", true, accent, v -> {
            abStartMs = getCurrentPositionMs();
            if (abEndMs >= 0L && abEndMs <= abStartMs + 500L) abEndMs = -1L;
            syncLabel.run();
            showHud("Point A set: " + fmt(abStartMs));
        });
        TextView btnSetB = UiHelper.makeSheetActionBtn(this, "Set B", true, accent, v -> {
            long cur = getCurrentPositionMs();
            if (abStartMs < 0L) abStartMs = 0L;
            if (cur <= abStartMs + 500L) {
                showHud("Point B must be after Point A");
                return;
            }
            abEndMs = cur;
            syncLabel.run();
            requestSeek(abStartMs, true, true, true);
            showHud("A-B Loop Active");
        });
        TextView btnClear = UiHelper.makeSheetActionBtn(this, "Reset", false, NexaTheme.pillBg(true), v -> {
            abStartMs = -1L;
            abEndMs = -1L;
            syncLabel.run();
            showHud("A-B Repeat Off");
            bs.dismiss();
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, UiHelper.dp(this, 42), 1f);
        bLp.setMarginEnd(UiHelper.dp(this, 8));
        btnRow.addView(btnSetA, bLp);
        btnRow.addView(btnSetB, new LinearLayout.LayoutParams(0, UiHelper.dp(this, 42), 1f));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, UiHelper.dp(this, 42), 1f);
        cLp.setMarginStart(UiHelper.dp(this, 8));
        btnRow.addView(btnClear, cLp);
        root.addView(btnRow);

        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        bs.setOnDismissListener(d -> endModal(token));
        bs.show();
    }

    private void showBookmarksSheet() {
        VideoItem cur = getCurrentItem();
        if (cur == null || cur.path == null || cur.isVaultItem) {
            showHud("Bookmarks unavailable");
            return;
        }
        final int token = beginModal();
        final int accent = prefs.getAccentColor();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        registerActiveDialog(bs);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(UiHelper.dp(this, 24), UiHelper.dp(this, 18), UiHelper.dp(this, 24), UiHelper.dp(this, 22));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Bookmarks");
        tvTitle.setTextColor(NexaTheme.textSecondary(true));
        tvTitle.setTypeface(NexaTheme.inter(this, 600));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        root.addView(tvTitle);

        long nowPos = getCurrentPositionMs();
        TextView btnAdd = UiHelper.makeSheetActionBtn(this, "+ Add Bookmark at " + fmt(nowPos), true, accent, null);
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(-1, UiHelper.dp(this, 42));
        addLp.topMargin = UiHelper.dp(this, 12);
        addLp.bottomMargin = UiHelper.dp(this, 14);
        root.addView(btnAdd, addLp);

        MaxHeightScrollView scroll = new MaxHeightScrollView(this);
        scroll.setMaxHeightFraction(0.38f);
        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listCol);
        root.addView(scroll);

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            listCol.removeAllViews();
            ArrayList<BookmarkItem> items = prefs.getBookmarks(cur.path);
            if (items.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("No bookmarks yet for this video.");
                empty.setTextColor(NexaTheme.textSecondary(true));
                empty.setTypeface(NexaTheme.inter(this, 400));
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                empty.setPadding(0, UiHelper.dp(this, 8), 0, UiHelper.dp(this, 8));
                listCol.addView(empty);
                return;
            }
            for (int i = 0; i < items.size(); i++) {
                final int idx = i;
                BookmarkItem b = items.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(UiHelper.dp(this, 46));
                row.setPadding(0, UiHelper.dp(this, 4), 0, UiHelper.dp(this, 4));

                TextView tvTime = new TextView(this);
                tvTime.setText(fmt(b.positionMs));
                tvTime.setTextColor(accent);
                tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tvTime.setTypeface(NexaTheme.inter(this, 700));
                tvTime.setFontFeatureSettings("tnum");
                tvTime.setMinWidth(UiHelper.dp(this, 60));
                row.addView(tvTime);

                TextView tvLbl = new TextView(this);
                tvLbl.setText(b.label != null ? b.label : "Bookmark");
                tvLbl.setTextColor(0xE6FFFFFF);
                tvLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                tvLbl.setMaxLines(1);
                tvLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(tvLbl, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView btnDel = new TextView(this);
                btnDel.setText("\u2715");
                btnDel.setTextColor(0xFFF04444);
                btnDel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                btnDel.setGravity(Gravity.CENTER);
                btnDel.setMinWidth(UiHelper.dp(this, 36));
                btnDel.setMinHeight(UiHelper.dp(this, 36));
                btnDel.setOnClickListener(v -> {
                    prefs.removeBookmark(cur.path, idx);
                    rebuild[0].run();
                });
                row.addView(btnDel);

                row.setOnClickListener(v -> {
                    bs.dismiss();
                    seekImmediate(b.positionMs);
                });
                listCol.addView(row);
            }
        };
        rebuild[0].run();

        btnAdd.setOnClickListener(v -> {
            long captureMs = getCurrentPositionMs();
            prefs.addBookmark(cur.path, captureMs, "Bookmark @ " + fmt(captureMs));
            rebuild[0].run();
            showHud("Bookmark saved (" + fmt(captureMs) + ")");
        });

        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        bs.setOnDismissListener(d -> endModal(token));
        bs.show();
    }

    private void handleBackNavigation() {
        if (PlayerOverlayHelper.isAnyOverlayOpen(this)) {
            PlayerOverlayHelper.dismissAllOverlays(this, this);
            return;
        }
        if (isBgPlay && hasActivePlayer() && !isEnded) {
            detachToBackgroundService();
            finish();
            return;
        }
        detachedToBgService = false;
        finish();
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    // --- LIFECYCLE & PIP / BACKGROUND CLEANUP ---

    private void detachToBackgroundService() {
        saveCurrentPos();
        syncStateToEngineHolder();
        detachedToBgService = true;
        if (activeEngine == ENGINE_EXO && exoPlayer != null) {
            if (exoPlayerListener != null) {
                try { exoPlayer.removeListener(exoPlayerListener); } catch (Exception ignored) {}
            }
            clearExoOutputSurfaces();
        } else if (mMediaPlayer != null) {
            try {
                if (mMediaPlayer.getVLCVout().areViewsAttached()) mMediaPlayer.detachViews();
            } catch (Exception ignored) {}
        }
        NexaPlaybackService.startOrUpdate(this);
    }

    private void handleVlcSurfacesRestoredFromBackground() {
        if (!leftToBackground || activeEngine != ENGINE_VLC) return;
        leftToBackground = false;
        boolean wantPlay = resumeAfterBackground;
        resumeAfterBackground = false;
        if (mMediaPlayer == null || isFinishing() || isDestroyed()) return;
        if (mVideoLayout != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
            mMediaPlayer.getVLCVout().setWindowSize(mVideoLayout.getWidth(), mVideoLayout.getHeight());
        }
        VideoItem item = getCurrentItem();
        String playPath = resolvePlayPath(item);
        String keyPath = resolveKeyPath(item);
        if (playPath == null || playPath.isEmpty()) return;
        long pos = getCurrentPositionMs();
        RestoreContext ctx = captureCurrentRestoreContext(pos, wantPlay, activeDecoder > 0 ? activeDecoder : -1);
        Boolean dp = applyResolvedOrientation(item);
        startVlcMediaInternal(playPath, keyPath, item, currentProbe, ++playbackSeq, dp,
                activeDecoder > 0 ? activeDecoder : null, lastPreloadedSubs, ctx);
    }

    @Override
    protected void onStart() {
        super.onStart();
        NexaPlaybackEngineHolder.get().attachedCallbacks = holderCallbacks;
        if (activeEngine == ENGINE_VLC && mMediaPlayer != null && mVideoLayout != null) {
            if (!mMediaPlayer.getVLCVout().areViewsAttached()) {
                mMediaPlayer.attachViews(mVideoLayout, null, true, true);
                if (mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.getVLCVout().setWindowSize(mVideoLayout.getWidth(), mVideoLayout.getHeight());
                }
            }
            if (leftToBackground && surfacesCreated) handleVlcSurfacesRestoredFromBackground();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(pipDismissCleanupRun);
        wasInPipMode = false;
        pendingPipExitCheck = false;
        pipSessionActive = false;
        applyPlayerThemeColors();
        applyControlCustomizations();
        if (subtitleOverlay != null) {
            int sw = videoStageContainer != null ? videoStageContainer.getWidth() : 0;
            int sh = videoStageContainer != null ? videoStageContainer.getHeight() : 0;
            subtitleOverlay.setDisplayScaleContext(false, sw, sh);
        }
        if (isMuted) applyMuteState();
        if (activeEngine == ENGINE_EXO && exoPlayer != null && !exoSurfaceAttached && !exoTextureAttached) {
            attachActiveExoOutputSurface();
            resizeExoTextureView();
        }
        if (!leftToBackground && resumeAfterBackground && hasStartedPlayback) {
            resumeAfterBackground = false;
            resumePlayback();
        } else if (!leftToBackground && hasStartedPlayback && !isPausedByUser && !isEnded && !isPlaybackRunning()) {
            resumePlayback();
        } else {
            syncAudioFocusPolicy(isPlaybackRunning() || (!isPausedByUser && !isEnded && hasStartedPlayback));
        }
        if (showControlsAfterPipExpand) {
            showControlsAfterPipExpand = false;
            if (!isLocked) showControls();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(pendingPausedFramePauseRun);
        pendingPausedFrameRefresh = false;
        saveCurrentPos();
        boolean pip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (!isBgPlay && !pip && !pipSessionActive && !isChangingConfigurations()) {
            boolean wasPlaying = isPlaybackRunning() || !isPausedByUser;
            if (!leftToBackground) resumeAfterBackground = wasPlaying;
            if (isPlaybackRunning()) pausePlayback();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        handler.removeCallbacks(pipDismissCleanupRun);
        boolean pip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean screenOn = pm == null || pm.isInteractive();
        if ((pendingPipExitCheck || wasInPipMode || pipSessionActive) && screenOn && !isChangingConfigurations()) {
            // User closed the PiP floating window via X / drag-to-dismiss -> stop audio & video completely
            terminatePipSessionAndAudio();
            return;
        }
        if (isBgPlay && hasActivePlayer() && !pip && !isChangingConfigurations() && !isFinishing()) {
            syncStateToEngineHolder();
            if (activeEngine == ENGINE_EXO) {
                clearExoOutputSurfaces();
            }
            NexaPlaybackService.startOrUpdate(this);
        }
        if (activeEngine == ENGINE_VLC && !pip && !isChangingConfigurations() && mMediaPlayer != null) {
            leftToBackground = !isBgPlay;
            surfacesCreated = false;
            if (mMediaPlayer.getVLCVout().areViewsAttached()) mMediaPlayer.detachViews();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        playbackSeq++;
        pendingPausedFrameRefresh = false;
        pendingPlayStartRun = null;
        cancelEmbeddedSubtitleExtraction(true);
        handler.removeCallbacksAndMessages(null);
        playerBgExec.shutdownNow();
        if (mVideoLayout != null && vlcLayoutChangeListener != null) {
            mVideoLayout.removeOnLayoutChangeListener(vlcLayoutChangeListener);
            vlcLayoutChangeListener = null;
        }
        NexaPlaybackEngineHolder holder = NexaPlaybackEngineHolder.get();
        if (holder.attachedCallbacks == holderCallbacks) {
            holder.attachedCallbacks = null;
        }
        if (noisyReceiverRegistered) {
            try { unregisterReceiver(noisyReceiver); } catch (Exception ignored) {}
            noisyReceiverRegistered = false;
        }
        if (pipReceiverRegistered) {
            try { unregisterReceiver(pipControlReceiver); } catch (Exception ignored) {}
            pipReceiverRegistered = false;
        }
        saveCurrentPos();
        if (detachedToBgService || isChangingConfigurations()) {
            syncStateToEngineHolder();
            return;
        }

        if (exoPlayer != null && exoPlayerListener != null) {
            try { exoPlayer.removeListener(exoPlayerListener); } catch (Exception ignored) {}
            exoPlayerListener = null;
        }
        if (mMediaPlayer != null) {
            try { mMediaPlayer.getVLCVout().removeCallback(vlcVoutCallback); } catch (Exception ignored) {}
        }
        holder.exoPlayer = exoPlayer;
        holder.vlcPlayer = mMediaPlayer;
        holder.vlcCurrentMedia = mCurrentMedia;
        holder.libVLC = mLibVLC;
        holder.mediaSession = mediaSession;
        holder.focusListener = focusListener;
        holder.audioFocusRequestObj = audioFocusRequestObj;
        holder.stopAndReleaseAll(this);

        exoPlayer = null;
        mMediaPlayer = null;
        mCurrentMedia = null;
        mLibVLC = null;
        mediaSession = null;
        focusListener = null;
        audioFocusRequestObj = null;
        hasAudioFocus = false;

        cleanupVaultPlay();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, R.anim.player_fade_out);
    }
}
