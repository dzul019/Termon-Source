package com.ilmi.termon.ui;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Process;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.R;
import com.ilmi.termon.config.ProfileState;
import com.ilmi.termon.core.AppProfileManager;
import com.ilmi.termon.ui.adapter.ProfileAdapter;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.Lang;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class ProfilesActivity extends AppCompatActivity {
    private RecyclerView profileList;
    private ProfileAdapter profileAdapter;
    private View skeletonProfiles;
    private TextView tvSubtitle;
    private TextView tvNotice;
    private EditText etSearch;
    private final List<ProfileAdapter.ProfileItem> allItems = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profiles);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decorContent, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() | androidx.core.view.WindowInsetsCompat.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        View backBtn = findViewById(R.id.btnBack);
        if (backBtn != null) {
            AnimationHelper.attachPressScale(backBtn);
            backBtn.setOnClickListener(v -> finish());
        }

        skeletonProfiles = findViewById(R.id.skeleton_profiles);
        tvSubtitle = findViewById(R.id.tvProfilesSubtitle);
        tvNotice = findViewById(R.id.tvProfilesNotice);
        etSearch = findViewById(R.id.etSearchProfiles);
        profileList = findViewById(R.id.profileList);
        profileAdapter = new ProfileAdapter();
        profileList.setLayoutManager(new LinearLayoutManager(this));
        profileList.setAdapter(profileAdapter);

        AppProfileManager.init(this);
        updatePrerequisiteNotice();
        loadInstalledAppsAsync();

        if (etSearch != null) {
            etSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(s != null ? s.toString() : ""); }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        profileAdapter.setOnProfileChangedListener((packageName, enabled) -> {
            HapticFeedback.tap(profileList);
            if (enabled) {
                AppProfileManager.addProfile(packageName, "gaming");
            } else {
                AppProfileManager.removeProfile(packageName);
            }
            AppProfileManager.saveProfiles(this);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePrerequisiteNotice();
    }

    private boolean hasUsageAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void updatePrerequisiteNotice() {
        if (tvNotice == null) return;
        boolean smartOn = ProfileState.isSmartModeEnabled(this);
        boolean usageOk = hasUsageAccess();
        if (!smartOn && !usageOk) {
            tvNotice.setText(Lang.t(this,
                "Smart Mode and Usage Access permission are off. Enable both for automatic Gaming profiles to work.",
                "Smart Mode dan izin Akses Penggunaan nonaktif. Aktifkan keduanya agar profil Gaming otomatis berjalan."));
            tvNotice.setVisibility(View.VISIBLE);
        } else if (!smartOn) {
            tvNotice.setText(Lang.t(this,
                "Smart Mode is off. Automatic profiles only run when Smart Mode is enabled in Settings.",
                "Smart Mode sedang nonaktif. Profil otomatis hanya aktif saat Smart Mode dinyalakan di Pengaturan."));
            tvNotice.setVisibility(View.VISIBLE);
        } else if (!usageOk) {
            tvNotice.setText(Lang.t(this,
                "Usage Access permission is not granted. Automatic profiles need this permission to detect the active app.",
                "Izin Akses Penggunaan belum aktif. Profil otomatis membutuhkan izin ini untuk mendeteksi aplikasi aktif."));
            tvNotice.setVisibility(View.VISIBLE);
        } else {
            tvNotice.setVisibility(View.GONE);
        }
    }

    private void loadInstalledAppsAsync() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);

            Map<String, String> saved = AppProfileManager.getAllProfiles();
            String selfPkg = getPackageName();
            Set<String> seen = new HashSet<>();
            List<ProfileAdapter.ProfileItem> found = new ArrayList<>();

            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri.activityInfo == null || ri.activityInfo.packageName == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(selfPkg) || seen.contains(pkg)) continue;
                    seen.add(pkg);
                    CharSequence lbl = ri.loadLabel(pm);
                    String name = (lbl != null && lbl.length() > 0) ? lbl.toString().trim() : pkg;
                    boolean enabled = saved != null && saved.containsKey(pkg);
                    found.add(new ProfileAdapter.ProfileItem(pkg, name, enabled));
                }
            }

            Collections.sort(found, (a, b) -> {
                if (a.enabled != b.enabled) return a.enabled ? -1 : 1;
                return a.desc.compareToIgnoreCase(b.desc);
            });

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                allItems.clear();
                allItems.addAll(found);
                applyFilter(etSearch != null ? etSearch.getText().toString() : "");
                if (tvSubtitle != null) {
                    tvSubtitle.setText(found.size() + Lang.t(this,
                        " installed apps · Enable for automatic Gaming profile",
                        " aplikasi terpasang · Aktifkan untuk profil Gaming otomatis"));
                }
                AnimationHelper.crossFade(skeletonProfiles, profileList);
            });
        }).start();
    }

    private void applyFilter(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            profileAdapter.setProfiles(new ArrayList<>(allItems));
            return;
        }
        List<ProfileAdapter.ProfileItem> filtered = new ArrayList<>();
        for (ProfileAdapter.ProfileItem item : allItems) {
            if (item.desc.toLowerCase(Locale.ROOT).contains(q) || item.name.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(item);
            }
        }
        profileAdapter.setProfiles(filtered);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
