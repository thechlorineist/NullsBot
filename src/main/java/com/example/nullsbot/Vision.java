package com.example.nullsbot;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/** Ekran görüntüsünü okur. Bütün konumlar 1189x2576 referans ekrana göredir. */
class Vision {
    static final float W = 1189f;
    static final float H = 2576f;
    private static final int STEP = 3;
    private static final int LEFT = 0, RIGHT = 1150, TOP = 170, BOTTOM = 1800;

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
    /** Kral kulelerinin canı (bizim, rakip) ve uyanık olup olmadıkları. Uyuyan kralın çubuğu görünmez. */
    final float[] kings = {1, 1};
    final boolean[] awake = {false, false};
    private final int[] barSeen = {0, 0};
    private final float[][] kingHistory = {{1, 1, 1, 1, 1}, {1, 1, 1, 1, 1}};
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
        locateTowers();
        float[] now = {readTower(148, ownBar, true), readTower(849, ownBar, true),
                readTower(148, enemyBar, false), readTower(849, enemyBar, false)};
        // Vurulma parlaması tek karede yanıltır: son 5 okumanın ortancası alınır
        for (int i = 0; i < 4; i++) {
            history[i][tick % 5] = now[i];
            float[] sorted = history[i].clone();
            java.util.Arrays.sort(sorted);
            towers[i] = sorted[2];
        }
        tick++;
        readKing(0, 1880, 1990);
        readKing(1, 150, 300);
        doubleElixir = readDouble();
        ability[0] = readAbility(32);
        ability[1] = readAbility(978);
        enemies = findBadges(false);
        own = findBadges(true);
        // Rozeti örtülmüş ama çubuğu görünen birliklerimiz
        for (Unit bar : findOwn()) {
            boolean known = false;
            for (Unit u : own) known |= Math.abs(u.x - bar.x) < 60 && Math.abs(u.y - bar.y) < 30;
            if (!known) own.add(bar);
        }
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

    // Can çubuğunun yüksekliği kule görünümüne göre değişir; maç başında aranır
    int enemyBar = 482, ownBar = 1607;
    private boolean enemyFound = false, ownFound = false;

    private void locateTowers() {
        if (!enemyFound) {
            int y = findBar(370, 520, false);
            if (y > 0) {
                enemyBar = y;
                enemyFound = true;
            }
        }
        if (!ownFound) {
            int y = findBar(1540, 1660, true);
            if (y > 0) {
                ownBar = y;
                ownFound = true;
            }
        }
    }

    /** İki kulede aynı yükseklikte dolu çubuk arar. */
    private int findBar(int from, int to, boolean own) {
        int sum = 0, n = 0;
        for (int y = from; y < to; y++) {
            boolean ok = true;
            for (int left = 148; left < 900 && ok; left += 701) {
                int fill = 0;
                for (int i = 6; i < 140; i += 2) if (barColor(at(left + 47 + i, y), own)) fill++;
                ok = fill >= 60;
            }
            if (ok) {
                sum += y;
                n++;
            }
        }
        // Kendi çubuğumuzda sayı alt kenarı örter: yalnız üst satırlar tutar
        return n < 3 ? -1 : own ? sum / n + 7 : sum / n;
    }

    private static boolean barColor(int c, boolean own) {
        return own ? b(c) > 200 && g(c) > 130 && r(c) < 160 : r(c) > 180 && g(c) < 110 && b(c) > 70;
    }

    /** Kral çubuğu iki kez üst üste görülünce kral uyanmış demektir; bir daha uyumaz. */
    private void readKing(int who, int from, int to) {
        int most = 0, rows = 0;
        for (int y = from; y < to; y += 2) {
            int n = 0;
            for (int x = 500; x < 740; x += 2) if (barColor(at(x, y), who == 0)) n++;
            if (n >= (awake[who] ? 6 : 24)) rows++;
            most = Math.max(most, n);
        }
        if (rows < 2) {
            barSeen[who] = 0;
            return;
        }
        if (++barSeen[who] < 2) return;
        awake[who] = true;
        kingHistory[who][tick % 5] = Math.min(1, Math.max(0.03f, most / 93f));
        float[] sorted = kingHistory[who].clone();
        java.util.Arrays.sort(sorted);
        kings[who] = sorted[2];
    }

    void newMatch() {
        java.util.Arrays.fill(kings, 1);
        java.util.Arrays.fill(awake, false);
        java.util.Arrays.fill(barSeen, 0);
        for (float[] h : kingHistory) java.util.Arrays.fill(h, 1);
        enemyBar = 482;
        ownBar = 1607;
        enemyFound = ownFound = false;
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
            if (barColor(c, own)) full = i + 1;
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

    /** Rozetteki rakam beyaz ya da (en üst seviye kartlarda) sarıdır. */
    private static boolean digit(int c) {
        return r(c) > 215 && g(c) > 205 && b(c) > 205 || r(c) > 225 && g(c) > 165 && b(c) < 130;
    }

    private boolean ignored(int x, int y) {
        if (x > 1070 && y > 860 && y < 1400) return true;             // taç sayacı
        boolean tower = x > 140 && x < 350 && towers[2] > 0 || x > 840 && x < 1050 && towers[3] > 0;
        if (tower && (enemyFound ? Math.abs(y - enemyBar) < 27 : y > 365 && y < 515)) return true;
        if (x > 970 && y < 275) return true;                          // süre kutusu
        return y < 360 && x < 460;                                    // kendi yazımız, rakip adı
    }

    /** Açık mavi can çubuklarını arar (kulelerimizinki hariç). */
    private List<Unit> findOwn() {
        List<Unit> found = new ArrayList<>();
        for (int y = 300; y < 1800; y += STEP) {
            if (Math.abs(y - ownBar) < 24) continue;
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

    /**
     * Seviye rozetlerini yapısından bulur: altta düz renkli şerit (rakip kırmızı, biz mavi),
     * üstünde beyaz ya da sarı rakamlar. Üst üste binen ve parlayan birliklerde de çalışır.
     */
    private List<Unit> findBadges(boolean own) {
        final int cols = (RIGHT - LEFT) / STEP + 14, rows = (BOTTOM - TOP) / STEP + 14;
        int[] base = new int[(cols + 1) * (rows + 1)], text = new int[(cols + 1) * (rows + 1)];
        for (int j = 0; j < rows; j++) {
            int sumBase = 0, sumText = 0;
            for (int i = 0; i < cols; i++) {
                int x = LEFT + i * STEP, y = TOP + j * STEP;
                if (!ignored(x, y) && !(own && y > ownBar - 30 && y < ownBar + 30
                        && (x > 140 && x < 350 || x > 840 && x < 1050))) {
                    int c = at(x, y);
                    if (own ? blue(c) : red(c)) sumBase++;
                    else if (digit(c)) sumText++;
                }
                int k = (j + 1) * (cols + 1) + i + 1;
                base[k] = base[k - cols - 1] + sumBase;
                text[k] = text[k - cols - 1] + sumText;
            }
        }
        // 1. aşama: gevşek yapı kontrolü. 2. aşama: küçük ağ "gerçek rozet mi?" diye bakar
        List<float[]> hits = new ArrayList<>();
        for (int j = 1; j + 13 < rows; j++) {
            for (int i = 0; i + 13 < cols; i++) {
                int strip = box(base, cols, i, j + 9, 11, 3);
                if (strip < 13) continue;
                int inside = box(text, cols, i + 1, j + 1, 9, 8);
                if (inside < 11 || inside > 58) continue;
                float x = LEFT + i * STEP + 16, y = TOP + j * STEP + 16;
                float score = judge.score(patch(x, y, own));
                if (score > 0) hits.add(new float[]{score, x, y});
                if (dump != null) dump.add(new float[]{own ? 1 : 0, x, y, score});
            }
        }
        hits.sort((a, b) -> Float.compare(b[0], a[0]));
        List<Unit> found = new ArrayList<>();
        for (float[] h : hits) {
            boolean near = false;
            for (Unit u : found) near |= Math.abs(u.badge - h[1]) < 24 && Math.abs(u.y - h[2]) < 22;
            if (near) continue;
            found.add(own ? ownUnit(h[1], h[2]) : unit(h[1], h[2]));
            if (found.size() >= 24) break;
        }
        return found;
    }

    List<float[]> dump;                  // yalnız geliştirme testleri için
    BadgeNet judge = new BadgeNet();
    private final float[] patch = new float[588];

    /** 14x14 rozet yaması; kendi rozetlerimizde kırmızı ve mavi yer değiştirir. */
    float[] patch(float x, float y, boolean own) {
        for (int j = 0; j < 14; j++) {
            for (int i = 0; i < 14; i++) {
                float px = x + (i - 6.5f) * STEP, py = y + (j - 6.5f) * STEP;
                int c = px < 0 || px >= W ? 0 : at(px, py), k = (j * 14 + i) * 3;
                patch[k] = (own ? b(c) : r(c)) / 128f - 1;
                patch[k + 1] = g(c) / 128f - 1;
                patch[k + 2] = (own ? r(c) : b(c)) / 128f - 1;
            }
        }
        return patch;
    }

    private static int box(int[] sum, int cols, int i, int j, int w, int h) {
        int a = j * (cols + 1) + i, b = (j + h) * (cols + 1) + i;
        return sum[b + w] - sum[b] - sum[a + w] + sum[a];
    }

    private static boolean red(int c) {
        int r = r(c), g = g(c), b = b(c);
        return r > 68 && g < 75 && b < 125 && r - g > 45 && r - b > 28;
    }

    private static boolean blue(int c) {
        int r = r(c), g = g(c), b = b(c);
        return b > 85 && r < 95 && g < 165 && b - r > 50 && b - g > 24;
    }

    /** Kendi rozetimiz; çubuk varsa canı da okunur. */
    private Unit ownUnit(float bx, float y) {
        int bright = 0, dark = 0;
        for (int i = 0; i < 100; i++) {
            int d = at(bx + 21 + i, y);
            if (Math.abs(r(d) - 112) < 20 && Math.abs(g(d) - 209) < 16 && b(d) > 235) bright++;
            else if (r(d) < 90 && g(d) > 45 && g(d) < 105 && b(d) > 85 && b(d) < 150) dark++;
            else if (i > 4 && bright + dark < i - 6) break;
        }
        boolean bar = bright + dark >= 18;
        Unit u = new Unit(bar ? bx + 42 : bx, y);
        u.badge = bx;
        u.hp = bar ? Math.max(0.05f, bright / (float) (bright + dark)) : 1;
        return u;
    }
}
