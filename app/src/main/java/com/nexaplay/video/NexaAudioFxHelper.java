package com.nexaplay.video;

import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import androidx.annotation.Nullable;

final class NexaAudioFxHelper {
    private LoudnessEnhancer loudnessEnhancer;
    private Equalizer systemEqualizer;
    private int boundSessionId = 0;

    void bindSession(int audioSessionId) {
        if (audioSessionId <= 0 || audioSessionId == boundSessionId) return;
        release();
        boundSessionId = audioSessionId;
    }

    void applyBoost(int audioSessionId, int volumeBoostPct, boolean muted) {
        if (audioSessionId <= 0) return;
        bindSession(audioSessionId);
        int gainMb = (muted || volumeBoostPct <= 100)
                ? 0
                : Math.round(((volumeBoostPct - 100) / 100f) * 1500f);
        if (gainMb <= 0) {
            if (loudnessEnhancer != null) {
                try {
                    loudnessEnhancer.setTargetGain(0);
                    loudnessEnhancer.setEnabled(false);
                } catch (Exception ignored) {}
            }
            return;
        }
        try {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = new LoudnessEnhancer(audioSessionId);
            }
            loudnessEnhancer.setTargetGain(gainMb);
            loudnessEnhancer.setEnabled(true);
        } catch (Exception ignored) {}
    }

    void applyEqualizer(int audioSessionId, int presetIdx, float preAmpDb, @Nullable float[] bandAmps10) {
        if (audioSessionId <= 0) return;
        bindSession(audioSessionId);
        if (presetIdx == 0) {
            if (systemEqualizer != null) {
                try {
                    systemEqualizer.setEnabled(false);
                } catch (Exception ignored) {}
            }
            return;
        }
        try {
            if (systemEqualizer == null) {
                systemEqualizer = new Equalizer(0, audioSessionId);
            }
            short bands = systemEqualizer.getNumberOfBands();
            short[] range = systemEqualizer.getBandLevelRange();
            short minMb = range != null && range.length > 0 ? range[0] : (short) -1500;
            short maxMb = range != null && range.length > 1 ? range[1] : (short) 1500;
            if (bands > 0 && bandAmps10 != null && bandAmps10.length > 0) {
                for (short b = 0; b < bands; b++) {
                    int mappedIdx = Math.min(bandAmps10.length - 1, Math.round((b / (float) Math.max(1, bands - 1)) * (bandAmps10.length - 1)));
                    float db = bandAmps10[mappedIdx] + ((preAmpDb - 12f) * 0.25f);
                    int targetMb = Math.round(db * 100f);
                    short clampedMb = (short) Math.max(minMb, Math.min(maxMb, targetMb));
                    systemEqualizer.setBandLevel(b, clampedMb);
                }
            }
            systemEqualizer.setEnabled(true);
        } catch (Exception ignored) {}
    }

    void release() {
        boundSessionId = 0;
        if (loudnessEnhancer != null) {
            try { loudnessEnhancer.setEnabled(false); } catch (Exception ignored) {}
            try { loudnessEnhancer.release(); } catch (Exception ignored) {}
            loudnessEnhancer = null;
        }
        if (systemEqualizer != null) {
            try { systemEqualizer.setEnabled(false); } catch (Exception ignored) {}
            try { systemEqualizer.release(); } catch (Exception ignored) {}
            systemEqualizer = null;
        }
    }

    // Standard 10-band ISO equalizer frequencies matching LibVLC when libvlc.so is not yet loaded
    private static final float[] FALLBACK_EQ_FREQS_HZ = {
            31.25f, 62.5f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    };

    // Standard VLC preset names & curves (used when ExoPlayer is active before LibVLC initializes)
    private static final String[] FALLBACK_PRESET_NAMES = {
            "Flat", "Classical", "Club", "Dance", "Full Bass", "Full Bass and Treble",
            "Full Treble", "Headphones", "Large Hall", "Live", "Party", "Pop",
            "Reggae", "Rock", "Ska", "Soft", "Soft Rock", "Techno"
    };

    private static final float[] FALLBACK_PRESET_PREAMPS = {
            12f, 12f, 6f, 5f, 5f, 4f, 3f, 4f, 5f, 7f, 6f, 6f, 8f, 5f, 6f, 5f, 7f, 5f
    };

    private static final float[][] FALLBACK_PRESET_BANDS = {
            {0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f},               // Flat
            {0f, 0f, 0f, 0f, 0f, 0f, -7.2f, -7.2f, -7.2f, -9.6f},   // Classical
            {0f, 0f, 8f, 5.6f, 5.6f, 5.6f, 3.2f, 0f, 0f, 0f},       // Club
            {9.6f, 7.2f, 2.4f, 0f, 0f, -5.6f, -7.2f, -7.2f, 0f, 0f},// Dance
            {-8f, 9.6f, 9.6f, 5.6f, 1.6f, -4f, -8f, -10.4f, -11.2f, -11.2f}, // Full Bass
            {7.2f, 5.6f, 0f, -7.2f, -4.8f, 1.6f, 8f, 11.2f, 12f, 12f},       // Full Bass and Treble
            {-9.6f, -9.6f, -9.6f, -4f, 2.4f, 11.2f, 16f, 16f, 16f, 16.8f},   // Full Treble
            {4.8f, 11.2f, 5.6f, -3.2f, -2.4f, 1.6f, 4.8f, 9.6f, 12.8f, 14.4f}, // Headphones
            {10.4f, 10.4f, 5.6f, 5.6f, 0f, -4.8f, -4.8f, -4.8f, 0f, 0f},     // Large Hall
            {-4.8f, 0f, 4f, 5.6f, 5.6f, 5.6f, 4f, 2.4f, 2.4f, 2.4f},         // Live
            {7.2f, 7.2f, 0f, 0f, 0f, 0f, 0f, 0f, 7.2f, 7.2f},                // Party
            {-1.6f, 4.8f, 7.2f, 8f, 5.6f, 0f, -2.4f, -2.4f, -1.6f, -1.6f},   // Pop
            {0f, 0f, 0f, -5.6f, 0f, 6.4f, 6.4f, 0f, 0f, 0f},                 // Reggae
            {8f, 4.8f, -5.6f, -8f, -3.2f, 4f, 8.8f, 11.2f, 11.2f, 11.2f},    // Rock
            {-2.4f, -4.8f, -4f, 0f, 4f, 5.6f, 8.8f, 9.6f, 11.2f, 9.6f},      // Ska
            {4.8f, 1.6f, 0f, -2.4f, 0f, 4f, 8f, 9.6f, 11.2f, 12f},           // Soft
            {4f, 4f, 2.4f, 0f, -4f, -5.6f, -3.2f, 0f, 2.4f, 8.8f},           // Soft Rock
            {8f, 5.6f, 0f, -5.6f, -4.8f, 0f, 8f, 9.6f, 9.6f, 8.8f}           // Techno
    };

    static int safeEqBandCount() {
        try {
            return Math.max(10, org.videolan.libvlc.MediaPlayer.Equalizer.getBandCount());
        } catch (UnsatisfiedLinkError | Exception ignored) {
            return FALLBACK_EQ_FREQS_HZ.length;
        }
    }

    static float safeEqBandFrequency(int index) {
        try {
            return org.videolan.libvlc.MediaPlayer.Equalizer.getBandFrequency(index);
        } catch (UnsatisfiedLinkError | Exception ignored) {
            if (index >= 0 && index < FALLBACK_EQ_FREQS_HZ.length) return FALLBACK_EQ_FREQS_HZ[index];
            return 1000f;
        }
    }

    static int safeEqPresetCount() {
        try {
            return org.videolan.libvlc.MediaPlayer.Equalizer.getPresetCount();
        } catch (UnsatisfiedLinkError | Exception ignored) {
            return FALLBACK_PRESET_NAMES.length;
        }
    }

    static String safeEqPresetName(int presetIndex) {
        try {
            String n = org.videolan.libvlc.MediaPlayer.Equalizer.getPresetName(presetIndex);
            if (n != null && !n.trim().isEmpty()) return n;
        } catch (UnsatisfiedLinkError | Exception ignored) {}
        if (presetIndex >= 0 && presetIndex < FALLBACK_PRESET_NAMES.length) {
            return FALLBACK_PRESET_NAMES[presetIndex];
        }
        return "Preset " + (presetIndex + 1);
    }

    static float[] safeEqPresetBands(int presetIndex, int bandCount, @Nullable float[] preAmpOut) {
        int safeBands = Math.max(1, bandCount);
        float[] out = new float[safeBands];
        try {
            org.videolan.libvlc.MediaPlayer.Equalizer peq =
                    org.videolan.libvlc.MediaPlayer.Equalizer.createFromPreset(presetIndex);
            if (peq != null) {
                if (preAmpOut != null && preAmpOut.length > 0) preAmpOut[0] = peq.getPreAmp();
                for (int i = 0; i < safeBands; i++) out[i] = peq.getAmp(i);
                return out;
            }
        } catch (UnsatisfiedLinkError | Exception ignored) {}
        if (presetIndex >= 0 && presetIndex < FALLBACK_PRESET_BANDS.length) {
            if (preAmpOut != null && preAmpOut.length > 0) preAmpOut[0] = FALLBACK_PRESET_PREAMPS[presetIndex];
            float[] src = FALLBACK_PRESET_BANDS[presetIndex];
            System.arraycopy(src, 0, out, 0, Math.min(safeBands, src.length));
        } else if (preAmpOut != null && preAmpOut.length > 0) {
            preAmpOut[0] = 12f;
        }
        return out;
    }
}
