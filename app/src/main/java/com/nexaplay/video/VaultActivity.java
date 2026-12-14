package com.nexaplay.video;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class VaultActivity extends AppCompatActivity {
    private static final String VAULT_SORT_SCOPE = "__VAULT__";

    private VaultManager vault;
    private PrefsManager prefs;
    private View vaultRoot, vaultTopBar, vaultHeaderDivider, vaultHeroBadge, pinArea, vaultContentArea, fabAdd;
    private View vaultSearchDrawerContainer, vaultSearchPill, vaultSubBarBlock, vaultSubBarDivider, btnVaultViewDropdown, btnVaultSort;
    private TextView tvVaultTitle, tvPinPrompt, tvPinStatus, tvVaultEmpty, btnForgotPin, btnClearVaultSearch;
    private TextView tvVaultViewDrop, tvVaultCountSummary, tvVaultSortLabel;
    private ImageView btnVaultBack, btnVaultSearch, btnVaultInfo, btnBiometricPin, ivVaultHero;
    private ImageView ivVaultSearchDrawerIcon, ivVaultViewChevron, ivVaultSortIcon;
    private EditText etHiddenPin, etVaultSearch;
    private final TextView[] boxes = new TextView[4];
    private RecyclerView recycler;
    private Button btnConfirmEncrypt;

    private String pinMode = "unlock", firstPin = "", entered = "";
    private int revealedIndex = -1;
    private boolean cursorVisible = true;
    private boolean updatingPinText = false;
    private boolean verifyingPin = false;
    private boolean setupRecoveryPromptShown = false;
    private boolean pickerFallbackScanTriggered = false;
    private boolean unlocked = false, inPickerFolders = false;
    private boolean vaultFoldersMode = true;
    private FolderItem openPickerFolder = null;
    private FolderItem openVaultFolder = null;
    private String vaultSearchQuery = "";
    private int vaultSortMode = MediaLibraryScanner.SORT_NAME;
    private boolean vaultSortAsc = true;

    private final ExecutorService vaultBgExec = Executors.newSingleThreadExecutor();
    private final ArrayList<VideoItem> allVaultVideos = new ArrayList<>();
    private final ArrayList<FolderItem> vaultFolders = new ArrayList<>();
    private final ArrayList<VideoItem> visibleVaultVideos = new ArrayList<>();
    private final HashSet<String> pickedPaths = new HashSet<>();
    private final ArrayList<VaultManager.LockOutcome> pendingScopedRollback = new ArrayList<>();
    private int pendingImmediateSuccessCount = 0;
    private final ArrayDeque<VaultManager.LockOutcome> pendingQQueue = new ArrayDeque<>();
    private int pendingQConfirmedCount = 0;
    private int pendingQOriginalCount = 0;

    private final ActivityResultLauncher<IntentSenderRequest> vaultDeleteRequestLauncher =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result -> {
                if (!pendingQQueue.isEmpty()) {
                    VaultManager.LockOutcome cur = pendingQQueue.pollFirst();
                    if (result != null && result.getResultCode() == RESULT_OK) {
                        if (cur != null && cur.item != null && cur.item.path != null) {
                            ArrayList<String> one = new ArrayList<>(1);
                            one.add(cur.item.path);
                            MainActivity.removeVideosFromLibraryCache(VaultActivity.this, one);
                        }
                        pendingQConfirmedCount++;
                    } else if (cur != null && cur.vaultFileName != null) {
                        vault.deleteVaultByFileName(cur.vaultFileName);
                    }
                    launchNextAndroid10Delete();
                    return;
                }

                if (pendingScopedRollback.isEmpty()) return;
                ArrayList<VaultManager.LockOutcome> outcomes = new ArrayList<>(pendingScopedRollback);
                int immediateOk = pendingImmediateSuccessCount;
                pendingScopedRollback.clear();
                pendingImmediateSuccessCount = 0;

                if (result != null && result.getResultCode() == RESULT_OK) {
                    ArrayList<String> confirmedPaths = new ArrayList<>();
                    for (VaultManager.LockOutcome o : outcomes) {
                        if (o.item != null && o.item.path != null) confirmedPaths.add(o.item.path);
                    }
                    MainActivity.removeVideosFromLibraryCache(VaultActivity.this, confirmedPaths);
                    int total = immediateOk + confirmedPaths.size();
                    Toast.makeText(VaultActivity.this, total + " file(s) moved to Vault", Toast.LENGTH_SHORT).show();
                    if (unlocked && !inPickerFolders) renderVaultView();
                } else {
                    ArrayList<String> rollbackNames = new ArrayList<>();
                    for (VaultManager.LockOutcome o : outcomes) {
                        if (o.vaultFileName != null) rollbackNames.add(o.vaultFileName);
                    }
                    vault.deleteVaultByFileNames(rollbackNames);
                    if (unlocked && !inPickerFolders) renderVaultView();
                    String msg = immediateOk > 0
                            ? (immediateOk + " moved, remaining cancelled")
                            : "Cancelled — original files kept";
                    Toast.makeText(VaultActivity.this, msg, Toast.LENGTH_SHORT).show();
                }
            });

    private final Handler pinHandler = new Handler(Looper.getMainLooper());
    private final Runnable cursorBlinkRunnable = new Runnable() {
        @Override public void run() {
            if (!unlocked && !isFinishing() && !isDestroyed()) {
                cursorVisible = !cursorVisible;
                updateBoxes();
                pinHandler.postDelayed(this, 520L);
            }
        }
    };
    private final Runnable maskDigitRunnable = () -> {
        revealedIndex = -1;
        updateBoxes();
    };
    private final Runnable lockoutTickRunnable = new Runnable() {
        @Override public void run() {
            if (unlocked || isFinishing() || isDestroyed()) return;
            long remMs = vault != null ? vault.getLockoutRemainingMs() : 0L;
            if (remMs > 0L) {
                long secs = (remMs + 999L) / 1000L;
                if (etHiddenPin != null) etHiddenPin.setEnabled(false);
                if (tvPinStatus != null) {
                    tvPinStatus.setVisibility(View.VISIBLE);
                    tvPinStatus.setText("Too many wrong attempts. Try again in " + secs + "s");
                }
                pinHandler.postDelayed(this, 500L);
            } else {
                if (etHiddenPin != null) etHiddenPin.setEnabled(true);
                if (tvPinStatus != null) {
                    tvPinStatus.setText("");
                    tvPinStatus.setVisibility(View.GONE);
                }
                focusNativePinKeyboard();
            }
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_vault);

        vault = new VaultManager(this);
        prefs = new PrefsManager(this);
        vaultSortMode = prefs.raw().getInt("vault_sort_m", MediaLibraryScanner.SORT_NAME);
        vaultSortAsc = prefs.raw().getBoolean("vault_sort_a", true);

        vaultRoot = findViewById(R.id.vaultRoot);
        vaultTopBar = findViewById(R.id.vaultTopBar);
        vaultHeaderDivider = findViewById(R.id.vaultHeaderDivider);
        vaultHeroBadge = findViewById(R.id.vaultHeroBadge);
        ivVaultHero = findViewById(R.id.ivVaultHero);
        btnVaultBack = findViewById(R.id.btnVaultBack);
        btnVaultSearch = findViewById(R.id.btnVaultSearch);
        vaultSearchDrawerContainer = findViewById(R.id.vaultSearchDrawerContainer);
        vaultSearchPill = findViewById(R.id.vaultSearchPill);
        ivVaultSearchDrawerIcon = findViewById(R.id.ivVaultSearchDrawerIcon);
        etVaultSearch = findViewById(R.id.etVaultSearch);
        btnClearVaultSearch = findViewById(R.id.btnClearVaultSearch);

        vaultSubBarBlock = findViewById(R.id.vaultSubBarBlock);
        vaultSubBarDivider = findViewById(R.id.vaultSubBarDivider);
        btnVaultViewDropdown = findViewById(R.id.btnVaultViewDropdown);
        tvVaultViewDrop = findViewById(R.id.tvVaultViewDrop);
        ivVaultViewChevron = findViewById(R.id.ivVaultViewChevron);
        tvVaultCountSummary = findViewById(R.id.tvVaultCountSummary);
        btnVaultSort = findViewById(R.id.btnVaultSort);
        ivVaultSortIcon = findViewById(R.id.ivVaultSortIcon);
        tvVaultSortLabel = findViewById(R.id.tvVaultSortLabel);

        ViewCompat.setOnApplyWindowInsetsListener(vaultRoot, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            return insets;
        });

        pinArea = findViewById(R.id.pinArea);
        vaultContentArea = findViewById(R.id.vaultContentArea);
        tvVaultTitle = findViewById(R.id.tvVaultTitle);
        btnVaultInfo = findViewById(R.id.btnVaultInfo);
        tvPinPrompt = findViewById(R.id.tvPinPrompt);
        tvPinStatus = findViewById(R.id.tvPinStatus);
        tvVaultEmpty = findViewById(R.id.tvVaultEmpty);
        btnForgotPin = findViewById(R.id.btnForgotPin);
        btnBiometricPin = findViewById(R.id.btnBiometricPin);
        etHiddenPin = findViewById(R.id.etHiddenPin);

        boxes[0] = findViewById(R.id.pinBox1);
        boxes[1] = findViewById(R.id.pinBox2);
        boxes[2] = findViewById(R.id.pinBox3);
        boxes[3] = findViewById(R.id.pinBox4);
        recycler = findViewById(R.id.vaultRecycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        if (recycler.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) recycler.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        btnConfirmEncrypt = findViewById(R.id.btnConfirmEncrypt);
        fabAdd = findViewById(R.id.fabVaultAdd);

        applyVaultTheme();

        btnVaultBack.setOnClickListener(v -> onBackPressed());
        if (btnVaultSearch != null) {
            btnVaultSearch.setOnClickListener(v -> toggleVaultSearch());
        }
        if (btnClearVaultSearch != null) {
            btnClearVaultSearch.setOnClickListener(v -> {
                if (etVaultSearch != null) etVaultSearch.setText("");
            });
        }
        if (etVaultSearch != null) {
            etVaultSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    vaultSearchQuery = s != null ? s.toString() : "";
                    if (btnClearVaultSearch != null) {
                        btnClearVaultSearch.setVisibility(vaultSearchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                    }
                    if (unlocked && !inPickerFolders) {
                        renderVaultContentList();
                    }
                }
            });
        }
        if (btnVaultViewDropdown != null) {
            btnVaultViewDropdown.setOnClickListener(this::showVaultViewDropdown);
        }
        if (btnVaultSort != null) {
            btnVaultSort.setOnClickListener(v -> SortSheetHelper.show(this, prefs, vaultSortMode, vaultSortAsc, (mode, asc) -> {
                vaultSortMode = mode;
                vaultSortAsc = asc;
                prefs.raw().edit().putInt("vault_sort_m", mode).putBoolean("vault_sort_a", asc).apply();
                renderVaultContentList();
            }));
        }

        btnVaultInfo.setOnClickListener(v -> {
            boolean hasBio = false;
            try {
                hasBio = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS;
            } catch (Exception ignored) {}
            AlertDialog.Builder dlg = UiHelper.dialogBuilder(this)
                    .setTitle("Private Vault")
                    .setMessage("Media files here are fully encrypted with AES-256 inside private storage and hidden from all gallery apps.");
            if (hasBio) {
                boolean enabled = prefs.isVaultBiometricEnabled();
                dlg.setNeutralButton(enabled ? "Disable Biometric" : "Enable Biometric", (d, w) -> {
                    boolean next = !enabled;
                    prefs.setVaultBiometricEnabled(next);
                    Toast.makeText(this, next ? "Vault biometric unlock enabled" : "Vault biometric unlock disabled", Toast.LENGTH_SHORT).show();
                });
            }
            dlg.setNegativeButton(vault.hasRecoverySecret() ? "Change Recovery" : "Set Recovery",
                    (d, w) -> showRecoverySetupDialog(false, null));
            dlg.setPositiveButton("OK", null);
            UiHelper.showDialog(dlg);
        });
        btnForgotPin.setOnClickListener(v -> {
            if (vault.hasRecoverySecret()) {
                showRecoveryVerifyDialog();
            } else if (isBiometricHardwareAvailable() && prefs.isVaultBiometricEnabled()) {
                UiHelper.showDialog(UiHelper.dialogBuilder(this)
                        .setTitle("Reset PIN")
                        .setMessage("Verify with biometrics to set a new PIN.")
                        .setPositiveButton("Use Biometric", (d, w) -> tryBiometric(true))
                        .setNegativeButton("Cancel", null));
            }
        });

        btnBiometricPin.setOnClickListener(v -> tryBiometric(false));

        fabAdd.setOnClickListener(v -> {
            closeVaultSearch();
            inPickerFolders = true;
            openPickerFolder = null;
            pickedPaths.clear();
            renderVaultView();
        });
        btnConfirmEncrypt.setOnClickListener(v -> encryptSelected());

        View.OnClickListener openKbListener = v -> focusNativePinKeyboard();
        findViewById(R.id.pinClickArea).setOnClickListener(openKbListener);
        findViewById(R.id.pinBoxes).setOnClickListener(openKbListener);

        etHiddenPin.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (updatingPinText || unlocked || verifyingPin) return;
                String digits = s.toString().replaceAll("[^0-9]", "");
                if (digits.length() > 4) digits = digits.substring(0, 4);
                if (!digits.equals(s.toString())) {
                    updatingPinText = true;
                    s.replace(0, s.length(), digits);
                    updatingPinText = false;
                }
                int prevLen = entered.length();
                entered = digits;
                if (entered.length() > prevLen) {
                    revealedIndex = entered.length() - 1;
                    pinHandler.removeCallbacks(maskDigitRunnable);
                    pinHandler.postDelayed(maskDigitRunnable, 300L);
                } else {
                    revealedIndex = -1;
                    pinHandler.removeCallbacks(maskDigitRunnable);
                }
                cursorVisible = true;
                updateBoxes();
                if (entered.length() == 4) {
                    pinHandler.postDelayed(VaultActivity.this::submitEnteredPin, 180L);
                }
            }
        });

        boolean hasBiometric = isBiometricHardwareAvailable();
        boolean bioAllowed = hasBiometric && prefs.isVaultBiometricEnabled();

        if (!vault.hasPin()) {
            pinMode = "create";
            tvPinPrompt.setText("Create 4-Digit PIN");
            btnBiometricPin.setVisibility(View.GONE);
            btnForgotPin.setVisibility(View.GONE);
        } else {
            pinMode = "unlock";
            tvPinPrompt.setText("Enter your PIN");
            btnBiometricPin.setVisibility(bioAllowed ? View.VISIBLE : View.GONE);
            btnForgotPin.setVisibility((vault.hasRecoverySecret() || bioAllowed) ? View.VISIBLE : View.GONE);
            if (vault.getLockoutRemainingMs() > 0L) {
                startLockoutCountdown();
            } else {
                int fails = vault.getFailedPinAttempts();
                if (fails > 0 && tvPinStatus != null) {
                    int rem = vault.getRemainingPinAttempts();
                    tvPinStatus.setVisibility(View.VISIBLE);
                    tvPinStatus.setText(rem + (rem == 1 ? " attempt left" : " attempts left"));
                }
                if (bioAllowed) tryBiometric(false);
            }
        }
        updateBoxes();
        pinHandler.postDelayed(cursorBlinkRunnable, 520L);
        pinHandler.postDelayed(this::focusNativePinKeyboard, 180L);
    }

    private boolean isBiometricHardwareAvailable() {
        try {
            return BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void startLockoutCountdown() {
        pinHandler.removeCallbacks(lockoutTickRunnable);
        pinHandler.post(lockoutTickRunnable);
    }

    private void applyVaultTheme() {
        boolean dark = prefs.isDarkMode();
        int accent = prefs.getAccentColor();
        int bg = NexaTheme.bgPlain(dark);
        int inkPrimary = NexaTheme.inkPrimary(dark);
        int inkSecondary = NexaTheme.inkSecondary(dark);
        int lineSubtle = NexaTheme.lineSubtle(dark);

        NexaTheme.applySystemBars(this, dark, bg, bg);
        vaultRoot.setBackgroundColor(bg);
        vaultTopBar.setBackgroundColor(bg);
        vaultHeaderDivider.setBackgroundColor(lineSubtle);
        vaultContentArea.setBackgroundColor(bg);
        if (vaultSubBarDivider != null) vaultSubBarDivider.setBackgroundColor(lineSubtle);

        btnVaultBack.setImageTintList(ColorStateList.valueOf(inkPrimary));
        if (btnVaultSearch != null) btnVaultSearch.setImageTintList(ColorStateList.valueOf(inkPrimary));
        btnVaultInfo.setImageTintList(ColorStateList.valueOf(inkPrimary));
        tvVaultTitle.setTextColor(inkPrimary);
        tvVaultTitle.setTypeface(NexaTheme.inter(this, 700));

        if (vaultSearchDrawerContainer != null) vaultSearchDrawerContainer.setBackgroundColor(bg);
        if (vaultSearchPill != null) {
            vaultSearchPill.setBackground(NexaTheme.roundedStrokeShape(
                    NexaTheme.pillBg(dark),
                    NexaTheme.borderPopover(dark),
                    UiHelper.dp(this, 1),
                    UiHelper.dp(this, 12)));
        }
        if (ivVaultSearchDrawerIcon != null) ivVaultSearchDrawerIcon.setImageTintList(ColorStateList.valueOf(inkSecondary));
        if (etVaultSearch != null) {
            etVaultSearch.setTextColor(inkPrimary);
            etVaultSearch.setHintTextColor(inkSecondary);
            etVaultSearch.setTypeface(NexaTheme.inter(this, 400));
        }
        if (btnClearVaultSearch != null) btnClearVaultSearch.setTextColor(inkSecondary);

        if (tvVaultViewDrop != null) {
            tvVaultViewDrop.setTextColor(inkPrimary);
            tvVaultViewDrop.setTypeface(NexaTheme.inter(this, 600));
        }
        if (ivVaultViewChevron != null) ivVaultViewChevron.setImageTintList(ColorStateList.valueOf(inkPrimary));
        if (tvVaultCountSummary != null) {
            tvVaultCountSummary.setTextColor(inkSecondary);
            tvVaultCountSummary.setTypeface(NexaTheme.inter(this, 500));
        }
        if (ivVaultSortIcon != null) ivVaultSortIcon.setImageTintList(ColorStateList.valueOf(inkSecondary));
        if (tvVaultSortLabel != null) {
            tvVaultSortLabel.setTextColor(inkSecondary);
            tvVaultSortLabel.setTypeface(NexaTheme.inter(this, 600));
        }

        vaultHeroBadge.setBackground(NexaTheme.roundedShape(prefs.getAccentSoftColor(), UiHelper.dp(this, 18)));
        ivVaultHero.setImageTintList(ColorStateList.valueOf(accent));
        tvPinPrompt.setTextColor(inkPrimary);
        tvPinPrompt.setTypeface(NexaTheme.inter(this, 700));

        tvVaultEmpty.setTextColor(inkSecondary);
        tvVaultEmpty.setTypeface(NexaTheme.inter(this, 500));

        btnBiometricPin.setImageTintList(ColorStateList.valueOf(accent));
        btnForgotPin.setTextColor(accent);
        btnForgotPin.setTypeface(NexaTheme.inter(this, 600));

        fabAdd.setBackground(NexaTheme.roundedShape(accent, UiHelper.dp(this, 16)));
        btnConfirmEncrypt.setBackground(NexaTheme.roundedShape(accent, UiHelper.dp(this, 16)));
        btnConfirmEncrypt.setTypeface(NexaTheme.inter(this, 700));
    }

    private void toggleVaultSearch() {
        if (vaultSearchDrawerContainer == null) return;
        if (vaultSearchDrawerContainer.getVisibility() == View.VISIBLE) {
            closeVaultSearch();
        } else {
            vaultSearchDrawerContainer.setVisibility(View.VISIBLE);
            if (etVaultSearch != null) {
                etVaultSearch.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(etVaultSearch, InputMethodManager.SHOW_IMPLICIT);
            }
        }
    }

    private void closeVaultSearch() {
        if (vaultSearchDrawerContainer != null) {
            vaultSearchDrawerContainer.setVisibility(View.GONE);
        }
        if (etVaultSearch != null) {
            etVaultSearch.setText("");
            etVaultSearch.clearFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(etVaultSearch.getWindowToken(), 0);
        }
        vaultSearchQuery = "";
    }

    private void showVaultViewDropdown(View anchor) {
        boolean dark = prefs.isDarkMode();
        int accent = prefs.getAccentColor();
        int inkPrimary = NexaTheme.inkPrimary(dark);
        int inkSecondary = NexaTheme.inkSecondary(dark);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = UiHelper.dp(this, 8);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(NexaTheme.roundedStrokeShape(
                NexaTheme.surfaceElevated(dark),
                NexaTheme.borderPopover(dark),
                UiHelper.dp(this, 1),
                UiHelper.dp(this, 12)));
        card.setElevation(UiHelper.dp(this, 8));

        PopupWindow pw = new PopupWindow(card, UiHelper.dp(this, 168), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setOutsideTouchable(true);
        pw.setElevation(UiHelper.dp(this, 8));

        String[] labels = {"Folders", "All Videos"};
        boolean[] modes = {true, false};
        for (int i = 0; i < labels.length; i++) {
            final boolean isFolders = modes[i];
            boolean selected = (vaultFoldersMode == isFolders);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiHelper.dp(this, 12), UiHelper.dp(this, 10), UiHelper.dp(this, 12), UiHelper.dp(this, 10));
            row.setBackground(NexaTheme.roundedShape(selected ? NexaTheme.pillBg(dark) : Color.TRANSPARENT, UiHelper.dp(this, 8)));

            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextColor(selected ? inkPrimary : inkSecondary);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tv.setTypeface(NexaTheme.inter(this, selected ? 700 : 500));
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (selected) {
                ImageView check = new ImageView(this);
                check.setImageResource(R.drawable.ic_check_circle);
                check.setImageTintList(ColorStateList.valueOf(accent));
                row.addView(check, new LinearLayout.LayoutParams(UiHelper.dp(this, 16), UiHelper.dp(this, 16)));
            }
            row.setOnClickListener(v -> {
                pw.dismiss();
                vaultFoldersMode = isFolders;
                openVaultFolder = null;
                renderVaultContentList();
            });
            card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        pw.showAsDropDown(anchor, 0, UiHelper.dp(this, 4));
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        pinHandler.removeCallbacksAndMessages(null);
        vaultBgExec.shutdownNow();
    }

    private void focusNativePinKeyboard() {
        if (unlocked || etHiddenPin == null || !etHiddenPin.isEnabled()) return;
        etHiddenPin.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(etHiddenPin, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideNativeKeyboard() {
        if (etHiddenPin == null) return;
        etHiddenPin.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etHiddenPin.getWindowToken(), 0);
    }

    private void setHiddenPinValue(String val) {
        updatingPinText = true;
        entered = val;
        etHiddenPin.setText(val);
        etHiddenPin.setSelection(val.length());
        updatingPinText = false;
        revealedIndex = -1;
        pinHandler.removeCallbacks(maskDigitRunnable);
        updateBoxes();
    }

    private void submitEnteredPin() {
        if (unlocked || verifyingPin || entered.length() < 4) return;
        String curPin = entered;
        if ("create".equals(pinMode)) {
            firstPin = curPin;
            pinMode = "confirm";
            tvPinPrompt.setText("Confirm your PIN");
            if (tvPinStatus != null) tvPinStatus.setVisibility(View.GONE);
            setHiddenPinValue("");
        } else if ("confirm".equals(pinMode)) {
            if (firstPin.equals(curPin)) {
                showRecoverySetupDialog(true, firstPin);
            } else {
                Toast.makeText(this, "PINs do not match", Toast.LENGTH_SHORT).show();
                pinMode = "create";
                tvPinPrompt.setText("Create 4-Digit PIN");
                setHiddenPinValue("");
            }
        } else if ("reset_create".equals(pinMode)) {
            firstPin = curPin;
            pinMode = "reset_confirm";
            tvPinPrompt.setText("Confirm your new PIN");
            if (tvPinStatus != null) tvPinStatus.setVisibility(View.GONE);
            setHiddenPinValue("");
        } else if ("reset_confirm".equals(pinMode)) {
            if (firstPin.equals(curPin)) {
                verifyingPin = true;
                vaultBgExec.execute(() -> {
                    vault.setPin(firstPin);
                    runOnUiThread(() -> {
                        verifyingPin = false;
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(this, "Vault PIN updated", Toast.LENGTH_SHORT).show();
                        unlockSuccess();
                    });
                });
            } else {
                Toast.makeText(this, "PINs do not match", Toast.LENGTH_SHORT).show();
                pinMode = "reset_create";
                tvPinPrompt.setText("Create New 4-Digit PIN");
                setHiddenPinValue("");
            }
        } else {
            if (vault.getLockoutRemainingMs() > 0L) {
                setHiddenPinValue("");
                startLockoutCountdown();
                return;
            }
            verifyingPin = true;
            vaultBgExec.execute(() -> {
                VaultManager.PinCheckResult res = vault.checkPinWithLockout(curPin);
                runOnUiThread(() -> {
                    verifyingPin = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (res.success) {
                        if (tvPinStatus != null) {
                            tvPinStatus.setText("");
                            tvPinStatus.setVisibility(View.GONE);
                        }
                        unlockSuccess();
                    } else if (res.lockedOut) {
                        setHiddenPinValue("");
                        startLockoutCountdown();
                    } else {
                        if (tvPinStatus != null) {
                            tvPinStatus.setVisibility(View.VISIBLE);
                            tvPinStatus.setText("Wrong PIN • " + res.remainingAttempts
                                    + (res.remainingAttempts == 1 ? " attempt left" : " attempts left"));
                        }
                        setHiddenPinValue("");
                    }
                });
            });
        }
    }

    private void showRecoverySetupDialog(boolean initialSetup, final String pendingPin) {
        boolean dark = prefs.isDarkMode();
        int inkPrimary = NexaTheme.inkPrimary(dark);
        int inkSecondary = NexaTheme.inkSecondary(dark);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = UiHelper.dp(this, 20);
        container.setPadding(pad, UiHelper.dp(this, 10), pad, UiHelper.dp(this, 4));

        TextView hintMsg = new TextView(this);
        hintMsg.setText("Create a Recovery Password or PIN (at least 4 characters). You will need it if you ever forget your Vault PIN.");
        hintMsg.setTextColor(inkSecondary);
        hintMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        hintMsg.setTypeface(NexaTheme.inter(this, 400));
        container.addView(hintMsg);

        EditText etRec1 = new EditText(this);
        etRec1.setHint("Recovery Password / PIN");
        etRec1.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etRec1.setTextColor(inkPrimary);
        etRec1.setHintTextColor(inkSecondary);
        etRec1.setTypeface(NexaTheme.inter(this, 500));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = UiHelper.dp(this, 12);
        container.addView(etRec1, lp1);

        EditText etRec2 = new EditText(this);
        etRec2.setHint("Confirm Recovery Password / PIN");
        etRec2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etRec2.setTextColor(inkPrimary);
        etRec2.setHintTextColor(inkSecondary);
        etRec2.setTypeface(NexaTheme.inter(this, 500));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = UiHelper.dp(this, 8);
        container.addView(etRec2, lp2);

        AlertDialog.Builder b = UiHelper.dialogBuilder(this)
                .setTitle(initialSetup ? "Set Recovery Password" : (vault.hasRecoverySecret() ? "Change Recovery Password" : "Set Recovery Password"))
                .setView(container)
                .setCancelable(!initialSetup)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", (d, w) -> {
                    if (initialSetup) {
                        firstPin = "";
                        pinMode = "create";
                        tvPinPrompt.setText("Create 4-Digit PIN");
                        setHiddenPinValue("");
                        Toast.makeText(this, "Recovery password is required to finish setup", Toast.LENGTH_SHORT).show();
                        focusNativePinKeyboard();
                    }
                });

        AlertDialog dlg = UiHelper.showDialog(b);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String s1 = etRec1.getText() != null ? etRec1.getText().toString().trim() : "";
            String s2 = etRec2.getText() != null ? etRec2.getText().toString().trim() : "";
            if (s1.length() < 4) {
                Toast.makeText(this, "Enter at least 4 characters", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!s1.equals(s2)) {
                Toast.makeText(this, "Recovery passwords do not match", Toast.LENGTH_SHORT).show();
                return;
            }
            dlg.dismiss();
            verifyingPin = true;
            vaultBgExec.execute(() -> {
                if (initialSetup && pendingPin != null) {
                    vault.setPin(pendingPin);
                }
                vault.setRecoverySecret(s1);
                runOnUiThread(() -> {
                    verifyingPin = false;
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, initialSetup ? "Vault PIN & Recovery Password saved" : "Recovery Password updated", Toast.LENGTH_SHORT).show();
                    if (initialSetup && !unlocked) {
                        unlockSuccess();
                    }
                });
            });
        });
    }

    private void showRecoveryVerifyDialog() {
        boolean dark = prefs.isDarkMode();
        int inkPrimary = NexaTheme.inkPrimary(dark);
        int inkSecondary = NexaTheme.inkSecondary(dark);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = UiHelper.dp(this, 20);
        container.setPadding(pad, UiHelper.dp(this, 10), pad, UiHelper.dp(this, 4));

        TextView msg = new TextView(this);
        msg.setText("Enter your Recovery Password to reset your Vault PIN.");
        msg.setTextColor(inkSecondary);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        msg.setTypeface(NexaTheme.inter(this, 400));
        container.addView(msg);

        EditText etRec = new EditText(this);
        etRec.setHint("Recovery Password / PIN");
        etRec.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etRec.setTextColor(inkPrimary);
        etRec.setHintTextColor(inkSecondary);
        etRec.setTypeface(NexaTheme.inter(this, 500));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiHelper.dp(this, 12);
        container.addView(etRec, lp);

        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Recover Vault PIN")
                .setView(container)
                .setPositiveButton("Verify", null)
                .setNegativeButton("Cancel", null));

        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String rec = etRec.getText() != null ? etRec.getText().toString().trim() : "";
            if (rec.isEmpty()) {
                Toast.makeText(this, "Enter recovery password", Toast.LENGTH_SHORT).show();
                return;
            }
            vaultBgExec.execute(() -> {
                boolean ok = vault.verifyRecoverySecret(rec);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (ok) {
                        dlg.dismiss();
                        vault.resetPinLockout();
                        pinHandler.removeCallbacks(lockoutTickRunnable);
                        if (etHiddenPin != null) etHiddenPin.setEnabled(true);
                        if (tvPinStatus != null) {
                            tvPinStatus.setText("");
                            tvPinStatus.setVisibility(View.GONE);
                        }
                        pinMode = "reset_create";
                        firstPin = "";
                        setHiddenPinValue("");
                        tvPinPrompt.setText("Create New 4-Digit PIN");
                        focusNativePinKeyboard();
                    } else {
                        Toast.makeText(this, "Incorrect recovery password", Toast.LENGTH_SHORT).show();
                    }
                });
            });
        });
    }

    private void tryBiometric(boolean resetOnAuth) {
        try {
            if (!isBiometricHardwareAvailable()) return;
            if (!prefs.isVaultBiometricEnabled()) return;
            new BiometricPrompt(this, ContextCompat.getMainExecutor(this), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult r) {
                    vault.resetPinLockout();
                    pinHandler.removeCallbacks(lockoutTickRunnable);
                    if (etHiddenPin != null) etHiddenPin.setEnabled(true);
                    if (tvPinStatus != null) {
                        tvPinStatus.setText("");
                        tvPinStatus.setVisibility(View.GONE);
                    }
                    if (resetOnAuth) {
                        pinMode = "reset_create";
                        firstPin = "";
                        setHiddenPinValue("");
                        tvPinPrompt.setText("Create New 4-Digit PIN");
                        focusNativePinKeyboard();
                    } else {
                        unlockSuccess();
                    }
                }
            }).authenticate(new BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Private Vault")
                    .setNegativeButtonText("Use PIN")
                    .build());
        } catch (Exception ignored) {}
    }

    private void updateBoxes() {
        boolean dark = prefs.isDarkMode();
        int accent = prefs.getAccentColor();
        int ink = NexaTheme.inkPrimary(dark);
        int fill = NexaTheme.pillBg(dark);
        int idleBorder = NexaTheme.borderPopover(dark);
        float radius = UiHelper.dp(this, 14);
        int activeStroke = UiHelper.dp(this, 2);
        int idleStroke = UiHelper.dp(this, 1);

        for (int i = 0; i < 4; i++) {
            boolean hasDigit = i < entered.length();
            boolean isActive = !unlocked && i == entered.length();
            boxes[i].setTextColor(isActive && !hasDigit ? accent : ink);
            boxes[i].setTypeface(NexaTheme.inter(this, 700));
            boxes[i].setBackground(NexaTheme.roundedStrokeShape(
                    fill,
                    isActive ? accent : idleBorder,
                    isActive ? activeStroke : idleStroke,
                    radius));
            if (hasDigit) {
                if (i == revealedIndex) {
                    boxes[i].setText(String.valueOf(entered.charAt(i)));
                } else {
                    boxes[i].setText("●");
                }
            } else if (isActive && cursorVisible) {
                boxes[i].setText("|");
            } else {
                boxes[i].setText("");
            }
        }
    }

    private void unlockSuccess() {
        unlocked = true;
        pinHandler.removeCallbacks(cursorBlinkRunnable);
        pinHandler.removeCallbacks(maskDigitRunnable);
        pinHandler.removeCallbacks(lockoutTickRunnable);
        hideNativeKeyboard();
        applyVaultTheme();
        tvVaultTitle.setVisibility(View.VISIBLE);
        btnVaultInfo.setVisibility(View.VISIBLE);
        if (btnVaultSearch != null) btnVaultSearch.setVisibility(View.VISIBLE);
        vaultHeaderDivider.setVisibility(View.VISIBLE);
        pinArea.setVisibility(View.GONE);
        vaultContentArea.setVisibility(View.VISIBLE);
        renderVaultView();
        if (!vault.hasRecoverySecret() && !setupRecoveryPromptShown) {
            setupRecoveryPromptShown = true;
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Add Recovery Password")
                    .setMessage("Protect access to your Vault in case you forget your 4-digit PIN.")
                    .setPositiveButton("Set Now", (d, w) -> showRecoverySetupDialog(false, null))
                    .setNegativeButton("Later", null));
        }
    }

    private void updateMoveToVaultFooterButton() {
        int count = pickedPaths.size();
        boolean show = inPickerFolders && openPickerFolder != null && count > 0;
        btnConfirmEncrypt.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            btnConfirmEncrypt.setText("Move to Vault (" + count + ")");
        }
        int bottomPad = show ? UiHelper.dp(this, 88) : (inPickerFolders ? UiHelper.dp(this, 16) : UiHelper.dp(this, 96));
        recycler.setPadding(recycler.getPaddingLeft(), recycler.getPaddingTop(), recycler.getPaddingRight(), bottomPad);
    }

    private void renderVaultView() {
        if (inPickerFolders) {
            fabAdd.setVisibility(View.GONE);
            if (btnVaultSearch != null) btnVaultSearch.setVisibility(View.GONE);
            if (vaultSubBarBlock != null) vaultSubBarBlock.setVisibility(View.GONE);
            if (openPickerFolder == null) {
                tvVaultTitle.setText("Select Folder");
                updateMoveToVaultFooterButton();
                ArrayList<FolderItem> rawFolders = MainActivity.getCachedFolders(this);
                ArrayList<FolderItem> folders = new ArrayList<>();
                for (FolderItem f : rawFolders) {
                    if (f != null && f.videos != null && !f.videos.isEmpty()) folders.add(f);
                }
                if (folders.isEmpty() && !pickerFallbackScanTriggered) {
                    pickerFallbackScanTriggered = true;
                    tvVaultEmpty.setText("Scanning folders...");
                    tvVaultEmpty.setVisibility(View.VISIBLE);
                    vaultBgExec.execute(() -> {
                        MediaLibraryScanner.ScanResult sr = MediaLibraryScanner.scanDevice(VaultActivity.this, prefs);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (sr != null && sr.folders != null) {
                                ArrayList<FolderItem> scanned = new ArrayList<>();
                                for (FolderItem f : sr.folders) {
                                    if (f != null && f.videos != null && !f.videos.isEmpty()) scanned.add(f);
                                }
                                tvVaultEmpty.setText("No folders found");
                                tvVaultEmpty.setVisibility(scanned.isEmpty() ? View.VISIBLE : View.GONE);
                                if (inPickerFolders && openPickerFolder == null) {
                                    if (recycler.getAdapter() instanceof FolderAdapter) {
                                        ((FolderAdapter) recycler.getAdapter()).submitList(scanned);
                                    } else {
                                        recycler.setAdapter(new FolderAdapter(scanned, prefs, false, false, new FolderAdapter.OnFolderClick() {
                                            @Override public void onClick(FolderItem f) {
                                                openPickerFolder = f;
                                                pickedPaths.clear();
                                                renderVaultView();
                                            }
                                            @Override public void onMore(FolderItem f, View anchor) {}
                                        }));
                                    }
                                }
                            } else {
                                tvVaultEmpty.setText("No folders found");
                            }
                        });
                    });
                } else {
                    tvVaultEmpty.setText("No folders found");
                    tvVaultEmpty.setVisibility(folders.isEmpty() ? View.VISIBLE : View.GONE);
                }
                RecyclerView.Adapter<?> cur = recycler.getAdapter();
                if (cur instanceof FolderAdapter) {
                    ((FolderAdapter) cur).submitList(folders);
                } else {
                    recycler.setAdapter(new FolderAdapter(folders, prefs, false, false, new FolderAdapter.OnFolderClick() {
                        @Override public void onClick(FolderItem f) {
                            openPickerFolder = f;
                            pickedPaths.clear();
                            renderVaultView();
                        }
                        @Override public void onMore(FolderItem f, View anchor) {}
                    }));
                }
            } else {
                tvVaultTitle.setText(openPickerFolder.name);
                tvVaultEmpty.setText("No videos in this folder");
                tvVaultEmpty.setVisibility(openPickerFolder.videos.isEmpty() ? View.VISIBLE : View.GONE);
                updateMoveToVaultFooterButton();
                RecyclerView.Adapter<?> cur = recycler.getAdapter();
                if (cur instanceof VideoAdapter && ((VideoAdapter) cur).isPickerMode()) {
                    ((VideoAdapter) cur).submitList(openPickerFolder.videos);
                } else {
                    recycler.setAdapter(new VideoAdapter(openPickerFolder.videos, pickedPaths, prefs, true, false, new VideoAdapter.OnVideoAction() {
                        @Override public void onPlay(int pos) {}
                        @Override public void onMore(VideoItem item, View anchor) {}
                        @Override public void onToggleSelect(VideoItem item) {
                            if (item == null || item.path == null) return;
                            if (pickedPaths.contains(item.path)) pickedPaths.remove(item.path);
                            else pickedPaths.add(item.path);
                            updateMoveToVaultFooterButton();
                            if (recycler.getAdapter() instanceof VideoAdapter) {
                                ((VideoAdapter) recycler.getAdapter()).submitList(openPickerFolder.videos);
                            }
                        }
                    }));
                }
            }
            return;
        }

        if (btnVaultSearch != null) btnVaultSearch.setVisibility(View.VISIBLE);
        if (vaultSubBarBlock != null) vaultSubBarBlock.setVisibility(View.VISIBLE);
        btnConfirmEncrypt.setVisibility(View.GONE);
        recycler.setPadding(recycler.getPaddingLeft(), recycler.getPaddingTop(), recycler.getPaddingRight(), UiHelper.dp(this, 96));
        fabAdd.setVisibility(View.VISIBLE);
        allVaultVideos.clear();
        allVaultVideos.addAll(vault.getVaultVideos());
        rebuildVaultFolders();
        renderVaultContentList();
    }

    private void rebuildVaultFolders() {
        LinkedHashMap<String, FolderItem> map = new LinkedHashMap<>();
        for (VideoItem v : allVaultVideos) {
            String fName = VaultManager.resolveVaultFolderName(v.folderName, v.path);
            v.folderName = fName;
            FolderItem fi = map.get(fName);
            if (fi == null) {
                fi = new FolderItem(fName);
                map.put(fName, fi);
            }
            fi.videos.add(v);
        }
        vaultFolders.clear();
        vaultFolders.addAll(map.values());
        if (openVaultFolder != null) {
            openVaultFolder = map.get(openVaultFolder.name);
        }
    }

    private void renderVaultContentList() {
        if (tvVaultSortLabel != null) {
            tvVaultSortLabel.setText(SortSheetHelper.shortSortLabel(vaultSortMode));
        }
        if (tvVaultViewDrop != null) {
            tvVaultViewDrop.setText(vaultFoldersMode ? "Folders" : "All Videos");
        }

        boolean searching = vaultSearchQuery != null && !vaultSearchQuery.trim().isEmpty();
        if (openVaultFolder != null) {
            tvVaultTitle.setText(openVaultFolder.name);
            if (btnVaultViewDropdown != null) btnVaultViewDropdown.setVisibility(View.GONE);
            if (tvVaultCountSummary != null) {
                tvVaultCountSummary.setVisibility(View.VISIBLE);
            }
            ArrayList<VideoItem> src = new ArrayList<>(openVaultFolder.videos);
            MediaLibraryScanner.sortVideos(src, vaultSortMode, vaultSortAsc, prefs);
            visibleVaultVideos.clear();
            visibleVaultVideos.addAll(MediaLibraryScanner.filterVideos(src, vaultSearchQuery, null));
            if (tvVaultCountSummary != null) {
                tvVaultCountSummary.setText(visibleVaultVideos.size() + (visibleVaultVideos.size() == 1 ? " video" : " videos"));
            }
            tvVaultEmpty.setText(searching ? "No matching private videos" : "No videos in this folder");
            tvVaultEmpty.setVisibility(visibleVaultVideos.isEmpty() ? View.VISIBLE : View.GONE);
            attachVaultVideoAdapter();
            return;
        }

        tvVaultTitle.setText("Private Vault");
        if (btnVaultViewDropdown != null) btnVaultViewDropdown.setVisibility(View.VISIBLE);
        if (tvVaultCountSummary != null) tvVaultCountSummary.setVisibility(View.GONE);

        if (vaultFoldersMode && !searching) {
            sortVaultFolders(vaultFolders);
            tvVaultEmpty.setText("No private videos yet");
            tvVaultEmpty.setVisibility(vaultFolders.isEmpty() ? View.VISIBLE : View.GONE);
            RecyclerView.Adapter<?> cur = recycler.getAdapter();
            if (cur instanceof FolderAdapter) {
                ((FolderAdapter) cur).submitList(vaultFolders);
            } else {
                recycler.setAdapter(new FolderAdapter(vaultFolders, prefs, false, new FolderAdapter.OnFolderClick() {
                    @Override public void onClick(FolderItem f) {
                        openVaultFolder = f;
                        renderVaultContentList();
                    }
                    @Override public void onMore(FolderItem f, View anchor) {
                        showVaultFolderSheet(f);
                    }
                }));
            }
        } else {
            ArrayList<VideoItem> src = new ArrayList<>(allVaultVideos);
            MediaLibraryScanner.sortVideos(src, vaultSortMode, vaultSortAsc, prefs);
            visibleVaultVideos.clear();
            visibleVaultVideos.addAll(MediaLibraryScanner.filterVideos(src, vaultSearchQuery, null));
            tvVaultEmpty.setText(searching ? "No matching private videos" : "No private videos yet");
            tvVaultEmpty.setVisibility(visibleVaultVideos.isEmpty() ? View.VISIBLE : View.GONE);
            attachVaultVideoAdapter();
        }
    }

    private void attachVaultVideoAdapter() {
        RecyclerView.Adapter<?> cur = recycler.getAdapter();
        if (cur instanceof VideoAdapter && !((VideoAdapter) cur).isPickerMode()) {
            ((VideoAdapter) cur).submitList(visibleVaultVideos);
            return;
        }
        recycler.setAdapter(new VideoAdapter(visibleVaultVideos, new HashSet<>(), prefs, false, false, new VideoAdapter.OnVideoAction() {
            @Override public void onPlay(int pos) {
                PlaylistHolder.currentList = new ArrayList<>(visibleVaultVideos);
                PlaylistHolder.currentIndex = pos;
                PlaylistHolder.startInBg = false;
                startActivity(new Intent(VaultActivity.this, PlayerActivity.class));
                overridePendingTransition(R.anim.player_fade_in, 0);
            }
            @Override public void onMore(VideoItem item, View anchor) {
                showVaultVideoSheet(item);
            }
            @Override public void onToggleSelect(VideoItem item) {}
        }));
    }

    private void showVaultFolderSheet(FolderItem f) {
        if (f == null) return;
        boolean dark = prefs.isDarkMode();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_actions, null);
        bs.setContentView(v);
        UiHelper.setupBottomSheet(bs);
        UiHelper.applyPlainSheetSurface(v, false);
        UiHelper.capScrollHeight(v.findViewById(R.id.actionsScrollView), 0.5f);
        View handle = v.findViewById(R.id.sheetHandle);
        if (handle != null) handle.setBackgroundColor(NexaTheme.borderPopover(dark));
        View div = v.findViewById(R.id.sheetHeaderDivider);
        if (div != null) div.setBackgroundColor(NexaTheme.lineSubtle(dark));

        TextView titleTv = v.findViewById(R.id.tvSheetTitle);
        titleTv.setText(f.name);
        titleTv.setTextColor(NexaTheme.inkPrimary(dark));
        titleTv.setTypeface(NexaTheme.inter(this, 700));

        LinearLayout c = v.findViewById(R.id.sheetContainer);
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_play, "Play Folder", null, false, () -> {
            if (f.videos.isEmpty()) return;
            ArrayList<VideoItem> list = new ArrayList<>(f.videos);
            MediaLibraryScanner.sortVideos(list, vaultSortMode, vaultSortAsc, prefs);
            PlaylistHolder.currentList = list;
            PlaylistHolder.currentIndex = 0;
            PlaylistHolder.startInBg = false;
            startActivity(new Intent(VaultActivity.this, PlayerActivity.class));
            overridePendingTransition(R.anim.player_fade_in, 0);
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_vault, "Unlock & Restore Folder", null, false, () -> {
            AlertDialog waitDlg = showWaitDialog("Unlocking", "Restoring folder...");
            vaultBgExec.execute(() -> {
                int ok = 0;
                String lastRelocated = null;
                for (VideoItem vi : new ArrayList<>(f.videos)) {
                    VaultManager.RestoreResult res = vault.restoreFromVaultDetailed(vi);
                    if (res.success) {
                        ok++;
                        if (res.relocated && res.displayPath != null) lastRelocated = res.displayPath;
                    }
                }
                final int restored = ok;
                final String relocatedDir = lastRelocated;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    MainActivity.markLibraryDirty();
                    if (restored > 0) {
                        Toast.makeText(VaultActivity.this,
                                relocatedDir != null ? ("Restored " + restored + " video(s) to " + relocatedDir)
                                        : ("Restored " + restored + " video(s)"),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(VaultActivity.this, "Unable to restore folder", Toast.LENGTH_SHORT).show();
                    }
                    renderVaultView();
                });
            });
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Delete Folder Permanently", null, true, () -> {
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Delete Folder")
                    .setMessage("Permanently delete " + f.videos.size() + " private video(s) in " + f.name + "?")
                    .setPositiveButton("Delete", (d, w) -> {
                        AlertDialog waitDlg = showWaitDialog("Deleting", "Removing private videos...");
                        ArrayList<String> names = new ArrayList<>();
                        for (VideoItem vi : f.videos) {
                            if (vi != null && vi.vaultFileName != null) names.add(vi.vaultFileName);
                        }
                        vaultBgExec.execute(() -> {
                            vault.deleteVaultByFileNames(names);
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                if (waitDlg.isShowing()) waitDlg.dismiss();
                                renderVaultView();
                            });
                        });
                    })
                    .setNegativeButton("Cancel", null));
        });
        bs.show();
    }

    private void showVaultVideoSheet(VideoItem item) {
        if (item == null) return;
        boolean dark = prefs.isDarkMode();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_actions, null);
        bs.setContentView(v);
        UiHelper.setupBottomSheet(bs);
        UiHelper.applyPlainSheetSurface(v, false);
        UiHelper.capScrollHeight(v.findViewById(R.id.actionsScrollView), 0.55f);
        View handle = v.findViewById(R.id.sheetHandle);
        if (handle != null) handle.setBackgroundColor(NexaTheme.borderPopover(dark));
        View div = v.findViewById(R.id.sheetHeaderDivider);
        if (div != null) div.setBackgroundColor(NexaTheme.lineSubtle(dark));

        TextView titleTv = v.findViewById(R.id.tvSheetTitle);
        titleTv.setText(item.title != null ? item.title : "Private Video");
        titleTv.setTextColor(NexaTheme.inkPrimary(dark));
        titleTv.setTypeface(NexaTheme.inter(this, 700));

        LinearLayout c = v.findViewById(R.id.sheetContainer);
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_play, "Play", null, false, () -> {
            int pos = Math.max(0, visibleVaultVideos.indexOf(item));
            PlaylistHolder.currentList = new ArrayList<>(visibleVaultVideos);
            PlaylistHolder.currentIndex = pos;
            PlaylistHolder.startInBg = false;
            startActivity(new Intent(VaultActivity.this, PlayerActivity.class));
            overridePendingTransition(R.anim.player_fade_in, 0);
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_headphone, "Play in background", null, false, () -> {
            int pos = Math.max(0, visibleVaultVideos.indexOf(item));
            PlaylistHolder.currentList = new ArrayList<>(visibleVaultVideos);
            PlaylistHolder.currentIndex = pos;
            PlaylistHolder.startInBg = true;
            startActivity(new Intent(VaultActivity.this, PlayerActivity.class));
            overridePendingTransition(R.anim.player_fade_in, 0);
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_vault, "Unlock & Restore", null, false, () -> {
            AlertDialog waitDlg = showWaitDialog("Unlocking", "Restoring...");
            vaultBgExec.execute(() -> {
                VaultManager.RestoreResult res = vault.restoreFromVaultDetailed(item);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    MainActivity.markLibraryDirty();
                    if (res.success) {
                        Toast.makeText(VaultActivity.this,
                                res.relocated && res.displayPath != null ? ("Restored to " + res.displayPath) : "Restored from Vault",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(VaultActivity.this, "Unable to restore file", Toast.LENGTH_SHORT).show();
                    }
                    renderVaultView();
                });
            });
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Delete Permanently", null, true, () -> {
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Delete Permanently")
                    .setMessage("Delete \"" + item.title + "\" permanently from Private Vault?")
                    .setPositiveButton("Delete", (d, w) -> {
                        AlertDialog waitDlg = showWaitDialog("Deleting", "Removing private video...");
                        vaultBgExec.execute(() -> {
                            vault.deleteVaultItem(item);
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                if (waitDlg.isShowing()) waitDlg.dismiss();
                                renderVaultView();
                            });
                        });
                    })
                    .setNegativeButton("Cancel", null));
        });
        bs.show();
    }

    private void sortVaultFolders(ArrayList<FolderItem> list) {
        final int normSort = FileManagerHelper.normalizeSortCriteria(vaultSortMode);
        Collections.sort(list, (a, b) -> {
            int c;
            switch (normSort) {
                case MediaLibraryScanner.SORT_DATE_MOD: {
                    long ma = 0L, mb = 0L;
                    for (VideoItem v : a.videos) ma = Math.max(ma, Math.max(v.dateModified, v.dateAdded));
                    for (VideoItem v : b.videos) mb = Math.max(mb, Math.max(v.dateModified, v.dateAdded));
                    c = Long.compare(ma, mb);
                    break;
                }
                case MediaLibraryScanner.SORT_SIZE: {
                    long sa = 0L, sb = 0L;
                    for (VideoItem v : a.videos) sa += v.size;
                    for (VideoItem v : b.videos) sb += v.size;
                    c = Long.compare(sa, sb);
                    break;
                }
                default:
                    c = a.name.compareToIgnoreCase(b.name);
                    break;
            }
            if (c == 0 && normSort != MediaLibraryScanner.SORT_NAME) {
                c = a.name.compareToIgnoreCase(b.name);
            }
            return vaultSortAsc ? c : -c;
        });
    }

    private void encryptSelected() {
        if (pickedPaths.isEmpty() || openPickerFolder == null) {
            Toast.makeText(this, "Select videos first", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<VideoItem> targets = new ArrayList<>();
        for (VideoItem v : openPickerFolder.videos) {
            if (v != null && v.path != null && pickedPaths.contains(v.path)) targets.add(v);
        }
        if (targets.isEmpty()) return;

        AlertDialog waitDlg = showWaitDialog("Moving to Vault", "Encrypting " + targets.size() + (targets.size() == 1 ? " video..." : " videos..."));
        vaultBgExec.execute(() -> {
            ArrayList<String> removedPaths = new ArrayList<>();
            ArrayList<VaultManager.LockOutcome> pendingScoped = new ArrayList<>();
            int failed = 0;

            for (VideoItem item : targets) {
                VaultManager.LockOutcome out = vault.lockVideoIntoVault(item);
                if (out.status == VaultManager.LockOutcome.Status.LOCKED_AND_REMOVED) {
                    if (item.path != null) removedPaths.add(item.path);
                } else if (out.status == VaultManager.LockOutcome.Status.LOCKED_PENDING_DELETE) {
                    pendingScoped.add(out);
                } else {
                    failed++;
                }
            }

            final int failedCount = failed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (waitDlg.isShowing()) waitDlg.dismiss();

                if (!removedPaths.isEmpty()) {
                    MainActivity.removeVideosFromLibraryCache(VaultActivity.this, removedPaths);
                }

                pickedPaths.clear();
                inPickerFolders = false;
                openPickerFolder = null;

                if (!pendingScoped.isEmpty()) {
                    ArrayList<Uri> uris = new ArrayList<>();
                    for (VaultManager.LockOutcome o : pendingScoped) {
                        if (o.mediaStoreUri != null) uris.add(o.mediaStoreUri);
                    }
                    boolean launched = false;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !uris.isEmpty()) {
                        try {
                            pendingScopedRollback.clear();
                            pendingScopedRollback.addAll(pendingScoped);
                            pendingImmediateSuccessCount = removedPaths.size();
                            IntentSenderRequest req = new IntentSenderRequest.Builder(
                                    MediaStore.createDeleteRequest(getContentResolver(), uris).getIntentSender()
                            ).build();
                            vaultDeleteRequestLauncher.launch(req);
                            launched = true;
                        } catch (Exception ignored) {
                            pendingScopedRollback.clear();
                            pendingImmediateSuccessCount = 0;
                        }
                    } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                        pendingQQueue.clear();
                        pendingQQueue.addAll(pendingScoped);
                        pendingQConfirmedCount = removedPaths.size();
                        pendingQOriginalCount = removedPaths.size() + pendingScoped.size();
                        launched = launchNextAndroid10Delete();
                    }
                    if (!launched) {
                        ArrayList<String> rollbackNames = new ArrayList<>();
                        for (VaultManager.LockOutcome o : pendingScoped) {
                            if (o.vaultFileName != null) rollbackNames.add(o.vaultFileName);
                        }
                        vault.deleteVaultByFileNames(rollbackNames);
                        Toast.makeText(this, "Unable to remove original file(s)", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    if (!removedPaths.isEmpty()) {
                        Toast.makeText(this, removedPaths.size() + " file(s) moved to Vault", Toast.LENGTH_SHORT).show();
                    } else if (failedCount > 0) {
                        Toast.makeText(this, "Unable to move selected file(s)", Toast.LENGTH_SHORT).show();
                    }
                }
                renderVaultView();
            });
        });
    }

    private boolean launchNextAndroid10Delete() {
        while (!pendingQQueue.isEmpty()) {
            VaultManager.LockOutcome next = pendingQQueue.peekFirst();
            if (next != null && next.pendingDeleteIntent != null) {
                try {
                    vaultDeleteRequestLauncher.launch(new IntentSenderRequest.Builder(
                            next.pendingDeleteIntent.getIntentSender()).build());
                    return true;
                } catch (Exception ignored) {}
            }
            VaultManager.LockOutcome bad = pendingQQueue.pollFirst();
            if (bad != null && bad.vaultFileName != null) {
                vault.deleteVaultByFileName(bad.vaultFileName);
            }
        }
        if (pendingQConfirmedCount > 0) {
            Toast.makeText(this, pendingQConfirmedCount + " file(s) moved to Vault", Toast.LENGTH_SHORT).show();
        } else if (pendingQOriginalCount > 0) {
            Toast.makeText(this, "Cancelled — original files kept", Toast.LENGTH_SHORT).show();
        }
        pendingQConfirmedCount = 0;
        pendingQOriginalCount = 0;
        if (unlocked && !inPickerFolders) renderVaultView();
        return false;
    }

    private AlertDialog showWaitDialog(String title, String message) {
        boolean dark = prefs.isDarkMode();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padH = UiHelper.dp(this, 22);
        int padV = UiHelper.dp(this, 18);
        row.setPadding(padH, padV, padH, padV);

        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminate(true);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(UiHelper.dp(this, 28), UiHelper.dp(this, 28));
        pblp.setMarginEnd(UiHelper.dp(this, 16));
        row.addView(pb, pblp);

        TextView tv = new TextView(this);
        tv.setText(message);
        tv.setTextColor(NexaTheme.inkPrimary(dark));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(NexaTheme.inter(this, 400));
        row.addView(tv);

        return UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle(title)
                .setView(row)
                .setCancelable(false));
    }

    @Override public void onBackPressed() {
        if (unlocked && inPickerFolders) {
            if (openPickerFolder != null) { openPickerFolder = null; pickedPaths.clear(); renderVaultView(); }
            else { inPickerFolders = false; renderVaultView(); }
        } else if (unlocked && vaultSearchDrawerContainer != null && vaultSearchDrawerContainer.getVisibility() == View.VISIBLE) {
            closeVaultSearch();
        } else if (unlocked && openVaultFolder != null) {
            openVaultFolder = null;
            renderVaultContentList();
        } else {
            super.onBackPressed();
        }
    }
}
