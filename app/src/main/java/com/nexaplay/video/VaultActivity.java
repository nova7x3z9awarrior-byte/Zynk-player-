package com.nexaplay.video;

import android.content.ContentUris;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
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
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;

public class VaultActivity extends AppCompatActivity {
    private static final String VAULT_SORT_SCOPE = "__VAULT__";

    private VaultManager vault;
    private PrefsManager prefs;
    private View vaultRoot, vaultTopBar, vaultHeaderDivider, vaultHeroBadge, pinArea, vaultContentArea, fabAdd;
    private View vaultSearchDrawerContainer, vaultSearchPill, vaultSubBarBlock, vaultSubBarDivider, btnVaultViewDropdown, btnVaultSort;
    private TextView tvVaultTitle, tvPinPrompt, tvVaultEmpty, btnForgotPin, btnClearVaultSearch;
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
    private boolean unlocked = false, inPickerFolders = false;
    private boolean vaultFoldersMode = true;
    private FolderItem openPickerFolder = null;
    private FolderItem openVaultFolder = null;
    private String vaultSearchQuery = "";
    private int vaultSortMode = MediaLibraryScanner.SORT_NAME;
    private boolean vaultSortAsc = true;

    private final ArrayList<VideoItem> allVaultVideos = new ArrayList<>();
    private final ArrayList<FolderItem> vaultFolders = new ArrayList<>();
    private final ArrayList<VideoItem> visibleVaultVideos = new ArrayList<>();
    private final HashSet<String> pickedPaths = new HashSet<>();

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

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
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
                    .setMessage("Media files here are encrypted with AES-256 inside private storage and hidden from all gallery apps.");
            if (hasBio) {
                boolean enabled = prefs.isVaultBiometricEnabled();
                dlg.setNeutralButton(enabled ? "Disable Biometric" : "Enable Biometric", (d, w) -> {
                    boolean next = !enabled;
                    prefs.setVaultBiometricEnabled(next);
                    Toast.makeText(this, next ? "Vault biometric unlock enabled" : "Vault biometric unlock disabled", Toast.LENGTH_SHORT).show();
                });
            }
            dlg.setPositiveButton("OK", null);
            UiHelper.showDialog(dlg);
        });
        btnForgotPin.setOnClickListener(v -> UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Reset PIN")
                .setMessage("Verify with biometrics to set a new PIN.")
                .setPositiveButton("Use Biometric", (d, w) -> tryBiometric(true))
                .setNegativeButton("Cancel", null)));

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
                if (updatingPinText || unlocked) return;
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

        boolean hasBiometric = false;
        try {
            hasBiometric = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception ignored) {}

        if (!vault.hasPin()) {
            pinMode = "create";
            tvPinPrompt.setText("Create 4-Digit PIN");
            btnBiometricPin.setVisibility(View.GONE);
            btnForgotPin.setVisibility(View.GONE);
        } else {
            pinMode = "unlock";
            tvPinPrompt.setText("Enter your PIN");
            boolean bioAllowed = hasBiometric && prefs.isVaultBiometricEnabled();
            btnBiometricPin.setVisibility(bioAllowed ? View.VISIBLE : View.GONE);
            btnForgotPin.setVisibility(hasBiometric ? View.VISIBLE : View.GONE);
            if (bioAllowed) tryBiometric(false);
        }
        updateBoxes();
        pinHandler.postDelayed(cursorBlinkRunnable, 520L);
        pinHandler.postDelayed(this::focusNativePinKeyboard, 180L);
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
    }

    private void focusNativePinKeyboard() {
        if (unlocked || etHiddenPin == null) return;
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
        if (unlocked || entered.length() < 4) return;
        String curPin = entered;
        if ("create".equals(pinMode)) {
            firstPin = curPin;
            pinMode = "confirm";
            tvPinPrompt.setText("Confirm your PIN");
            setHiddenPinValue("");
        } else if ("confirm".equals(pinMode)) {
            if (firstPin.equals(curPin)) {
                vault.setPin(firstPin);
                unlockSuccess();
            } else {
                Toast.makeText(this, "PINs do not match", Toast.LENGTH_SHORT).show();
                pinMode = "create";
                tvPinPrompt.setText("Create 4-Digit PIN");
                setHiddenPinValue("");
            }
        } else {
            if (vault.verifyPin(curPin)) {
                unlockSuccess();
            } else {
                Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show();
                setHiddenPinValue("");
            }
        }
    }

    private void tryBiometric(boolean resetOnAuth) {
        try {
            if (BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) return;
            new BiometricPrompt(this, ContextCompat.getMainExecutor(this), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult r) {
                    if (resetOnAuth) {
                        pinMode = "create";
                        setHiddenPinValue("");
                        tvPinPrompt.setText("Create New PIN");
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
        hideNativeKeyboard();
        applyVaultTheme();
        tvVaultTitle.setVisibility(View.VISIBLE);
        btnVaultInfo.setVisibility(View.VISIBLE);
        if (btnVaultSearch != null) btnVaultSearch.setVisibility(View.VISIBLE);
        vaultHeaderDivider.setVisibility(View.VISIBLE);
        pinArea.setVisibility(View.GONE);
        vaultContentArea.setVisibility(View.VISIBLE);
        renderVaultView();
    }

    private void renderVaultView() {
        if (inPickerFolders) {
            fabAdd.setVisibility(View.GONE);
            if (btnVaultSearch != null) btnVaultSearch.setVisibility(View.GONE);
            if (vaultSubBarBlock != null) vaultSubBarBlock.setVisibility(View.GONE);
            if (openPickerFolder == null) {
                tvVaultTitle.setText("Select Folder");
                btnConfirmEncrypt.setVisibility(View.GONE);
                ArrayList<FolderItem> folders = MainActivity.getCachedFolders(this);
                tvVaultEmpty.setText("No folders found");
                tvVaultEmpty.setVisibility(folders.isEmpty() ? View.VISIBLE : View.GONE);
                RecyclerView.Adapter<?> cur = recycler.getAdapter();
                if (cur instanceof FolderAdapter) {
                    ((FolderAdapter) cur).submitList(folders);
                } else {
                    recycler.setAdapter(new FolderAdapter(folders, prefs, false, new FolderAdapter.OnFolderClick() {
                        @Override public void onClick(FolderItem f) { openPickerFolder = f; renderVaultView(); }
                        @Override public void onMore(FolderItem f, View anchor) {}
                    }));
                }
            } else {
                tvVaultTitle.setText(openPickerFolder.name);
                tvVaultEmpty.setText("No videos in this folder");
                tvVaultEmpty.setVisibility(openPickerFolder.videos.isEmpty() ? View.VISIBLE : View.GONE);
                btnConfirmEncrypt.setVisibility(View.VISIBLE);
                btnConfirmEncrypt.setText("Encrypt Selected (" + pickedPaths.size() + ")");
                RecyclerView.Adapter<?> cur = recycler.getAdapter();
                if (cur instanceof VideoAdapter) {
                    ((VideoAdapter) cur).submitList(openPickerFolder.videos);
                } else {
                    recycler.setAdapter(new VideoAdapter(openPickerFolder.videos, pickedPaths, prefs, true, false, new VideoAdapter.OnVideoAction() {
                        @Override public void onPlay(int pos) {}
                        @Override public void onMore(VideoItem item, View anchor) {}
                        @Override public void onToggleSelect(VideoItem item) {
                            if (pickedPaths.contains(item.path)) pickedPaths.remove(item.path); else pickedPaths.add(item.path);
                            btnConfirmEncrypt.setText("Encrypt Selected (" + pickedPaths.size() + ")");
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
        if (cur instanceof VideoAdapter) {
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
            new Thread(() -> {
                for (VideoItem vi : new ArrayList<>(f.videos)) {
                    vault.restoreFromVault(vi);
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    MainActivity.markLibraryDirty();
                    renderVaultView();
                });
            }).start();
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Delete Folder Permanently", null, true, () -> {
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Delete Folder")
                    .setMessage("Permanently delete " + f.videos.size() + " private video(s) in " + f.name + "?")
                    .setPositiveButton("Delete", (d, w) -> {
                        for (VideoItem vi : new ArrayList<>(f.videos)) vault.deleteVaultItem(vi);
                        renderVaultView();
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
            new Thread(() -> {
                vault.restoreFromVault(item);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    MainActivity.markLibraryDirty();
                    renderVaultView();
                });
            }).start();
        });
        UiHelper.addSheetRow(this, c, bs, R.drawable.ic_delete, "Delete Permanently", null, true, () -> {
            UiHelper.showDialog(UiHelper.dialogBuilder(this)
                    .setTitle("Delete Permanently")
                    .setMessage("Delete \"" + item.title + "\" permanently from Private Vault?")
                    .setPositiveButton("Delete", (d, w) -> {
                        vault.deleteVaultItem(item);
                        renderVaultView();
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
        if (pickedPaths.isEmpty() || openPickerFolder == null) { Toast.makeText(this, "Select items first", Toast.LENGTH_SHORT).show(); return; }
        ArrayList<VideoItem> targets = new ArrayList<>();
        for (VideoItem v : openPickerFolder.videos) if (pickedPaths.contains(v.path)) targets.add(v);
        AlertDialog waitDlg = showWaitDialog("Locking", "Securing media...");
        new Thread(() -> {
            ArrayList<Uri> delUris = new ArrayList<>();
            int ok = 0;
            for (VideoItem item : targets) {
                if (vault.encryptIntoVault(item)) { ok++; continue; }
                Uri uri = null;
                boolean isSaf = item.path != null && item.path.startsWith("content://");
                if (isSaf) {
                    uri = Uri.parse(item.path);
                } else if (item.id != null) {
                    try {
                        uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(item.id));
                    } catch (Exception ignored) {}
                }
                if (uri != null) {
                    File tmp = null;
                    try {
                        tmp = new File(getCacheDir(), "vtmp_" + System.nanoTime());
                        try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(tmp)) {
                            if (in != null) { byte[] b = new byte[262144]; int n; while ((n = in.read(b)) != -1) out.write(b, 0, n); }
                        }
                        if (vault.encryptImportedFile(item, tmp)) {
                            ok++;
                            if (isSaf) {
                                try { DocumentsContract.deleteDocument(getContentResolver(), uri); } catch (Exception ignored) {}
                            } else {
                                delUris.add(uri);
                            }
                        }
                    } catch (Exception ignored) {} finally { if (tmp != null) tmp.delete(); }
                }
            }
            int finalOk = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (waitDlg.isShowing()) waitDlg.dismiss();
                pickedPaths.clear(); inPickerFolders = false; openPickerFolder = null; MainActivity.markLibraryDirty();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !delUris.isEmpty()) {
                    try { startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(), delUris).getIntentSender(), 420, null, 0, 0, 0); } catch (Exception ignored) {}
                }
                Toast.makeText(this, finalOk + " item(s) locked", Toast.LENGTH_SHORT).show();
                renderVaultView();
            });
        }).start();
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
