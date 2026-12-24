package com.example.nullsbot;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/** Ekran görüntüsünü okur. Bütün konumlar 1189x2576 referans ekrana göredir. */
class Vision {
    static final float W = 1189f;
    static final float H = 2576f;
    private static final int STEP = 3;
    private static final int LEFT = 30, RIGHT = 1160, TOP = 170, BOTTOM = 1800;

    /** Bir rakip birliğin seviye rozeti (birlik bunun yaklaşık 90 birim altındadır). */
    static class Unit {
        final float x, y;

        Unit(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    private int[] px = new int[0];
    private int w, h;

    int elixir;
    float leftHp, rightHp;               // rakip kulelerin canı, 0..1 (0 = yıkık)
    final boolean[] ability = {false, false};
    List<Unit> enemies = new ArrayList<>();
    List<Unit> own = new ArrayList<>();  // yalnızca can çubuğu görünen birliklerimiz

    void read(Bitmap b) {
        w = b.getWidth();
        h = b.getHeight();
        if (px.length != w * h) px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        elixir = readElixir();
        leftHp = readTower(148);
        rightHp = readTower(849);
        ability[0] = readAbility(32);
        ability[1] = readAbility(978);
        enemies = findEnemies();
        own = findOwn();
    }

    private int at(float x, float y) {
        int ix = Math.min(w - 1, (int) (x * w / W));
        int iy = Math.min(h - 1, (int) (y * h / H));
        return px[iy * w + ix];
    }

    private static int r(int c) { return c >> 16 & 255; }

    private static int g(int c) { return c >> 8 & 255; }

    private static int b(int c) { return c & 255; }

    private static boolean pink(int c) {
        return r(c) > 150 && b(c) > 150 && r(c) - g(c) > 60;
    }

    private int readElixir() {
        int count = 0;
        for (int i = 1; i <= 10; i++) {
            if (!pink(at(311f + 82.5f * i, 2520))) break;
            count = i;
        }
        return count;
    }

    private boolean readAbility(int left) {
        int n = 0, total = 0;
        for (int x = left; x < left + 54; x += STEP) {
            for (int y = 1975; y < 2035; y += STEP) {
                if (pink(at(x, y))) n++;
                total++;
            }
        }
        return n * 100 / total >= 25;
    }

    /** Sarı taç varsa kule ayaktadır; can, çubuğun dolu kısmından okunur. */
    private float readTower(int left) {
        int yellow = 0;
        for (int x = left; x < left + 45; x += STEP) {
            for (int y = 458; y < 503; y += STEP) {
                int c = at(x, y);
                if (r(c) > 220 && g(c) > 160 && b(c) < 90) yellow++;
            }
        }
        if (yellow < 25) return 0;
        int full = 0;
        for (int i = 0; i < 145; i++) {
            int c = at(left + 47 + i, 482);
            if (r(c) > 180 && g(c) < 110 && b(c) > 70) full++;
        }
        return Math.max(0.01f, full / 145f);
    }

    private static boolean badge(int c) {
        int r = r(c), g = g(c), b = b(c);
        return r > 75 && g < 70 && b > 15 && b < 110 && r - g > 50 && r - b > 35 && b > g - 5;
    }

    private static boolean ignored(int x, int y) {
        if (x > 1070 && y > 860 && y < 1400) return true;             // taç sayacı
        if (y > 440 && y < 510 && ((x > 140 && x < 350) || (x > 840 && x < 1050))) return true;
        if (x > 970 && y < 275) return true;                          // süre kutusu
        return y < 360 && x < 460;                                    // kendi yazımız, rakip adı
    }

    /** Açık mavi can çubuklarını arar (kulelerimizinki hariç). */
    private List<Unit> findOwn() {
        List<Unit> found = new ArrayList<>();
        for (int y = 300; y < 1800; y += STEP) {
            if (y > 1585 && y < 1630) continue;
            int run = 0;
            for (int x = LEFT; x <= RIGHT; x += STEP) {
                int c = at(x, y);
                boolean bar = x < 1070 && Math.abs(r(c) - 112) < 12
                        && Math.abs(g(c) - 209) < 10 && b(c) > 243;
                if (bar) {
                    run++;
                    continue;
                }
                if (run >= 4 && run < 45) {
                    float ux = x - run * STEP / 2f;
                    boolean known = false;
                    for (Unit u : found) {
                        if (Math.abs(u.y - y) < 20 && Math.abs(u.x - ux) < 50) known = true;
                    }
                    if (!known) found.add(new Unit(ux, y));
                }
                run = 0;
            }
        }
        return found;
    }

    /** Kırmızı zeminli, içinde beyaz rakam olan kare rozetleri arar. */
    private List<Unit> findEnemies() {
        int cols = (RIGHT - LEFT) / STEP, rows = (BOTTOM - TOP) / STEP;
        boolean[] mask = new boolean[cols * rows];
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                int x = LEFT + i * STEP, y = TOP + j * STEP;
                mask[j * cols + i] = !ignored(x, y) && badge(at(x, y));
            }
        }
        List<Unit> found = new ArrayList<>();
        int[] stack = new int[cols * rows];
        for (int start = 0; start < mask.length; start++) {
            if (!mask[start]) continue;
            int size = 0, top = 0;
            int x0 = cols, x1 = 0, y0 = rows, y1 = 0;
            mask[start] = false;
            stack[top++] = start;
            while (top > 0) {
                int p = stack[--top];
                int i = p % cols, j = p / cols;
                size++;
                x0 = Math.min(x0, i);
                x1 = Math.max(x1, i);
                y0 = Math.min(y0, j);
                y1 = Math.max(y1, j);
                for (int dj = -1; dj <= 1; dj++) {
                    for (int di = -1; di <= 1; di++) {
                        int ni = i + di, nj = j + dj;
                        if (ni < 0 || nj < 0 || ni >= cols || nj >= rows) continue;
                        int q = nj * cols + ni;
                        if (mask[q]) {
                            mask[q] = false;
                            stack[top++] = q;
                        }
                    }
                }
            }
            int bw = (x1 - x0 + 1) * STEP, bh = (y1 - y0 + 1) * STEP;
            if (size < 25 || bh < 24 || bh > 200 || bw < 24 || bw > 300) continue;
            // Rozet solda, can çubuğu sağdadır: beyaz rakamı soldaki karede ara
            int left = LEFT + x0 * STEP, up = TOP + y0 * STEP;
            int white = 0, red = 0, total = 0;
            for (int x = left; x < left + 36; x += STEP) {
                for (int y = up; y < up + 36; y += STEP) {
                    int c = at(x, y);
                    if (r(c) > 215 && g(c) > 205 && b(c) > 205) white++;
                    if (badge(c)) red++;
                    total++;
                }
            }
            boolean crowd = bh > 54 || bw > 125;      // üst üste binmiş rozetler
            if (!crowd) {
                // Gerçek rozetlerde beyaz en az %11, yanlış adaylarda en çok %5 ölçüldü
                if (white * 100 / total < 8 || red * 100 / total < 32) continue;
                found.add(new Unit(left + 17, up + 17));
                continue;
            }
            int whiteAll = 0;
            for (int x = left; x < left + bw; x += STEP) {
                for (int y = up; y < up + bh; y += STEP) {
                    int c = at(x, y);
                    if (r(c) > 215 && g(c) > 205 && b(c) > 205) whiteAll++;
                }
            }
            int n = Math.min(6, whiteAll / 30);
            for (int k = 0; k < n; k++) {
                found.add(new Unit(left + bw * (k + 0.5f) / n, up + bh / 2f));
            }
        }
        return found;
    }
}
