package com.example.nullsbot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Her kartı ve atılabilecek kareleri simülatörde ileri oynatıp en kazançlı hamleyi seçer.
 * Android'e bağlı değildir.
 */
class Brain {
    static final int RONIN = 0, BUZ = 1, FICI = 2, ATES = 3, SURU = 4, DEV = 5,
            KULUBE = 6, RUH = 7, SURU_EVO = 8;
    static final int[] COST = {5, 3, 2, 4, 5, 4, 4, 1, 5};
    private static final String[] UNIT = {"ronin", "ice-wizard", "hero-barrel", null, "horde",
            "minion-giant", "goblin-hut", "electro-spirit", "horde-evo"};

    // Ekran (1189x2576) ile kare koordinatı arasındaki dönüşüm
    static final float X0 = 25, TILE_X = 63.2f, RIVER = 1135, TILE_Y = 50;
    static final float FEET = 90;          // rozet, birliğin ayağından bu kadar yukarıda
    private static final float LATENCY = 0.7f;   // dokunuşun oyuna ulaşması (kayıttan ölçüldü)
    private static final float HORIZON = 13;

    static class Action {
        int slot = -1;                     // -1 ise yetenek
        int ability = -1;
        float x, y;                        // ekran koordinatı
        float tx, ty;                      // kare koordinatı
        float gain;
        String why = "";
    }

    /** İzlenen rakip birlik. */
    static class Track {
        float x, y, hp = 1, speed;         // kare
        long first, last;
        boolean counted;
        final Map<String, Float> votes = new HashMap<>();

        String label() {
            String best = "none";
            float v = 0.6f;                // bundan zayıf kanıta güvenme
            for (Map.Entry<String, Float> e : votes.entrySet()) {
                if (e.getValue() > v) {
                    v = e.getValue();
                    best = e.getKey();
                }
            }
            return best;
        }

        boolean sure() {
            return !label().equals("none");
        }
    }

    /** Sahadaki kendi birliğimiz. */
    private static class Mine {
        Info info;
        float x, y, hp = 1;
        long born, seen;
    }

    final List<Track> tracks = new ArrayList<>();
    private final List<Mine> mine = new ArrayList<>();
    final Map<String, Integer> enemyDeck = new LinkedHashMap<>();   // kart -> son oynanış sırası
    private int enemyPlays = 0;
    private float enemyElixir = 6;
    private long started = -1, last = -1, lastPlay = -10000;
    private final long[] readySince = {-1, -1};
    private boolean fast;                  // çift iksir
    private Action pending;
    private int pendingCard, pendingElixir;
    String plan = "";

    void reset() {
        tracks.clear();
        mine.clear();
        enemyDeck.clear();
        enemyPlays = 0;
        enemyElixir = 6;
        started = last = -1;
        lastPlay = -10000;
        readySince[0] = readySince[1] = -1;
        pending = null;
        plan = "";
    }

    static float tileX(float x) { return (x - X0) / TILE_X; }

    static float tileY(float y) { return (RIVER - y) / TILE_Y; }

    int enemyElixir() { return Math.round(enemyElixir); }

    static int side(float screenX) { return screenX < 594 ? 0 : 1; }

    /** hand: 4 yuva (gri kartlar dahil), -1 boş. towers: bizim sol/sağ, rakip sol/sağ can oranı. */
    Action decide(long now, int elixir, int[] hand, int next, List<Vision.Unit> enemies,
                  List<Vision.Unit> own, float[] towers, boolean[] ability, boolean doubleElixir) {
        float dt = last < 0 ? 0 : (now - last) / 1000f;
        if (started < 0) started = now;
        last = now;
        fast = doubleElixir;
        enemyElixir = Math.min(10, enemyElixir + dt * (fast ? 0.714f : 0.357f));
        followEnemies(now, dt, enemies);
        if (now - lastPlay > 900) confirm(now, elixir, hand);
        followOwn(now, dt, own);

        Action a = useAbility(now, elixir, ability);
        if (a != null) return a;
        if (pending != null || now - lastPlay < 900) return null;

        boolean threat = false, push = false;
        for (Track t : tracks) if (!Info.of(t.label()).building || t.y < 0) threat = true;
        for (Mine m : mine) if (!m.info.building && m.y > -3) push = true;
        if (!threat && elixir < (push ? 6 : 8)) {
            plan = "iksir biriktir";
            return null;
        }
        a = search(elixir, hand, next, towers);
        if (a == null) return null;
        lastPlay = now;
        pending = a;
        pendingCard = hand[a.slot];
        pendingElixir = elixir;
        return a;
    }

    // ---------------------------------------------------------------- takip

    private void followEnemies(long now, float dt, List<Vision.Unit> seen) {
        List<Track> free = new ArrayList<>(tracks);
        for (Vision.Unit u : seen) {
            float x = tileX(u.x), y = tileY(u.y + FEET);
            Track t = null;
            float best = 2.6f;
            for (Track c : free) {
                float d = (float) Math.hypot(c.x - x, (c.y - c.speed * dt) - y);
                // Etiketi belli iki farklı birlik birbirine karışmasın
                if (u.label != null && u.score > 0.6f && c.sure() && !c.label().equals(u.label)) d += 1.2f;
                if (d < best) {
                    best = d;
                    t = c;
                }
            }
            if (t == null) {
                t = new Track();
                t.first = now;
                t.x = x;
                t.y = y;
                tracks.add(t);
            } else {
                free.remove(t);
                if (dt > 0) t.speed = 0.6f * t.speed + 0.4f * Math.max(-0.5f, Math.min(2.5f, (t.y - y) / dt));
            }
            t.x = x;
            t.y = y;
            t.hp = u.hp;
            t.last = now;
            if (u.label != null && !u.label.equals("none")) {
                Float v = t.votes.get(u.label);
                t.votes.put(u.label, (v == null ? 0 : v) + u.score);
            }
        }
        for (int i = tracks.size() - 1; i >= 0; i--) {
            Track t = tracks.get(i);
            long gone = now - t.last;
            if (gone > 1300 || (gone > 0 && now - t.first < 600)) {
                tracks.remove(i);
                continue;
            }
            if (gone > 0) t.y -= Math.max(0, t.speed) * dt;
            if (!t.counted && (t.sure() && now - t.first > 700 || now - t.first > 2500)) count(now, t);
        }
    }

    /** Yeni kart sayımı: rakibin destesini, sırasını ve iksirini tutar. */
    private void count(long now, Track t) {
        t.counted = true;
        String name = t.label();
        Info info = Info.of(name);
        if (name.equals("golemite") || name.equals("lava-pup") || name.equals("hog")
                || name.startsWith("elixir-golem-m") || name.startsWith("elixir-golem-s")) return;
        // Aynı karttan çıkan arkadaşları birlikte say
        for (Track o : tracks) {
            if (o == t) continue;
            boolean same = o.label().equals(name) || !o.sure();
            if (same && Math.abs(o.first - t.first) < 2500 && Math.hypot(o.x - t.x, o.y - t.y) < 4) {
                if (o.counted) return;
                o.counted = true;
            }
            String p = o.label();
            if (name.equals("skeleton") && (p.equals("tombstone") || p.equals("witch"))
                    || name.equals("bat") && p.equals("night-witch")
                    || name.equals("spear-goblin") && (p.equals("goblin-hut") || p.equals("goblin-giant"))
                    || name.equals("barbarian") && p.equals("barbarian-hut")) return;
        }
        enemyElixir = Math.max(0, enemyElixir - info.cost);
        if (!name.equals("none")) enemyDeck.put(name, ++enemyPlays);
        else enemyPlays++;
    }

    private void followOwn(long now, float dt, List<Vision.Unit> seen) {
        boolean[] used = new boolean[mine.size()];
        int known = mine.size();
        for (Mine m : mine) if (!m.info.building && now > m.born) m.y += m.info.speed * dt * 0.8f;
        for (Vision.Unit u : seen) {
            float x = tileX(u.x), y = tileY(u.y + FEET);
            int hit = -1;
            float best = 3.5f;
            for (int i = 0; i < known; i++) {
                Mine m = mine.get(i);
                if (used[i]) continue;
                float d = (float) Math.hypot(m.x - x, m.y - y);
                if (d < best) {
                    best = d;
                    hit = i;
                }
            }
            Mine m;
            if (hit >= 0) {
                used[hit] = true;
                m = mine.get(hit);
            } else {
                m = new Mine();
                m.info = Info.of("spear-goblin");
                m.born = now;
                mine.add(m);
            }
            m.x = x;
            m.y = y;
            m.hp = u.hp;
            m.seen = now;
        }
        for (int i = mine.size() - 1; i >= 0; i--) {
            Mine m = mine.get(i);
            // Canı tam olanın çubuğu görünmez; bir süre tahminle yürüt
            long patience = m.seen == 0 ? (m.info.building ? 25000 : 9000) : 1600;
            if (now - Math.max(m.seen, m.born) > patience || m.y > 12) mine.remove(i);
        }
    }

    /** Hamle ekrana yansıdı mı? Yansımadıysa hiç olmamış say. */
    private void confirm(long now, int elixir, int[] hand) {
        if (pending == null) return;
        Action a = pending;
        pending = null;
        if (hand[a.slot] == pendingCard && elixir >= pendingElixir) return;
        if (UNIT[pendingCard] == null) return;
        Info info = Info.of(UNIT[pendingCard]);
        for (int i = 0; i < info.count; i++) {
            Mine m = new Mine();
            m.info = info;
            m.x = a.tx + (info.count > 1 ? (i % 3 - 1) * 0.9f : 0);
            m.y = a.ty + (info.count > 1 ? (i / 3) * 0.9f : 0) + (pendingCard == FICI ? 4.5f : 0);
            m.born = lastPlay + 1700;
            mine.add(m);
        }
    }

    // ---------------------------------------------------------------- yetenek

    private Action useAbility(long now, int elixir, boolean[] ability) {
        for (int i = 0; i < 2; i++) {
            if (!ability[i]) {
                readySince[i] = -1;
                continue;
            }
            if (readySince[i] < 0) readySince[i] = now;
            long waited = now - readySince[i];
            if (elixir < 2 - i || waited < 700) continue;
            Mine hero = null;
            for (Mine m : mine) if (m.info.name.equals(i == 0 ? "ice-wizard" : "hero-barrel")) hero = m;
            float value = 0;
            for (Track t : tracks) {
                Info info = Info.of(t.label());
                if (hero == null) {
                    if (t.y < 6) value += info.value() * 0.5f;
                } else if (i == 0) {
                    // Kardan adam, yavaşlatılan rakibin yanında çıkıp çevresini dondurur
                    if (Math.hypot(t.x - hero.x, t.y - hero.y) < 6) value += info.value() * (t.y < 0 ? 1.3f : 0.8f);
                } else if (!info.air && Math.abs(t.x - hero.x) < 1.6f
                        && t.y > hero.y - 0.5f && t.y < hero.y + 3.3f) {
                    value += info.value();     // fıçı 3 kare ileri yuvarlanır, yalnız yere vurur
                }
            }
            boolean tower = i == 1 && hero != null && hero.y > 5.5f;
            if (value < (i == 0 ? 3 : 0.9f) && !tower && !(i == 1 && waited > 9000)) continue;
            readySince[i] = now;
            Action a = new Action();
            a.ability = i;
            a.why = i == 0 ? "dondur" : "tekrar yuvarla";
            return a;
        }
        return null;
    }

    // ---------------------------------------------------------------- arama

    private Sim field(float[] tw) {
        Sim s = Sim.create(tw[0], tw[1], tw[2], tw[3]);
        for (Track t : tracks) {
            Info info = Info.of(t.label());
            float wait = Math.max(0, 1 - (last - t.first) / 1000f);
            s.units.add(new Sim.Unit(info, false, t.x, t.y, info.hp * Math.max(0.05f, t.hp), wait));
        }
        for (Mine m : mine) {
            float wait = Math.max(0, (m.born - last) / 1000f);
            s.units.add(new Sim.Unit(m.info, true, m.x, m.y, m.info.hp * Math.max(0.05f, m.hp), wait));
        }
        return s;
    }

    /** Kartı simülasyona, dokunma ve iniş gecikmeleriyle birlikte koyar. */
    static void put(Sim s, int card, float x, float y, float wait) {
        if (card == ATES) {
            Sim.Spell f = new Sim.Spell();
            f.x = x;
            f.y = y;
            f.radius = 2.5f;
            f.damage = 6.9f;
            f.towerDamage = 2.07f;
            // Kral kulesinden hedefe uçuş
            f.time = s.time + wait + LATENCY + 0.7f + (float) Math.hypot(x - 9, y + 13) / 9.7f;
            s.spells.add(f);
            return;
        }
        if (card == FICI) {
            Sim.Spell f = new Sim.Spell();
            f.x = x;
            f.y = y;
            f.width = 2.6f;
            f.length = 4.5f;
            f.damage = 2.4f;
            f.time = s.time + wait + LATENCY + 0.9f;
            s.spells.add(f);
            Info b = Info.of(UNIT[FICI]);
            s.units.add(new Sim.Unit(b, true, x, y + 4.5f, b.hp, wait + LATENCY + 1.6f));
            return;
        }
        Info info = Info.of(UNIT[card]);
        for (int i = 0; i < info.count; i++) {
            float ox = info.count > 1 ? (i % 3 - 1) * 0.9f : 0, oy = info.count > 1 ? (i / 3) * 0.9f : 0;
            s.units.add(new Sim.Unit(info, true, x + ox, y + oy, info.hp, wait + LATENCY + 1));
        }
    }

    /** Simülasyon sonunun iksir cinsinden değeri. */
    private float value(Sim s, float[] tw) {
        float attack = enemyElixir < 3 ? 0.9f : enemyElixir < 6 ? 0.6f : 0.4f;   // rakip cevap verir
        float v = -0.55f * s.myTowerDamage - 8 * s.myTowersLost
                + attack * (0.45f * s.enemyTowerDamage + 7 * s.enemyTowersLost);
        for (Sim.Unit u : s.units) {
            if (u.tower) continue;
            float left = u.hp / Math.max(0.1f, u.info.hp);
            float worth = u.info.value() * (0.35f + 0.65f * left);
            if (u.mine) v += worth * (u.info.building ? 0.35f : 0.4f);
            else v -= worth * (u.y < 1 ? 1.25f : 0.9f);
        }
        return v;
    }

    private Action search(int elixir, int[] hand, int next, float[] tw) {
        Sim base = field(tw);
        Sim idle = base.copy();
        idle.run(HORIZON);
        float zero = value(idle, tw);
        boolean danger = idle.myTowerDamage > 1.5f;

        // İksirin fiyatı: doluyken ucuz, azken pahalı
        float price = elixir >= 10 ? 0.3f : elixir >= 9 ? 0.5f : elixir >= 7 ? 0.8f : 0.95f;
        if (fast) price *= 0.8f;

        Action best = null, later = null;
        for (int slot = 0; slot < 4; slot++) {
            int card = hand[slot];
            if (card < 0) continue;
            boolean twin = false;
            for (int k = 0; k < slot; k++) twin |= hand[k] == card;
            if (twin) continue;
            float wait = Math.max(0, COST[card] - elixir) * (fast ? 1.4f : 2.8f);
            if (wait > 6) continue;
            Action a = place(base, card, slot, wait, tw);
            if (a == null) continue;
            a.gain += -zero - COST[card] * price - keep(card, hand, next, slot);
            if (card == DEV && danger) a.gain -= 2;      // Dev savunma yapmaz, yalnız oyalar
            // Boş sahaya tek başına sürü: rakibin iksiri varsa tek büyüyle gider
            if ((card == SURU || card == SURU_EVO) && idle.myTowerDamage < 0.5f && enemyElixir >= 4) a.gain -= 2.5f;
            if (wait > 0) {
                a.gain -= 0.25f * wait;
                if (later == null || a.gain > later.gain) later = a;
            } else if (best == null || a.gain > best.gain) {
                best = a;
            }
        }
        float margin = danger ? 0.3f : 0.9f;
        // İksiri yetmeyen kart belirgin biçimde daha iyi cevapsa onu bekle
        if (later != null && later.gain > margin && (best == null || later.gain > best.gain + 0.8f)) {
            plan = "bekle: " + Cards.NAMES[hand[later.slot]];
            return null;
        }
        if (best == null || best.gain < margin) {
            plan = "bekle";
            return null;
        }
        best.why = danger ? "savun" : tracks.isEmpty() ? "atak" : "hamle";
        plan = best.why + " " + Cards.NAMES[hand[best.slot]];
        return best;
    }

    private Action place(Sim base, int card, int slot, float wait, float[] tw) {
        Action best = null;
        for (float[] p : spots(base, card, wait, tw)) best = attempt(base, card, slot, p[0], p[1], wait, tw, best);
        if (best == null) return null;
        // En iyi karenin çevresini daha ince tara
        float cx = best.tx, cy = best.ty;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0) continue;
                float x = cx + i, y = cy + j;
                if (card == ATES || allowed(x, y, tw)) best = attempt(base, card, slot, x, y, wait, tw, best);
            }
        }
        return best;
    }

    private Action attempt(Sim base, int card, int slot, float x, float y, float wait,
                           float[] tw, Action best) {
        Sim s = base.copy();
        put(s, card, x, y, wait);
        s.run(HORIZON);
        float v = value(s, tw);
        if (card == BUZ) {
            // Menzilli ve kırılgan: rakibin dibine değil arkaya
            for (Track t : tracks) if (Math.hypot(t.x - x, t.y - y) < 3.2f) v -= 0.8f;
        }
        if (best != null && v <= best.gain) return best;
        Action a = new Action();
        a.slot = slot;
        a.tx = x;
        a.ty = y;
        a.x = X0 + x * TILE_X;
        a.y = RIVER - y * TILE_Y;
        a.gain = v;
        return a;
    }

    private List<float[]> spots(Sim base, int card, float wait, float[] tw) {
        List<float[]> out = new ArrayList<>();
        if (card == ATES) {
            // Topun düşeceği andaki konumlara nişan al
            Sim s = base.copy();
            s.run(wait + 2.6f);
            List<Sim.Unit> foes = new ArrayList<>();
            for (Sim.Unit u : s.units) if (!u.mine && !u.king) foes.add(u);
            for (int i = 0; i < foes.size(); i++) {
                Sim.Unit a = foes.get(i);
                out.add(new float[]{a.x, a.y});
                for (int j = i + 1; j < foes.size() && out.size() < 24; j++) {
                    Sim.Unit b = foes.get(j);
                    if (Sim.dist(a, b) < 5.5f) out.add(new float[]{(a.x + b.x) / 2, (a.y + b.y) / 2});
                }
            }
            return out;
        }
        float[] xs = {1.5f, 3.5f, 6, 9, 12, 14.5f, 16.5f};
        float[] ys = {-1.6f, -3.6f, -6, -8.2f, -11.5f};
        for (float x : xs) for (float y : ys) if (allowed(x, y, tw)) out.add(new float[]{x, y});
        // Yıkılan rakip kulenin önünde açılan bölge
        for (int side = 0; side < 2; side++) {
            if (tw[2 + side] > 0) continue;
            float c = side == 0 ? 3.5f : 14.5f;
            out.add(new float[]{c, 1.8f});
            out.add(new float[]{c, 3.8f});
            out.add(new float[]{side == 0 ? 6.5f : 11.5f, 3.8f});
        }
        return out;
    }

    /** Bu kareye kart konabilir mi? */
    static boolean allowed(float x, float y, float[] tw) {
        if (x < 0.5f || x > 17.5f || y < -14) return false;
        if (y > -1.2f) {
            if (y < 1.5f || y > 4.3f) return false;                       // nehir ve rakip saha
            return x < 8.7f ? tw[2] <= 0 : x > 9.3f && tw[3] <= 0;
        }
        if (y < -8 && y > -11.2f) {                                      // prenses kuleleri
            if (Math.abs(x - 3.5f) < 2 || Math.abs(x - 14.5f) < 2) return false;
        }
        return !(y < -10.6f && Math.abs(x - 9) < 2.6f)                    // kral kulesi
                && !(y < -13 && (x < 6 || x > 12));
    }

    /** Rakibin destesine göre elde tutulması gereken kartı harcamanın bedeli. */
    private float keep(int card, int[] hand, int next, int slot) {
        boolean tank = false, swarm = false, flying = false;
        for (Map.Entry<String, Integer> e : enemyDeck.entrySet()) {
            Info i = Info.of(e.getKey());
            // Son 4 kartı içinde oynadıysa henüz eline dönmemiştir
            if (enemyPlays - e.getValue() < 4) continue;
            tank |= i.hp >= 28;
            swarm |= i.count >= 3 && i.cost >= 3;
            flying |= i.air;
        }
        float k = 0;
        boolean horde = card == SURU || card == SURU_EVO;
        if (horde) k += 0.6f + (tank ? 1 : 0);          // kırılgan: tek büyüyle gider
        if (card == ATES && swarm) k += 0.6f;
        if (card == BUZ && (swarm || flying)) k += 0.3f;
        // Oynayınca elde (ve sırada) savunmacı kalmıyorsa bekle
        boolean left = defender(next);
        for (int i = 0; i < 4; i++) if (i != slot) left |= defender(hand[i]);
        if (defender(card) && !left) k += 0.8f;
        return k;
    }

    private static boolean defender(int c) {
        return c == RONIN || c == BUZ || c == SURU || c == SURU_EVO || c == KULUBE;
    }
}
