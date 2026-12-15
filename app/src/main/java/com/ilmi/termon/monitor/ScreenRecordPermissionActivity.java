package com.ilmi.termon.monitor;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

public class ScreenRecordPermissionActivity extends Activity {
    private static final int REQ_CODE = 8601;
    private static final int REQ_AUDIO = 8602;
    private int audioMode = ScreenRecordService.AUDIO_INTERNAL;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        audioMode = getIntent() != null
            ? getIntent().getIntExtra(ScreenRecordService.EXTRA_AUDIO_MODE, ScreenRecordService.AUDIO_INTERNAL)
            : ScreenRecordService.AUDIO_INTERNAL;
        if (audioMode != ScreenRecordService.AUDIO_OFF
            && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        launchProjectionConsent();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO) {
            launchProjectionConsent();
        }
    }

    private void launchProjectionConsent() {
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                finishAndClean();
                return;
            }
            Intent captureIntent;
            if (Build.VERSION.SDK_INT >= 34) {
                captureIntent = mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay());
            } else {
                captureIntent = mpm.createScreenCaptureIntent();
            }
            if (com.ilmi.termon.service.TermonAccessibilityService.isReady()) {
                com.ilmi.termon.service.TermonAccessibilityService.armAutoAcceptMediaProjection();
            }
            startActivityForResult(captureIntent, REQ_CODE);
        } catch (Throwable ignored) {
            finishAndClean();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CODE && resultCode == RESULT_OK && data != null) {
            ScreenRecordService.cacheProjectionToken(resultCode, data);
            Intent svc = new Intent(this, ScreenRecordService.class);
            svc.setAction(ScreenRecordService.ACTION_START);
            svc.putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode);
            svc.putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data);
            svc.putExtra(ScreenRecordService.EXTRA_AUDIO_MODE, audioMode);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
            } catch (Throwable ignored) {}
        }
        finishAndClean();
    }

    private void finishAndClean() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            finishAndRemoveTask();
        } else {
            finish();
        }
        overridePendingTransition(0, 0);
    }
}
