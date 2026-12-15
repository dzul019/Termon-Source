package com.ilmi.termon.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.ilmi.termon.Logger;
import com.ilmi.termon.R;
import com.ilmi.termon.ui.adapter.LogAdapter;
import com.ilmi.termon.utils.HapticFeedback;

public class LogsActivity extends AppCompatActivity {
    private RecyclerView logList;
    private LogAdapter logAdapter;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_logs);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        android.view.View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decorContent, (v, insets) -> {
                androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return androidx.core.view.WindowInsetsCompat.CONSUMED;
            });
        }
        android.view.View backBtn = findViewById(R.id.btnBack);
        if (backBtn != null) { AnimationHelper.attachPressScale(backBtn); backBtn.setOnClickListener(v -> finish()); }

        logList = findViewById(R.id.logList);
        logAdapter = new LogAdapter();
        logList.setLayoutManager(new LinearLayoutManager(this));
        logList.setAdapter(logAdapter);

        AnimationHelper.attachPressScale(findViewById(R.id.btnClear));
        AnimationHelper.attachPressScale(findViewById(R.id.btnExport));
        findViewById(R.id.btnClear).setOnClickListener(v -> {
            HapticFeedback.success(v);
            Logger.clear();
            logAdapter.setLogs(java.util.Collections.emptyList());
        });

        findViewById(R.id.btnExport).setOnClickListener(v -> {
            HapticFeedback.success(v);
            new Thread(() -> {
                java.io.File file = com.ilmi.termon.utils.BackupManager.exportLogs(LogsActivity.this);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && file != null) {
                        com.ilmi.termon.utils.BackupManager.shareFile(LogsActivity.this, file);
                    }
                });
            }).start();
        });

        handler.post(updateLoop);
    }

    private final Runnable updateLoop = new Runnable() {
        @Override
        public void run() {
            logAdapter.setLogs(Logger.getLogs());
            int count = logAdapter.getItemCount();
            if (count > 0) {
                logList.smoothScrollToPosition(count - 1);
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
