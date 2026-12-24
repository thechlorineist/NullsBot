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
    // Kart iksirleri, Cards.NAMES ile aynı sırada
    private static final int[] COST = {5, 3, 2, 4, 5, 4, 4, 1, 5};
    private int nextSlot = 0;
    private int enemySide = -1;          // -1 yok, 0 sol, 1 sağ
    private int farSide = -1;            // rakip kendi sahasındaysa: 0 sol, 1 sağ
    private boolean leftTower = true;
    private boolean rightTower = true;
    private long lastPlay = 0;
    private boolean leftLane = true;
    private final int[] readyCount = {0, 0};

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
        String enemy = "yok";
        if (enemySide >= 0) enemy = enemySide == 0 ? "SOL" : "SAĞ";
        else if (farSide >= 0) enemy = farSide == 0 ? "sol uzakta" : "sağ uzakta";
        text.append("\nRakip: ").append(enemy)
                .append(" | Kuleler: ").append(leftTower ? "sol " : "")
                .append(rightTower ? "sağ" : "");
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
                            enemySide = findEnemy(bmp, 850, 1800);
                            farSide = findEnemy(bmp, 300, 850);
                            leftTower = towerAlive(bmp, 148);
                            rightTower = towerAlive(bmp, 849);
                            updateLabel();
                            boolean used = useAbility(bmp);
                            if (!used && botOn && inGame) {
                                decide(bmp.getWidth(), bmp.getHeight());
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

    // Yetenek düğmesi: iksir damlası pembeyse hazır, griyse değil.
    private boolean abilityReady(Bitmap b, int side) {
        int left = side == 0 ? 32 : 978;
        int pink = 0;
        int total = 0;
        for (int x = left; x < left + 54; x += 3) {
            for (int y = 1975; y < 2035; y += 3) {
                int c = b.getPixel((int) (x * b.getWidth() / 1189f),
                        (int) (y * b.getHeight() / 2576f));
                if (Color.red(c) > 150 && Color.blue(c) > 150
                        && Color.red(c) - Color.green(c) > 60) pink++;
                total++;
            }
        }
        return pink * 100 / total >= 25;
    }

    private boolean useAbility(Bitmap b) {
        for (int side = 0; side < 2; side++) {
            boolean ready = botOn && inGame && elixir >= 1 && abilityReady(b, side);
            readyCount[side] = ready ? readyCount[side] + 1 : 0;
        }
        for (int side = 0; side < 2; side++) {
            if (readyCount[side] < 4) continue;   // kahraman biraz ilerlesin
            float x = side == 0 ? 123 : 1070;
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(tap(b.getWidth() * x / 1189f,
                            b.getHeight() * 2065f / 2576f, 0))
                    .build();
            dispatchGesture(g, null, null);
            readyCount[side] = 0;
            return true;
        }
        return false;
    }

    private int pixel(Bitmap b, int x, int y) {
        return b.getPixel((int) (x * b.getWidth() / 1189f),
                (int) (y * b.getHeight() / 2576f));
    }

    // Verilen yükseklik aralığında kırmızı seviye rozeti arar.
    private int findEnemy(Bitmap b, int top, int bottom) {
        int[] count = {0, 0};
        for (int y = top; y < bottom; y += 3) {
            for (int x = 30; x < 1160; x += 3) {
                // Sağdaki taç sayacı rakip değil
                if (x > 1070 && y > 860 && y < 1050) continue;
                // Rakip kulelerin can çubukları rakip birlik değil
                if (y > 460 && y < 505
                        && ((x > 140 && x < 350) || (x > 840 && x < 1050))) continue;
                // Sol üstteki kendi yazımız
                if (y < 375 && x < 640) continue;
                int c = pixel(b, x, y);
                int r = Color.red(c), g = Color.green(c), bl = Color.blue(c);
                if (r > 150 && g < 60 && bl > 40 && bl < 120 && r - g > 120) {
                    count[x < 594 ? 0 : 1]++;
                }
            }
        }
        int side = count[0] > count[1] ? 0 : 1;
        return count[side] >= 15 ? side : -1;
    }

    // Kule ayaktaysa can çubuğunun solunda sarı taç vardır.
    private boolean towerAlive(Bitmap b, int left) {
        int yellow = 0;
        for (int x = left; x < left + 45; x += 3) {
            for (int y = 458; y < 503; y += 3) {
                int c = pixel(b, x, y);
                if (Color.red(c) > 220 && Color.green(c) > 160
                        && Color.blue(c) < 90) yellow++;
            }
        }
        return yellow >= 25;
    }

    private void decide(int w, int h) {
        long now = System.currentTimeMillis();
        if (enemySide >= 0) {
            // Savunma: kartı rakibin geldiği tarafa, kulenin önüne koy
            if (now - lastPlay < 3000) return;
            int slot = pickSlot(false);
            if (slot >= 0) {
                play(w, h, slot, enemySide == 0 ? 330 : 860, 1430);
            }
            return;
        }
        if (farSide >= 0 && elixir >= 6) {
            // Rakip hazırlanıyor: aynı tarafta karşılık ver
            if (now - lastPlay < 3000) return;
            int slot = pickSlot(false);
            if (slot >= 0) {
                play(w, h, slot, farSide == 0 ? 330 : 860, 1430);
                return;
            }
        }
        if (elixir < 8) return;
        int slot = pickSlot(true);
        if (slot < 0) return;
        int card = hand[slot];

        // Kulelerden biri yıkıldıysa ayakta kalana saldır
        boolean left = leftTower == rightTower ? leftLane : leftTower;
        leftLane = !leftLane;

        float x = left ? 246 : 941;
        float y = 1300;                           // köprü
        if (card == 3) {
            y = 610;                              // rakip kule
            if (!leftTower && !rightTower) {
                x = 594;
                y = 420;                          // kral kulesi
            }
        } else if (card == 1 || card == 4 || card == 5 || card == 8) {
            x = left ? 400 : 790;                 // geriden destek
            y = 1750;
        } else if (card == 6) {
            x = 594;                              // saha ortası
            y = 1450;
        }
        play(w, h, slot, x, y);
    }

    private int pickSlot(boolean allowSpell) {
        for (int n = 0; n < 4; n++) {
            int slot = (nextSlot + n) % 4;
            int card = hand[slot];
            if (card < 0 || COST[card] > elixir) continue;
            if (card == 3 && !allowSpell) continue;
            return slot;
        }
        return -1;
    }

    private void play(int w, int h, int slot, float x, float y) {
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(tap(w * (370f + 223.3f * slot) / 1189f,
                        h * 2345f / 2576f, 0))
                .addStroke(tap(w * x / 1189f, h * y / 2576f, 250))
                .build();
        dispatchGesture(g, null, null);
        nextSlot = (slot + 1) % 4;
        lastPlay = System.currentTimeMillis();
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
