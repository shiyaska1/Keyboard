package com.shiyas.keyboard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

/** Grabs ONE frame of whatever is actually on screen (the host app, no keyboard - by the time this
 *  runs, OcrActivity has already finished, which is what made the keyboard go away) and reads its
 *  text, the same on-device way as the camera/gallery options. A MediaProjection has to be held by a
 *  foreground service, not a plain Activity, so the capture itself happens here. */
public class ScreenCaptureService extends Service {
    static final String EXTRA_RESULT_CODE = "resultCode";
    static final String EXTRA_RESULT_DATA = "resultData";
    private static final int NOTIF_ID = 9001;
    private static final long SETTLE_DELAY_MS = 450;   // lets the window manager finish revealing the real screen first

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean done;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundNotification();
        int resultCode = intent == null ? 0 : intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent resultData = intent == null ? null : intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (resultData == null) { giveUp("Screen capture was not granted"); return START_NOT_STICKY; }
        handler.postDelayed(() -> startCapture(resultCode, resultData), SETTLE_DELAY_MS);
        return START_NOT_STICKY;
    }

    private void startForegroundNotification() {
        String channelId = "screen_ocr";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(new NotificationChannel(channelId, "Screen reading",
                        NotificationManager.IMPORTANCE_LOW));
            }
        }
        Notification n = new Notification.Builder(this, channelId)
                .setContentTitle("Reading the screen...")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) { giveUp("Could not start screen capture: " + e.getMessage()); }
    }

    private void startCapture(int resultCode, Intent resultData) {
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) { giveUp("Screen capture is not available"); return; }
            projection = mpm.getMediaProjection(resultCode, resultData);
            if (projection == null) { giveUp("Screen capture was not granted"); return; }
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { teardown(); }
            }, handler);

            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            if (wm != null) wm.getDefaultDisplay().getRealMetrics(dm);
            int width = dm.widthPixels > 0 ? dm.widthPixels : 1080;
            int height = dm.heightPixels > 0 ? dm.heightPixels : 1920;
            int density = dm.densityDpi > 0 ? dm.densityDpi : DisplayMetrics.DENSITY_DEFAULT;

            imageReader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2);
            imageReader.setOnImageAvailableListener(reader -> onFrame(reader, width, height), handler);
            virtualDisplay = projection.createVirtualDisplay("screen-ocr", width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.getSurface(), null, handler);
        } catch (Exception e) {
            giveUp("Could not capture the screen: " + e.getMessage());
        }
    }

    private void onFrame(ImageReader reader, int width, int height) {
        if (done) return;
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
            done = true;   // only the first usable frame is wanted
            Bitmap bmp = toBitmap(image, width, height);
            teardown();
            if (bmp == null) { giveUp("Could not read the captured screen"); return; }
            recognize(bmp);
        } catch (Exception e) {
            done = true;
            teardown();
            giveUp("Could not read the screen: " + e.getMessage());
        } finally {
            if (image != null) image.close();
        }
    }

    private Bitmap toBitmap(Image image, int width, int height) {
        Image.Plane plane = image.getPlanes()[0];
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        int rowPadding = rowStride - pixelStride * width;
        Bitmap bmp = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
        bmp.copyPixelsFromBuffer(plane.getBuffer());
        return rowPadding == 0 ? bmp : Bitmap.createBitmap(bmp, 0, 0, width, height);
    }

    private void recognize(Bitmap bmp) {
        TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        recognizer.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener(result -> {
                    String text = result.getText();
                    if (text == null || text.trim().isEmpty()) { giveUp("No text found on screen"); return; }
                    Intent show = new Intent(this, OcrActivity.class);
                    show.putExtra(OcrActivity.EXTRA_RESULT_TEXT, text);
                    show.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(show);
                    stopSelf();
                })
                .addOnFailureListener(e -> giveUp("Could not read text from the screen"));
    }

    private void teardown() {
        try { if (virtualDisplay != null) virtualDisplay.release(); } catch (Exception ignored) { }
        try { if (imageReader != null) imageReader.close(); } catch (Exception ignored) { }
        try { if (projection != null) projection.stop(); } catch (Exception ignored) { }
        virtualDisplay = null;
        imageReader = null;
        projection = null;
    }

    private void giveUp(String message) {
        handler.post(() -> Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT).show());
        teardown();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        teardown();
    }
}
