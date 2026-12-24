package com.example.nullsbot;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TapService extends AccessibilityService {
    private static final String GAME = "nullsroyale.rel.free";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView label;
    private SharedPreferences prefs;
    private volatile boolean inGame = false;
    private volatile boolean botOn = false;
    private volatile boolean recording = true;
    private volatile boolean busy = false;
    private long busySince = 0;

    // Aşağıdakiler yalnızca worker iş parçacığında kullanılır
    private final int[] hand = {-1, -1, -1, -1};
    private final Vision vision = new Vision();
    private final Brain brain = new Brain();
    private Cards cards;
    private UnitNet net;
    private Recorder recorder;
    private String problem = "";
    private long seeMs = 0;
    private String lastMove = "-";
    private boolean inMatch = false;
    private int emptyTicks = 0;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            checkApp();
            // Yanıtı hiç gelmeyen bir görüntü isteği botu kilitlemesin
            if (inGame && (!busy || SystemClock.uptimeMillis() - busySince > 4000)) readScreen();
            handler.postDelayed(this, 360);
        }
    };

    @Override
    protected void onServiceConnected() {
        prefs = getSharedPreferences("ayar", MODE_PRIVATE);
        recording = prefs.getBoolean("kayit", true);
        recorder = new Recorder(this);
        worker.execute(() -> {
            try {
                vision.judge = new BadgeNet(getAssets().open("badge.bin"));
                cards = new Cards(getAssets().open("cards.bin"));
                net = new UnitNet(getAssets().open("units.onnx"), getAssets().open("units.txt"));
            } catch (Throwable e) {
                // Tanıma çalışmasa da bot konumlara bakarak oynayabilir
                problem = " (tanıma yok)";
            }
        });

        label = new TextView(this);
        label.setTextSize(10);
        label.setTextColor(Color.WHITE);
        label.setPadding(12, 6, 6, 6);
        label.setVisibility(View.GONE);
        label.setOnClickListener(v -> {
            botOn = !botOn;
            worker.execute(this::endMatch);
            show("");
        });
        label.setOnLongClickListener(v -> {
            recording = !recording;
            prefs.edit().putBoolean("kayit", recording).apply();
            if (!recording) worker.execute(() -> recorder.stop());
            show("");
            return true;
        });
        show("");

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

    /** Ana iş parçacığında çağrılır. */
    private void show(String details) {
        label.setText((botOn ? "BOT AÇIK" : "BOT KAPALI") + (recording ? " | kayıt açık" : " | kayıt kapalı")
                + (details.isEmpty() ? "" : "\n" + details));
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
        if (!inGame && botOn) {
            botOn = false;
            worker.execute(this::endMatch);
            show("");
        }
        label.setVisibility(inGame ? View.VISIBLE : View.GONE);
    }

    private void readScreen() {
        busy = true;
        busySince = SystemClock.uptimeMillis();
        takeScreenshot(Display.DEFAULT_DISPLAY, worker, new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult result) {
                try {
                    HardwareBuffer buffer = result.getHardwareBuffer();
                    Bitmap hw = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    if (hw != null) {
                        Bitmap bmp = hw.copy(Bitmap.Config.ARGB_8888, false);
                        hw.recycle();
                        look(bmp);
                        bmp.recycle();
                    }
                    buffer.close();
                } catch (RuntimeException e) {
                    problem = " (hata: " + e.getClass().getSimpleName() + ")";
                } finally {
                    busy = false;
                }
            }

            @Override
            public void onFailure(int errorCode) {
                busy = false;     // sonraki turda yeniden denenir
            }
        });
    }

    private void look(Bitmap bmp) {
        long now = SystemClock.uptimeMillis();
        vision.read(bmp);
        seeMs = SystemClock.uptimeMillis() - now;
        int known = 0;
        for (int i = 0; i < 4; i++) {
            hand[i] = cards == null ? -1 : cards.hand(vision, i);
            if (hand[i] >= 0) known++;
        }
        // Maç başı ve sonu: elde kart görünüyorsa maçtayız
        if (known >= 2) {
            emptyTicks = 0;
            if (!inMatch && botOn) {
                inMatch = true;
                brain.reset();
                vision.newMatch();
                if (recording) recorder.start();
            }
        } else if (inMatch && ++emptyTicks > 12) {
            endMatch();
        }
        if (botOn && inMatch) {
            int next = cards.next(vision);
            if (net != null) {
                try {
                    net.label(vision);
                } catch (Exception e) {
                    problem = " (tanıma hatası)";
                }
            }
            if (recording) recorder.frame(bmp, now);
            act(now, next, bmp.getWidth(), bmp.getHeight());
        }

        StringBuilder text = new StringBuilder("İksir ").append(vision.elixir)
                .append(" | rakip ~").append(brain.enemyElixir()).append(problem).append('\n');
        String seen = brain.seen();
        text.append(seen.isEmpty() ? "-" : seen);
        text.append('\n').append(brain.plan.isEmpty() ? lastMove : brain.plan);
        String s = text.toString();
        handler.post(() -> show(s));
    }

    private void endMatch() {
        inMatch = false;
        emptyTicks = 0;
        brain.reset();
        lastMove = "-";
        if (recorder != null) recorder.stop();
    }

    private void act(long now, int next, int w, int h) {
        Brain.State st = new Brain.State();
        st.elixir = vision.elixir;
        st.next = next;
        st.hand = hand.clone();
        st.enemies = vision.enemies;
        st.own = vision.own;
        st.towers = vision.towers.clone();
        st.myKing = vision.kings[0];
        st.enemyKing = vision.kings[1];
        st.myKingAwake = vision.awake[0];
        st.enemyKingAwake = vision.awake[1];
        st.ability = vision.ability.clone();
        st.doubleElixir = vision.doubleElixir;
        long before = SystemClock.uptimeMillis();
        Brain.Action a = brain.decide(now, st);
        log(now, next, a, SystemClock.uptimeMillis() - before);
        if (a == null) return;
        float sx = w / Vision.W, sy = h / Vision.H;
        GestureDescription.Builder g = new GestureDescription.Builder();
        if (a.slot < 0) {
            g.addStroke(tap((a.ability == 0 ? 123 : 1070) * sx, 2065 * sy, 0));
            lastMove = a.why;
        } else {
            g.addStroke(tap((370f + 223.3f * a.slot) * sx, 2345 * sy, 0));
            g.addStroke(tap(a.x * sx, a.y * sy, 130));
            lastMove = a.why + " " + Cards.NAMES[hand[a.slot]];
        }
        dispatchGesture(g.build(), null, null);
    }

    private void log(long now, int next, Brain.Action a, long thinkMs) {
        if (!recording) return;
        StringBuilder line = new StringBuilder().append(now).append(" iksir=").append(vision.elixir)
                .append(vision.doubleElixir ? "x2" : "").append(" el=");
        for (int c : hand) line.append(c).append(',');
        line.append(" sira=").append(next).append(" kule=");
        for (float t : vision.towers) line.append(Math.round(t * 100)).append('/');
        for (int i = 0; i < 2; i++) line.append(vision.awake[i] ? "K" + Math.round(vision.kings[i] * 100) : "uyku").append('/');
        line.append(" ms=").append(seeMs).append('+').append(thinkMs).append('+')
                .append(SystemClock.uptimeMillis() - now);
        line.append(" rakipIksir=").append(brain.enemyElixir()).append(" rakip=");
        for (Vision.Unit u : vision.enemies) {
            line.append((int) u.badge).append(':').append((int) u.y).append(':').append(Math.round(u.hp * 100))
                    .append(':').append(u.label).append(':').append(Math.round(u.score * 100)).append(' ');
        }
        line.append("biz=");
        for (Vision.Unit u : vision.own) {
            line.append((int) u.badge).append(':').append((int) u.y).append(':').append(Math.round(u.hp * 100))
                    .append(':').append(u.label).append(' ');
        }
        line.append("deste=").append(brain.enemyDeck.keySet()).append(" plan=").append(brain.plan);
        if (a != null) {
            line.append(" HAMLE ").append(a.why).append(' ')
                    .append(a.slot < 0 ? "yetenek" + a.ability : Cards.NAMES[hand[a.slot]])
                    .append(' ').append((int) a.x).append(':').append((int) a.y)
                    .append(" kazanc=").append(a.gain);
        }
        recorder.log(line.toString());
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
        worker.shutdown();
        if (label != null) getSystemService(WindowManager.class).removeView(label);
        super.onDestroy();
    }
}
