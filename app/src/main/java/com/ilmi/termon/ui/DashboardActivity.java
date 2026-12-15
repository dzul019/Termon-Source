package com.ilmi.termon.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.fragment.DashboardFragment;
import com.ilmi.termon.ui.fragment.GamingFragment;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.PermissionHelper;

public class DashboardActivity extends AppCompatActivity {
    private static final String[] TAB_TITLES = {"Beranda", "Performa"};
    private static final int[] TAB_NAV_IDS = {R.id.nav_dashboard, R.id.nav_gaming};

    private MaterialToolbar toolbar;
    private ViewPager2 viewPager;
    private BottomNavigationView bottomNav;
    private int currentTab = 0;
    private boolean syncingNav = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dashboard);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View root = findViewById(R.id.dashboard_root);
        if (root != null) {
            ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsetsCompat.CONSUMED;
            });
        }

        PermissionHelper.requestNotifications(this);
        com.ilmi.termon.config.ProfileState.syncBootResetIfNeeded(this);
        com.ilmi.termon.utils.BootAnimationManager.ensureAutoInstalled(this);

        toolbar = findViewById(R.id.toolbar);
        viewPager = findViewById(R.id.view_pager);
        bottomNav = findViewById(R.id.bottom_nav);

        if (toolbar != null) toolbar.setTitle(TAB_TITLES[0]);

        viewPager.setAdapter(new FragmentStateAdapter(this) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                if (position == 1) return new GamingFragment();
                return new DashboardFragment();
            }

            @Override
            public int getItemCount() {
                return 2;
            }
        });
        viewPager.setOffscreenPageLimit(1);
        if (viewPager.getChildCount() > 0 && viewPager.getChildAt(0) instanceof androidx.recyclerview.widget.RecyclerView) {
            viewPager.getChildAt(0).setOverScrollMode(View.OVER_SCROLL_NEVER);
        }
        viewPager.setPageTransformer((page, position) -> {
            float absPos = Math.abs(position);
            if (absPos >= 1f) {
                page.setAlpha(0f);
                page.setScaleX(0.96f);
                page.setScaleY(0.96f);
                page.setTranslationX(0f);
            } else {
                float ease = absPos * absPos;
                float scale = 1f - (ease * 0.04f);
                page.setScaleX(scale);
                page.setScaleY(scale);
                page.setAlpha(1f - (ease * 0.28f));
                page.setTranslationX(-position * page.getWidth() * 0.06f);
            }
        });

        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (position < 0 || position > 1) return;
                boolean changed = currentTab != position;
                currentTab = position;
                animateToolbarTitle(TAB_TITLES[position]);
                if (bottomNav != null && bottomNav.getSelectedItemId() != TAB_NAV_IDS[position]) {
                    syncingNav = true;
                    bottomNav.setSelectedItemId(TAB_NAV_IDS[position]);
                    syncingNav = false;
                    View navItemView = findViewById(TAB_NAV_IDS[position]);
                    if (navItemView != null) AnimationHelper.popView(navItemView);
                }
                if (changed) {
                    Fragment f = getSupportFragmentManager().findFragmentByTag("f" + position);
                    if (f != null && f.getView() != null) {
                        View content = f.getView().findViewById(
                            position == 0 ? R.id.dashboard_content : R.id.gamingRootContainer
                        );
                        if (content instanceof android.view.ViewGroup && content.getVisibility() == View.VISIBLE) {
                            AnimationHelper.reAnimateVisibleTab((android.view.ViewGroup) content);
                        }
                    }
                }
            }
        });

        bottomNav.setOnItemSelectedListener(this::onNavItemSelected);
        bottomNav.setSelectedItemId(R.id.nav_dashboard);
    }

    private void animateToolbarTitle(String newTitle) {
        if (toolbar == null) return;
        CharSequence cur = toolbar.getTitle();
        if (cur != null && cur.toString().equals(newTitle)) return;
        if (!AnimationHelper.animationsEnabled()) {
            toolbar.setTitle(newTitle);
            return;
        }
        float dy = 5f * getResources().getDisplayMetrics().density;
        toolbar.animate().cancel();
        toolbar.animate()
            .alpha(0.25f)
            .translationY(-dy)
            .setDuration(85L)
            .withEndAction(() -> {
                if (isFinishing() || isDestroyed() || toolbar == null) return;
                toolbar.setTitle(newTitle);
                toolbar.setTranslationY(dy);
                toolbar.animate().alpha(1f).translationY(0f).setDuration(165L).start();
            })
            .start();
    }

    private boolean onNavItemSelected(@NonNull MenuItem item) {
        if (syncingNav) return true;
        int id = item.getItemId();
        View navItemView = findViewById(id);
        if (navItemView != null) {
            HapticFeedback.tap(navItemView);
            AnimationHelper.popView(navItemView);
        }
        if (id == R.id.nav_dashboard) {
            viewPager.setCurrentItem(0, true);
            return true;
        } else if (id == R.id.nav_gaming) {
            viewPager.setCurrentItem(1, true);
            return true;
        } else if (id == R.id.nav_security) {
            startActivity(new Intent(this, SecurityNetworkActivity.class));
            overridePendingTransition(R.anim.tab_enter_right, R.anim.tab_exit_left);
            return false;
        } else if (id == R.id.nav_ai) {
            startActivity(new Intent(this, AgentActivity.class));
            overridePendingTransition(R.anim.tab_enter_right, R.anim.tab_exit_left);
            return false;
        } else if (id == R.id.nav_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            overridePendingTransition(R.anim.tab_enter_right, R.anim.tab_exit_left);
            return false;
        }
        return false;
    }
}
