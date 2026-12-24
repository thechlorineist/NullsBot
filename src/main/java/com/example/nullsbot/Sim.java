package com.example.nullsbot;

import java.util.ArrayList;
import java.util.List;

/**
 * Küçük savaş simülatörü. Konumlar kare cinsindendir: x 0..18, y nehirden uzaklık
 * (bizim taraf eksi, rakip taraf artı). Prenses kuleleri y=±9.5, kral kuleleri y=±13.
 */
class Sim {
    static final float DT = 0.25f;
    static final float TOWER_HP = 30.5f, KING_HP = 48f, TOWER_DPS = 1.36f;

    static class Unit {
        Info info;
        boolean mine;
        float x, y, hp, wait;      // wait: sahaya inmesine kalan süre
        float slow;                // yavaşlatma süresi
        boolean tower, king;
        float start;               // başlangıç canı

        Unit(Info info, boolean mine, float x, float y, float hp, float wait) {
            this.info = info;
            this.mine = mine;
            this.x = x;
            this.y = y;
            this.hp = start = hp;
            this.wait = wait;
        }

        Unit copy() {
            Unit u = new Unit(info, mine, x, y, hp, wait);
            u.tower = tower;
            u.king = king;
            u.slow = slow;
            u.start = start;
            return u;
        }
    }

    /** Alan büyüsü: ateş topu (daire) ya da fıçı (ileri dikdörtgen). */
    static class Spell {
        float x, y, time, damage, towerDamage;
        float radius;              // daire için
        float width, length;       // dikdörtgen için
        boolean mine = true;
    }

    private static final Info TOWER;

    static {
        TOWER = Info.of("inferno-tower");
    }

    final List<Unit> units = new ArrayList<>();
    final List<Spell> spells = new ArrayList<>();
    float time = 0;
    float myTowerDamage = 0, enemyTowerDamage = 0;
    int myTowersLost = 0, enemyTowersLost = 0;

    /** Dört prenses kulesinin can oranları (0 = yıkık) ile kurar. */
    static Sim create(float myLeft, float myRight, float enemyLeft, float enemyRight) {
        Sim s = new Sim();
        s.tower(true, 3.5f, -9.5f, myLeft * TOWER_HP, false);
        s.tower(true, 14.5f, -9.5f, myRight * TOWER_HP, false);
        s.tower(false, 3.5f, 9.5f, enemyLeft * TOWER_HP, false);
        s.tower(false, 14.5f, 9.5f, enemyRight * TOWER_HP, false);
        s.tower(true, 9, -13, KING_HP, true);
        s.tower(false, 9, 13, KING_HP, true);
        return s;
    }

    private void tower(boolean mine, float x, float y, float hp, boolean king) {
        if (hp <= 0) return;
        Unit u = new Unit(TOWER, mine, x, y, hp, 0);
        u.tower = true;
        u.king = king;
        units.add(u);
    }

    Sim copy() {
        Sim s = new Sim();
        for (Unit u : units) s.units.add(u.copy());
        s.spells.addAll(spells);
        s.time = time;
        s.myTowerDamage = myTowerDamage;
        s.enemyTowerDamage = enemyTowerDamage;
        s.myTowersLost = myTowersLost;
        s.enemyTowersLost = enemyTowersLost;
        return s;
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
            act(u);
        }
        for (int i = units.size() - 1; i >= 0; i--) {
            Unit u = units.get(i);
            if (u.hp > 0) continue;
            if (u.tower) {
                if (u.mine) myTowersLost++;
                else enemyTowersLost++;
            }
            units.remove(i);
        }
    }

    private void act(Unit u) {
        Unit target = null, goal = null;
        float best = 1e9f, far = 1e9f;
        float range = u.tower ? (u.king ? 7 : 7.5f) : u.info.range;
        boolean hitsAir = u.tower || u.info.hitsAir;
        for (int i = 0; i < units.size(); i++) {
            Unit e = units.get(i);
            if (e.mine == u.mine || e.hp <= 0 || e.wait > 0) continue;
            if (e.info.air && !hitsAir) continue;
            boolean structure = e.tower || e.info.building;
            if (u.info.onlyBuildings && !structure) continue;
            float d = dist(u, e);
            if (structure && d < far) {
                far = d;
                goal = e;
            }
            float sight = u.tower || u.info.building ? range : Math.max(5.5f, range);
            if (d < best && (d <= sight || u.info.onlyBuildings)) {
                best = d;
                target = e;
            }
        }
        if (target == null) target = goal;
        if (target == null) return;
        float d = dist(u, target);
        float body = target.tower ? 1.4f : target.info.building ? 0.9f : 0.4f;
        float speed = u.slow > 0 ? 0.65f : 1;
        if (d <= range + body) {
            hit(u, target, (u.tower ? TOWER_DPS : u.info.dps) * speed * DT);
        } else if (!u.tower && !u.info.building) {
            walk(u, target, u.info.speed * speed * DT);
        }
    }

    private void hit(Unit u, Unit t, float damage) {
        if (u.info.name.equals("electro-spirit") || u.info.name.equals("fire-spirit")
                || u.info.name.equals("ice-spirit") || u.info.name.equals("heal-spirit")) {
            // Ruhlar tek seferde patlar; elektro ruh 9 hedefe kadar seker
            float r = u.info.name.equals("electro-spirit") ? 4 : 2.3f;
            int left = 9;
            for (int i = 0; i < units.size() && left > 0; i++) {
                Unit e = units.get(i);
                if (e.mine == u.mine || e.wait > 0 || (e != t && (e.tower || dist(e, t) > r))) continue;
                damage(e, 1);
                e.slow = Math.max(e.slow, 1);
                left--;
            }
            u.hp = 0;
            return;
        }
        boolean ice = u.info.name.equals("ice-wizard");
        damage(t, damage);
        if (ice) t.slow = 2;
        // Ronin yakın dövüş hasarının bir kısmını savuşturup geri yansıtır
        if (t.info.name.equals("ronin") && u.info.range < 2 && !u.info.air && !u.tower) {
            t.hp += damage * 0.4f;
            u.hp -= damage * 0.8f;
        }
        if (!u.tower && u.info.splash > 0) {
            for (int i = 0; i < units.size(); i++) {
                Unit e = units.get(i);
                if (e == t || e.mine == u.mine || e.tower || e.wait > 0) continue;
                if (e.info.air && !u.info.hitsAir) continue;
                if (dist(e, t) <= u.info.splash) {
                    damage(e, damage);
                    if (ice) e.slow = 2;
                }
            }
        }
    }

    private void damage(Unit t, float amount) {
        float real = Math.min(t.hp, amount);
        t.hp -= amount;
        if (t.tower) {
            if (t.mine) myTowerDamage += real;
            else enemyTowerDamage += real;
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
                in = !e.info.air && Math.abs(e.x - s.x) <= s.width / 2 + 0.3f
                        && e.y >= s.y - 0.5f && e.y <= s.y + s.length + 0.3f;
            }
            if (in) damage(e, e.tower ? s.towerDamage : s.damage);
        }
    }

    static float dist(Unit a, Unit b) {
        float dx = a.x - b.x, dy = a.y - b.y;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
