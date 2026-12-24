package com.example.nullsbot;

import java.util.ArrayList;
import java.util.List;

/**
 * Ne oynanacağına karar verir. Android'e bağlı değildir.
 *
 * Deste: Ronin (yer, yakın dövüş, havaya vuramaz), Buz Büyücüsü (alan hasarı, yavaşlatır),
 * Barbar Fıçısı (yalnız yer), Ateş Topu, Minyon Sürüsü (hava, çok hasar, kırılgan),
 * Minyon Dev (uçar, YALNIZCA binaya saldırır, savunma yapmaz), Goblin Kulübesi, Elektro Ruh.
 */
class Brain {
    static final int RONIN = 0, BUZ = 1, FICI = 2, ATES = 3, SURU = 4, DEV = 5,
            KULUBE = 6, RUH = 7, SURU_EVO = 8;

    //                                 Ron  Buz  Fıçı Ateş Sürü Dev  Kul  Ruh  Sürü+
    static final int[] COST =         {5,   3,   2,   4,   5,   4,   4,   1,   5};
    private static final float[] SINGLE = {6.5f, 6, 3.5f, 0, 8, 0, 8, 2.5f, 8.5f};
    private static final float[] SWARM =  {3.5f, 8, 7,    0, 3, 0, 5, 6,    4};

    static final int LEFT_X = 246, RIGHT_X = 941, MIDDLE = 594;
    private static final int CROSSING_Y = 880;    // rozet burayı geçince köprüye varmıştır
    private static final int EARLY_Y = 700;       // kulübe için erken hazırlık

    static class Action {
        int slot = -1;           // -1 ise yetenek
        int ability = -1;
        float x, y;
        String why = "";
    }

    /** Birkaç kare boyunca izlenen rakip birlik. */
    private static class Track {
        float x, y;
        long first, last;
    }

    private final List<Track> tracks = new ArrayList<>();
    private final List<Integer> queue = new ArrayList<>();   // oynanan kartlar, eskiden yeniye
    private long started = -1, lastTick = -1, lastPlay = -10000;
    private float enemyElixir = 5;

    private final int[] spent = {0, 0};                       // savunmaya harcanan
    private final long[] spentTime = {-100000, -100000};
    private final long[] pushTime = {-100000, -100000};
    private final int[] pushSpent = {0, 0};
    private final int[] heroLane = {0, 0};
    private final long[] readySince = {-1, -1};
    private int dangerTicks = 0;
    private int lane = 0;

    private Action pending;                                   // ekrana yansıması beklenen hamle
    private int pendingCard, pendingElixir;

    void reset() {
        tracks.clear();
        queue.clear();
        started = lastTick = -1;
        lastPlay = -10000;
        enemyElixir = 5;
        for (int i = 0; i < 2; i++) {
            spentTime[i] = pushTime[i] = -100000;
            spent[i] = pushSpent[i] = 0;
            readySince[i] = -1;
        }
        dangerTicks = 0;
        pending = null;
    }

    int enemyElixir() {
        return Math.round(enemyElixir);
    }

    Action decide(long now, int elixir, int[] hand, List<Vision.Unit> enemies,
                  List<Vision.Unit> own, float leftHp, float rightHp, boolean[] ability) {
        follow(now, enemies);
        Action a = useAbility(now, elixir, enemies, ability);
        if (a != null) return a;
        if (now - lastPlay < 1300) return null;
        confirm(elixir, hand);

        Vision.Unit front = null;
        for (Vision.Unit u : enemies) {
            if (u.y >= EARLY_Y && (front == null || u.y > front.y)) front = u;
        }
        dangerTicks = front == null ? 0 : dangerTicks + 1;

        a = fireball(elixir, hand, enemies, leftHp, rightHp, front != null);
        if (a == null && front != null && dangerTicks >= 2) {
            a = defend(now, elixir, hand, enemies, own, front);
        }
        // Savunma sürerken yalnızca iksir taşacaksa atak düşün
        if (a == null && (front == null || elixir >= 10)) {
            a = attack(now, elixir, hand, enemies, own, leftHp, rightHp);
        }
        if (a != null) remember(now, elixir, hand[a.slot], a);
        return a;
    }

    /** Rakip birlikleri izler; yeni çıkan her grup için rakibin iksirini yaklaşık düşer. */
    private void follow(long now, List<Vision.Unit> enemies) {
        if (started < 0) started = now;
        if (lastTick >= 0) {
            float perSecond = now - started > 120000 ? 0.71f : 0.36f;
            enemyElixir = Math.min(10, enemyElixir + (now - lastTick) / 1000f * perSecond);
        }
        lastTick = now;
        List<Track> fresh = new ArrayList<>();
        for (Vision.Unit u : enemies) {
            Track near = null;
            double best = 150;
            for (Track t : tracks) {
                double d = Math.hypot(t.x - u.x, t.y - u.y);
                if (d < best) {
                    best = d;
                    near = t;
                }
            }
            if (near == null) {
                near = new Track();
                near.first = now;
                fresh.add(near);
                tracks.add(near);
            }
            near.x = u.x;
            near.y = u.y;
            near.last = now;
        }
        for (int i = tracks.size() - 1; i >= 0; i--) {
            if (now - tracks.get(i).last > 2500) tracks.remove(i);
        }
        // Aynı anda yan yana çıkanlar bir karttır; ortalama kart 4 iksir sayılır
        if (!fresh.isEmpty()) enemyElixir = Math.max(0, enemyElixir - 4);
    }

    private Action useAbility(long now, int elixir, List<Vision.Unit> enemies, boolean[] ability) {
        // 0: buz büyücüsü (2 iksir, çevredeki rakipleri dondurur), 1: fıçı (1 iksir, tekrar yuvarlanır)
        for (int i = 0; i < 2; i++) {
            if (!ability[i]) {
                readySince[i] = -1;
                continue;
            }
            if (readySince[i] < 0) readySince[i] = now;
            long waited = now - readySince[i];
            if (elixir < 2 - i || waited < 1500) continue;
            int near = 0;
            for (Vision.Unit u : enemies) {
                if (side(u.x) == heroLane[i] && u.y > 560) near++;
            }
            // Dondurma pahalı: rakip yoksa saklanır. Fıçı 8 saniye sonra kuleye yuvarlanır.
            boolean use = i == 0 ? near >= 1 : near >= 1 || waited > 8000;
            if (!use) continue;
            readySince[i] = now;
            Action a = new Action();
            a.ability = i;
            a.why = "yetenek";
            return a;
        }
        return null;
    }

    private Action fireball(int elixir, int[] hand, List<Vision.Unit> enemies,
                            float leftHp, float rightHp, boolean danger) {
        int slot = find(hand, ATES);
        if (slot < 0 || elixir < COST[ATES]) return null;
        int best = 0;
        float bx = 0, by = 0;
        for (Vision.Unit c : enemies) {
            int n = 0;
            float sx = 0, sy = 0;
            for (Vision.Unit u : enemies) {
                if (Math.hypot(u.x - c.x, u.y - c.y) < 150) {
                    n++;
                    sx += u.x;
                    sy += u.y;
                }
            }
            if (n > best) {
                best = n;
                bx = sx / n;
                by = sy / n;
            }
        }
        boolean nearTower = by > 430 && by < 760
                && (bx < MIDDLE ? leftHp > 0 && Math.abs(bx - LEFT_X) < 170
                : rightHp > 0 && Math.abs(bx - RIGHT_X) < 170);
        if (best >= 3 || (best == 2 && nearTower && elixir >= 6)
                || (best == 1 && nearTower && elixir >= 10)) {
            return card(slot, bx, by + 120, "ateş: grup");
        }
        if (!danger) {
            if (leftHp > 0 && leftHp <= 0.09f) return card(slot, LEFT_X, 610, "ateş: bitir");
            if (rightHp > 0 && rightHp <= 0.09f) return card(slot, RIGHT_X, 610, "ateş: bitir");
        }
        return null;
    }

    private Action defend(long now, int elixir, int[] hand, List<Vision.Unit> enemies,
                          List<Vision.Unit> own, Vision.Unit front) {
        int s = side(front.x);
        int count = 0;
        for (Vision.Unit u : enemies) if (side(u.x) == s && u.y > 600) count++;
        int helpers = 0;
        for (Vision.Unit u : own) {
            if (side(u.x) == s && u.y > 750 && Math.abs(u.y - front.y) < 550) helpers++;
        }
        boolean early = front.y < CROSSING_Y;
        boolean urgent = front.y > 1300;

        // Tek rakibe bir kart yeter; yetmediği görülürse ikinci kart gelir
        float budget = count >= 3 ? 7 : count == 2 ? 7 : 5;
        long since = now - spentTime[s];
        float already = since < 7000 ? spent[s] : Math.min(4, helpers * 2);
        if (already > 0 && already + 1 > budget && !(urgent && since > 3500)) return null;
        if (already > 0 && since < 2500 && !urgent) return null;

        float[] value = count >= 3 ? SWARM : SINGLE;
        int slot = -1;
        float best = 1.5f;
        for (int i = 0; i < 4; i++) {
            int c = hand[i];
            if (c < 0 || value[c] <= 0 || COST[c] > elixir) continue;
            if (early && c != KULUBE) continue;            // köprüyü geçmesini bekle
            float v = value[c] - 0.5f * COST[c];
            if (already > 0) v -= Math.max(0, already + COST[c] - budget);
            if (urgent && c == KULUBE) v -= 3;
            if (v > best) {
                best = v;
                slot = i;
            }
        }
        if (slot < 0) return null;

        float x = front.x;
        float feet = front.y + 90;
        float y;
        switch (hand[slot]) {
            case KULUBE:                          // ortaya çek, iki kule de vursun
                x = s == 0 ? 530 : 660;
                y = 1440;
                break;
            case BUZ:                             // arkada, rakibin ulaşamayacağı yerde
                x += s == 0 ? 120 : -120;
                y = feet + 320;
                break;
            case FICI:                            // ileri doğru yuvarlanır
                y = feet + 200;
                break;
            case RUH:
                y = feet + 180;
                break;
            default:                              // Ronin ve sürü: rakibin üstüne
                y = feet + 40;
        }
        return card(slot, x, y, "savunma");
    }

    private Action attack(long now, int elixir, int[] hand, List<Vision.Unit> enemies,
                          List<Vision.Unit> own, float leftHp, float rightHp) {
        boolean weak = enemyElixir <= 3;          // rakip cevap veremez
        int dev = find(hand, DEV);

        // 1) Süren Dev atağını destekle, ama savunmaya iksir bırak
        for (int s = 0; s < 2; s++) {
            if (now - pushTime[s] > 13000 || pushSpent[s] >= 9) continue;
            int slot = -1;
            float best = 0;
            for (int i = 0; i < 4; i++) {
                int c = hand[i];
                if (c < 0 || c == ATES || c == KULUBE || c == DEV) continue;
                if (elixir - COST[c] < (weak ? 0 : 2)) continue;
                float v = c == SURU || c == SURU_EVO ? 8 : c == BUZ ? 7 : c == RONIN ? 6 : c == FICI ? 5 : 3;
                v -= exposed(hand, i);
                if (v > best) {
                    best = v;
                    slot = i;
                }
            }
            if (slot >= 0) return card(slot, s == 0 ? LEFT_X : RIGHT_X, 1290, "destek");
        }

        // 2) Savunmadan sağ çıkanların önüne Dev'i koy (karşı atak)
        int[] alive = {0, 0};
        for (Vision.Unit u : own) if (u.y > 700 && u.y < 1200) alive[side(u.x)]++;
        int s = alive[0] >= alive[1] ? 0 : 1;
        if (alive[s] > 0 && dev >= 0 && elixir >= (weak ? 4 : 6)) {
            return card(dev, s == 0 ? LEFT_X : RIGHT_X, 1290, "karşı atak");
        }

        if (elixir < (weak ? 7 : 10)) return null;   // sabret, iksiri biriktir
        lane = chooseLane(enemies, leftHp, rightHp);
        float bridge = lane == 0 ? LEFT_X : RIGHT_X;
        float back = lane == 0 ? 420 : 770;

        // 3) Yeni atak
        if (dev >= 0) return card(dev, weak ? bridge : back, weak ? 1290 : 1780, "atak");
        int ronin = find(hand, RONIN);
        if (weak && ronin >= 0) return card(ronin, bridge, 1290, "atak");

        // 4) İksir taşmasın: işe yarayan kartla Dev'e doğru döngü yap
        int slot = -1;
        float best = -100;
        for (int i = 0; i < 4; i++) {
            int c = hand[i];
            if (c < 0 || c == ATES || c == SURU || c == SURU_EVO) continue;
            float v = c == KULUBE ? 8 : c == RUH ? 6 : c == BUZ ? 5 : c == FICI ? 4 : 2;
            v -= exposed(hand, i);
            if (v > best) {
                best = v;
                slot = i;
            }
        }
        if (slot < 0) return null;
        if (hand[slot] == KULUBE) return card(slot, lane == 0 ? 530 : 660, 1440, "döngü");
        return card(slot, hand[slot] == FICI ? bridge : back,
                hand[slot] == FICI ? 1290 : 1780, "döngü");
    }

    private int chooseLane(List<Vision.Unit> enemies, float leftHp, float rightHp) {
        if ((leftHp > 0) != (rightHp > 0)) return leftHp > 0 ? 0 : 1;
        if (Math.abs(leftHp - rightHp) > 0.05f) return leftHp < rightHp ? 0 : 1;
        int left = 0, right = 0;
        for (Vision.Unit u : enemies) {
            if (side(u.x) == 0) left++;
            else right++;
        }
        if (left != right) return left < right ? 0 : 1;   // rakibin boş bıraktığı taraf
        return lane;
    }

    /** Bu kart gidince elde savunma kalmıyorsa ceza. Sıradaki kart döngüden bilinir. */
    private float exposed(int[] hand, int slot) {
        for (int i = 0; i < 4; i++) if (i != slot && defender(hand[i])) return 0;
        int next = queue.size() >= 4 ? queue.get(queue.size() - 4) : -1;
        return defender(next) ? 1 : 4;
    }

    private static boolean defender(int c) {
        return c >= 0 && SINGLE[c] >= 6;
    }

    private void remember(long now, int elixir, int c, Action a) {
        lastPlay = now;
        pending = a;
        pendingCard = c;
        pendingElixir = elixir;
        int s = side(a.x);
        if (a.why.equals("savunma")) {
            if (now - spentTime[s] >= 7000) spent[s] = 0;
            spent[s] += COST[c];
            spentTime[s] = now;
        } else if (a.why.equals("destek")) {
            pushSpent[s] += COST[c];
        } else if (a.why.endsWith("atak")) {
            pushTime[s] = now;
            pushSpent[s] = COST[c];
        }
        if (c == BUZ) heroLane[0] = s;
        if (c == FICI) heroLane[1] = s;
    }

    /** Kart hâlâ eldeyse ve iksir düşmediyse hamle olmamıştır; hesabı geri al. */
    private void confirm(int elixir, int[] hand) {
        if (pending == null) return;
        Action a = pending;
        pending = null;
        if (hand[a.slot] == pendingCard && elixir >= pendingElixir) {
            int s = side(a.x);
            if (a.why.equals("savunma")) {
                spent[s] -= COST[pendingCard];
                if (spent[s] <= 0) spentTime[s] = -100000;
            } else if (a.why.equals("destek")) {
                pushSpent[s] -= COST[pendingCard];
            } else if (a.why.endsWith("atak")) {
                pushTime[s] = -100000;
            }
            return;
        }
        queue.add(pendingCard);
        if (queue.size() > 8) queue.remove(0);
    }

    private static Action card(int slot, float x, float y, String why) {
        Action a = new Action();
        a.slot = slot;
        a.x = Math.max(70, Math.min(1110, x));
        a.y = y;
        a.why = why;
        if (why.startsWith("ateş")) return a;
        a.y = Math.max(1255, Math.min(1800, y));
        // Kendi kulelerimizin üstüne kart konmaz
        if (a.y > 1480 && a.y < 1710) {
            if (a.x < 370) a.x = 420;
            else if (a.x > 820) a.x = 770;
        }
        if (a.y > 1610 && a.x > 440 && a.x < 750) a.y = 1600;
        return a;
    }

    private static int find(int[] hand, int c) {
        for (int i = 0; i < 4; i++) if (hand[i] == c) return i;
        return -1;
    }

    static int side(float x) {
        return x < MIDDLE ? 0 : 1;
    }
}
