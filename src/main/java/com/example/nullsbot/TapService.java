package com.example.nullsbot;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

public class TapService extends AccessibilityService {
    private static final String GAME = "nullsroyale.rel.free";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView label;
    private boolean inGame = false;
    private boolean botOn = false;
    private final int[] hand = {-1, -1, -1, -1};
    private final Vision vision = new Vision();
    private final Brain brain = new Brain();
    private String lastMove = "-";

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            checkApp();
            if (inGame) readScreen();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onServiceConnected() {
        label = new TextView(this);
        label.setTextSize(14);
        label.setTextColor(Color.WHITE);
        label.setPadding(20, 16, 20, 16);
        label.setVisibility(View.GONE);
        label.setOnClickListener(v -> {
            botOn = !botOn;
            brain.reset();
            updateLabel();
        });
        updateLabel();

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.y = 0;
        getSystemService(WindowManager.class).addView(label, p);
        handler.post(loop);
    }

    private void updateLabel() {
        StringBuilder text = new StringBuilder(botOn ? "BOT AÇIK" : "BOT KAPALI");
        text.append(" | İksir: ").append(vision.elixir)
                .append(" | ").append(lastMove).append('\n');
        for (int card : hand) {
            text.append(card < 0 ? "?" : Cards.NAMES[card]).append(' ');
        }
        int left = 0, right = 0;
        for (Vision.Unit u : vision.enemies) {
            if (Brain.side(u.x) == 0) left++;
            else right++;
        }
        text.append("\nRakip: sol ").append(left).append(", sağ ").append(right)
                .append(" | Kule: %").append(Math.round(vision.leftHp * 100))
                .append(" %").append(Math.round(vision.rightHp * 100));
        label.setText(text.toString());
        label.setBackgroundColor(botOn
                ? Color.argb(200, 0, 120, 0)
                : Color.argb(200, 0, 0, 0));
    }

    private void checkApp() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return;
        String app = root.getPackageName().toString();
        if (app.equals(getPackageName())) return;
        inGame = app.equals(GAME);
        if (!inGame) {
            botOn = false;
            updateLabel();
        }
        label.setVisibility(inGame ? View.VISIBLE : View.GONE);
    }

    private void readScreen() {
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(),
                new TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(ScreenshotResult result) {
                        HardwareBuffer buffer = result.getHardwareBuffer();
                        Bitmap hw = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                        if (hw != null) {
                            Bitmap bmp = hw.copy(Bitmap.Config.ARGB_8888, false);
                            vision.read(bmp);
                            for (int i = 0; i < 4; i++) hand[i] = Cards.identify(bmp, i);
                            if (botOn && inGame) act(bmp.getWidth(), bmp.getHeight());
                            updateLabel();
                            bmp.recycle();
                            hw.recycle();
                        }
                        buffer.close();
                    }

                    @Override
                    public void onFailure(int errorCode) {
                        // Çok sık görüntü istendiyse sorun değil, sonraki turda alınır
                        if (errorCode != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                            label.setText("Hata: " + errorCode);
                        }
                    }
                });
    }

    private void act(int w, int h) {
        Brain.Action a = brain.decide(SystemClock.uptimeMillis(), vision.elixir, hand,
                vision.enemies, vision.leftHp, vision.rightHp, vision.ability);
        if (a == null) return;
        float sx = w / Vision.W, sy = h / Vision.H;
        GestureDescription.Builder g = new GestureDescription.Builder();
        if (a.slot < 0) {
            g.addStroke(tap((a.ability == 0 ? 123 : 1070) * sx, 2065 * sy, 0));
            lastMove = a.why + (a.ability == 0 ? " Büyücü" : " Barbar");
        } else {
            g.addStroke(tap((370f + 223.3f * a.slot) * sx, 2345 * sy, 0));
            g.addStroke(tap(a.x * sx, a.y * sy, 250));
            lastMove = a.why + " " + Cards.NAMES[hand[a.slot]];
        }
        dispatchGesture(g.build(), null, null);
    }

    private GestureDescription.StrokeDescription tap(float x, float y, long start) {
        Path path = new Path();
        path.moveTo(x, y);
        return new GestureDescription.StrokeDescription(path, start, 50);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (label != null) getSystemService(WindowManager.class).removeView(label);
        super.onDestroy();
    }
}
