package com.shiyas.keyboard;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Invisible activity: opens the BACK camera, takes one photo with no preview, saves it to the phone gallery. */
@SuppressWarnings("deprecation")
public class SnapActivity extends Activity {
    private Camera cam;
    private boolean taken;
    private final Handler h = new Handler();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 7);
            return;
        }
        start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == 8) { finish(); return; }
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) start();
        else { Toast.makeText(this, "Camera permission needed", Toast.LENGTH_LONG).show(); finish(); }
    }

    private int savedSysVol = -1;

    private void muteSystemSound() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        try {
            savedSysVol = am.getStreamVolume(android.media.AudioManager.STREAM_SYSTEM);
            am.setStreamVolume(android.media.AudioManager.STREAM_SYSTEM, 0, 0);
        } catch (Exception ignored) { }
    }

    private void restoreSystemSound() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null && savedSysVol >= 0) { try { am.setStreamVolume(android.media.AudioManager.STREAM_SYSTEM, savedSysVol, 0); } catch (Exception ignored) { } }
        savedSysVol = -1;
    }

    private void start() {
        if (getIntent().getBooleanExtra("permOnly", false)) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 8);
            } else finish();
            return;
        }
        try {
            int id = 0;
            Camera.CameraInfo ci = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, ci);
                if (ci.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { id = i; break; }
            }
            muteSystemSound();
            cam = Camera.open(id);
            if (Build.VERSION.SDK_INT >= 17) { try { cam.enableShutterSound(false); } catch (Exception ignored) { } }
            cam.setPreviewTexture(new SurfaceTexture(10));      // hidden preview, nothing is shown
            Camera.Parameters p = cam.getParameters();
            if (p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            p.setRotation(ci.orientation);
            cam.setParameters(p);
            cam.startPreview();
            h.postDelayed(new Runnable() {            // short wait so exposure and focus settle
                @Override public void run() { shoot(); }
            }, 900);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open the camera", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void shoot() {
        if (cam == null || taken) return;
        taken = true;
        try {
            cam.takePicture(new Camera.ShutterCallback() { @Override public void onShutter() { } }, null, new Camera.PictureCallback() {
                @Override public void onPictureTaken(byte[] data, Camera c) {
                    h.postDelayed(() -> restoreSystemSound(), 500);
                    save(data);
                    finish();
                }
            });
        } catch (Exception e) {
            Toast.makeText(this, "Could not take the photo", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private boolean save(byte[] data) {
        String name = "IMG_" + System.currentTimeMillis() + ".jpg";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RedPencil");
                Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) return false;
                try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(data); }
                return true;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "RedPencil");
            dir.mkdirs();
            File f = new File(dir, name);
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
            android.media.MediaScannerConnection.scanFile(this, new String[]{f.getAbsolutePath()}, null, null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (cam != null) { try { cam.release(); } catch (Exception ignored) { } cam = null; }
        super.onDestroy();
    }
}
