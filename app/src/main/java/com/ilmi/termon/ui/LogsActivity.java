package com.ilmi.termon.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.Logger;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.adapter.LogAdapter;
import com.ilmi.termon.utils.BackupManager;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.Lang;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LogsActivity extends AppCompatActivity {
    private RecyclerView logList;
    private TextView tvLogsEmpty;
    private LogAdapter logAdapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<String> lastRenderedLogs = Collections.emptyList();
    private boolean firstRender = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_logs);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decorContent, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return androidx.core.view.WindowInsetsCompat.CONSUMED;
            });
        }

        View backBtn = findViewById(R.id.btnBack);
        if (backBtn != null) {
            AnimationHelper.attachPressScale(backBtn);
            backBtn.setOnClickListener(v -> finish());
        }

        logList = findViewById(R.id.logList);
        tvLogsEmpty = findViewById(R.id.tvLogsEmpty);
        logAdapter = new LogAdapter();
        logList.setLayoutManager(new LinearLayoutManager(this));
        logList.setAdapter(logAdapter);

        View btnClear = findViewById(R.id.btnClear);
        View btnExport = findViewById(R.id.btnExport);
        AnimationHelper.attachPressScale(btnClear);
        AnimationHelper.attachPressScale(btnExport);

        btnClear.setOnClickListener(v -> {
            HapticFeedback.success(v);
            Logger.clear();
            lastRenderedLogs = Collections.emptyList();
            logAdapter.setLogs(lastRenderedLogs);
            updateEmptyState(true);
        });

        btnExport.setOnClickListener(v -> {
            HapticFeedback.tap(v);
            new Thread(() -> {
                File file = BackupManager.exportLogs(LogsActivity.this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (file != null) {
                        HapticFeedback.success(v);
                        BackupManager.shareFile(LogsActivity.this, file);
                    } else {
                        HapticFeedback.error(v);
                        Toast.makeText(LogsActivity.this, Lang.t(LogsActivity.this, "Failed to export logs", "Gagal mengekspor log"), Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        });
    }

    private void updateEmptyState(boolean empty) {
        if (tvLogsEmpty != null) {
            tvLogsEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        }
        if (logList != null) {
            logList.setVisibility(empty ? View.GONE : View.VISIBLE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(updateLoop);
        handler.post(updateLoop);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(updateLoop);
        super.onPause();
    }

    private final Runnable updateLoop = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            List<String> current = Logger.getLogs();
            if (firstRender || !current.equals(lastRenderedLogs)) {
                boolean wasAtBottom = firstRender || !logList.canScrollVertically(1);
                firstRender = false;
                lastRenderedLogs = new ArrayList<>(current);
                logAdapter.setLogs(lastRenderedLogs);
                updateEmptyState(lastRenderedLogs.isEmpty());
                int count = logAdapter.getItemCount();
                if (count > 0 && wasAtBottom) {
                    logList.scrollToPosition(count - 1);
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(updateLoop);
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
}
