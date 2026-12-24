package com.example.nullsbot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hamleleri simülatörde dener: önce her kartı ve kareyi, sonra en iyi adaylara karşı
 * rakibin verebileceği en iyi cevapları oynatır. Android'e bağlı değildir.
 */
class Brain {
    static final int RONIN = 0, BUZ = 1, FICI = 2, ATES = 3, SURU = 4, DEV = 5,
            KULUBE = 6, RUH = 7, SURU_EVO = 8;
    static final int[] COST = {5, 3, 2, 4, 5, 4, 4, 1, 5};
    static final String[] UNIT = {"ronin", "ice-wizard", "hero-barrel", null, "horde",
            "minion-giant", "goblin-hut", "electro-spirit", "horde-evo"};

    // Ekran (1189x2576) ile kare koordinatı arasındaki dönüşüm
    static final float X0 = 25, TILE_X = 63.2f, RIVER = 1135, TILE_Y = 50;
    static final float FEET = 90;          // rozet, birliğin ayağından bu kadar yukarıda
    static final float LATENCY = 0.7f;     // dokunuşun oyuna ulaşması (kayıttan ölçüldü)

    // Ayarlanabilir ağırlıklar (sanal maçlarla seçildi)
    static float HORIZON = 14, PATIENCE = 1, REPLY = 0.65f, OWN_LEFT = 0.6f, ATTACK = 0.85f, MARGIN = 0.5f;

    /** Bir anda ekranda görülen her şey. */
    static class State {
        int elixir, next = -1;
        int[] hand = {-1, -1, -1, -1};
        List<Vision.Unit> enemies = new ArrayList<>(), own = new ArrayList<>();
        float[] towers = {1, 1, 1, 1};     // bizim sol/sağ, rakip sol/sağ
        boolean myKingAwake, enemyKingAwake;
        float myKing = 1, enemyKing = 1;
        boolean[] ability = {false, false};
        boolean doubleElixir;
    }

    static class Action {
        int slot = -1;                     // -1 ise yetenek
        int ability = -1;
        float x, y;                        // ekran koordinatı
        float tx, ty;                      // kare koordinatı
        float gain, wait;
        String why = "";
    }

    /** Birkaç kare boyunca izlenen birlik. */
    static class Track {
        float x, y, hp = 1, speed;
        long first, last;
        boolean counted;
        final Map<String, Float> votes = new HashMap<>();

        /** Tek karelik zayıf tahmine güvenmez; kanıt birikince ad verir. */
        String label() {
            String best = "none";
            float v = 0.75f, second = 0;
            for (Map.Entry<String, Float> e : votes.entrySet()) {
                if (e.getValue() > v) {
                    second = v;
                    v = e.getValue();
                    best = e.getKey();
                }
            }
            return best;
        }

        boolean sure() {
            return !label().equals("none");
        }

        void vote(Vision.Unit u) {
            if (u.label == null || u.label.equals("none") || u.score < 0.3f) return;
            Float v = votes.get(u.label);
            // Emin olunan kareler çok daha ağır basar
            votes.put(u.label, (v == null ? 0 : v) + u.score * u.score * 1.3f);
        }
    }

    final List<Track> tracks = new ArrayList<>();
    private final List<Track> mine = new ArrayList<>();
    private List<Sim.Unit> ghosts = new ArrayList<>();       // canı tam olduğu için görünmeyenler
    private final List<Float> ghostAge = new ArrayList<>();
    final Map<String, Integer> enemyDeck = new LinkedHashMap<>();   // kart -> son oynanış sırası
    int enemyPlays = 0;
    private float enemyElixir = 7;
    private long started = -1, last = -1, lastPlay = -10000, fullSince = -1;
    private final long[] readySince = {-1, -1};
    private final float[] lastTowers = {1, 1};
    private long lastSpell = -10000;
    private int spellPlay = -1;            // rakibin son büyüsünün oynanış sırası
    private boolean fast;
    private Action pending;
    private int pendingCard, pendingElixir;
    String plan = "";

    void reset() {
        tracks.clear();
        mine.clear();
        ghosts.clear();
        ghostAge.clear();
        enemyDeck.clear();
        enemyPlays = 0;
        spellPlay = -1;
        enemyElixir = 7;
        started = last = fullSince = -1;
        lastPlay = lastSpell = -10000;
        lastTowers[0] = lastTowers[1] = 1;
        readySince[0] = readySince[1] = -1;
        pending = null;
        plan = "";
    }

    /** Yalnız kayıt incelemesi için: önerilen hamle gerçekte yapılmadı. */
    void unplay() { pending = null; }

    static float tileX(float x) { return (x - X0) / TILE_X; }

    static float tileY(float y) { return (RIVER - y) / TILE_Y; }

    float rawEnemyElixir() { return enemyElixir; }

    int enemyElixir() { return Math.round(enemyElixir); }

    /** Ekrandaki yazı için: "3x minion, hog-rider" gibi gruplanmış liste. */
    String seen() {
        Map<String, Integer> n = new LinkedHashMap<>();
        for (Track t : tracks) if (t.sure()) n.merge(t.label(), 1, Integer::sum);
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, Integer> e : n.entrySet()) {
            if (s.length() > 0) s.append(", ");
            if (e.getValue() > 1) s.append(e.getValue()).append("x ");
            s.append(e.getKey());
        }
        return s.toString();
    }

    Action decide(long now, State s) {
        float dt = last < 0 ? 0 : Math.min(3, (now - last) / 1000f);
        if (started < 0) {
            started = now;
            enemyElixir = Math.max(5, s.elixir);     // iki taraf da aynı iksirle başlar
        }
        last = now;
        fast = s.doubleElixir;
        enemyElixir = Math.min(10, enemyElixir + dt * (fast ? 0.714f : 0.357f)
                * (enemyPlays < 3 ? 1 : UNSEEN));      // görünmeyen büyülere giden pay
        follow(tracks, s.enemies, now, dt, true);
        for (Track t : tracks) {
            if (!t.counted && (t.sure() && now - t.first > 700 || now - t.first > 2500)) count(t);
        }
        spellCheck(now, s.towers);
        if (now - lastPlay > 900) confirm(now, s);
        follow(mine, s.own, now, dt, false);
        moveGhosts(s, dt);
        fullSince = s.elixir < 10 ? -1 : fullSince < 0 ? now : fullSince;

        Sim base = field(s);
        Action a = useAbility(now, s, base);
        if (a != null) return a;
        if (pending != null || now - lastPlay < 900) return null;
        a = search(now, s, base);
        if (a == null) return null;
        lastPlay = now;
        pending = a;
        pendingCard = s.hand[a.slot];
        pendingElixir = s.elixir;
        return a;
    }

    // ---------------------------------------------------------------- takip

    private void follow(List<Track> list, List<Vision.Unit> seen, long now, float dt, boolean foe) {
        List<Track> free = new ArrayList<>(list);
        for (Vision.Unit u : seen) {
            float x = tileX(u.x), y = tileY(u.y + FEET);
            Track t = null;
            float best = 2.6f;
            for (Track c : free) {
                float d = (float) Math.hypot(c.x - x, (c.y - c.speed * dt) - y);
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
                list.add(t);
            } else {
                free.remove(t);
                if (dt > 0) t.speed = 0.6f * t.speed + 0.4f * Math.max(-2.5f, Math.min(2.5f, (t.y - y) / dt));
            }
            t.x = x;
            t.y = y;
            t.hp = u.hp;
            t.last = now;
            t.vote(u);
        }
        for (int i = list.size() - 1; i >= 0; i--) {
            Track t = list.get(i);
            long gone = now - t.last;
            // Tek karelik görüntüler (parlama vb.) hemen, gerçek birlikler 1,3 sn sonra silinir
            if (gone > 1300 || gone > 0 && t.last - t.first < 300) {
                list.remove(i);
                // Ruh gibi hemen kaybolan kartlar da iksir harcatmıştır
                if (foe && !t.counted && t.votes.size() > 0 && t.last > t.first) {
                    list.add(t);
                    count(t);
                    list.remove(t);
                }
            }
            else if (gone > 0) t.y -= t.speed * dt;
        }
    }

    /** Yeni kart sayımı: birlikte çıkan birlikler tek karttır; rakibin destesi ve iksiri tutulur. */
    private void count(Track t) {
        t.counted = true;
        String name = t.label();
        Info info = Info.of(name);
        if (name.equals("golemite") || name.equals("lava-pup") || name.equals("hog")
                || name.startsWith("elixir-golem-m") || name.startsWith("elixir-golem-s")) return;
        boolean child = false;
        for (Track o : tracks) {
            if (o == t) continue;
            // Adı aynıysa ve kart zaten kalabalıksa aynı atılıştır; adsızlar yalnız çok yakınsa sayılır
            boolean same = o.label().equals(name) && (info.count > 1 || info.spawnUnit != null)
                    || !o.sure() && info.count > 1
                    || name.startsWith("rascal") && o.label().startsWith("rascal");
            if (same && Math.abs(o.first - t.first) < 2500 && Math.hypot(o.x - t.x, o.y - t.y) < 5) {
                if (o.counted) return;
                o.counted = true;
            }
            Info p = Info.of(o.label());
            child |= name.equals(p.spawnUnit) || name.equals(p.deathUnit);
        }
        // Matkaptan çıkan goblin, cadının iskeleti gibi birlikler kart değildir
        for (String k : enemyDeck.keySet()) {
            Info p = Info.of(k);
            if (enemyPlays - enemyDeck.get(k) < 2 && (name.equals(p.spawnUnit) || name.equals(p.deathUnit))) child = true;
        }
        if (child) return;
        if (name.startsWith("rascal")) name = "rascal-boy";
        // Bir kart, araya başka kartlar girmeden yeniden oynanamaz: aynı birlik ikinci kez görülmüştür
        Integer before = enemyDeck.get(name);
        if (before != null && enemyPlays - before < 3) return;
        float cost = name.startsWith("rascal") ? 5 : info.cost;
        enemyElixir = Math.max(0, enemyElixir - cost);
        enemyPlays++;
        // Deste 8 karttır; dolduktan sonra çıkan yeni ad yanlış okumadır
        if (!name.equals("none") && (before != null || enemyDeck.size() < 8)) enemyDeck.put(name, enemyPlays);
    }

    /** Yakınında düşman yokken kulemizin canı birden düştüyse rakip büyü atmıştır. */
    private void spellCheck(long now, float[] tw) {
        for (int i = 0; i < 2; i++) {
            float lost = lastTowers[i] - tw[i];
            lastTowers[i] = tw[i];
            if (lost < 0.025f || lost > 0.3f || now - lastSpell < 3000) continue;
            boolean near = false;
            float tx = i == 0 ? 3.5f : 14.5f;
            for (Track t : tracks) near |= Math.hypot(t.x - tx, t.y + 9.5f) < Math.max(4, Info.of(t.label()).range + 3);
            if (near) continue;
            lastSpell = now;
            spellPlay = enemyPlays + 1;
            enemyElixir = Math.max(0, enemyElixir - (lost > 0.05f ? 4 : 3));
            enemyPlays++;
        }
    }

    /** Hamle ekrana yansıdı mı? Yansımadıysa hiç olmamış say. */
    private void confirm(long now, State s) {
        if (pending == null) return;
        Action a = pending;
        pending = null;
        if (s.hand[a.slot] == pendingCard && s.elixir >= pendingElixir) return;
        if (UNIT[pendingCard] == null) return;
        Sim t = new Sim();
        put(t, pendingCard, a.tx, a.ty, 0);
        for (Sim.Unit u : t.units) {
            u.wait = Math.max(0, u.wait - (now - lastPlay) / 1000f);
            ghosts.add(u);
            ghostAge.add(0f);
        }
    }

    /** Canı tam olan birliklerimizin rozeti görünmez; yerlerini simülasyonla tahmin et. */
    private void moveGhosts(State s, float dt) {
        if (ghosts.isEmpty()) return;
        if (dt > 0) {
            Sim f = field(s);
            f.run(Math.round(dt / Sim.DT) * Sim.DT);
        }
        boolean[] used = new boolean[mine.size()];
        List<Sim.Unit> keep = new ArrayList<>();
        List<Float> ages = new ArrayList<>();
        for (int i = 0; i < ghosts.size(); i++) {
            Sim.Unit g = ghosts.get(i);
            float age = ghostAge.get(i) + dt;
            boolean shown = false;
            for (int k = 0; k < mine.size() && !shown; k++) {
                Track m = mine.get(k);
                if (used[k] || Math.hypot(m.x - g.x, m.y - g.y) > 3.5f) continue;
                if (m.sure() && !matches(m.label(), g.info.name)) continue;
                used[k] = shown = true;
                if (!m.sure()) m.votes.put(g.info.name, 1f);
            }
            // Vurulmuş ama hâlâ görünmüyorsa ölmüştür
            float limit = g.info.building ? 28 : g.info.name.equals("minion-giant") ? 14 : 9;
            if (shown || age > limit || g.hp < g.info.hp * 0.6f || g.y > 11) continue;
            keep.add(g);
            ages.add(age);
        }
        ghosts = keep;
        ghostAge.clear();
        ghostAge.addAll(ages);
    }

    private static boolean matches(String seen, String expected) {
        return seen.equals(expected) || seen.equals("minion") && expected.startsWith("horde")
                || seen.equals("barbarian") && expected.equals("hero-barrel");
    }

    // ---------------------------------------------------------------- simülasyon

    private Sim field(State st) {
        Sim s = Sim.create(st.towers, st.myKing, st.enemyKing, st.myKingAwake, st.enemyKingAwake);
        for (Track t : tracks) {
            // Bir karelik görüntüye henüz inanma (ama kaybolmasın diye izle)
            if (t.first == t.last && last - t.first < 400) continue;
            Info info = Info.of(t.label());
            Sim.Unit u = new Sim.Unit(info, false, t.x, t.y, info.hp * Math.max(0.05f, t.hp),
                    Math.max(0, 1 - (last - t.first) / 1000f));
            s.units.add(u);
        }
        for (Track m : mine) {
            String n = m.label();
            Info info = Info.of(n.equals("none") ? "spear-goblin" : n.equals("minion") ? "horde" : n);
            s.units.add(new Sim.Unit(info, true, m.x, m.y, info.hp * Math.max(0.05f, m.hp), 0));
        }
        s.units.addAll(ghosts);
        return s;
    }

    /** Kartı simülasyona, dokunma ve iniş gecikmeleriyle birlikte koyar. */
    static void put(Sim s, int card, float x, float y, float wait) {
        if (card == ATES) {
            // Kral kulesinden hedefe uçuş süresi kayıttan ölçüldü
            s.spells.add(fireball(true, x, y, s.time + wait + LATENCY + 0.7f
                    + (float) Math.hypot(x - 9, y + 13) / 9.7f));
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
        place(s, Info.of(UNIT[card]), true, x, y, wait + LATENCY + 1);
    }

    static void place(Sim s, Info info, boolean own, float x, float y, float wait) {
        for (int i = 0; i < info.count; i++) {
            float ox = info.count > 1 ? (i % 3 - 1) * 0.9f : 0, oy = info.count > 1 ? (i / 3) * 0.9f : 0;
            s.units.add(new Sim.Unit(info, own, x + ox, own ? y + oy : y - oy, info.hp, wait));
        }
    }

    static Sim.Spell fireball(boolean own, float x, float y, float time) {
        Sim.Spell f = new Sim.Spell();
        f.mine = own;
        f.x = x;
        f.y = y;
        f.radius = 2.5f;
        f.damage = 6.9f;
        f.towerDamage = 2.07f;
        f.time = time;
        return f;
    }

    /** Bir tarafın kule kaybının iksir karşılığı. */
    private static float loss(float before, float after) {
        if (before <= 0) return 0;
        float v = 9 * (before - after) + 3 * (before - after) * (1 - after);   // düşük canda her vuruş daha değerli
        return after <= 0 ? v + 8 : v;
    }

    private float value(Sim s, State st) {
        float[] t = s.towers();
        float v = -loss(st.towers[0], t[0]) - loss(st.towers[1], t[1]) - 14 * (1 - t[4]) - (t[4] <= 0 ? 60 : 0)
                + ATTACK * (loss(st.towers[2], t[2]) + loss(st.towers[3], t[3]) + 14 * (1 - t[5]) + (t[5] <= 0 ? 60 : 0));
        for (int i = 0; i < s.units.size(); i++) {
            Sim.Unit u = s.units.get(i);
            if (u.tower) continue;
            float worth = u.info.value() * (0.35f + 0.65f * Math.min(1, u.hp / Math.max(0.1f, u.info.hp)));
            if (u.mine) v += OWN_LEFT * worth * (u.info.building ? 0.6f : 1);
            else v -= worth * (u.y < 1 ? 1.1f : 0.8f);
        }
        return v;
    }

    /**
     * Bu kartı oynamanın iksir bedeli. Dolu barın üstündeki iksir ucuzdur (zaten taşacaktı),
     * son kalan iksirler pahalıdır (cevapsız kalmak tehlikelidir).
     */
    private float spend(int elixir, int cost) {
        float sum = 0;
        for (int i = 0; i < cost; i++) {
            int at = elixir - i;
            float p = at >= 10 ? P10 : at >= 9 ? P9 : at >= 8 ? P8 : at >= 5 ? P5 : at >= 3 ? P3 : P1;
            sum += p;
        }
        return fast ? sum * FAST : sum;
    }

    static float P10 = 0.35f, P9 = 0.6f, P8 = 0.75f, P5 = 0.9f, P3 = 1f, P1 = 1.15f, FAST = 0.88f, GAP = 1, GAPAT = 1.5f, SPELL = 0.5f, UNSEEN = 0.88f;

    // ---------------------------------------------------------------- arama

    private Action search(long now, State st, Sim base) {
        Sim idle = base.copy();
        idle.run(HORIZON);
        float[] after = idle.towers();
        float hurt = Math.max(st.towers[0] - after[0], st.towers[1] - after[1]) + (1 - after[4]);
        // Canı azalmış kulenin yıkılması, kayıp küçük görünse de tehlikedir
        boolean danger = hurt > 0.05f || st.towers[0] > 0 && after[0] <= 0 || st.towers[1] > 0 && after[1] <= 0;
        boolean foes = false, push = false;
        for (Sim.Unit u : base.units) {
            if (u.tower || u.info.building && u.mine) continue;
            if (u.mine) push |= u.y > -5;
            else foes = true;
        }
        if (enemyPlays == 0 && !foes && tracks.isEmpty()) return opening(now, st);
        if (!foes && !push && st.elixir < 9) {
            plan = "iksir biriktir";
            return null;
        }
        if (!danger && !push && st.elixir < 6) {
            plan = "iksir biriktir";
            return null;
        }

        // 1. tur: her kart için en iyi kareler
        List<Action> top = new ArrayList<>();
        for (int slot = 0; slot < 4; slot++) {
            int card = st.hand[slot];
            if (card < 0) continue;
            boolean twin = false;
            for (int k = 0; k < slot; k++) twin |= st.hand[k] == card;
            if (twin) continue;
            float wait = Math.max(0, COST[card] - st.elixir) * (fast ? 1.4f : 2.8f);
            if (wait > 6) continue;
            place(base, card, slot, wait, st, top);
        }
        if (top.isEmpty()) return null;
        top.sort((a, b) -> Float.compare(b.gain - spend(Math.max(st.elixir, COST[st.hand[b.slot]]), COST[st.hand[b.slot]]),
                a.gain - spend(Math.max(st.elixir, COST[st.hand[a.slot]]), COST[st.hand[a.slot]])));

        // 2. tur: rakibin elindeki kartlarla vereceği en iyi cevaba karşı dene
        List<Info> replies = replies();
        float zero = answered(base, null, -1, null, -1, replies, st, idle);
        Action best = null, later = null;
        int tried = 0;
        for (Action a : top) {
            if (tried++ >= 7) break;
            int card = st.hand[a.slot];
            float v = answered(base, a, card, null, -1, replies, st, null) - zero
                    - spend(Math.max(st.elixir, COST[card]), COST[card]) - habits(card, a, st, base, danger);
            // Rakipten çok geride kalacak kadar harcama
            float gap = enemyElixir - (st.elixir - COST[card]) - GAPAT;
            if (gap > 0) v -= GAP * gap;
            a.gain = v;
            if (a.wait > 0) {
                a.gain -= 0.2f * a.wait;
                if (later == null || a.gain > later.gain) later = a;
            } else if (best == null || a.gain > best.gain) {
                best = a;
            }
        }
        if (best != null && PAIR > 0) best = combine(base, top, best, replies, st, zero, danger);
        float margin = danger ? 0.25f : st.elixir >= 10 ? 0.1f : MARGIN * PATIENCE;
        if (later != null && later.gain > margin && (best == null || later.gain > best.gain + 0.7f)) {
            plan = "bekle: " + Cards.NAMES[st.hand[later.slot]];
            return null;
        }
        if (best == null || best.gain < margin) {
            plan = danger ? "bekle (rakibi izle)" : "iksir biriktir";
            return null;
        }
        // Biraz beklemek daha iyiyse (rakip kulemizin menziline girsin gibi) sabret
        if (DELAY > 0 && st.elixir < 10) {
            int card = st.hand[best.slot];
            Action b = action(best.slot, best.tx, best.ty);
            b.wait = 1.5f;
            float now0 = answered(base, best, card, null, -1, replies, st, null);
            if (answered(base, b, card, null, -1, replies, st, null) > now0 + DELAY) {
                plan = "zamanını bekle: " + Cards.NAMES[card];
                return null;
            }
        }
        best.why = danger ? "savun" : foes ? "cevap" : "atak";
        plan = best.why + " " + Cards.NAMES[st.hand[best.slot]];
        return best;
    }

    /**
     * İkili hamle: en iyi birkaç kartın arkasından ikinci bir kart gelirse ne olur?
     * İkili daha iyiyse ilk kart oynanır; ikincisi sonraki turda yeniden hesaplanır.
     */
    private Action combine(Sim base, List<Action> top, Action best, List<Info> replies, State st, float zero, boolean danger) {
        Action win = best;
        float high = best.gain;
        int tried = 0;
        for (Action a : top) {
            if (a.wait > 0 || tried++ >= 4) continue;
            int first = st.hand[a.slot];
            Action[] seconds = new Action[4];
            for (Action b : top) if (b.slot != a.slot && seconds[b.slot] == null) seconds[b.slot] = b;
            for (Action b : seconds) {
                if (b == null) continue;
                int second = st.hand[b.slot], sum = COST[first] + COST[second];
                if (sum > st.elixir + 1 || first == ATES) continue;
                float cost = spend(Math.max(st.elixir, sum), sum) + habits(first, a, st, base, danger);
                float gap = enemyElixir - (st.elixir - sum) - GAPAT;
                if (gap > 0) cost += GAP * gap;
                for (int k = 0; k < 2; k++) {
                    // Ya kendi en iyi yerine ya da ilk kartın hemen arkasına
                    float x = k == 0 ? b.tx : a.tx, y = k == 0 ? b.ty : a.ty - 2.5f;
                    if (k == 1 && (second == ATES || second == KULUBE || !allowed(x, y, st.towers))) continue;
                    Action c = action(b.slot, x, y);
                    c.wait = 1.2f;
                    float v = answered(base, a, first, c, second, replies, st, null) - zero - cost;
                    if (v > high + PAIR) {
                        high = v;
                        win = a;
                    }
                }
            }
        }
        if (win != best || high > best.gain) win.gain = high;
        return win;
    }

    static float PAIR = 0.3f, DELAY = 0.6f;

    /**
     * Açılış: rakip kart göstermeden pahalı kart ya da kazanma kartı oynanmaz.
     * İksir dolunca kısa süre rakibin başlaması beklenir, sonra arkaya ucuz kart konur.
     */
    private Action opening(long now, State st) {
        plan = "açılış: rakibi bekle";
        if (fullSince < 0 || now - fullSince < 2500 || !mine.isEmpty() || !ghosts.isEmpty()) {
            // İlk ucuz karttan sonra iksir yine dolarsa beklemeyi sürdürme
            if (fullSince < 0 || now - fullSince < 6000) return null;
        }
        int[] order = {BUZ, RUH, KULUBE, DEV, FICI};
        for (int card : order) {
            for (int slot = 0; slot < 4; slot++) {
                if (st.hand[slot] != card) continue;
                float x = card == KULUBE ? 9 : card == FICI ? 3.5f : 7.5f;
                float y = card == KULUBE ? -5 : card == FICI ? -2 : card == DEV ? -12.5f : -15.3f;
                if (card == DEV) x = 5.5f;
                Action a = action(slot, x, y);
                a.why = "açılış";
                plan = "açılış " + Cards.NAMES[card];
                return a;
            }
        }
        return null;
    }

    /** Rehberlerdeki alışkanlıklar: simülatörün göremediği uzun vadeli bedeller. */
    private float habits(int card, Action a, State st, Sim base, boolean danger) {
        boolean tank = false, swarm = false, front = false;
        for (Map.Entry<String, Integer> e : enemyDeck.entrySet()) {
            if (enemyPlays - e.getValue() < 4) continue;      // henüz eline dönmedi
            Info i = Info.of(e.getKey());
            tank |= i.hp >= 28;
            swarm |= i.count >= 3 && i.cost >= 3;
        }
        for (Sim.Unit u : base.units) if (u.mine && !u.tower && !u.info.building && u.y > a.ty - 1) front = true;
        float k = 0;
        if (card == RONIN && !danger && !front) k += 1.2f;                // Ronin atağa önden gitmez
        if ((card == SURU || card == SURU_EVO) && !danger) {
            k += (front ? 0.2f : 1.2f) + (tank ? 0.6f : 0);               // sürü ikinci dalgadır
        }
        // Rakibin büyüsü elinden yeni çıktıysa sürü güvenle oynanır, elindeyse risklidir
        if ((card == SURU || card == SURU_EVO) && spellPlay >= 0) k += enemyPlays - spellPlay < 4 ? -SPELL : SPELL;
        if (card == ATES && swarm && !danger) k += 0.4f;
        if (card == DEV && danger) k += 1.5f;                             // Dev savunmaz, yalnız oyalar
        if (card == BUZ) {
            for (Track t : tracks) if (Math.hypot(t.x - a.tx, t.y - a.ty) < 3) k += 0.6f;
        }
        // Oynayınca elde ve sırada savunmacı kalmıyorsa sakla
        boolean left = defender(st.next);
        for (int i = 0; i < 4; i++) if (i != a.slot) left |= defender(st.hand[i]);
        if (defender(card) && !left && !danger) k += 0.9f;
        return k;
    }

    private static boolean defender(int c) {
        return c == RONIN || c == BUZ || c == SURU || c == SURU_EVO || c == KULUBE;
    }

    /** Rakibin şu an elinde olabilecek ve iksiri yetecek kartlar. */
    private List<Info> replies() {
        List<Info> out = new ArrayList<>();
        float can = enemyElixir + 0.8f;
        for (Map.Entry<String, Integer> e : enemyDeck.entrySet()) {
            Info i = Info.of(e.getKey());
            if (enemyPlays - e.getValue() >= 4 && i.cost <= can) out.add(i);
        }
        if (enemyDeck.size() < 6) {
            // Desteyi henüz bilmiyorsak sık görülen türde cevaplar varsay
            for (String n : new String[]{"musketeer", "knight", "minion", "cannon"}) {
                Info i = Info.of(n);
                if (out.size() < 5 && i.cost <= can) out.add(i);
            }
        }
        while (out.size() > 6) out.remove(0);
        return out;
    }

    /** Hamlenin, rakibin en iyi cevabı da düşünülerek değeri. */
    private float answered(Sim base, Action a, int card, Action b, int card2, List<Info> replies, State st, Sim done) {
        Sim start = base.copy();
        float wait = a == null ? 0 : a.wait;
        if (a != null) put(start, card, a.tx, a.ty, wait);
        if (b != null) put(start, card2, b.tx, b.ty, b.wait);
        Sim free = done;
        if (free == null) {
            free = start.copy();
            free.run(HORIZON);
        }
        float open = value(free, st), worst = open;

        // Cevabın hedefi: hamlemiz indiği sırada en öndeki birliğimiz
        Sim seen = start.copy();
        float when = wait + LATENCY + 1.6f;
        seen.run(when);
        Sim.Unit lead = null;
        for (Sim.Unit u : seen.units) {
            if (u.mine && !u.tower && !u.info.building && (lead == null || u.y > lead.y)) lead = u;
        }
        for (Info r : replies) {
            float x, y;
            if (r.building) {
                x = lead != null && lead.x < 9 ? 7.5f : 10.5f;
                y = 4.5f;
            } else if (lead != null && lead.y > -4) {
                x = lead.x;
                y = Math.max(1.6f, Math.min(12, lead.y + (r.range > 3 ? 5 : 1.5f)));
            } else {
                x = st.towers[0] > 0 && st.towers[0] < st.towers[1] ? 3.5f : 14.5f;   // zayıf kulemize atak
                y = 1.8f;
            }
            if (lead != null && lead.y > -4 && lead.info.air && !r.hitsAir && !r.building) continue;
            Sim s = seen.copy();
            place(s, r, false, x, y, 1);
            s.run(HORIZON - when);
            worst = Math.min(worst, value(s, st) + r.cost * 0.85f);
        }
        // Rakibin ateş topu vb. büyüsü olabilir: kalabalık birliğimiz varsa riski say
        if (enemyElixir >= 3.5f && lead != null) {
            float bx = 0, by = 0;
            int n = 0;
            for (Sim.Unit u : seen.units) {
                if (u.mine && !u.tower && !u.info.building && Sim.dist(u, lead) < 2.6f) {
                    n++;
                    bx += u.x;
                    by += u.y;
                }
            }
            if (n >= 3) {
                Sim s = seen.copy();
                s.spells.add(fireball(false, bx / n, by / n, s.time + 1.2f));
                s.run(HORIZON - when);
                float v = value(s, st) + 3.4f;
                worst = Math.min(worst, 0.5f * v + 0.5f * open);
            }
        }
        return REPLY * worst + (1 - REPLY) * open;
    }

    private void place(Sim base, int card, int slot, float wait, State st, List<Action> top) {
        Action best = null, other = null;
        List<Action> all = new ArrayList<>();
        for (float[] p : spots(base, card, wait, st.towers)) all.add(attempt(base, card, slot, p[0], p[1], wait, st));
        for (Action a : all) if (best == null || a.gain > best.gain) best = a;
        if (best == null) return;
        // Çevresini daha ince tara
        float cx = best.tx, cy = best.ty;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0 || card != ATES && !allowed(cx + i, cy + j, st.towers)) continue;
                Action a = attempt(base, card, slot, cx + i, cy + j, wait, st);
                if (a.gain > best.gain) best = a;
            }
        }
        for (Action a : all) {
            if (Math.hypot(a.tx - best.tx, a.ty - best.ty) > 4 && (other == null || a.gain > other.gain)) other = a;
        }
        top.add(best);
        if (other != null) top.add(other);
    }

    private static Action action(int slot, float x, float y) {
        Action a = new Action();
        a.slot = slot;
        a.tx = x;
        a.ty = y;
        a.x = X0 + x * TILE_X;
        a.y = RIVER - y * TILE_Y;
        return a;
    }

    private Action attempt(Sim base, int card, int slot, float x, float y, float wait, State st) {
        Sim s = base.copy();
        put(s, card, x, y, wait);
        s.run(HORIZON);
        Action a = action(slot, x, y);
        a.wait = wait;
        a.gain = value(s, st);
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
        float[] xs = card == KULUBE ? new float[]{5, 7, 9, 11, 13} : new float[]{1.5f, 3.5f, 6, 9, 12, 14.5f, 16.5f};
        float[] ys = card == KULUBE ? new float[]{-3, -5, -7} : new float[]{-1.6f, -3.6f, -6, -8.2f, -12};
        for (float x : xs) for (float y : ys) if (allowed(x, y, tw)) out.add(new float[]{x, y});
        if (card != KULUBE) out.add(new float[]{x(tw), -15.3f});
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

    /** Kral arkasına konurken zayıf rakip kulesinin tarafı seçilir. */
    private static float x(float[] tw) {
        return tw[2] > 0 && (tw[3] <= 0 || tw[2] <= tw[3]) ? 7.5f : 10.5f;
    }

    /** Bu kareye kart konabilir mi? */
    static boolean allowed(float x, float y, float[] tw) {
        if (x < 0.5f || x > 17.5f || y < -15.6f) return false;
        if (y > -1.2f) {
            if (y < 1.5f || y > 4.3f) return false;                       // nehir ve rakip saha
            return x < 8.7f ? tw[2] <= 0 : x > 9.3f && tw[3] <= 0;
        }
        if (y < -8 && y > -11.2f) {                                      // prenses kuleleri
            if (Math.abs(x - 3.5f) < 2 || Math.abs(x - 14.5f) < 2) return false;
        }
        if (y < -10.6f && y > -15 && Math.abs(x - 9) < 2.6f) return false; // kral kulesi
        return y >= -14.6f || x > 6.4f && x < 11.6f;                     // en arka sıra yalnız ortada
    }

    // ---------------------------------------------------------------- yetenek

    private Action useAbility(long now, State st, Sim base) {
        for (int i = 0; i < 2; i++) {
            if (!st.ability[i]) {
                readySince[i] = -1;
                continue;
            }
            if (readySince[i] < 0) readySince[i] = now;
            if (st.elixir < 2 - i || now - readySince[i] < 600) continue;
            Sim.Unit hero = null;
            Sim s = base.copy();
            for (Sim.Unit u : s.units) {
                if (u.mine && u.wait <= 0 && u.info.name.equals(i == 0 ? "ice-wizard" : "hero-barrel")) hero = u;
            }
            if (hero == null) continue;
            Sim.Spell f = new Sim.Spell();
            if (i == 0) {
                // Kardan adam, yavaşlatılmış (yani menzildeki) en yakın rakibin yanında çıkar
                Sim.Unit near = null;
                for (Sim.Unit u : s.units) {
                    if (!u.mine && !u.tower && (near == null || Sim.dist(u, hero) < Sim.dist(near, hero))) near = u;
                }
                if (near == null || Sim.dist(near, hero) > 6) continue;
                f.x = near.x;
                f.y = near.y;
                f.radius = 2.5f;
                f.damage = 0.9f;
                f.towerDamage = 0.4f;
                f.freeze = 4.5f;
                f.time = s.time + LATENCY + 0.3f;
            } else {
                f.x = hero.x;
                f.y = hero.y;
                f.width = 2.6f;
                f.length = 3;
                f.damage = 2.4f;
                f.towerDamage = 1.16f;
                f.time = s.time + LATENCY + 0.5f;
            }
            Sim idle = base.copy();
            idle.run(HORIZON);
            s.spells.add(f);
            if (i == 1) {
                s.run(LATENCY + 0.5f);
                hero.y += 3;                                              // yuvarlanır ve iyileşir
                hero.hp = Math.min(hero.info.hp, hero.hp + (hero.info.hp - hero.hp) / 2);
                s.run(HORIZON - LATENCY - 0.5f);
            } else {
                s.run(HORIZON);
            }
            float gain = value(s, st) - value(idle, st) - spend(st.elixir, 2 - i);
            if (gain < (i == 0 ? 0.6f : 0.3f)) continue;
            readySince[i] = now;
            Action a = new Action();
            a.ability = i;
            a.gain = gain;
            a.why = i == 0 ? "dondur" : "tekrar yuvarla";
            return a;
        }
        return null;
    }
}
