package com.nexaplay.video;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import androidx.annotation.Nullable;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import org.videolan.libvlc.MediaPlayer;
import java.util.ArrayList;
import java.util.Locale;

final class PlayerDialogsHelper {
    static final class TrackEntry {
        final int id;
        final int groupIndex;
        final int trackIndex;
        final String label;
        final boolean selected;

        TrackEntry(int id, int groupIndex, int trackIndex, String label, boolean selected) {
            this.id = id;
            this.groupIndex = groupIndex;
            this.trackIndex = trackIndex;
            this.label = label;
            this.selected = selected;
        }
    }

    interface Host {
        int beginModal();
        void endModal(int token);
        PrefsManager getPrefs();
        boolean hasActivePlayer();
        java.util.List<TrackEntry> getTrackEntries(boolean isAudio);
        void selectTrackEntry(boolean isAudio, @androidx.annotation.Nullable TrackEntry entry);
        long getCurrentPositionMs();
        long getTotalLengthMs();
        VideoItem getCurrentItem();
        void seekImmediate(long posMs);
        void showHud(String msg);
        void applyEqualizerConfig(int presetIdx, float preAmp, float[] bandAmps);
        void onSubtitleStyleChanged();
        void onSubtitlePreviewChanged();
        void onVideoFilterChanged();
        void onVideoRotationChanged(int degrees);
        void scheduleSleepTimer(long delayMs, boolean atEndOfVideo, boolean atEndOfQueue);
        void cancelSleepTimer();
        boolean isSleepAtEnd();
        boolean isSleepAtQueueEnd();
        int getVideoRotationDeg();
        String buildDiagnosticsText();
        String formatTime(long ms);
        long getAudioDelayMs();
        void setAudioDelayMs(long ms);
        long getSubDelayMs();
        void setSubDelayMs(long ms);
        int getRatioMode();
        float getZoomScale();
        void applyRatioAndZoom(int ratioMode, float zoomScale);
        String[] getAspectNames();
        void openExternalSubtitlePicker();
        void openAudioEffectDialog();
        void registerActiveDialog(Dialog dialog);
    }

    private PlayerDialogsHelper() {}

    static void showTrackDialog(PlayerActivity act, Host host, boolean isAudio) {
        if (!host.hasActivePlayer()) return;
        final int token = host.beginModal();
        PrefsManager prefs = host.getPrefs();
        int accent = prefs.getAccentColor();
        java.util.List<TrackEntry> tracks = host.getTrackEntries(isAudio);
        if (tracks == null) tracks = new ArrayList<>();

        BottomSheetDialog bs = new BottomSheetDialog(act);
        host.registerActiveDialog(bs);
        View root = act.getLayoutInflater().inflate(R.layout.dialog_tracks, null);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        UiHelper.capScrollHeight(root.findViewById(R.id.trackScrollView), 0.56f);

        TextView tvTitle = root.findViewById(R.id.tvDialogTitle);
        tvTitle.setText(isAudio ? "Audio Tracks" : "Subtitles");

        TextView tvBadge = root.findViewById(R.id.tvTrackBadgeCount);
        if (tvBadge != null) {
            if (!tracks.isEmpty()) {
                tvBadge.setText(tracks.size() + (tracks.size() == 1 ? " track" : " tracks"));
                tvBadge.setVisibility(View.VISIBLE);
            } else {
                tvBadge.setVisibility(View.GONE);
            }
        }

        int accentSoft = prefs.getAccentSoftColor();
        if (tvBadge != null) tvBadge.setTextColor(accent);
        View rowExt = root.findViewById(R.id.rowOpenExternal);
        ImageView ivExt = root.findViewById(R.id.ivOpenExternal);
        TextView tvExt = root.findViewById(R.id.tvOpenExternal);
        if (ivExt != null) ivExt.setImageTintList(ColorStateList.valueOf(accent));
        if (tvExt != null) tvExt.setTextColor(accent);
        rowExt.setVisibility(isAudio ? View.GONE : View.VISIBLE);
        rowExt.setOnClickListener(v -> {
            bs.dismiss();
            host.openExternalSubtitlePicker();
        });

        LinearLayout list = root.findViewById(R.id.trackListContainer);
        boolean anySelected = false;
        for (TrackEntry td : tracks) {
            if (td.selected) anySelected = true;
            boolean selected = td.selected;
            String nm = td.label == null || td.label.trim().isEmpty()
                    ? (isAudio ? "Audio Track" : "Subtitle")
                    : td.label.trim();

            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiHelper.dp(act, 56));
            row.setPadding(UiHelper.dp(act, 14), UiHelper.dp(act, 10), UiHelper.dp(act, 14), UiHelper.dp(act, 10));
            if (selected) {
                GradientDrawable selBg = new GradientDrawable();
                selBg.setColor(accentSoft);
                selBg.setStroke(UiHelper.dp(act, 1), accent);
                selBg.setCornerRadius(UiHelper.dp(act, 12));
                row.setBackground(selBg);
            } else {
                row.setBackgroundResource(android.R.drawable.list_selector_background);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, UiHelper.dp(act, 2), 0, UiHelper.dp(act, 2));
            row.setLayoutParams(rlp);

            TextView tvName = new TextView(act);
            tvName.setText(nm);
            tvName.setTextColor(selected ? NexaTheme.textPrimary(true) : NexaTheme.textSecondary(true));
            tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            tvName.setTypeface(NexaTheme.inter(act, selected ? 600 : 400));
            tvName.setMaxLines(2);
            tvName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nlp.setMarginEnd(UiHelper.dp(act, 8));
            row.addView(tvName, nlp);

            if (selected) {
                TextView tvActive = new TextView(act);
                tvActive.setText("●");
                tvActive.setTextColor(accent);
                tvActive.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
                row.addView(tvActive);
            }

            row.setOnClickListener(v -> {
                host.selectTrackEntry(isAudio, td);
                host.showHud((isAudio ? "Audio: " : "Subtitle: ") + nm);
                bs.dismiss();
            });
            list.addView(row);
        }

        if (tracks.isEmpty()) {
            TextView empty = new TextView(act);
            empty.setText(isAudio ? "No audio tracks available" : "No subtitles found");
            empty.setTextColor(0xFF858992);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            int p = UiHelper.dp(act, 10);
            empty.setPadding(p, p, p, p);
            list.addView(empty);
        } else {
            LinearLayout disableRow = new LinearLayout(act);
            disableRow.setOrientation(LinearLayout.HORIZONTAL);
            disableRow.setGravity(Gravity.CENTER_VERTICAL);
            disableRow.setMinimumHeight(UiHelper.dp(act, 50));
            disableRow.setPadding(UiHelper.dp(act, 14), UiHelper.dp(act, 8), UiHelper.dp(act, 14), UiHelper.dp(act, 8));
            disableRow.setBackgroundResource(android.R.drawable.list_selector_background);
            TextView tvDis = new TextView(act);
            tvDis.setText("Disable");
            tvDis.setTextColor(!anySelected ? 0xFFF2F3F5 : 0xFFA1A4AC);
            tvDis.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            disableRow.addView(tvDis);
            disableRow.setOnClickListener(v -> {
                host.selectTrackEntry(isAudio, null);
                host.showHud(isAudio ? "Audio Disabled" : "Subtitles Disabled");
                bs.dismiss();
            });
            list.addView(disableRow);
        }

        TextView tvSync = root.findViewById(R.id.tvTrackSyncLabel);
        View btnMinus = root.findViewById(R.id.btnTrackSyncMinus);
        View btnPlus = root.findViewById(R.id.btnTrackSyncPlus);
        Runnable refreshSyncLabel = () -> {
            long delay = isAudio ? host.getAudioDelayMs() : host.getSubDelayMs();
            tvSync.setText((isAudio ? "Audio Sync: " : "Subtitle Sync: ") + delay + " ms");
        };
        refreshSyncLabel.run();
        btnMinus.setOnClickListener(v -> {
            long next = (isAudio ? host.getAudioDelayMs() : host.getSubDelayMs()) - 100L;
            if (isAudio) host.setAudioDelayMs(next);
            else host.setSubDelayMs(next);
            refreshSyncLabel.run();
            host.showHud((isAudio ? "Audio Delay: " : "Sub Delay: ") + next + " ms");
        });
        btnPlus.setOnClickListener(v -> {
            long next = (isAudio ? host.getAudioDelayMs() : host.getSubDelayMs()) + 100L;
            if (isAudio) host.setAudioDelayMs(next);
            else host.setSubDelayMs(next);
            refreshSyncLabel.run();
            host.showHud((isAudio ? "Audio Delay: " : "Sub Delay: ") + next + " ms");
        });
        tvSync.setOnClickListener(v -> {
            if (isAudio) host.setAudioDelayMs(0L);
            else host.setSubDelayMs(0L);
            refreshSyncLabel.run();
            host.showHud("Sync Reset (0 ms)");
        });

        TextView tvSettings = root.findViewById(R.id.tvTrackSettings);
        tvSettings.setText(isAudio ? "Volume Boost & Audio Settings" : "Subtitle Appearance & Style");
        root.findViewById(R.id.rowTrackSettings).setOnClickListener(v -> {
            bs.dismiss();
            if (isAudio) host.openAudioEffectDialog();
            else showSubtitleAppearanceSheet(act, host);
        });

        bs.setOnDismissListener(d -> host.endModal(token));
        bs.show();
    }

    static void showAspectRatioPicker(PlayerActivity act, Host host) {
        final int token = host.beginModal();
        PrefsManager prefs = host.getPrefs();
        int accent = prefs.getAccentColor();
        String[] names = host.getAspectNames();
        final int[] curMode = {host.getRatioMode()};
        final float[] curZoom = {host.getZoomScale()};

        BottomSheetDialog bs = new BottomSheetDialog(act);
        host.registerActiveDialog(bs);
        View root = act.getLayoutInflater().inflate(R.layout.sheet_aspect_ratio, null);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        UiHelper.capScrollHeight(root.findViewById(R.id.aspectScrollView), 0.44f);

        TextView tvSummary = root.findViewById(R.id.tvAspectSummary);
        LinearLayout row1 = root.findViewById(R.id.aspectGridRow1);
        LinearLayout row2 = root.findViewById(R.id.aspectGridRow2);
        TextView tvZoomPct = root.findViewById(R.id.tvZoomPercentLabel);
        SeekBar sbZoom = root.findViewById(R.id.aspectZoomSeekBar);
        TextView btnReset = root.findViewById(R.id.btnAspectReset);

        final int accentSoft = prefs.getAccentSoftColor();
        tvSummary.setTextColor(accent);
        tvZoomPct.setTextColor(accent);
        ArrayList<TextView> presetButtons = new ArrayList<>();
        Runnable syncUi = () -> {
            int pct = Math.round(curZoom[0] * 100f);
            tvZoomPct.setText(pct + "%");
            String rName = (curMode[0] >= 0 && curMode[0] < names.length) ? names[curMode[0]] : "Best Fit";
            tvSummary.setText(rName + " • " + pct + "%");
            for (int i = 0; i < presetButtons.size(); i++) {
                boolean active = (i == curMode[0]) && Math.abs(curZoom[0] - 1.0f) <= 0.02f;
                TextView btn = presetButtons.get(i);
                if (active) {
                    GradientDrawable gd = new GradientDrawable();
                    gd.setColor(accentSoft);
                    gd.setStroke(UiHelper.dp(act, 1.5f), accent);
                    gd.setCornerRadius(UiHelper.dp(act, 12));
                    btn.setBackground(gd);
                    btn.setTextColor(accent);
                } else {
                    btn.setBackgroundResource(R.drawable.bg_chip_pill);
                    btn.setTextColor(NexaTheme.textPrimary(true));
                }
            }
        };

        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView btn = new TextView(act);
            btn.setText(names[i].replace(" (Fill)", "").replace(" Cinema", ""));
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setGravity(Gravity.CENTER);
            btn.setSingleLine(true);
            btn.setMinimumHeight(UiHelper.dp(act, 36));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiHelper.dp(act, 36), 1f);
            int m = UiHelper.dp(act, 3);
            lp.setMargins(m, 0, m, 0);
            btn.setOnClickListener(v -> {
                curMode[0] = idx;
                curZoom[0] = 1.0f;
                sbZoom.setProgress(50);
                host.applyRatioAndZoom(idx, 1.0f);
                syncUi.run();
                host.showHud("Ratio: " + names[idx]);
            });
            presetButtons.add(btn);
            if (i < 4) row1.addView(btn, lp);
            else row2.addView(btn, lp);
        }

        int initProg = Math.max(0, Math.min(250, Math.round(curZoom[0] * 100f) - 50));
        sbZoom.setProgress(initProg);
        sbZoom.setProgressTintList(ColorStateList.valueOf(accent));
        sbZoom.setThumbTintList(ColorStateList.valueOf(0xFFF1F2F6));
        sbZoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float z = (50 + progress) / 100f;
                curZoom[0] = z;
                if (fromUser) {
                    host.applyRatioAndZoom(curMode[0], z);
                }
                syncUi.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                host.showHud("Zoom: " + Math.round(curZoom[0] * 100f) + "%");
            }
        });

        btnReset.setOnClickListener(v -> {
            curMode[0] = 0;
            curZoom[0] = 1.0f;
            sbZoom.setProgress(50);
            host.applyRatioAndZoom(0, 1.0f);
            syncUi.run();
            host.showHud("Reset: Best Fit (100%)");
        });

        syncUi.run();
        bs.setOnDismissListener(d -> host.endModal(token));
        bs.show();
    }

    static void showEqualizerSheet(PlayerActivity act, Host host) {
        final int token = host.beginModal();
        PrefsManager prefs = host.getPrefs();
        BottomSheetDialog bs = new BottomSheetDialog(act);
        host.registerActiveDialog(bs);
        View root = act.getLayoutInflater().inflate(R.layout.sheet_equalizer, null);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        UiHelper.capScrollHeight(root.findViewById(R.id.eqScroll), 0.42f);

        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        int bandCount = Math.max(10, MediaPlayer.Equalizer.getBandCount());
        float[] curAmps = prefs.getEqBandAmps(bandCount);
        final float[] curPreAmp = {prefs.getEqPreAmp()};
        final int[] curPreset = {prefs.getEqPresetIndex()};
        if (curPreset[0] > 0 && curPreset[0] <= MediaPlayer.Equalizer.getPresetCount()) {
            MediaPlayer.Equalizer peq = MediaPlayer.Equalizer.createFromPreset(curPreset[0] - 1);
            curPreAmp[0] = peq.getPreAmp();
            for (int i = 0; i < bandCount; i++) curAmps[i] = peq.getAmp(i);
        }

        Switch swEnabled = root.findViewById(R.id.swEqEnabled);
        swEnabled.setChecked(curPreset[0] != 0);
        swEnabled.setThumbTintList(ColorStateList.valueOf(curPreset[0] != 0 ? accent : 0xFF8E94A3));
        swEnabled.setTrackTintList(ColorStateList.valueOf(curPreset[0] != 0 ? accentSoft : 0xFF2A2E3B));

        LinearLayout container = root.findViewById(R.id.eqBandsContainer);
        ArrayList<SeekBar> bandBars = new ArrayList<>();
        ArrayList<TextView> bandVals = new ArrayList<>();
        final SeekBar[] preAmpBar = new SeekBar[1];
        final TextView[] preAmpVal = new TextView[1];

        Runnable pushEqToPlayer = () -> {
            if (!swEnabled.isChecked()) {
                prefs.setEqPresetIndex(0);
                host.applyEqualizerConfig(0, 12f, null);
                return;
            }
            prefs.setEqPreAmp(curPreAmp[0]);
            prefs.setEqBandAmps(curAmps);
            int pIdx = curPreset[0] == 0 ? -1 : curPreset[0];
            prefs.setEqPresetIndex(pIdx);
            host.applyEqualizerConfig(pIdx, curPreAmp[0], curAmps);
        };

        Runnable syncSliders = () -> {
            if (preAmpBar[0] != null) {
                preAmpBar[0].setProgress(Math.max(0, Math.min(40, Math.round(curPreAmp[0] + 20f))));
                preAmpVal[0].setText(String.format(Locale.US, "%+.0fdB", curPreAmp[0]));
            }
            for (int i = 0; i < bandBars.size() && i < curAmps.length; i++) {
                bandBars.get(i).setProgress(Math.max(0, Math.min(40, Math.round(curAmps[i] + 20f))));
                bandVals.get(i).setText(String.format(Locale.US, "%+.0fdB", curAmps[i]));
            }
        };

        // Preamp Row
        addEqSliderRow(act, container, "Preamp", curPreAmp[0], accent, (sb, tv) -> {
            preAmpBar[0] = sb;
            preAmpVal[0] = tv;
        }, val -> {
            curPreAmp[0] = val;
            curPreset[0] = -1;
            swEnabled.setChecked(true);
            pushEqToPlayer.run();
        });

        for (int i = 0; i < bandCount; i++) {
            final int bandIdx = i;
            float hz = MediaPlayer.Equalizer.getBandFrequency(i);
            String label = hz >= 1000f
                    ? String.format(Locale.US, "%.1fk", hz / 1000f).replace(".0k", "k")
                    : String.format(Locale.US, "%.0fHz", hz);
            addEqSliderRow(act, container, label, curAmps[i], accent, (sb, tv) -> {
                bandBars.add(sb);
                bandVals.add(tv);
            }, val -> {
                curAmps[bandIdx] = val;
                curPreset[0] = -1;
                swEnabled.setChecked(true);
                pushEqToPlayer.run();
            });
        }

        swEnabled.setOnCheckedChangeListener((b, chk) -> {
            swEnabled.setThumbTintList(ColorStateList.valueOf(chk ? accent : 0xFFA1A3AD));
            swEnabled.setTrackTintList(ColorStateList.valueOf(chk ? accentSoft : 0xFF292D3A));
            if (chk && curPreset[0] == 0) curPreset[0] = -1;
            pushEqToPlayer.run();
            host.showHud(chk ? "Equalizer: ON" : "Equalizer: OFF");
        });

        root.findViewById(R.id.btnEqBassBoost).setOnClickListener(v -> {
            curPreset[0] = -1;
            swEnabled.setChecked(true);
            float[] boost = {8f, 6.5f, 4.5f, 2f, 0f, 0f, 0f, 1f, 2f, 2f};
            for (int i = 0; i < Math.min(bandCount, boost.length); i++) curAmps[i] = boost[i];
            syncSliders.run();
            pushEqToPlayer.run();
            host.showHud("EQ: Bass Boost");
        });

        root.findViewById(R.id.btnEqTrebleBoost).setOnClickListener(v -> {
            curPreset[0] = -1;
            swEnabled.setChecked(true);
            float[] boost = {-2f, -1f, 0f, 2f, 4.5f, 6f, 6.5f, 5f, 4f, 3f};
            for (int i = 0; i < Math.min(bandCount, boost.length); i++) curAmps[i] = boost[i];
            syncSliders.run();
            pushEqToPlayer.run();
            host.showHud("EQ: Vocal / Treble Clarity");
        });

        root.findViewById(R.id.btnEqReset).setOnClickListener(v -> {
            curPreset[0] = 0;
            curPreAmp[0] = 12f;
            for (int i = 0; i < bandCount; i++) curAmps[i] = 0f;
            swEnabled.setChecked(false);
            syncSliders.run();
            prefs.setEqPreAmp(12f);
            prefs.setEqBandAmps(curAmps);
            prefs.setEqPresetIndex(0);
            host.applyEqualizerConfig(0, 12f, null);
            host.showHud("EQ: Flat");
        });

        root.findViewById(R.id.btnEqSavePreset).setOnClickListener(v -> {
            EditText et = UiHelper.styledInput(act, "Preset name", null);
            AlertDialog saveDlg = UiHelper.showDialog(UiHelper.dialogBuilder(act)
                    .setTitle("Save Custom EQ Preset")
                    .setView(UiHelper.wrapDialogInput(act, et))
                    .setPositiveButton("Save", (d, w) -> {
                        String n = et.getText().toString().trim();
                        if (!n.isEmpty()) {
                            prefs.saveEqCustomPreset(n, curPreAmp[0], curAmps);
                            Toast.makeText(act, "Saved preset: " + n, Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Cancel", null));
            host.registerActiveDialog(saveDlg);
        });

        root.findViewById(R.id.btnEqPresets).setOnClickListener(v -> {
            int c = MediaPlayer.Equalizer.getPresetCount();
            ArrayList<String> customNames = prefs.getEqCustomPresetNames();
            ArrayList<String> labels = new ArrayList<>();
            labels.add("Off (Flat)");
            for (int i = 0; i < c; i++) labels.add(MediaPlayer.Equalizer.getPresetName(i));
            for (String cn : customNames) labels.add("★ " + cn);

            AlertDialog presetDlg = UiHelper.showDialog(UiHelper.dialogBuilder(act)
                    .setTitle("Select EQ Preset")
                    .setItems(labels.toArray(new String[0]), (d, w) -> {
                        if (w == 0) {
                            curPreset[0] = 0;
                            for (int i = 0; i < bandCount; i++) curAmps[i] = 0f;
                            swEnabled.setChecked(false);
                            syncSliders.run();
                            prefs.setEqPresetIndex(0);
                            host.applyEqualizerConfig(0, 12f, null);
                            host.showHud("EQ: Flat");
                        } else if (w <= c) {
                            curPreset[0] = w;
                            MediaPlayer.Equalizer eq = MediaPlayer.Equalizer.createFromPreset(w - 1);
                            curPreAmp[0] = eq.getPreAmp();
                            for (int i = 0; i < bandCount; i++) curAmps[i] = eq.getAmp(i);
                            swEnabled.setChecked(true);
                            syncSliders.run();
                            prefs.setEqPresetIndex(w);
                            prefs.setEqPreAmp(curPreAmp[0]);
                            prefs.setEqBandAmps(curAmps);
                            host.applyEqualizerConfig(w, curPreAmp[0], curAmps);
                            host.showHud("EQ: " + labels.get(w));
                        } else {
                            String customName = customNames.get(w - 1 - c);
                            float[] preOut = {12f};
                            float[] loaded = prefs.loadEqCustomPresetBands(customName, bandCount, preOut);
                            curPreAmp[0] = preOut[0];
                            System.arraycopy(loaded, 0, curAmps, 0, Math.min(curAmps.length, loaded.length));
                            curPreset[0] = -1;
                            swEnabled.setChecked(true);
                            syncSliders.run();
                            pushEqToPlayer.run();
                            host.showHud("EQ: " + customName);
                        }
                    }));
            host.registerActiveDialog(presetDlg);
        });

        bs.setOnDismissListener(d -> host.endModal(token));
        bs.show();
    }

    private interface EqRowSink { void accept(SeekBar sb, TextView tv); }
    private interface FloatSink { void onValue(float v); }

    private static void addEqSliderRow(
            PlayerActivity act, LinearLayout parent, String label, float initDb, int accent,
            EqRowSink viewSink, FloatSink valueSink) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 4), UiHelper.dp(act, 4), UiHelper.dp(act, 4));

        TextView tvLbl = new TextView(act);
        tvLbl.setText(label);
        tvLbl.setTextColor(0xFFA1A3AD);
        tvLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        row.addView(tvLbl, new LinearLayout.LayoutParams(UiHelper.dp(act, 60), ViewGroup.LayoutParams.WRAP_CONTENT));

        SeekBar sb = new SeekBar(act);
        sb.setMax(40); // -20dB to +20dB
        sb.setProgress(Math.max(0, Math.min(40, Math.round(initDb + 20f))));
        sb.setProgressTintList(ColorStateList.valueOf(accent));
        sb.setThumbTintList(ColorStateList.valueOf(0xFFF1F2F6));
        row.addView(sb, new LinearLayout.LayoutParams(0, UiHelper.dp(act, 36), 1f));

        TextView tvVal = new TextView(act);
        tvVal.setText(String.format(Locale.US, "%+.0fdB", initDb));
        tvVal.setTextColor(accent);
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvVal.setTypeface(NexaTheme.inter(act, 600));
        tvVal.setGravity(Gravity.END);
        row.addView(tvVal, new LinearLayout.LayoutParams(UiHelper.dp(act, 48), ViewGroup.LayoutParams.WRAP_CONTENT));

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                float db = p - 20f;
                tvVal.setText(String.format(Locale.US, "%+.0fdB", db));
                if (fromUser) valueSink.onValue(db);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        viewSink.accept(sb, tvVal);
        parent.addView(row);
    }

    static void showVideoAdjustSheet(PlayerActivity act, Host host) {
        final int token = host.beginModal();
        PrefsManager prefs = host.getPrefs();
        int accent = prefs.getAccentColor();

        BottomSheetDialog bs = new BottomSheetDialog(act);
        host.registerActiveDialog(bs);
        LinearLayout root = createSheetRoot(act, "Picture, Rotation & Deinterlace");
        MaxHeightScrollView scroll = new MaxHeightScrollView(act);
        scroll.setMaxHeightFraction(0.44f);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView notice = new TextView(act);
        notice.setText("Rotation works instantaneously in HW mode. Non-default color/deinterlace filters switch to Software processing on apply.");
        notice.setTextColor(0xFF8E94A3);
        notice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        notice.setPadding(UiHelper.dp(act, 4), 0, UiHelper.dp(act, 4), UiHelper.dp(act, 8));
        body.addView(notice);

        // Rotation row
        LinearLayout rotRow = new LinearLayout(act);
        rotRow.setOrientation(LinearLayout.HORIZONTAL);
        rotRow.setPadding(0, 0, 0, UiHelper.dp(act, 8));
        int curRot = host.getVideoRotationDeg();
        int[] rots = {0, 90, 180, 270};
        for (int deg : rots) {
            TextView chip = makeChip(act, deg + "°", curRot == deg, accent);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiHelper.dp(act, 32), 1f);
            lp.setMargins(UiHelper.dp(act, 3), 0, UiHelper.dp(act, 3), 0);
            chip.setOnClickListener(v -> {
                host.onVideoRotationChanged(deg);
                bs.dismiss();
                host.showHud("Video Rotation: " + deg + "°");
            });
            rotRow.addView(chip, lp);
        }
        body.addView(rotRow);

        final float[] br = {prefs.getVideoBrightness()};
        final float[] ct = {prefs.getVideoContrast()};
        final float[] st = {prefs.getVideoSaturation()};
        final float[] hu = {prefs.getVideoHue()};
        final float[] gm = {prefs.getVideoGamma()};
        final int[] deint = {prefs.getDeinterlaceMode()};

        addFilterSlider(act, body, "Brightness", br[0], 0.5f, 2.0f, 100f, accent, v -> br[0] = v);
        addFilterSlider(act, body, "Contrast", ct[0], 0.5f, 2.0f, 100f, accent, v -> ct[0] = v);
        addFilterSlider(act, body, "Saturation", st[0], 0.0f, 3.0f, 100f, accent, v -> st[0] = v);
        addFilterSlider(act, body, "Gamma", gm[0], 0.2f, 3.0f, 100f, accent, v -> gm[0] = v);
        addFilterSlider(act, body, "Hue", hu[0], -180f, 180f, 1f, accent, v -> hu[0] = v);

        // Deinterlace selector
        TextView deintLbl = new TextView(act);
        deintLbl.setText("Deinterlace: " + new String[]{"Off", "Auto", "On"}[deint[0]]);
        deintLbl.setTextColor(0xFFF1F3F7);
        deintLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        deintLbl.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 6), UiHelper.dp(act, 4), UiHelper.dp(act, 4));
        deintLbl.setOnClickListener(v -> {
            deint[0] = (deint[0] + 1) % 3;
            deintLbl.setText("Deinterlace: " + new String[]{"Off", "Auto", "On"}[deint[0]]);
        });
        body.addView(deintLbl);

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, UiHelper.dp(act, 8), 0, 0);

        TextView btnReset = makeChip(act, "Reset", false, accent);
        btnReset.setOnClickListener(v -> {
            prefs.setVideoFilters(1.0f, 1.0f, 1.0f, 0.0f, 1.0f, 0);
            host.onVideoRotationChanged(0);
            bs.dismiss();
            host.onVideoFilterChanged();
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, UiHelper.dp(act, 38), 1f);
        rlp.setMarginEnd(UiHelper.dp(act, 8));
        btnRow.addView(btnReset, rlp);

        TextView btnApply = makeChip(act, "Apply Filters", true, accent);
        btnApply.setOnClickListener(v -> {
            prefs.setVideoFilters(br[0], ct[0], st[0], hu[0], gm[0], deint[0]);
            bs.dismiss();
            host.onVideoFilterChanged();
        });
        btnRow.addView(btnApply, new LinearLayout.LayoutParams(0, UiHelper.dp(act, 38), 1.5f));
        body.addView(btnRow);

        scroll.addView(body);
        root.addView(scroll);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        bs.setOnDismissListener(d -> host.endModal(token));
        bs.show();
    }

    private static void addFilterSlider(
            PlayerActivity act, LinearLayout parent, String label,
            float cur, float min, float max, float scale, int accent, FloatSink sink) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 3), UiHelper.dp(act, 4), UiHelper.dp(act, 3));

        TextView tvL = new TextView(act);
        tvL.setText(label);
        tvL.setTextColor(0xFFA1A3AD);
        tvL.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        row.addView(tvL, new LinearLayout.LayoutParams(UiHelper.dp(act, 76), ViewGroup.LayoutParams.WRAP_CONTENT));

        SeekBar sb = new SeekBar(act);
        int range = Math.max(1, Math.round((max - min) * scale));
        sb.setMax(range);
        sb.setProgress(Math.max(0, Math.min(range, Math.round((cur - min) * scale))));
        sb.setProgressTintList(ColorStateList.valueOf(accent));
        sb.setThumbTintList(ColorStateList.valueOf(0xFFF1F2F6));
        row.addView(sb, new LinearLayout.LayoutParams(0, UiHelper.dp(act, 34), 1f));

        TextView tvV = new TextView(act);
        tvV.setText(scale == 1f ? String.format(Locale.US, "%.0f°", cur) : String.format(Locale.US, "%.2f", cur));
        tvV.setTextColor(accent);
        tvV.setTypeface(NexaTheme.inter(act, 600));
        tvV.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvV.setGravity(Gravity.END);
        row.addView(tvV, new LinearLayout.LayoutParams(UiHelper.dp(act, 44), ViewGroup.LayoutParams.WRAP_CONTENT));

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                float val = min + (p / scale);
                tvV.setText(scale == 1f ? String.format(Locale.US, "%.0f°", val) : String.format(Locale.US, "%.2f", val));
                if (u) sink.onValue(val);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        parent.addView(row);
    }

    static void showSubtitleAppearanceSheet(PlayerActivity act, Host host) {
        final int token = host.beginModal();
        PrefsManager prefs = host.getPrefs();
        int accent = prefs.getAccentColor();
        BottomSheetDialog bs = new BottomSheetDialog(act);
        host.registerActiveDialog(bs);
        LinearLayout root = createSheetRoot(act, "Subtitle Appearance & Font");
        MaxHeightScrollView scroll = new MaxHeightScrollView(act);
        scroll.setMaxHeightFraction(0.56f);
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);

        final boolean[] dirty = {false};

        // Font Family
        addChoiceRow(act, body, "Font Style",
                new String[]{"Roboto", "Outfit", "Plus Jakarta", "System"},
                new int[]{0, 1, 2, 3}, prefs.getSubFont(), accent, val -> {
                    prefs.setSubFont(val);
                    dirty[0] = true;
                    host.onSubtitlePreviewChanged();
                });

        // Continuous Size Slider (12sp - 56sp) + Quick Chips
        TextView sizeLbl = new TextView(act);
        sizeLbl.setText("Font Size: " + prefs.getSubSize() + " sp");
        sizeLbl.setTextColor(0xFF8E94A3);
        sizeLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        sizeLbl.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 8), UiHelper.dp(act, 4), UiHelper.dp(act, 2));
        body.addView(sizeLbl);

        LinearLayout sizeSliderRow = new LinearLayout(act);
        sizeSliderRow.setOrientation(LinearLayout.HORIZONTAL);
        sizeSliderRow.setGravity(Gravity.CENTER_VERTICAL);
        sizeSliderRow.setPadding(UiHelper.dp(act, 4), 0, UiHelper.dp(act, 4), UiHelper.dp(act, 4));
        SeekBar sbSize = new SeekBar(act);
        sbSize.setMax(44); // 12sp .. 56sp
        sbSize.setProgress(Math.max(0, Math.min(44, prefs.getSubSize() - 12)));
        sbSize.setProgressTintList(ColorStateList.valueOf(accent));
        sbSize.setThumbTintList(ColorStateList.valueOf(0xFFF1F2F6));
        sizeSliderRow.addView(sbSize, new LinearLayout.LayoutParams(0, UiHelper.dp(act, 36), 1f));
        TextView tvSizeVal = new TextView(act);
        tvSizeVal.setText(prefs.getSubSize() + "sp");
        tvSizeVal.setTextColor(accent);
        tvSizeVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvSizeVal.setTypeface(NexaTheme.inter(act, 700));
        tvSizeVal.setGravity(Gravity.END);
        sizeSliderRow.addView(tvSizeVal, new LinearLayout.LayoutParams(UiHelper.dp(act, 48), ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(sizeSliderRow);

        LinearLayout quickSizeRow = new LinearLayout(act);
        quickSizeRow.setOrientation(LinearLayout.HORIZONTAL);
        quickSizeRow.setPadding(UiHelper.dp(act, 4), 0, UiHelper.dp(act, 4), UiHelper.dp(act, 4));
        int[] quickSp = {16, 20, 26, 34};
        TextView[] quickChips = new TextView[quickSp.length];
        Runnable syncSizeChips = () -> {
            int curSp = prefs.getSubSize();
            sizeLbl.setText("Font Size: " + curSp + " sp");
            tvSizeVal.setText(curSp + "sp");
            for (int i = 0; i < quickSp.length; i++) {
                boolean active = quickSp[i] == curSp;
                if (active) {
                    GradientDrawable gd = new GradientDrawable();
                    gd.setColor(accent);
                    gd.setCornerRadius(UiHelper.dp(act, 16));
                    quickChips[i].setBackground(gd);
                } else {
                    quickChips[i].setBackgroundResource(R.drawable.bg_chip_pill);
                }
            }
        };
        for (int i = 0; i < quickSp.length; i++) {
            final int spVal = quickSp[i];
            TextView chip = makeChip(act, spVal + "sp", prefs.getSubSize() == spVal, accent);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            quickChips[i] = chip;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, UiHelper.dp(act, 32), 1f);
            if (i < quickSp.length - 1) clp.setMarginEnd(UiHelper.dp(act, 6));
            chip.setOnClickListener(v -> {
                prefs.setSubSize(spVal);
                sbSize.setProgress(spVal - 12);
                dirty[0] = true;
                syncSizeChips.run();
                host.onSubtitlePreviewChanged();
            });
            quickSizeRow.addView(chip, clp);
        }
        body.addView(quickSizeRow);
        syncSizeChips.run();

        sbSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (!fromUser) return;
                int spVal = 12 + p;
                prefs.setSubSize(spVal);
                dirty[0] = true;
                syncSizeChips.run();
                host.onSubtitlePreviewChanged();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        // Color
        addChoiceRow(act, body, "Text Color", new String[]{"White", "Yellow", "Cyan", "Green"},
                new int[]{0xFFFFFF, 0xFFE600, 0x38BDF8, 0x4ADE80}, prefs.getSubColor(), accent, val -> {
                    prefs.setSubColor(val);
                    dirty[0] = true;
                    host.onSubtitlePreviewChanged();
                });

        // Background opacity
        addChoiceRow(act, body, "Background Box", new String[]{"None", "Light (80)", "Medium (140)", "Solid (215)"},
                new int[]{0, 80, 140, 215}, prefs.getSubBgOpacity(), accent, val -> {
                    prefs.setSubBgOpacity(val);
                    dirty[0] = true;
                    host.onSubtitlePreviewChanged();
                });

        // Outline thickness
        addChoiceRow(act, body, "Outline / Glow", new String[]{"None", "Thin", "Normal", "Thick"},
                new int[]{0, 1, 2, 3}, prefs.getSubOutlineThickness(), accent, val -> {
                    prefs.setSubOutlineThickness(val);
                    dirty[0] = true;
                    host.onSubtitlePreviewChanged();
                });

        // Bottom margin
        addChoiceRow(act, body, "Default Margin", new String[]{"Low (16)", "Standard (36)", "High (72)", "Top-Mid (120)"},
                new int[]{16, 36, 72, 120}, prefs.getSubBottomMargin(), accent, val -> {
                    prefs.setSubBottomMargin(val);
                    dirty[0] = true;
                    host.onSubtitlePreviewChanged();
                });

        // HUD Lift Gap
        addChoiceRow(act, body, "HUD Lift Gap (Above Tools)", new String[]{"0px", "3px (Default)", "8px", "16px"},
                new int[]{0, 3, 8, 16}, prefs.getSubHudLiftGap(), accent, val -> {
                    prefs.setSubHudLiftGap(val);
                    dirty[0] = true;
                    host.onSubtitlePreviewChanged();
                });

        CheckBox cbBold = makeCheck(act, "Bold Text", prefs.isSubBold(), accent, chk -> {
            prefs.setSubBold(chk);
            dirty[0] = true;
            host.onSubtitlePreviewChanged();
        });
        body.addView(cbBold);

        CheckBox cbShadow = makeCheck(act, "Drop Shadow", prefs.isSubShadowEnabled(), accent, chk -> {
            prefs.setSubShadowEnabled(chk);
            dirty[0] = true;
            host.onSubtitlePreviewChanged();
        });
        body.addView(cbShadow);

        TextView tip = new TextView(act);
        tip.setText("Tip: Long-press any caption on screen to drag it, or pinch with 2 fingers to resize.");
        tip.setTextColor(0xFF8E94A3);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tip.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 4), UiHelper.dp(act, 4), UiHelper.dp(act, 4));
        body.addView(tip);

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = UiHelper.dp(act, 8);

        TextView btnResetPos = makeChip(act, "Reset Pos", false, accent);
        btnResetPos.setOnClickListener(v -> {
            prefs.resetSubPosNorm();
            dirty[0] = true;
            host.onSubtitlePreviewChanged();
            host.showHud("Subtitle position reset");
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, UiHelper.dp(act, 38), 1f);
        rlp.setMarginEnd(UiHelper.dp(act, 8));
        btnRow.addView(btnResetPos, rlp);

        TextView btnApply = makeChip(act, "Done", true, accent);
        btnApply.setOnClickListener(v -> bs.dismiss());
        btnRow.addView(btnApply, new LinearLayout.LayoutParams(0, UiHelper.dp(act, 38), 1.5f));
        body.addView(btnRow, blp);

        scroll.addView(body);
        root.addView(scroll);
        bs.setContentView(root);
        UiHelper.setupNonDraggableSheet(bs, true, true);
        bs.setOnDismissListener(d -> {
            if (dirty[0]) host.onSubtitleStyleChanged();
            host.endModal(token);
        });
        bs.show();
    }

    static void showSleepTimerSheet(PlayerActivity act, Host host) {
        final int token = host.beginModal();
        PrefsManager prefs = host.getPrefs();
        int accent = prefs.getAccentColor();
        BottomSheetDialog bs = new BottomSheetDialog(act);
        host.registerActiveDialog(bs);
        LinearLayout root = createSheetRoot(act, "Sleep Timer");

        String[] actNames = {"Pause Playback & Keep Player Open", "Pause & Close Player"};
        TextView actionRow = new TextView(act);
        actionRow.setText("When timer expires: " + actNames[prefs.getSleepTimerAction()]);
        actionRow.setTextColor(accent);
        actionRow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        actionRow.setTypeface(NexaTheme.inter(act, 600));
        actionRow.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 4), UiHelper.dp(act, 4), UiHelper.dp(act, 8));
        actionRow.setOnClickListener(v -> {
            int next = (prefs.getSleepTimerAction() + 1) % 2;
            prefs.setSleepTimerAction(next);
            actionRow.setText("When timer expires: " + actNames[next]);
        });
        root.addView(actionRow);

        MaxHeightScrollView scroll = new MaxHeightScrollView(act);
        scroll.setMaxHeightFraction(0.38f);
        LinearLayout listBody = new LinearLayout(act);
        listBody.setOrientation(LinearLayout.VERTICAL);

        String[] opts = {"Off", "15 Minutes", "30 Minutes", "60 Minutes", "End of Current Video", "End of Queue", "Custom Minutes..."};
        for (int i = 0; i < opts.length; i++) {
            final int idx = i;
            TextView row = new TextView(act);
            row.setText(opts[i]);
            row.setTextColor(0xFFF1F3F7);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            row.setMinimumHeight(UiHelper.dp(act, 38));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiHelper.dp(act, 6), UiHelper.dp(act, 6), UiHelper.dp(act, 6), UiHelper.dp(act, 6));
            row.setOnClickListener(v -> {
                bs.dismiss();
                if (idx == 0) {
                    host.cancelSleepTimer();
                    host.showHud("Sleep Timer Off");
                } else if (idx >= 1 && idx <= 3) {
                    int m = new int[]{0, 15, 30, 60}[idx];
                    host.scheduleSleepTimer(m * 60_000L, false, false);
                    host.showHud("Sleep in " + m + " min");
                } else if (idx == 4) {
                    host.scheduleSleepTimer(0L, true, false);
                    host.showHud("Sleep after this video");
                } else if (idx == 5) {
                    host.scheduleSleepTimer(0L, false, true);
                    host.showHud("Sleep at end of queue");
                } else {
                    EditText et = UiHelper.styledInput(act, "Minutes (e.g. 45)", "45");
                    et.setInputType(InputType.TYPE_CLASS_NUMBER);
                    AlertDialog customDlg = UiHelper.showDialog(UiHelper.dialogBuilder(act)
                            .setTitle("Custom Sleep Timer")
                            .setView(UiHelper.wrapDialogInput(act, et))
                            .setPositiveButton("Start", (d, w) -> {
                                try {
                                    int mins = Integer.parseInt(et.getText().toString().trim());
                                    if (mins > 0) {
                                        host.scheduleSleepTimer(mins * 60_000L, false, false);
                                        host.showHud("Sleep in " + mins + " min");
                                    }
                                } catch (Exception ignored) {}
                            })
                            .setNegativeButton("Cancel", null));
                    host.registerActiveDialog(customDlg);
                }
            });
            listBody.addView(row);
        }

        scroll.addView(listBody);
        root.addView(scroll);
        bs.setContentView(root);
        UiHelper.setupCompactPlayerSheet(bs);
        bs.setOnDismissListener(d -> host.endModal(token));
        bs.show();
    }

    static void showDiagnosticsDialog(PlayerActivity act, Host host) {
        final int token = host.beginModal();
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(act)
                .setTitle("Media & Playback Diagnostics")
                .setMessage(host.buildDiagnosticsText())
                .setPositiveButton("OK", null));
        host.registerActiveDialog(dlg);
        dlg.setOnDismissListener(d -> host.endModal(token));
    }

    private static LinearLayout createSheetRoot(PlayerActivity act, String title) {
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(UiHelper.dp(act, 14), UiHelper.dp(act, 10), UiHelper.dp(act, 14), UiHelper.dp(act, 12));

        View handle = new View(act);
        handle.setBackground(NexaTheme.roundedShape(NexaTheme.borderPopover(true), UiHelper.dp(act, 4)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(UiHelper.dp(act, 36), UiHelper.dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(handle, hlp);

        TextView tvTitle = new TextView(act);
        tvTitle.setText(title);
        tvTitle.setTextColor(NexaTheme.textPrimary(true));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        tvTitle.setTypeface(NexaTheme.inter(act, 700));
        tvTitle.setPadding(0, UiHelper.dp(act, 10), 0, UiHelper.dp(act, 6));
        root.addView(tvTitle);
        return root;
    }

    private static TextView makeChip(PlayerActivity act, String text, boolean active, int accent) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextColor(0xFFF1F3F7);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        if (active) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(accent);
            gd.setCornerRadius(UiHelper.dp(act, 16));
            tv.setBackground(gd);
        } else {
            tv.setBackgroundResource(R.drawable.bg_chip_pill);
        }
        return tv;
    }

    private static CheckBox makeCheck(PlayerActivity act, String label, boolean checked, int accent, java.util.function.Consumer<Boolean> onToggle) {
        CheckBox cb = new CheckBox(act);
        cb.setText(label);
        cb.setTextColor(0xFFF1F3F7);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cb.setChecked(checked);
        cb.setButtonTintList(ColorStateList.valueOf(accent));
        cb.setMinimumHeight(UiHelper.dp(act, 38));
        cb.setOnCheckedChangeListener((b, chk) -> onToggle.accept(chk));
        return cb;
    }

    private static void addChoiceRow(
            PlayerActivity act, LinearLayout parent, String title, String[] labels,
            int[] vals, int curVal, int accent, java.util.function.IntConsumer onPick) {
        TextView tv = new TextView(act);
        tv.setText(title);
        tv.setTextColor(0xFF8E94A3);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setPadding(UiHelper.dp(act, 4), UiHelper.dp(act, 8), UiHelper.dp(act, 4), UiHelper.dp(act, 5));
        parent.addView(tv);

        int cols = labels.length >= 4 ? 2 : Math.max(1, labels.length);
        TextView[] chips = new TextView[labels.length];
        LinearLayout curRow = null;
        int gapH = UiHelper.dp(act, 6);
        int gapV = UiHelper.dp(act, 6);
        int padH = UiHelper.dp(act, 10);

        for (int i = 0; i < labels.length; i++) {
            if (i % cols == 0) {
                curRow = new LinearLayout(act);
                curRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rowLp.topMargin = gapV;
                parent.addView(curRow, rowLp);
            }
            final int idx = i;
            boolean sel = vals[i] == curVal;
            TextView c = makeChip(act, labels[i], sel, accent);
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            c.setSingleLine(true);
            c.setEllipsize(android.text.TextUtils.TruncateAt.END);
            c.setPadding(padH, 0, padH, 0);
            chips[i] = c;

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiHelper.dp(act, 36), 1f);
            if (i % cols != cols - 1) lp.setMarginEnd(gapH);
            c.setOnClickListener(v -> {
                for (int j = 0; j < chips.length; j++) {
                    boolean active = j == idx;
                    chips[j].setTextColor(0xFFF1F3F7);
                    if (active) {
                        GradientDrawable gd = new GradientDrawable();
                        gd.setColor(accent);
                        gd.setCornerRadius(UiHelper.dp(act, 16));
                        chips[j].setBackground(gd);
                    } else {
                        chips[j].setBackgroundResource(R.drawable.bg_chip_pill);
                    }
                }
                onPick.accept(vals[idx]);
            });
            curRow.addView(c, lp);
        }
    }
}
