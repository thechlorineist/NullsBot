package com.example.nullsbot;

import java.util.List;

/** Ne oynanacağına karar verir. Android'e bağlı değildir. */
class Brain {
    static final int SAMURAY = 0, BUYUCU = 1, BARBAR = 2, ATES = 3, MINYON = 4,
            EJDER = 5, KULUBE = 6, RUH = 7, MINYON_EVO = 8;

    //                                 Sam Büy Bar Ateş Min Ejd Kul Ruh Min+
    private static final int[] COST =   {5, 3, 2, 4, 5, 4, 4, 1, 5};
    private static final float[] SINGLE = {7, 6, 4, 0, 8, 6, 7, 3, 9};   // tek/iki güçlü rakip
    private static final float[] SWARM  = {4, 8, 7, 0, 2, 6, 4, 7, 3};   // kalabalık rakip
    private static final float[] OPEN   = {9, 4, 1, 0, 5, 8, 6, 0, 6};   // atağı başlat
    private static final float[] FOLLOW = {5, 8, 6, 0, 8, 7, 0, 5, 9};   // atağı destekle

    static final int LEFT_X = 246, RIGHT_X = 941, MIDDLE = 594;
    private static final int DANGER_Y = 760;      // rozet bunu geçince savun

    static class Action {
        int slot = -1;           // -1 ise yetenek
        int ability = -1;
        float x, y;
        String why = "";
    }

    private long lastPlay = -10000;
    private final long[] pushTime = {-100000, -100000};
    private final int[] spent = {0, 0};
    private final long[] spentTime = {-100000, -100000};
    private final int[] heroLane = {0, 0};
    private final long[] readySince = {-1, -1};
    private int dangerTicks = 0;
    private int lane = 0;

    /** Maç değişince eski bilgileri unut. */
    void reset() {
        lastPlay = -10000;
        for (int i = 0; i < 2; i++) {
            pushTime[i] = spentTime[i] = -100000;
            spent[i] = 0;
            readySince[i] = -1;
        }
        dangerTicks = 0;
    }

    Action decide(long now, int elixir, int[] hand, List<Vision.Unit> enemies,
                  float leftHp, float rightHp, boolean[] ability) {
        Action a = useAbility(now, elixir, enemies, ability);
        if (a != null) return a;
        if (now - lastPlay < 1200) return null;   // önceki kart ekrana yansısın

        Vision.Unit front = null;
        for (Vision.Unit u : enemies) {
            if (u.y >= DANGER_Y && (front == null || u.y > front.y)) front = u;
        }
        dangerTicks = front == null ? 0 : dangerTicks + 1;

        a = fireball(elixir, hand, enemies, leftHp, rightHp, front != null);
        if (a == null && front != null) {
            if (dangerTicks < 2) return null;     // tek karelik yanılgıya kanma
            a = defend(now, elixir, hand, enemies, front);
        } else if (a == null) {
            a = attack(now, elixir, hand, enemies, leftHp, rightHp);
        }
        if (a != null) remember(now, hand[a.slot], a);
        return a;
    }

    private Action useAbility(long now, int elixir, List<Vision.Unit> enemies, boolean[] ability) {
        // 0: buz büyücüsü (sol düğme, 2 iksir), 1: barbar fıçısı (sağ düğme, 1 iksir)
        for (int i = 0; i < 2; i++) {
            if (!ability[i]) {
                readySince[i] = -1;
                continue;
            }
            if (readySince[i] < 0) readySince[i] = now;
            if (elixir < 2 - i || now - readySince[i] < 1000) continue;
            boolean fight = false;
            for (Vision.Unit u : enemies) {
                if (side(u.x) == heroLane[i] && u.y > 540) fight = true;
            }
            boolean late = now - readySince[i] > 9000;   // kahraman ölmeden kullan
            if (!fight && !late) continue;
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
        // En kalabalık grubu bul
        int best = 0;
        float bx = 0, by = 0;
        for (Vision.Unit c : enemies) {
            int n = 0;
            float sx = 0, sy = 0;
            for (Vision.Unit u : enemies) {
                if (Math.hypot(u.x - c.x, u.y - c.y) < 170) {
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
        boolean nearTower = by > 480 && by < 800
                && (bx < MIDDLE ? leftHp > 0 && Math.abs(bx - LEFT_X) < 170
                : rightHp > 0 && Math.abs(bx - RIGHT_X) < 170);
        if (best >= 3 || (best == 2 && nearTower && elixir >= 6)) {
            return card(slot, bx, by + 130, "ateş: grup");
        }
        if (!danger) {
            if (leftHp > 0 && leftHp <= 0.12f) return card(slot, LEFT_X, 610, "ateş: kule bitir");
            if (rightHp > 0 && rightHp <= 0.12f) return card(slot, RIGHT_X, 610, "ateş: kule bitir");
        }
        return null;
    }

    private Action defend(long now, int elixir, int[] hand, List<Vision.Unit> enemies,
                          Vision.Unit front) {
        int s = side(front.x);
        int count = 0;
        for (Vision.Unit u : enemies) {
            if (side(u.x) == s && u.y > 600) count++;
        }
        // Rakibe göre gereğinden fazla iksir harcama
        int budget = Math.min(10, 3 + 2 * count);
        int already = now - spentTime[s] < 6000 ? spent[s] : 0;
        boolean urgent = front.y > 1330;
        if (already >= budget && !(urgent && elixir >= 7)) return null;

        float[] value = count >= 3 ? SWARM : SINGLE;
        int slot = -1;
        float best = 0;
        for (int i = 0; i < 4; i++) {
            int c = hand[i];
            if (c < 0 || c == ATES || COST[c] > elixir) continue;
            float v = value[c] - 0.4f * COST[c];
            if (urgent && c == KULUBE) v -= 2;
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
            case BUYUCU:                          // arkada, güvenli yerde dursun
                x += s == 0 ? 110 : -110;
                y = feet + 300;
                break;
            case EJDER:
                y = feet + 160;
                break;
            case BARBAR:                          // ileri yuvarlanır
            case RUH:
                y = feet + 170;
                break;
            default:                              // samuray, minyon: üstüne
                y = feet + 60;
        }
        return card(slot, x, y, "savunma");
    }

    private Action attack(long now, int elixir, int[] hand, List<Vision.Unit> enemies,
                          float leftHp, float rightHp) {
        boolean[] far = {false, false};
        for (Vision.Unit u : enemies) far[side(u.x)] = true;

        // Süren bir atak ya da savunmadan sağ çıkanlar varsa arkasından destekle
        for (int s = 0; s < 2; s++) {
            boolean push = now - pushTime[s] < 11000 || now - spentTime[s] < 7000;
            if (push && elixir >= 6) {
                int slot = pick(hand, FOLLOW, elixir);
                if (slot >= 0) {
                    lane = s;
                    return card(slot, s == 0 ? LEFT_X : RIGHT_X, 1290, "destek");
                }
            }
        }
        if (elixir < 9) return null;

        if (leftHp > 0 && rightHp > 0 && Math.abs(leftHp - rightHp) > 0.05f) {
            lane = leftHp < rightHp ? 0 : 1;      // zayıf kule
        } else if (leftHp > 0 != rightHp > 0) {
            lane = leftHp > 0 ? 0 : 1;            // ayakta kalan kule
        } else if (far[0] != far[1]) {
            lane = far[0] ? 0 : 1;                // rakibin hazırlandığı taraf
        } else {
            lane = 1 - lane;
        }
        int slot = pick(hand, OPEN, elixir);
        if (slot < 0) return null;
        int c = hand[slot];
        if (c == KULUBE) return card(slot, lane == 0 ? 530 : 660, 1440, "hazırlık");
        // Güçlü kart arkadan başlasın, gelene kadar iksir dolsun
        return card(slot, lane == 0 ? 420 : 770, 1780, "atak");
    }

    private void remember(long now, int c, Action a) {
        lastPlay = now;
        int s = side(a.x);
        if (c == ATES) return;
        if (now - spentTime[s] >= 6000) spent[s] = 0;
        if (a.why.equals("savunma")) {
            spent[s] += COST[c];
            spentTime[s] = now;
        } else if (c != KULUBE) {
            pushTime[s] = now;
        }
        if (c == BUYUCU || c == BARBAR) {
            int i = c == BUYUCU ? 0 : 1;
            heroLane[i] = s;
        }
    }

    private Action card(int slot, float x, float y, String why) {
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

    private static int pick(int[] hand, float[] value, int elixir) {
        int slot = -1;
        float best = 0;
        for (int i = 0; i < 4; i++) {
            int c = hand[i];
            if (c < 0 || COST[c] > elixir) continue;
            if (value[c] > best) {
                best = value[c];
                slot = i;
            }
        }
        return slot;
    }

    private static int find(int[] hand, int c) {
        for (int i = 0; i < 4; i++) if (hand[i] == c) return i;
        return -1;
    }

    static int side(float x) {
        return x < MIDDLE ? 0 : 1;
    }
}
