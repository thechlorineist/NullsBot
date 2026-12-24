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
        final float x, y;        // birliğin ortası, rozetin yüksekliği
        float hp = 1;            // can çubuğunun dolu kısmı
        float badge;             // rozetin x konumu (tanıma kesiti buna göre alınır)
        String label;            // tanınan birlik
        float score;

        Unit(float x, float y) {
            this.x = x;
            this.y = y;
            badge = x;
        }
    }

    private int[] px = new int[0];
    private int w, h;

    int elixir;
    /** Kulelerin canı 0..1 (0 = yıkık): bizim sol, bizim sağ, rakip sol, rakip sağ. */
    final float[] towers = {1, 1, 1, 1};
    private final float[][] history = {{1, 1, 1, 1, 1}, {1, 1, 1, 1, 1}, {1, 1, 1, 1, 1}, {1, 1, 1, 1, 1}};
    private int tick = 0;
    boolean doubleElixir;
    final boolean[] ability = {false, false};
    List<Unit> enemies = new ArrayList<>();
    List<Unit> own = new ArrayList<>();  // yalnızca can çubuğu görünen birliklerimiz

    void read(Bitmap b) {
        w = b.getWidth();
        h = b.getHeight();
        if (px.length != w * h) px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        elixir = readElixir();
        float[] now = {readTower(148, 1607, true), readTower(849, 1607, true),
                readTower(148, 482, false), readTower(849, 482, false)};
        // Vurulma parlaması tek karede yanıltır: son 5 okumanın ortancası alınır
        for (int i = 0; i < 4; i++) {
            history[i][tick % 5] = now[i];
            float[] sorted = history[i].clone();
            java.util.Arrays.sort(sorted);
            towers[i] = sorted[2];
        }
        tick++;
        doubleElixir = readDouble();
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

    /** Tanıma ağı için birliğin 80x80 kesiti (0..255, RGB sırayla düz dizi). */
    void crop(Unit u, float[] out) {
        final float s = 220f / 80;
        int n = 80 * 80;
        for (int j = 0; j < 80; j++) {
            for (int i = 0; i < 80; i++) {
                float cx = u.badge - 95 + (i + 0.5f) * s, cy = u.y - 5 + (j + 0.5f) * s;
                int rr = 0, gg = 0, bb = 0, k = 0;
                for (int q = 0; q < 3; q++) {
                    for (int p = 0; p < 3; p++) {
                        float x = cx + (p - 1) * s / 3, y = cy + (q - 1) * s / 3;
                        if (x < 0 || y < 0 || x >= W || y >= H) continue;
                        int c = at(x, y);
                        rr += r(c);
                        gg += g(c);
                        bb += b(c);
                        k++;
                    }
                }
                int o = j * 80 + i;
                out[o] = k == 0 ? 0 : rr / (float) k;
                out[n + o] = k == 0 ? 0 : gg / (float) k;
                out[2 * n + o] = k == 0 ? 0 : bb / (float) k;
            }
        }
    }

    /** Verilen dikdörtgenin 28x28 gri özeti (kart tanıma için). */
    float[] gray(float cx, float half, float y0, float y1) {
        float[] o = new float[784];
        for (int j = 0; j < 28; j++) {
            for (int i = 0; i < 28; i++) {
                float sum = 0;
                for (int q = 0; q < 3; q++) {
                    for (int p = 0; p < 3; p++) {
                        int c = at(cx - half + 2 * half * (i + (p + 0.5f) / 3) / 28,
                                y0 + (y1 - y0) * (j + (q + 0.5f) / 3) / 28);
                        sum += 0.299f * r(c) + 0.587f * g(c) + 0.114f * b(c);
                    }
                }
                o[j * 28 + i] = sum / 9;
            }
        }
        return o;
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

    void newMatch() {
        for (float[] h : history) java.util.Arrays.fill(h, 1);
        java.util.Arrays.fill(towers, 1);
        tick = 0;
    }

    /** Sarı taç varsa kule ayaktadır; can, çubuğun dolu kısmından okunur. */
    private float readTower(int left, int mid, boolean own) {
        int yellow = 0;
        for (int x = left; x < left + 45; x += STEP) {
            for (int y = mid - 24; y < mid + 21; y += STEP) {
                int c = at(x, y);
                if (r(c) > 220 && g(c) > 160 && b(c) < 90) yellow++;
            }
        }
        if (yellow < 25) return 0;
        int full = 0, flash = 0;
        // Kendi kulemizin sayısı çubuğun altına taştığı için üst kenarı okunur
        int row = own ? mid - 7 : mid;
        for (int i = 0; i < 145; i++) {
            int c = at(left + 47 + i, row);
            if (own ? b(c) > 200 && g(c) > 130 && r(c) < 160 : r(c) > 180 && g(c) < 110 && b(c) > 70) full = i + 1;
            if (r(c) > 225 && g(c) > 215 && b(c) > 215) flash++;
        }
        if (full < 8 && flash > 8) return Math.max(0.05f, flash / 145f);
        return Math.max(0.02f, full / 145f);
    }

    /** Sağ üstteki pembe "x2" damlası. */
    private boolean readDouble() {
        int n = 0, total = 0;
        for (int x = 1125; x < 1185; x += 6) {
            for (int y = 310; y < 390; y += 6) {
                if (pink(at(x, y))) n++;
                total++;
            }
        }
        return n * 100 / total > 35;
    }

    /** Rozetin sağındaki çubuğun dolu oranı; çubuk yoksa -1. */
    private float barFill(float bx, float y) {
        int bright = 0, dark = 0;
        for (int i = 0; i < 100; i++) {
            int c = at(bx + 21 + i, y);
            if (r(c) > 190 && g(c) < 90 && b(c) > 60 && b(c) < 150 || r(c) > 225 && g(c) > 215 && b(c) > 215) bright++;
            else if (r(c) > 55 && r(c) < 135 && g(c) < 45 && b(c) > 25 && b(c) < 95) dark++;
            else if (i > 4 && bright + dark < i - 6) break;
        }
        return bright + dark < 18 ? -1 : bright / (float) (bright + dark);
    }

    /** Rozet konumundan birlik üretir. */
    private Unit unit(float bx, float y) {
        float fill = barFill(bx, y);
        // Çubuk varken rozet solda kalır, birliğin ortası yaklaşık 42 birim sağdadır
        Unit u = new Unit(fill < 0 ? bx : bx + 42, y);
        u.badge = bx;
        u.hp = fill < 0 ? 1 : Math.max(0.05f, fill);
        return u;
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
                    if (!known) {
                        int dark = 0;
                        for (int k = 0; k < 90; k++) {
                            int d = at(x + k, y);
                            if (r(d) < 90 && g(d) > 55 && g(d) < 105 && b(d) > 90 && b(d) < 150) dark++;
                            else if (k > 6) break;
                        }
                        float length = run * STEP;
                        // Kısa çubuk da olsa birlik, çubuğun tam boyunun ortasındadır
                        Unit u = new Unit(x - length + (length + dark) / 2f, y);
                        u.hp = Math.max(0.05f, length / (length + dark));
                        found.add(u);
                    }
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
                found.add(unit(left + 17, up + 17));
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
