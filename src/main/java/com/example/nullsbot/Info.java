package com.example.nullsbot;

import java.util.HashMap;
import java.util.Map;

/**
 * Oyundaki birliklerin yaklaşık bilgileri (11. seviye; can ve hasar yüz birim cinsinden).
 * İki taraf da benzer seviyede olduğu için oranlar yeterlidir.
 */
class Info {
    final String name;
    final float cost;       // kartın iksiri
    final int count;        // karttan çıkan birlik sayısı
    final boolean air;      // uçuyor
    final boolean hitsAir;  // havaya vurabiliyor
    final boolean onlyBuildings;
    final boolean building;
    final float splash;     // alan hasarı yarıçapı (kare), 0 = tek hedef
    final float hp, dps;
    final float speed;      // kare/saniye
    final float range;      // kare
    float hit = 1.2f;       // iki vuruş arası (sn)
    String deathUnit, spawnUnit;   // ölünce / düzenli çıkardığı birlik
    int deathCount, spawnCount;
    float spawnEvery;
    float life = 0;         // binanın ömrü (sn), 0 = sınırsız
    float deathDamage = 0;  // ölünce 3 karelik patlama
    boolean suicide;        // vurunca yok olur

    private Info(String name, float cost, int count, String flags, float splash,
                 float hp, float dps, float speed, float range) {
        this.name = name;
        this.cost = cost;
        this.count = count;
        air = flags.indexOf('u') >= 0;
        hitsAir = flags.indexOf('h') >= 0;
        onlyBuildings = flags.indexOf('b') >= 0;
        building = flags.indexOf('B') >= 0;
        this.splash = splash;
        this.hp = hp;
        this.dps = dps;
        this.speed = speed;
        this.range = range;
    }

    /** Tek birliğin iksir karşılığı. */
    float value() {
        return cost / count;
    }

    static final Map<String, Info> ALL = new HashMap<>();

    // ad iksir sayı işaret alan can hasar/sn hız menzil
    // u: uçar, h: havaya vurur, b: yalnız binaya saldırır, B: bina, -: yer birliği
    private static final String TABLE =
            "archer 3 2 h 0 3 1.2 1 5;archer-queen 5 1 h 0 10 1.9 1 5;baby-dragon 4 1 uh 1.5 11.5 1.1 1.5 3.5;"
            + "balloon 5 1 ub 1 16.8 3.2 1 0.8;bandit 3 1 - 0 9 2.1 1.5 0.8;barbarian 5 5 - 0 6.7 1.4 1 0.8;"
            + "barbarian-hut 6 1 B 0 11 0 0 0;bat 2 5 uh 0 0.8 0.8 2 1.2;battle-healer 4 1 - 1 17 1 1 1.6;"
            + "battle-ram 4 1 b 0 9.7 2.5 1.2 0.8;bomb-tower 4 1 B 1.5 13.5 1.3 0 6;bomber 2 1 - 1.5 3.3 1.2 1 4.5;"
            + "bowler 5 1 - 1.8 21 1.2 0.75 4;cannon 3 1 B 0 8.2 2.1 0 5.5;cannon-cart 5 1 - 0 16 2.1 1.5 5.5;"
            + "dark-prince 4 1 - 1.1 14.5 1.9 1.2 1.2;dart-goblin 3 1 h 0 2.6 1.9 2 6.5;"
            + "electro-dragon 5 1 uh 1.5 9.5 0.9 1 3.5;electro-giant 7 1 b 0 38 0.9 0.75 1.2;"
            + "electro-spirit 1 1 h 1.5 2.1 1 2 2.5;electro-wizard 4 1 h 0 7.1 1.2 1.5 5;"
            + "elite-barbarian 6 2 - 0 13.4 2.7 2 1.2;elixir-collector 6 1 B 0 10.7 0 0 0;"
            + "elixir-golem-big 3 1 b 0 15 1.9 0.75 0.8;elixir-golem-mid 2 2 b 0 7.6 0.9 1 0.8;"
            + "elixir-golem-small 1 2 b 0 3.8 0.5 1.5 0.8;executioner 5 1 h 1 12 1.4 1 4.5;"
            + "fire-spirit 1 1 h 2.3 2.1 1.5 2 2.5;firecracker 3 1 h 1 3 0.8 1.5 6;fisherman 3 1 - 0 8.7 1.3 1 1.2;"
            + "flying-machine 4 1 uh 0 6.1 1.5 1.5 6;furnace 4 1 h 1.5 7.3 0.9 0.75 6;giant 5 1 b 0 40 1.7 0.75 1.2;"
            + "giant-skeleton 6 1 - 1 33 1.9 1 0.8;goblin 2 4 - 0 2 1.1 2 0.5;goblin-brawler 4 1 - 0 11 2.5 1.5 0.8;"
            + "goblin-cage 4 1 B 0 9 0 0 0;goblin-drill 4 1 B 0 13 0 0 0;goblin-giant 6 1 bh 0 30 1.1 1 1.2;"
            + "goblin-hut 4 1 B 0 11.8 0 0 0;golden-knight 4 1 - 0 18 1.8 1 1.2;golem 8 1 b 0 51 1.3 0.75 0.8;"
            + "golemite 2 2 b 0 10 0.5 0.75 0.5;guard 3 3 - 0 3.3 1.2 1.5 1.6;heal-spirit 1 1 h 2 2.1 0.5 2 2.5;"
            + "hog 1 1 b 0 6 0.5 2 0.8;hog-rider 4 1 b 0 17 2 2 0.8;hunter 4 1 h 0.7 8.9 2.4 1 4;"
            + "ice-golem 2 1 b 0 12 0.4 0.75 0.8;ice-spirit 1 1 h 1.5 2.1 0.5 2 2.5;ice-wizard 3 1 h 1.5 6.9 0.5 1 5.5;"
            + "inferno-dragon 4 1 uh 0 13 3 1 3.5;inferno-tower 5 1 Bh 0 17 5 0 6;knight 3 1 - 0 17.7 1.7 1 1.2;"
            + "lava-hound 7 1 ub 0 38 0.4 0.75 3.5;lava-pup 1 1 uh 0 2.2 0.5 1 1.6;little-prince 3 1 h 0 7 1.5 1 5.5;"
            + "lumberjack 4 1 - 0 12.8 3.2 2 0.7;magic-archer 4 1 h 0.8 5.3 1.2 1 7;mega-knight 7 1 - 1.3 39.9 1.6 1 1.2;"
            + "mega-minion 3 1 uh 0 8.4 2.1 1 1.6;mighty-miner 4 1 - 0 22 2.5 1 1.6;miner 3 1 - 0 12 1.3 1.5 1.2;"
            + "mini-pekka 4 1 - 0 13.6 4.5 1.5 0.8;minion 3 3 uh 0 2.3 0.95 1.5 2.5;monk 5 1 - 0 21.5 1.9 1 1.2;"
            + "mortar 4 1 B 2 13.7 0.5 0 11;mother-witch 4 1 h 0 5.3 1.3 1 5.5;musketeer 4 1 h 0 7.2 2.2 1 6;"
            + "night-witch 4 1 - 0 9 2.4 1 1.6;pekka 7 1 - 0 37.6 4.5 0.75 1.6;phoenix-big 4 1 uh 0 10.5 2.4 1.5 1.6;"
            + "phoenix-small 2 1 uh 0 8 2 1.5 1.6;prince 5 1 - 0 19 3 1.3 1.6;princess 3 1 h 2 2.6 0.6 1 9;"
            + "ram-rider 5 1 bh 0 17.7 1.5 1.2 0.8;rascal-boy 3 1 - 0 18 0.9 1 0.8;rascal-girl 1 1 h 0 2.6 1.3 1 5;"
            + "royal-ghost 3 1 - 1 12 1.5 1.5 1.2;royal-giant 6 1 b 0 31 1.8 0.75 5;royal-guardian 2 1 - 0 16 1.6 1 1.2;"
            + "royal-hog 5 4 b 0 8.4 0.6 2 0.8;royal-recruit 7 6 - 0 7.9 1 1 1.6;skeleton 1 3 - 0 0.8 0.8 1.5 0.5;"
            + "skeleton-barrel 3 1 ub 0 5.3 1 1.5 0.5;skeleton-dragon 4 2 uh 0.8 5.6 0.85 1.5 3.5;"
            + "skeleton-king 4 1 - 1.3 23 1.3 1 1.3;sparky 6 1 - 1.8 14.5 3.3 0.75 5;spear-goblin 2 3 h 0 1.3 0.5 2 5;"
            + "tesla 4 1 Bh 0 11.5 2.1 0 5.5;tombstone 3 1 B 0 5.3 0 0 0;valkyrie 4 1 - 2 19 1.6 1 1.2;"
            + "wall-breaker 2 2 b 1.5 3.3 3 2 0.5;witch 5 1 h 1.1 8.4 1.2 1 5.5;wizard 5 1 h 1.5 7.5 2 1 5.5;"
            + "x-bow 6 1 B 0 16 1.2 0 11.5;zappy 4 3 h 0 5.3 0.5 1 4.5;minion-giant 4 1 ub 0 18.2 1.08 1 4;"
            + "hero-barrel 2 1 - 0 7 1.4 1 0.8;"
            // Tanınmayan rakip ve kendi destemize özel olanlar
            + "none 4 1 h 0 11 1.6 1 2;"
            + "ronin 5 1 - 0 17.8 2.85 1.5 1.2;horde 5 6 uh 0 2.3 0.95 1.5 2.5;horde-evo 5 6 uh 0 2.3 1.0 1.5 2.5;berserker 2 1 - 0 9 1.9 1.5 0.8";

    static {
        for (String line : TABLE.split(";")) {
            String[] f = line.split(" ");
            ALL.put(f[0], new Info(f[0], Float.parseFloat(f[1]), Integer.parseInt(f[2]), f[3],
                    Float.parseFloat(f[4]), Float.parseFloat(f[5]), Float.parseFloat(f[6]),
                    Float.parseFloat(f[7]), Float.parseFloat(f[8])));
        }
        for (String p : Info.HIT.split(" ")) {
            String[] f = p.split(":");
            ALL.get(f[0]).hit = Float.parseFloat(f[1]);
        }
        death("golem", "golemite", 2);
        death("lava-hound", "lava-pup", 6);
        death("tombstone", "skeleton", 4);
        death("battle-ram", "barbarian", 2);
        death("goblin-cage", "goblin-brawler", 1);
        death("goblin-drill", "goblin", 2);
        death("goblin-hut", "spear-goblin", 1);
        death("elixir-golem-big", "elixir-golem-mid", 2);
        death("elixir-golem-mid", "elixir-golem-small", 2);
        death("skeleton-barrel", "skeleton", 7);
        death("goblin-giant", "spear-goblin", 2);
        death("night-witch", "bat", 1);
        spawn("tombstone", "skeleton", 2, 3.5f, 30);
        spawn("witch", "skeleton", 4, 7, 0);
        spawn("night-witch", "bat", 2, 5, 0);
        spawn("goblin-drill", "goblin", 1, 3, 10);
        spawn("barbarian-hut", "barbarian", 3, 15, 30);
        spawn("goblin-hut", "spear-goblin", 1, 2.2f, 30);   // yalnız 6 kare içinde rakip varken
        spawn("furnace", "fire-spirit", 1, 7, 0);
        for (String b : new String[]{"cannon", "tesla", "inferno-tower", "bomb-tower", "mortar", "x-bow"}) {
            ALL.get(b).life = b.equals("tesla") || b.equals("x-bow") || b.equals("cannon") ? 30 : 30;
        }
        ALL.get("goblin-cage").life = 20;
        ALL.get("giant-skeleton").deathDamage = 10;
        ALL.get("balloon").deathDamage = 2.4f;
        ALL.get("golem").deathDamage = 2.2f;
        for (String b : new String[]{"electro-spirit", "fire-spirit", "ice-spirit", "heal-spirit",
                "wall-breaker", "skeleton-barrel", "battle-ram"}) ALL.get(b).suicide = true;
    }

    private static final String HIT = "archer:0.9 baby-dragon:1.5 balloon:2 bandit:1 barbarian:1.3 bat:1.3 "
            + "battle-healer:1.5 bomb-tower:1.8 bomber:1.8 bowler:2.5 cannon:0.9 cannon-cart:1 dark-prince:1.3 "
            + "dart-goblin:0.7 electro-dragon:2.1 electro-giant:2.1 electro-wizard:1.8 elite-barbarian:1.4 "
            + "executioner:2.4 firecracker:3 giant:1.5 giant-skeleton:1.4 goblin:1.1 goblin-brawler:1.1 "
            + "goblin-giant:1.5 golden-knight:0.9 golem:2.5 golemite:2.5 guard:1 hog-rider:1.6 hunter:2.2 "
            + "ice-golem:2.5 ice-wizard:1.7 inferno-dragon:0.4 inferno-tower:0.4 lava-pup:1.7 little-prince:0.8 "
            + "lumberjack:0.8 magic-archer:1.1 mega-knight:1.7 mega-minion:1.5 mighty-miner:0.4 mini-pekka:1.6 "
            + "minion:1.1 monk:0.8 mortar:5 mother-witch:1 musketeer:1 pekka:1.8 phoenix-big:0.9 prince:1.4 "
            + "princess:3 ram-rider:1.8 rascal-boy:1.5 rascal-girl:1 royal-ghost:1.8 royal-giant:1.7 "
            + "royal-recruit:1.3 skeleton:1 skeleton-dragon:1.9 skeleton-king:1.6 sparky:4 spear-goblin:1.6 "
            + "tesla:1.1 valkyrie:1.5 witch:1.1 wizard:1.4 x-bow:0.3 zappy:2.1 minion-giant:1.6 ronin:1.3 "
            + "horde:1.1 horde-evo:1.1 berserker:0.6 hero-barrel:1.3";

    private static void death(String name, String unit, int count) {
        Info i = ALL.get(name);
        i.deathUnit = unit;
        i.deathCount = count;
    }

    private static void spawn(String name, String unit, int count, float every, float life) {
        Info i = ALL.get(name);
        i.spawnUnit = unit;
        i.spawnCount = count;
        i.spawnEvery = every;
        i.life = life;
    }

    static Info of(String name) {
        Info i = ALL.get(name);
        return i != null ? i : ALL.get("none");
    }
}
