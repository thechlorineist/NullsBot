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
    private Recorder recorder;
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
        recorder = new Recorder(this);
        label = new TextView(this);
        label.setTextSize(10);
        label.setTextColor(Color.WHITE);
        label.setPadding(12, 6, 6, 6);
        label.setVisibility(View.GONE);
        label.setOnClickListener(v -> {
            setBot(!botOn);
            updateLabel();
        });
        updateLabel();

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                // Kral kulesinin arkasını kapatmasın diye dar tutulur
                getResources().getDisplayMetrics().widthPixels * 38 / 100,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.y = 0;
        getSystemService(WindowManager.class).addView(label, p);
        handler.post(loop);
    }

    private void setBot(boolean on) {
        if (on == botOn) return;
        botOn = on;
        brain.reset();
        lastMove = "-";
        if (on) recorder.start();
        else recorder.stop();
    }

    private void updateLabel() {
        StringBuilder text = new StringBuilder(botOn ? "BOT AÇIK" : "BOT KAPALI");
        text.append(" | İksir ").append(vision.elixir).append('\n');
        for (int card : hand) {
            text.append(card < 0 ? "?" : Cards.NAMES[card]).append(' ');
        }
        text.append("\nRakip ").append(vision.enemies.size())
                .append(" | iksiri ~").append(brain.enemyElixir())
                .append("\n").append(lastMove);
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
            setBot(false);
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
                            if (botOn && inGame) {
                                recorder.frame(bmp, SystemClock.uptimeMillis());
                                act(bmp.getWidth(), bmp.getHeight());
                            }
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
        long now = SystemClock.uptimeMillis();
        Brain.Action a = brain.decide(now, vision.elixir, hand, vision.enemies, vision.own,
                vision.leftHp, vision.rightHp, vision.ability);
        StringBuilder line = new StringBuilder().append(now)
                .append(" iksir=").append(vision.elixir).append(" el=");
        for (int c : hand) line.append(c).append(',');
        line.append(" kule=").append(vision.leftHp).append('/').append(vision.rightHp)
                .append(" rakipIksir=").append(brain.enemyElixir()).append(" rakip=");
        for (Vision.Unit u : vision.enemies) line.append((int) u.x).append(':').append((int) u.y).append(' ');
        line.append("biz=");
        for (Vision.Unit u : vision.own) line.append((int) u.x).append(':').append((int) u.y).append(' ');
        if (a != null) {
            line.append("HAMLE ").append(a.why).append(' ')
                    .append(a.slot < 0 ? "yetenek" + a.ability : Cards.NAMES[hand[a.slot]])
                    .append(' ').append((int) a.x).append(':').append((int) a.y);
        }
        recorder.log(line.toString());
        if (a == null) return;
        float sx = w / Vision.W, sy = h / Vision.H;
        GestureDescription.Builder g = new GestureDescription.Builder();
        if (a.slot < 0) {
            g.addStroke(tap((a.ability == 0 ? 123 : 1070) * sx, 2065 * sy, 0));
            lastMove = a.why + (a.ability == 0 ? " BuzB" : " Fıçı");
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
        if (recorder != null) recorder.close();
        if (label != null) getSystemService(WindowManager.class).removeView(label);
        super.onDestroy();
    }
}
