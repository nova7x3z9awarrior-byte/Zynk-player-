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
}
