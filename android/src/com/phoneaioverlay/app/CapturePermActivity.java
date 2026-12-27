package com.phoneaioverlay.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Translucent helper activity to re-request MediaProjection permission from the floating ball
 * if Android 14+ revoked the previous projection token.
 */
public class CapturePermActivity extends Activity {
    private static final int REQ_CAPTURE = 9002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mpm == null) {
            finish();
            return;
        }
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CAPTURE && resultCode == RESULT_OK && data != null) {
            Intent svc = new Intent(this, FloatingAdvisorService.class);
            svc.setAction(FloatingAdvisorService.ACTION_START);
            svc.putExtra(FloatingAdvisorService.EXTRA_RESULT_CODE, resultCode);
            svc.putExtra(FloatingAdvisorService.EXTRA_RESULT_DATA, data);
            svc.putExtra(FloatingAdvisorService.EXTRA_AUTO_CAPTURE, true);
            startForegroundService(svc);
        } else {
            Toast.makeText(this, "未授予截屏权限，请重试", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
