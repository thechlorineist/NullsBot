package com.example.nullsbot;

import java.util.ArrayList;
import java.util.List;

/**
 * Küçük savaş simülatörü. Konumlar kare cinsindendir: x 0..18, y nehirden uzaklık
 * (bizim taraf eksi, rakip taraf artı). Prenses kuleleri y=±9.5, kral kuleleri y=±13.
 */
class Sim {
    static final float DT = 0.25f;
    static final float TOWER_HP = 30.5f, KING_HP = 48f;

    static class Unit {
        Info info;
        boolean mine;
        float x, y, hp, wait;      // wait: sahaya inmesine kalan süre
        float slow, frozen;        // yavaşlama ve donma süreleri
        float hide;                // dokunulmazlık (evrimli sürü)
        float cool;                // sıradaki vuruşa kalan süre
        float parry;               // Ronin'in savuşturmasına kalan süre
        float spawn;               // sıradaki birlik çıkarmaya kalan süre
        boolean tower, king, asleep, shielded;
        Unit target;

        Unit(Info info, boolean mine, float x, float y, float hp, float wait) {
            this.info = info;
            this.mine = mine;
            this.x = x;
            this.y = y;
            this.hp = hp;
            this.wait = wait;
            cool = info.hit * 0.5f;
            spawn = info.spawnEvery > 0 ? Math.min(1, info.spawnEvery) : 0;
            shielded = info == EVO;
        }

        Unit copy() {
            Unit u = new Unit(info, mine, x, y, hp, wait);
            u.slow = slow;
            u.frozen = frozen;
            u.hide = hide;
            u.cool = cool;
            u.parry = parry;
            u.spawn = spawn;
            u.tower = tower;
            u.king = king;
            u.asleep = asleep;
            u.shielded = shielded;
            return u;
        }

        boolean structure() {
            return tower || info.building;
        }
    }

    /** Alan büyüsü: ateş topu (daire) ya da fıçı (ileri dikdörtgen). */
    static class Spell {
        float x, y, time, damage, towerDamage;
        float radius;              // daire için
        float width, length;       // dikdörtgen için
        float freeze;              // vurduklarını dondurur
        boolean mine = true;
    }

    private static final Info EVO = Info.of("horde-evo"), RONIN = Info.of("ronin"),
            ICE = Info.of("ice-wizard"), HUT = Info.of("goblin-hut"), PRINCESS = Info.of("inferno-tower");

    List<Unit> units = new ArrayList<>();
    final List<Spell> spells = new ArrayList<>();
    float time = 0;

    /** Dört prenses kulesinin (0 = yıkık) ve iki kralın can oranlarıyla kurar. */
    static Sim create(float myLeft, float myRight, float enemyLeft, float enemyRight) {
        return create(new float[]{myLeft, myRight, enemyLeft, enemyRight}, 1, 1, false, false);
    }

    static Sim create(float[] t, float myKing, float enemyKing, boolean myAwake, boolean enemyAwake) {
        Sim s = new Sim();
        s.tower(true, 3.5f, -9.5f, t[0] * TOWER_HP, false, false);
        s.tower(true, 14.5f, -9.5f, t[1] * TOWER_HP, false, false);
        s.tower(false, 3.5f, 9.5f, t[2] * TOWER_HP, false, false);
        s.tower(false, 14.5f, 9.5f, t[3] * TOWER_HP, false, false);
        s.tower(true, 9, -13, myKing * KING_HP, true, !myAwake && t[0] > 0 && t[1] > 0);
        s.tower(false, 9, 13, enemyKing * KING_HP, true, !enemyAwake && t[2] > 0 && t[3] > 0);
        return s;
    }

    private void tower(boolean mine, float x, float y, float hp, boolean king, boolean asleep) {
        if (hp <= 0) return;
        Unit u = new Unit(PRINCESS, mine, x, y, hp, 0);
        u.tower = true;
        u.king = king;
        u.asleep = asleep;
        u.cool = 0.4f;
        units.add(u);
    }

    Sim copy() {
        Sim s = new Sim();
        for (int i = 0; i < units.size(); i++) s.units.add(units.get(i).copy());
        s.spells.addAll(spells);
        s.time = time;
        return s;
    }

    /** Kule canı: 0 bizim sol, 1 bizim sağ, 2 rakip sol, 3 rakip sağ, 4 bizim kral, 5 rakip kral. */
    float[] towers() {
        float[] t = new float[6];
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            if (!u.tower) continue;
            if (u.king) t[u.mine ? 4 : 5] = u.hp / KING_HP;
            else t[(u.mine ? 0 : 2) + (u.x < 9 ? 0 : 1)] = u.hp / TOWER_HP;
        }
        return t;
    }

    void run(float seconds) {
        for (int i = Math.round(seconds / DT); i > 0; i--) step();
    }

    void step() {
        time += DT;
        for (int i = spells.size() - 1; i >= 0; i--) {
            if (spells.get(i).time <= time) cast(spells.remove(i));
        }
        int n = units.size();
        for (int i = 0; i < n; i++) {
            Unit u = units.get(i);
            if (u.wait > 0) {
                u.wait -= DT;
                continue;
            }
            if (u.hp <= 0) continue;
            if (u.slow > 0) u.slow -= DT;
            if (u.hide > 0) u.hide -= DT;
            if (u.parry > 0) u.parry -= DT;
            if (u.info.life > 0 && !u.tower) u.hp -= u.info.hp / u.info.life * DT;
            if (u.frozen > 0) {
                u.frozen -= DT;
                continue;
            }
            if (u.info.spawnEvery > 0 && !u.tower) produce(u);
            if (!u.asleep) act(u);
        }
        boolean dead = false;
        for (int i = 0; i < units.size(); i++) if (units.get(i).hp <= 0) dead = true;
        if (!dead) return;
        List<Unit> next = new ArrayList<>(units.size());
        List<Unit> born = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            if (u.hp > 0) {
                next.add(u);
                continue;
            }
            if (u.tower) {
                if (!u.king) wake(u.mine);
                continue;
            }
            if (u.info.deathUnit != null) {
                Info c = Info.of(u.info.deathUnit);
                for (int k = 0; k < u.info.deathCount; k++) {
                    born.add(new Unit(c, u.mine, u.x + (k % 3 - 1) * 0.6f, u.y + (k / 3) * 0.5f, c.hp, 0.5f));
                }
            }
            if (u.info.deathDamage > 0) blast(u, u.info.deathDamage, 3);
        }
        if (next.size() < 40) next.addAll(born);
        units = next;
    }

    private void wake(boolean mine) {
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            if (u.king && u.mine == mine) u.asleep = false;
        }
    }

    private void produce(Unit u) {
        u.spawn -= DT;
        if (u.spawn > 0) return;
        if (u.info == HUT) {
            // Kulübe yalnız 6 kare içinde rakip varken mızraklı goblin çıkarır
            boolean near = false;
            for (int i = 0; i < units.size() && !near; i++) {
                Unit e = units.get(i);
                near = e.mine != u.mine && !e.tower && e.hp > 0 && e.wait <= 0 && dist(e, u) < 6.3f;
            }
            if (!near) {
                u.spawn = 0.25f;
                return;
            }
        }
        u.spawn = u.info.spawnEvery;
        if (units.size() > 36) return;
        Info c = Info.of(u.info.spawnUnit);
        for (int k = 0; k < u.info.spawnCount; k++) {
            units.add(new Unit(c, u.mine, u.x + (k - (u.info.spawnCount - 1) / 2f) * 0.7f,
                    u.y + (u.mine ? 1 : -1), c.hp, 0.5f));
        }
    }

    private void act(Unit u) {
        float range = u.tower ? (u.king ? 7 : 7.5f) : u.info.range;
        boolean hitsAir = u.tower || u.info.hitsAir;
        float speed = u.slow > 0 ? 0.65f : u.hide > 0 ? 0.67f : 1;
        u.cool -= DT * speed;

        // Menzildeki hedefini bırakma
        Unit t = u.target;
        if (t != null && (t.hp <= 0 || t.hide > 0 || dist(u, t) > range + body(t) + 0.3f)) t = null;
        if (t == null) {
            Unit goal = null;
            float best = 1e9f, far = 1e9f;
            float sight = u.tower || u.info.building ? range : u.info.onlyBuildings ? 6.5f : Math.max(5.5f, range);
            for (int i = 0; i < units.size(); i++) {
                Unit e = units.get(i);
                if (e.mine == u.mine || e.hp <= 0 || e.wait > 0 || e.hide > 0) continue;
                if (e.info.air && !hitsAir) continue;
                boolean structure = e.structure();
                if (u.info.onlyBuildings && !structure) continue;
                float d = dist(u, e);
                if (e.tower && d < far) {
                    far = d;
                    goal = e;
                }
                if (d - body(e) < best && d - body(e) <= sight) {
                    best = d - body(e);
                    t = e;
                }
            }
            if (t == null) t = goal;
            u.target = t;
        }
        if (t == null) return;
        if (dist(u, t) <= range + body(t)) {
            if (u.cool <= 0) {
                u.cool = u.tower ? 0.8f : u.info.hit;
                hit(u, t);
            }
        } else if (!u.tower && !u.info.building && u.info.speed > 0) {
            walk(u, t, u.info.speed * speed * DT);
        }
    }

    private static float body(Unit t) {
        return t.tower ? 1.4f : t.info.building ? 0.9f : 0.4f;
    }

    private void hit(Unit u, Unit t) {
        if (u.info.suicide) {
            String n = u.info.name;
            float damage = n.equals("battle-ram") ? 4 : n.equals("wall-breaker") ? 3.2f
                    : n.equals("skeleton-barrel") ? 1.5f : n.equals("fire-spirit") ? 2.1f : 1;
            float r = n.equals("electro-spirit") ? 4 : n.equals("battle-ram") ? 0 : 2;
            int left = 9;
            damage(u, t, damage);
            if (r > 0) {
                for (int i = 0; i < units.size() && left > 1; i++) {
                    Unit e = units.get(i);
                    if (e == t || e.mine == u.mine || e.wait > 0 || e.tower || e.hide > 0) continue;
                    if (e.info.air && !u.info.hitsAir || dist(e, t) > r) continue;
                    damage(u, e, damage);
                    stun(e, n);
                    left--;
                }
            }
            stun(t, n);
            u.hp = 0;
            return;
        }
        float damage = u.tower ? 1.09f : u.info.dps * u.info.hit;
        damage(u, t, damage);
        if (u.info == ICE) t.slow = 2.5f;
        if (!u.tower && u.info.splash > 0) {
            for (int i = 0; i < units.size(); i++) {
                Unit e = units.get(i);
                if (e == t || e.mine == u.mine || e.tower || e.wait > 0 || e.hide > 0) continue;
                if (e.info.air && !u.info.hitsAir) continue;
                if (dist(e, t) <= u.info.splash) {
                    damage(u, e, damage);
                    if (u.info == ICE) e.slow = 2.5f;
                }
            }
        }
    }

    private static void stun(Unit t, String by) {
        if (by.equals("ice-spirit")) t.frozen = Math.max(t.frozen, 1);
        else if (by.equals("electro-spirit")) {
            t.frozen = Math.max(t.frozen, 0.5f);
            t.cool = t.info.hit;
        }
    }

    private void damage(Unit by, Unit t, float amount) {
        if (t.hide > 0) return;
        // Ronin 3,5 saniyede bir yerdeki yakın dövüşçünün vuruşunu iki katıyla geri yollar
        if (t.info == RONIN && by != null && t.parry <= 0 && !by.tower && !by.info.air && by.info.range < 2) {
            t.parry = 3.5f;
            by.hp -= amount * 2;
            return;
        }
        t.hp -= amount;
        if (t.king) t.asleep = false;
        if (t.shielded && t.hp > 0) {
            t.shielded = false;
            t.hide = 3;
        }
    }

    private void blast(Unit by, float amount, float radius) {
        for (int i = 0; i < units.size(); i++) {
            Unit e = units.get(i);
            if (e.mine == by.mine || e.hp <= 0 || e.wait > 0) continue;
            if (dist(e, by) <= radius + (e.tower ? 1 : 0)) damage(null, e, amount);
        }
    }

    private void walk(Unit u, Unit t, float step) {
        float gx = t.x, gy = t.y;
        // Yer birlikleri nehri yalnız köprülerden geçer
        if (!u.info.air && Math.signum(u.y) != Math.signum(gy) && Math.abs(u.y) > 0.9f) {
            gx = Math.abs(u.x - 3.5f) < Math.abs(u.x - 14.5f) ? 3.5f : 14.5f;
            gy = Math.signum(u.y) * 0.8f;
        } else if (!u.info.air && Math.abs(u.y) <= 0.9f) {
            gx = u.x < 9 ? 3.5f : 14.5f;
            gy = Math.signum(gy) * 1.2f;
        }
        float dx = gx - u.x, dy = gy - u.y;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < 1e-3f) {
            u.y += Math.signum(t.y - u.y) * step;
            return;
        }
        float k = Math.min(1, step / d);
        u.x += dx * k;
        u.y += dy * k;
    }

    private void cast(Spell s) {
        for (int i = 0; i < units.size(); i++) {
            Unit e = units.get(i);
            if (e.mine == s.mine || e.wait > 0) continue;
            boolean in;
            if (s.radius > 0) {
                float r = s.radius + (e.tower ? 1.2f : 0.3f);
                in = (e.x - s.x) * (e.x - s.x) + (e.y - s.y) * (e.y - s.y) <= r * r;
            } else {
                float a = s.mine ? s.y - 0.5f : s.y - s.length - 0.3f, b = s.mine ? s.y + s.length + 0.3f : s.y + 0.5f;
                in = !e.info.air && Math.abs(e.x - s.x) <= s.width / 2 + 0.3f && e.y >= a && e.y <= b;
            }
            if (!in) continue;
            damage(null, e, e.tower ? s.towerDamage : s.damage);
            if (s.freeze > 0) e.frozen = Math.max(e.frozen, s.freeze);
        }
    }

    static float dist(Unit a, Unit b) {
        float dx = a.x - b.x, dy = a.y - b.y;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
