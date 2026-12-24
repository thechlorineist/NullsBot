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
    private int elixir = 0;
    private final int[] hand = {-1, -1, -1, -1};
    private int nextSlot = 0;
    private boolean leftLane = true;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            checkApp();
            if (inGame) readScreen();
            handler.postDelayed(this, 1000);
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
        text.append(" | İksir: ").append(elixir).append('\n');
        for (int card : hand) {
            text.append(card < 0 ? "?" : Cards.NAMES[card]).append(' ');
        }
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
                            elixir = readElixir(bmp);
                            for (int i = 0; i < 4; i++) hand[i] = Cards.identify(bmp, i);
                            updateLabel();
                            if (botOn && inGame && elixir >= 8) {
                                playCard(bmp.getWidth(), bmp.getHeight());
                            }
                            bmp.recycle();
                            hw.recycle();
                        }
                        buffer.close();
                    }

                    @Override
                    public void onFailure(int errorCode) {
                        label.setText("Hata: " + errorCode);
                    }
                });
    }

    private int readElixir(Bitmap b) {
        int y = Math.round(b.getHeight() * 2520f / 2576f);
        int count = 0;
        for (int i = 1; i <= 10; i++) {
            int x = Math.round(b.getWidth() * (323f + 82.5f * i - 12f) / 1189f);
            int c = b.getPixel(x, y);
            boolean pink = Color.red(c) > 150 && Color.blue(c) > 150
                    && Color.red(c) - Color.green(c) > 60;
            if (!pink) break;
            count = i;
        }
        return count;
    }

    private void playCard(int w, int h) {
        for (int n = 0; n < 4; n++) {
            int slot = (nextSlot + n) % 4;
            int card = hand[slot];
            if (card < 0) continue;

            float x = leftLane ? 246 : 941;
            float y = 1300;                       // köprü
            if (card == 1 || card == 4 || card == 5) {
                x = leftLane ? 400 : 790;         // geriden destek
                y = 1750;
            } else if (card == 3) {
                y = 610;                          // rakip kule
            } else if (card == 6) {
                x = 594;                          // saha ortası
                y = 1450;
            }

            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(tap(w * (370f + 223.3f * slot) / 1189f,
                            h * 2345f / 2576f, 0))
                    .addStroke(tap(w * x / 1189f, h * y / 2576f, 250))
                    .build();
            dispatchGesture(g, null, null);

            nextSlot = (slot + 1) % 4;
            leftLane = !leftLane;
            return;
        }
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
