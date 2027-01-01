import javax.swing.*;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * DEAD STREET: Last Night  (2D top-down open-world survival horror)
 *
 * Find the survivors hiding in the dark town and forest and bring them back to the refugee camp.
 * The camp is the only safe place, and the only place you can save (progress is stored in deadstreet.db).
 *
 * Controls
 *   WASD / Arrows ..... move                    SHIFT ............. sprint (uses stamina)
 *   Mouse ............. aim (torch follows)     Hold Left Click ... rifle
 *   R ................. reload                  E ................. talk / hold E to search crates and trunks
 *   1 - 4 ............. dialogue answers        Q ................. Adrenaline shot
 *   C ................. Riot Shield             Right Click / F ... Requiem Revolver
 *   SPACE (mash) ...... break free of a grab    F5 ................ save (inside the camp)
 *   ESC ............... leave conversation / pause
 *
 * Compile: javac -cp sqlite-jdbc.jar ZombieShooter.java
 * Run:     java -cp ".:sqlite-jdbc.jar" ZombieShooter        (Windows: use ; instead of :)
 */
public class ZombieShooter extends JPanel implements ActionListener, KeyListener, MouseListener, MouseMotionListener {
    static final int W = 960, H = 680;

    // ---- world ----
    static final int WW = 4200, WH = 4200;
    static final int[] ROADS = {350, 1250, 2150, 3050, 3900};
    static final int ROAD_W = 110;
    static final double CAMP_X = 1700, CAMP_Y = 1700, CAMP_R = 250;
    static final int TOTAL_SURVIVORS = 12, FAKE_CORPSES = 32, MM = 170, SLOT = 1;
    static final int LEADER = 0, TRADER = 1, MEDIC = 2, SURVIVOR = 3;
    static final int WAITING = 0, FOLLOW = 1, SAFE = 2, DEAD = 3;
    static final int TITLE = 0, PLAY = 1, HISTORY = 2;

    // ---- abilities (seconds) ----
    static final double AD_DUR = 6, AD_CD = 40, AD_CRASH = 3, AD_DMG_TAKEN = 0.7;
    static final double SH_DUR = 6, SH_CD = 25, SH_ARC = Math.toRadians(70), SH_SPEED = 2.2;

    // ---- weapons ----
    static final int START_RESERVE = 120, RIFLE_DMG = 2, AMMO_BOX = 30;
    static final int REV_CAP = 5, REV_VOLLEY = 3, REV_DMG = 10;
    static final double REV_RECHARGE = 4.5, REV_LOCKOUT = 3.0, REV_DELAY = 0.35;
    static final int[] UPGRADE_COST = {150, 120, 150};
    static final String[] UPGRADE_NAME = {"Extended magazine (45 rds)", "Brighter torch", "Quick hands (fast reload)"};

    // ---- grabs ----
    static final double LUNGE_CHANCE = 0.30, CLINCH_CHANCE = 0.25, GRAB_TIME = 1.2;
    static final int GRAB_NEED = 6, GRAB_DMG = 35;

    // ---- movement (per frame) ----
    static final double P_SPEED = 3.4, P_SPRINT = 4.8, P_SPEED_FIRE = 2.5;
    static final double P_ACCEL = 0.22, P_FRICTION = 0.78, P_BACKPEDAL = 0.75;
    static final double STAMINA_DRAIN = 0.45, STAMINA_REGEN = 0.32;

    // ---- lighting ----
    static final int DARK_ALPHA = 248;
    static final double TORCH_HALF = Math.toRadians(24), AMBIENT_R = 75, SEARCH_TIME = 1.5;

    static final String[] NAMES = {"Maya", "Tom", "Priya", "Eli", "Rosa", "Jamal", "Ines", "Ken", "Sofia", "Dale", "Amara", "Viktor"};
    static final String[] GREETS = {
            "Oh thank god. I thought I was the last one alive.",
            "Don't shoot! I'm not one of them!",
            "Please, get me out of here. They've been circling all night.",
            "Is it over? Are they gone?",
            "I've been hiding here for two days. I ran out of water yesterday.",
            "Are you from the camp? Did Marsh send you?",
            "I heard your gun. I didn't know if I should call out.",
            "My family... no. Not now. Just get me somewhere safe."};
    static final String[] CALLS = {"Help!", "Is someone there?", "Please... help me!", "Over here!"};

    final Random rnd = new Random();
    final Timer timer = new Timer(16, this);
    long lastNs = System.nanoTime();
    final boolean[] keys = new boolean[256];
    int mx = W / 2, my = H / 2;
    boolean mouseDown, revQueued;
    final BufferedImage dark = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);

    // ---- world objects ----
    static class Block { double x, y, w, h; int kind; }              // 0 town, 1 forest, 2 field, 3 camp
    static class Building { double x, y, w, h; Color roof; }
    static class Tree { double x, y; double[] bx = new double[3], by = new double[3], br = new double[3]; Color c; }
    static class Car { double x, y, w, h, ang; Color c; }
    static class Lamp { double x, y; boolean broken; int phase; }
    static class Loot { double x, y; int kind; boolean searched; }    // 0 crate, 1 car trunk
    static class Corpse { double x, y, ang; Color c; }
    static class Msg { String t; int life = 300; Msg(String t) { this.t = t; } }
    static class NPC {
        double x, y, ang, anim, homeX, homeY, bittenT, lastX, lastY, detourAng;
        int role, state, hp = 30, shootCd, callT, seed, flash, stuckCheck, detourT;
        String name, greet;
        boolean bitten, armed, warned, met, known;
        Color jacket, hair;
    }

    // ---- entities ----
    static class Bullet { double x, y, vx, vy, life; boolean friendly, special; int dmg; }
    // type: 0 walker, 1 spitter, 2 brute, 3 runner
    static class Enemy {
        double x, y, ang, cool, atk, kx, ky, anim;
        double wind, lunge, lungeAng, lungeCd;
        double wanderAng, lastX, lastY, detourAng;
        int wanderT, stuckCheck, detourT, rising;
        boolean grabbing, dormant, alert;
        int hp, maxHp, type, hit, stun, down;
    }
    static class Pickup { double x, y; int life = 1800, kind; }   // 0 medkit, 1 ammo, 2 scrap
    static class Particle { double x, y, vx, vy; int life; Color c; }
    static class Decal { double x, y, r; Color c; }

    final List<Block> blocks = new ArrayList<>();
    final List<Building> buildings = new ArrayList<>();
    final List<double[]> solids = new ArrayList<>();               // {left, top, right, bottom}
    final List<Tree> trees = new ArrayList<>();
    final List<Car> cars = new ArrayList<>();
    final List<Lamp> lamps = new ArrayList<>();
    final List<Loot> loots = new ArrayList<>();
    final List<Corpse> corpses = new ArrayList<>();
    final List<float[]> details = new ArrayList<>();
    final List<NPC> npcs = new ArrayList<>();
    final List<NPC> survivorList = new ArrayList<>();             // the 12, in generation order (save index)
    final List<Enemy> fakeList = new ArrayList<>();               // fake corpses, in generation order (save index)
    final List<Bullet> bullets = new ArrayList<>();
    final List<Enemy> enemies = new ArrayList<>();
    final List<Pickup> pickups = new ArrayList<>();
    final List<Particle> parts = new ArrayList<>();
    final List<Decal> decals = new ArrayList<>();
    final List<Msg> msgs = new ArrayList<>();
    BufferedImage minimap;
    NPC leader;
    long worldSeed;

    // ---- database / screens ----
    GameDatabase db;
    int screen = TITLE;
    boolean paused, runRecorded, wasInCamp, flickerOn = true;
    GameDatabase.SaveData saveInfo;
    List<GameDatabase.RunRecord> history = new ArrayList<>();

    // ---- player state ----
    double px, py, aim, camX, camY;
    double pvx, pvy, stride, legAng, recoil, flinch, stamina;
    boolean sprinting, exhausted;
    int mag, reserve, magSize, scrap, upgrades, leaderRewards;
    double reloadT, reloadTime, torchRange, medCd;
    int flashT, flickT;
    double torchI = 1;
    int hp, score, kills, shootCool, invuln, shake, tick, spawnT;
    double elapsed;
    int rescued, lost;
    boolean gameOver, won, leaderIntro;
    int best;
    Loot searching;
    double searchT;
    double rx, ry;                                    // result of resolve()

    // abilities
    double adT, adCd, adCrash, shT, shCd;
    int shHit;
    final double[] cyl = new double[REV_CAP];
    int volley;
    double volleyIdle, lockout, rvCool;

    // grab
    Enemy grabber;
    double grabT;
    int grabPresses, grabNeedCur, grabDmgCur;

    // dialogue
    NPC dlgNpc;
    String dlgText;
    String[] dlgOpts;

    public ZombieShooter() {
        setPreferredSize(new Dimension(W, H));
        setFocusable(true);
        addKeyListener(this);
        addMouseListener(this);
        addMouseMotionListener(this);
        db = GameDatabase.open("deadstreet.db");
        if (db != null) flickerOn = !"off".equals(db.getSetting("torch_flicker", "on"));
        refreshTitle();
        timer.start();
    }

    // =====================================================================
    //  STARTING, SAVING AND LOADING
    // =====================================================================
    void refreshTitle() {
        saveInfo = null;
        if (db == null) return;
        try {
            saveInfo = db.loadSave(SLOT);
            best = db.bestScore();
        } catch (SQLException e) { System.err.println("Could not read save: " + e.getMessage()); }
    }

    /** Builds a fresh world from a seed and resets the player. */
    void reset(long seed) {
        bullets.clear(); enemies.clear(); pickups.clear(); parts.clear(); decals.clear(); msgs.clear();
        elapsed = 0;
        worldSeed = seed;
        generateWorld(seed);
        px = CAMP_X + 40; py = CAMP_Y + 70; hp = 100; score = 0; kills = 0;
        pvx = pvy = 0; stride = 0; legAng = 0; recoil = 0; flinch = 0;
        stamina = 100; sprinting = false; exhausted = false;
        scrap = 20; upgrades = 0; leaderRewards = 0; medCd = 0;
        applyUpgrades();
        mag = magSize; reserve = START_RESERVE; reloadT = 0;
        flashT = 0; flickT = 0; torchI = 1; spawnT = 0;
        rescued = 0; lost = 0; won = false; gameOver = false; runRecorded = false; paused = false;
        shootCool = 0; invuln = 0; shake = 0; shHit = 0;
        adT = adCd = adCrash = shT = shCd = 0;
        for (int i = 0; i < cyl.length; i++) cyl[i] = 0;
        volley = 0; volleyIdle = 0; lockout = 0; rvCool = 0; revQueued = false; mouseDown = false;
        grabber = null; grabT = 0; grabPresses = 0;
        searching = null; searchT = 0; dlgNpc = null;
        for (int i = 0; i < 18; i++) {                               // the night is already crawling
            for (int t = 0; t < 30; t++) {
                double x = 80 + rnd.nextDouble() * (WW - 160), y = 80 + rnd.nextDouble() * (WH - 160);
                if (Math.hypot(x - CAMP_X, y - CAMP_Y) > 900 && freeAt(x, y, 16, true)) { spawnEnemyAt(randomType(), x, y); break; }
            }
        }
        updateCamera();
        wasInCamp = true;
        screen = PLAY;
    }

    void applyUpgrades() {
        magSize = upgrades >= 1 ? 45 : 30;
        torchRange = upgrades >= 2 ? 440 : 330;
        reloadTime = upgrades >= 3 ? 1.4 : 2.2;
    }

    void startNewNight() {
        reset(rnd.nextLong());
        leaderIntro = true;
        openDialogue(leader);
        if (db == null) msg("SQLite driver not found: saving is disabled this session.");
    }

    void loadGame() {
        if (db == null) return;
        try {
            GameDatabase.SaveData s = db.loadSave(SLOT);
            if (s == null) { refreshTitle(); return; }
            List<GameDatabase.SurvivorData> survivors = db.loadSurvivors(SLOT);
            List<int[]> changes = db.loadChanges(SLOT);
            reset(s.seed);
            elapsed = s.elapsed; px = s.px; py = s.py; hp = s.hp; stamina = s.stamina;
            upgrades = s.upgrades; applyUpgrades();
            mag = s.mag; reserve = s.reserve; scrap = s.scrap; leaderRewards = s.leaderRewards;
            adCd = s.adCd; shCd = s.shCd; medCd = s.medCd;
            rescued = s.rescued; lost = s.lost; kills = s.kills; score = s.score;
            for (int[] c : changes) {
                if (c[0] == GameDatabase.CHANGE_LOOT_SEARCHED && c[1] < loots.size()) loots.get(c[1]).searched = true;
                else if (c[0] == GameDatabase.CHANGE_CORPSE_GONE && c[1] < fakeList.size()) enemies.remove(fakeList.get(c[1]));
            }
            for (GameDatabase.SurvivorData d : survivors) {
                if (d.index >= survivorList.size()) continue;
                NPC n = survivorList.get(d.index);
                n.state = d.state; n.x = d.x; n.y = d.y; n.hp = d.hp; n.bitten = d.bitten; n.bittenT = d.bittenT;
                n.met = d.met; n.known = d.met; n.homeX = d.x; n.homeY = d.y; n.lastX = d.x; n.lastY = d.y;
                if (n.state == DEAD) npcs.remove(n);
            }
            leaderIntro = false;
            updateCamera();
            wasInCamp = inCamp();
            msg("Save loaded (" + s.savedAt + ").");
        } catch (SQLException e) {
            msg("Could not load the save: " + e.getMessage());
        }
    }

    boolean inCamp() { return Math.hypot(px - CAMP_X, py - CAMP_Y) < CAMP_R - 15; }

    void saveGame(boolean manual) {
        if (db == null) { if (manual) msg("Saving is unavailable: the SQLite driver was not found."); return; }
        GameDatabase.SaveData s = new GameDatabase.SaveData();
        s.seed = worldSeed; s.elapsed = elapsed; s.px = px; s.py = py; s.hp = hp; s.stamina = stamina;
        s.mag = mag; s.reserve = reserve; s.scrap = scrap; s.upgrades = upgrades; s.leaderRewards = leaderRewards;
        s.adCd = adT > 0 ? AD_CD : adCd; s.shCd = shT > 0 ? SH_CD : shCd; s.medCd = Math.max(0, medCd);
        s.rescued = rescued; s.lost = lost; s.kills = kills; s.score = score;
        List<GameDatabase.SurvivorData> sv = new ArrayList<>();
        for (int i = 0; i < survivorList.size(); i++) {
            NPC n = survivorList.get(i);
            GameDatabase.SurvivorData d = new GameDatabase.SurvivorData();
            d.index = i; d.state = n.state; d.x = n.x; d.y = n.y; d.hp = n.hp; d.bitten = n.bitten; d.bittenT = n.bittenT; d.met = n.met;
            sv.add(d);
        }
        List<int[]> changes = new ArrayList<>();
        for (int i = 0; i < loots.size(); i++) if (loots.get(i).searched) changes.add(new int[]{GameDatabase.CHANGE_LOOT_SEARCHED, i});
        for (int i = 0; i < fakeList.size(); i++) {
            Enemy e = fakeList.get(i);
            if (!e.dormant || !enemies.contains(e)) changes.add(new int[]{GameDatabase.CHANGE_CORPSE_GONE, i});
        }
        try {
            db.save(SLOT, s, sv, changes);
            msg(manual ? "Game saved." : "Autosaved at the camp.");
        } catch (SQLException e) {
            msg("Save failed: " + e.getMessage());
        }
    }

    void recordRun(String outcome) {
        if (runRecorded) return;
        runRecorded = true;
        best = Math.max(best, score);
        if (db == null) return;
        try {
            GameDatabase.RunRecord r = new GameDatabase.RunRecord();
            r.outcome = outcome; r.rescued = rescued; r.lost = lost; r.kills = kills; r.score = score; r.seconds = elapsed;
            db.addRun(r);
            if (outcome.equals("dawn")) db.deleteSave(SLOT);               // the night is over: nothing to continue
        } catch (SQLException e) { System.err.println("Could not record the run: " + e.getMessage()); }
    }

    // =====================================================================
    //  WORLD GENERATION (same seed = same world)
    // =====================================================================
    void generateWorld(long seed) {
        Random r = new Random(seed);
        blocks.clear(); buildings.clear(); solids.clear(); trees.clear(); cars.clear(); lamps.clear();
        loots.clear(); corpses.clear(); details.clear(); npcs.clear(); survivorList.clear(); fakeList.clear();

        List<double[]> spans = new ArrayList<>();
        double prev = 0;
        for (int c : ROADS) { spans.add(new double[]{prev, c - ROAD_W / 2.0}); prev = c + ROAD_W / 2.0; }
        spans.add(new double[]{prev, WW});
        for (double[] sx : spans) for (double[] sy : spans) {
            Block b = new Block();
            b.x = sx[0]; b.w = sx[1] - sx[0]; b.y = sy[0]; b.h = sy[1] - sy[0];
            if (CAMP_X > b.x && CAMP_X < b.x + b.w && CAMP_Y > b.y && CAMP_Y < b.y + b.h) b.kind = 3;
            else { double v = r.nextDouble(); b.kind = v < 0.5 ? 0 : v < 0.85 ? 1 : 2; }
            blocks.add(b);
        }

        Color[] roofs = {new Color(70, 52, 45), new Color(55, 58, 62), new Color(62, 60, 50), new Color(48, 55, 50), new Color(75, 65, 55)};
        for (Block b : blocks) {
            if (b.kind != 0) continue;
            double yy = b.y + 30;
            while (yy < b.y + b.h - 90) {
                double rowH = 110 + r.nextInt(110);
                double xx = b.x + 30;
                while (true) {
                    double bw = 100 + r.nextInt(140), bh = rowH - r.nextInt(30);
                    if (xx + bw > b.x + b.w - 30 || yy + bh > b.y + b.h - 30) break;
                    if (r.nextDouble() < 0.85) {
                        Building bd = new Building();
                        bd.x = xx; bd.y = yy; bd.w = bw; bd.h = bh; bd.roof = roofs[r.nextInt(roofs.length)];
                        buildings.add(bd);
                        solids.add(new double[]{bd.x, bd.y, bd.x + bd.w, bd.y + bd.h});
                        if (r.nextDouble() < 0.4) {
                            Loot l = new Loot();
                            l.kind = 0; l.x = xx + 15 + r.nextDouble() * (bw - 30); l.y = yy + bh + 16;
                            loots.add(l);
                        }
                    }
                    xx += bw + 45 + r.nextInt(40);
                }
                yy += rowH + 50 + r.nextInt(30);
            }
        }
        for (Block b : blocks) {
            int n = b.kind == 1 ? (int) (b.w * b.h / 8500) : b.kind == 2 ? (int) (b.w * b.h / 60000) : b.kind == 3 ? 30 : 0;
            for (int i = 0; i < n; i++) {
                for (int t = 0; t < 12; t++) {
                    double x = b.x + 20 + r.nextDouble() * (b.w - 40), y = b.y + 20 + r.nextDouble() * (b.h - 40);
                    if (b.kind == 3 && Math.hypot(x - CAMP_X, y - CAMP_Y) < CAMP_R + 70) continue;
                    boolean ok = true;
                    for (Tree o : trees) if (Math.abs(o.x - x) < 40 && Math.abs(o.y - y) < 40) { ok = false; break; }
                    if (!ok) continue;
                    Tree tr = new Tree();
                    tr.x = x; tr.y = y;
                    for (int k = 0; k < 3; k++) {
                        tr.bx[k] = r.nextDouble() * 24 - 12; tr.by[k] = r.nextDouble() * 24 - 12; tr.br[k] = 20 + r.nextDouble() * 14;
                    }
                    tr.c = new Color(18 + r.nextInt(12), 34 + r.nextInt(16), 20 + r.nextInt(10));
                    trees.add(tr);
                    break;
                }
            }
        }
        Color[] carCols = {new Color(70, 60, 55), new Color(60, 70, 80), new Color(80, 55, 55), new Color(55, 70, 60), new Color(75, 75, 60)};
        for (int c : ROADS) {
            for (int along = 120; along < WW - 120; along += 250) {
                if (nearRoad(along, 90)) continue;
                for (int dir = 0; dir < 2; dir++) {
                    if (r.nextDouble() >= 0.33) continue;
                    Car car = new Car();
                    double off = r.nextBoolean() ? 25 : -25;
                    if (dir == 0) { car.x = c + off; car.y = along + r.nextInt(80); car.w = 34; car.h = 72; }
                    else { car.x = along + r.nextInt(80); car.y = c + off; car.w = 72; car.h = 34; }
                    car.ang = Math.toRadians(r.nextInt(16) - 8);
                    car.c = carCols[r.nextInt(carCols.length)];
                    boolean trunk = r.nextDouble() < 0.5;
                    if (!freeAt(car.x, car.y, 45, false)) continue;
                    cars.add(car);
                    solids.add(new double[]{car.x - car.w / 2, car.y - car.h / 2, car.x + car.w / 2, car.y + car.h / 2});
                    if (trunk) {
                        Loot l = new Loot();
                        l.kind = 1;
                        if (dir == 0) { l.x = car.x; l.y = car.y + car.h / 2 + 14; } else { l.x = car.x - car.w / 2 - 14; l.y = car.y; }
                        loots.add(l);
                    }
                }
            }
            for (int along = 200; along < WW - 100; along += 400) {
                if (nearRoad(along, 80)) continue;
                for (int dir = 0; dir < 2; dir++) {
                    Lamp lp = new Lamp();
                    if (dir == 0) { lp.x = c + ROAD_W / 2.0 + 8; lp.y = along; } else { lp.x = along; lp.y = c + ROAD_W / 2.0 + 8; }
                    lp.broken = r.nextDouble() < 0.35;
                    lp.phase = r.nextInt(53);
                    if (r.nextDouble() < 0.6) lamps.add(lp);
                }
            }
        }
        Color[] bodyCols = {bodyColor(0), bodyColor(3), bodyColor(0), new Color(85, 80, 75)};
        for (int i = 0; i < 70; i++) {
            for (int t = 0; t < 20; t++) {
                double x = 60 + r.nextDouble() * (WW - 120), y = 60 + r.nextDouble() * (WH - 120);
                if (Math.hypot(x - CAMP_X, y - CAMP_Y) < CAMP_R + 120 || !freeAt(x, y, 20, true)) continue;
                Corpse cp = new Corpse();
                cp.x = x; cp.y = y; cp.ang = r.nextDouble() * Math.PI * 2; cp.c = bodyCols[r.nextInt(bodyCols.length)];
                corpses.add(cp);
                break;
            }
        }
        for (int i = 0; i < 2600; i++) {
            float x = r.nextFloat() * WW, y = r.nextFloat() * WH;
            int kind = onRoad(x, y) || blockAt(x, y) == 0 ? 0 : 1;
            details.add(new float[]{x, y, kind, r.nextFloat() * 40 - 20, r.nextFloat() * 30 - 15});
        }

        // camp people
        leader = npc(LEADER, "Marsh", CAMP_X - 70, CAMP_Y - 40, new Color(110, 40, 35), new Color(60, 60, 60));
        npc(TRADER, "Dot", CAMP_X + 95, CAMP_Y + 10, new Color(90, 80, 50), new Color(140, 90, 40));
        npc(MEDIC, "Dr. Hale", CAMP_X - 25, CAMP_Y + 95, new Color(200, 200, 195), new Color(30, 25, 20));
        for (int i = 0; i < 2; i++) {
            NPC n = npc(SURVIVOR, i == 0 ? "Old Pete" : "Lena", CAMP_X + (i == 0 ? 60 : -110), CAMP_Y + (i == 0 ? -100 : 50),
                    new Color(70, 70, 90), new Color(150, 150, 150));
            n.state = SAFE; n.met = true;
        }
        // survivors out in the dark
        List<String> names = new ArrayList<>();
        Collections.addAll(names, NAMES);
        Collections.shuffle(names, r);
        Color[] jackets = {new Color(70, 90, 120), new Color(120, 90, 60), new Color(90, 60, 90), new Color(60, 100, 90), new Color(130, 120, 70), new Color(100, 50, 50)};
        Color[] hairs = {new Color(40, 30, 20), new Color(20, 20, 20), new Color(120, 80, 40), new Color(160, 140, 90), new Color(90, 30, 20)};
        int tries = 0;
        while (survivorList.size() < TOTAL_SURVIVORS) {
            tries++;
            Block b = blocks.get(r.nextInt(blocks.size()));
            if (b.kind != 0 && b.kind != 1 && tries < 6000) continue;
            if (b.kind == 3) continue;
            double x = b.x + 30 + r.nextDouble() * (b.w - 60), y = b.y + 30 + r.nextDouble() * (b.h - 60);
            if (Math.hypot(x - CAMP_X, y - CAMP_Y) < 800 || !freeAt(x, y, 22, true)) continue;
            boolean far = true;
            if (tries < 4000) for (NPC o : survivorList) if (Math.hypot(o.x - x, o.y - y) < 500) { far = false; break; }
            if (!far) continue;
            NPC n = npc(SURVIVOR, names.get(survivorList.size()), x, y, jackets[r.nextInt(jackets.length)], hairs[r.nextInt(hairs.length)]);
            n.bitten = r.nextDouble() < 0.25;
            n.armed = !n.bitten && r.nextDouble() < 0.4;
            n.bittenT = 100;
            n.greet = n.bitten ? "I'm fine! It's just a scratch, I swear. Please, take me with you."
                    : GREETS[r.nextInt(GREETS.length)] + (n.armed ? " I've got a pistol and a few rounds. I can help." : "");
            n.ang = r.nextDouble() * Math.PI * 2;
            survivorList.add(n);
        }
        // fake corpses: zombies lying still among the dead
        for (int i = 0; i < FAKE_CORPSES; i++) {
            for (int t = 0; t < 30; t++) {
                double x = 60 + r.nextDouble() * (WW - 120), y = 60 + r.nextDouble() * (WH - 120);
                if (Math.hypot(x - CAMP_X, y - CAMP_Y) < 650 || !freeAt(x, y, 20, true)) continue;
                if (!onRoad(x, y) && blockAt(x, y) != 0) continue;
                Enemy e = spawnEnemyAt(r.nextDouble() < 0.7 ? 0 : 3, x, y);
                e.dormant = true; e.ang = r.nextDouble() * Math.PI * 2;
                fakeList.add(e);
                break;
            }
        }
        buildMinimap();
    }

    NPC npc(int role, String name, double x, double y, Color jacket, Color hair) {
        NPC n = new NPC();
        n.role = role; n.name = name; n.x = x; n.y = y; n.jacket = jacket; n.hair = hair;
        n.seed = rnd.nextInt(1000); n.homeX = x; n.homeY = y; n.lastX = x; n.lastY = y;
        npcs.add(n);
        return n;
    }

    boolean nearRoad(double v, double margin) {
        for (int c : ROADS) if (Math.abs(v - c) < ROAD_W / 2.0 + margin) return true;
        return false;
    }

    boolean onRoad(double x, double y) {
        for (int c : ROADS) if (Math.abs(x - c) < ROAD_W / 2.0 || Math.abs(y - c) < ROAD_W / 2.0) return true;
        return false;
    }

    int blockAt(double x, double y) {
        for (Block b : blocks) if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h) return b.kind;
        return -1;
    }

    boolean freeAt(double x, double y, double r, boolean avoidCamp) {
        if (x < r + 20 || y < r + 20 || x > WW - r - 20 || y > WH - r - 20) return false;
        for (double[] s : solids) if (x + r > s[0] && x - r < s[2] && y + r > s[1] && y - r < s[3]) return false;
        for (Tree t : trees) if (Math.abs(t.x - x) < r + 10 && Math.abs(t.y - y) < r + 10) return false;
        return !avoidCamp || Math.hypot(x - CAMP_X, y - CAMP_Y) > CAMP_R + r + 20;
    }

    /** Push a circle out of walls, cars, tree trunks and (optionally) the camp. Result in rx, ry. */
    void resolve(double x, double y, double r, boolean avoidCamp) {
        for (double[] s : solids) {
            if (x + r < s[0] || x - r > s[2] || y + r < s[1] || y - r > s[3]) continue;
            double nx = Math.max(s[0], Math.min(s[2], x)), ny = Math.max(s[1], Math.min(s[3], y));
            double dx = x - nx, dy = y - ny, d = Math.hypot(dx, dy);
            if (d > 0.0001) {
                if (d < r) { x = nx + dx / d * r; y = ny + dy / d * r; }
            } else {
                double l = x - s[0], rr = s[2] - x, t = y - s[1], bb = s[3] - y;
                double m = Math.min(Math.min(l, rr), Math.min(t, bb));
                if (m == l) x = s[0] - r; else if (m == rr) x = s[2] + r; else if (m == t) y = s[1] - r; else y = s[3] + r;
            }
        }
        for (Tree t : trees) {
            if (Math.abs(t.x - x) > r + 8 || Math.abs(t.y - y) > r + 8) continue;
            double dx = x - t.x, dy = y - t.y, d = Math.hypot(dx, dy);
            if (d < r + 7 && d > 0.0001) { x = t.x + dx / d * (r + 7); y = t.y + dy / d * (r + 7); }
        }
        if (avoidCamp) {
            double dx = x - CAMP_X, dy = y - CAMP_Y, d = Math.hypot(dx, dy);
            if (d < CAMP_R + r && d > 0.0001) { x = CAMP_X + dx / d * (CAMP_R + r); y = CAMP_Y + dy / d * (CAMP_R + r); }
        }
        rx = Math.max(r, Math.min(WW - r, x));
        ry = Math.max(r, Math.min(WH - r, y));
    }

    boolean blocked(double x, double y) {
        for (double[] s : solids) if (x > s[0] && x < s[2] && y > s[1] && y < s[3]) return true;
        for (Tree t : trees) if (Math.abs(t.x - x) < 8 && Math.abs(t.y - y) < 8 && Math.hypot(t.x - x, t.y - y) < 7) return true;
        return false;
    }

    void buildMinimap() {
        minimap = new BufferedImage(MM, MM, BufferedImage.TYPE_INT_ARGB);
        Graphics2D m = minimap.createGraphics();
        double s = MM / (double) WW;
        m.setColor(new Color(14, 18, 14));
        m.fillRect(0, 0, MM, MM);
        for (Block b : blocks) {
            m.setColor(b.kind == 0 ? new Color(42, 42, 45) : b.kind == 1 ? new Color(18, 40, 20) : b.kind == 2 ? new Color(30, 38, 26) : new Color(28, 34, 26));
            m.fill(new Rectangle2D.Double(b.x * s, b.y * s, b.w * s, b.h * s));
        }
        m.setColor(new Color(72, 72, 68));
        for (int c : ROADS) {
            m.fill(new Rectangle2D.Double((c - ROAD_W / 2.0) * s, 0, ROAD_W * s, MM));
            m.fill(new Rectangle2D.Double(0, (c - ROAD_W / 2.0) * s, MM, ROAD_W * s));
        }
        m.setColor(new Color(95, 92, 88));
        for (Building b : buildings) m.fill(new Rectangle2D.Double(b.x * s, b.y * s, Math.max(1, b.w * s), Math.max(1, b.h * s)));
        m.setColor(new Color(200, 120, 50));
        m.draw(new Ellipse2D.Double((CAMP_X - CAMP_R) * s, (CAMP_Y - CAMP_R) * s, CAMP_R * 2 * s, CAMP_R * 2 * s));
        m.dispose();
    }

    // =====================================================================
    //  HELPERS
    // =====================================================================
    void msg(String t) { msgs.add(new Msg(t)); if (msgs.size() > 5) msgs.remove(0); }

    int danger() { return 1 + (int) (elapsed / 90); }

    int randomType() {
        int d = danger();
        if (elapsed > 180 && rnd.nextDouble() < 0.04) return 2;
        int roll = rnd.nextInt(100);
        int spit = Math.min(15 + d * 2, 35), run = d >= 2 ? Math.min(d * 3, 28) : 0;
        return roll < spit ? 1 : roll < spit + run ? 3 : 0;
    }

    Enemy spawnEnemyAt(int type, double x, double y) {
        Enemy e = new Enemy();
        int d = danger();
        e.x = x; e.y = y; e.type = type;
        switch (type) {
            case 0: e.hp = 6 + d / 3; break;
            case 1: e.hp = 6 + d / 4; break;
            case 3: e.hp = 4 + d / 4; break;
            default: e.hp = 70 + d * 6;
        }
        e.maxHp = e.hp;
        e.cool = 60 + rnd.nextInt(80);
        e.anim = rnd.nextDouble() * 6;
        e.lungeCd = 60 + rnd.nextInt(60);
        e.wanderAng = rnd.nextDouble() * Math.PI * 2;
        e.lastX = x; e.lastY = y;
        enemies.add(e);
        return e;
    }

    void noise(double x, double y, double r) {
        for (Enemy e : enemies) if (!e.dormant && Math.hypot(e.x - x, e.y - y) < r) e.alert = true;
    }

    boolean inTorch(double x, double y) {
        double d = Math.hypot(x - px, y - py);
        if (d > torchRange) return false;
        double a = Math.atan2(y - py, x - px);
        return Math.abs(Math.atan2(Math.sin(a - aim), Math.cos(a - aim))) < TORCH_HALF * 1.2;
    }

    boolean shieldBlocks(double srcDir) {
        if (shT <= 0) return false;
        return Math.abs(Math.atan2(Math.sin(srcDir - aim), Math.cos(srcDir - aim))) < SH_ARC;
    }

    int grabNeed() { return adT > 0 ? (grabNeedCur + 1) / 2 : grabNeedCur; }

    void raiseShield() {
        shT = SH_DUR;
        reloadT = 0;
        for (Enemy e : enemies) {
            if (e.dormant) continue;
            double d = Math.hypot(e.x - px, e.y - py);
            if (d < 48 && shieldBlocks(Math.atan2(e.y - py, e.x - px)) && !e.grabbing) {
                double a = Math.atan2(e.y - py, e.x - px);
                double f = e.type == 2 ? 2 : 7;
                e.kx = Math.cos(a) * f; e.ky = Math.sin(a) * f;
                e.stun = Math.max(e.stun, e.type == 2 ? 15 : 40);
                e.wind = 0; e.lunge = 0;
                burst(e.x, e.y, new Color(200, 200, 190), 5);
            }
        }
        if (grabber != null) releaseGrab(true);
        shake = Math.max(shake, 3);
    }

    void lowerShield() { shT = 0; shCd = SH_CD; }

    void blockSpark(double x, double y) { shHit = 8; burst(x, y, new Color(230, 220, 180), 4); }

    void startReload() {
        if (reloadT <= 0 && mag < magSize && reserve > 0 && shT <= 0) reloadT = reloadTime;
    }

    void fireBullet(double x, double y, double ang, double speed, boolean friendly, boolean special, int dmg) {
        Bullet b = new Bullet();
        b.x = x; b.y = y; b.vx = Math.cos(ang) * speed; b.vy = Math.sin(ang) * speed;
        b.friendly = friendly; b.special = special; b.dmg = dmg;
        b.life = friendly ? 75 : 140;
        bullets.add(b);
    }

    void burst(double x, double y, Color c, int n) {
        for (int i = 0; i < n; i++) {
            Particle p = new Particle();
            double a = rnd.nextDouble() * Math.PI * 2, s = 1 + rnd.nextDouble() * 3;
            p.x = x; p.y = y; p.vx = Math.cos(a) * s; p.vy = Math.sin(a) * s;
            p.life = 15 + rnd.nextInt(15); p.c = c;
            parts.add(p);
        }
    }

    void dust(double x, double y, int n) {
        for (int i = 0; i < n; i++) {
            Particle p = new Particle();
            double a = rnd.nextDouble() * Math.PI * 2, s = 0.2 + rnd.nextDouble() * 0.6;
            p.x = x; p.y = y; p.vx = Math.cos(a) * s; p.vy = Math.sin(a) * s;
            p.life = 8 + rnd.nextInt(8); p.c = new Color(110, 105, 95);
            parts.add(p);
        }
    }

    void addDecal(double x, double y, double r, Color c) {
        Decal d = new Decal();
        d.x = x; d.y = y; d.r = r; d.c = c;
        decals.add(d);
        if (decals.size() > 300) decals.remove(0);
    }

    void dropAt(double x, double y, int kind) {
        Pickup p = new Pickup();
        p.kind = kind;
        resolve(x + rnd.nextInt(24) - 12, y + rnd.nextInt(24) - 12, 8, false);
        p.x = rx; p.y = ry;
        pickups.add(p);
    }

    void hurtPlayer(int dmg, double fromAng) {
        if (gameOver) return;
        if (shieldBlocks(fromAng + Math.PI)) {
            double push = Math.min(3, 0.5 + dmg * 0.08);
            pvx += Math.cos(fromAng) * push; pvy += Math.sin(fromAng) * push;
            blockSpark(px - Math.cos(fromAng) * 18, py - Math.sin(fromAng) * 18);
            shake = Math.max(shake, dmg >= 20 ? 6 : 2);
            return;
        }
        if (invuln > 0) return;
        if (adT > 0) dmg = Math.max(1, (int) Math.round(dmg * AD_DMG_TAKEN));
        hp -= dmg; invuln = 30; shake = 8;
        double push = Math.min(4.5, 1.2 + dmg * 0.12);
        pvx += Math.cos(fromAng) * push; pvy += Math.sin(fromAng) * push;
        flinch = 1;
        flickT = Math.max(flickT, 10);
        burst(px, py, new Color(150, 20, 20), 12);
        if (hp <= 0) die();
    }

    void die() {
        hp = 0; gameOver = true; dlgNpc = null; searching = null;
        recordRun("death");
        refreshTitle();
    }

    void tryRevolver() {
        if (rvCool > 0 || lockout > 0 || sprinting) return;
        int slot = -1;
        for (int i = 0; i < cyl.length; i++) if (cyl[i] <= 0) { slot = i; break; }
        if (slot < 0) return;
        fireBullet(px + Math.cos(aim) * 24, py + Math.sin(aim) * 24, aim, 17, true, true, REV_DMG);
        cyl[slot] = REV_RECHARGE;
        volley++; volleyIdle = 0; rvCool = REV_DELAY; shake = 5;
        recoil = 8; flashT = 6;
        pvx -= Math.cos(aim) * 1.6; pvy -= Math.sin(aim) * 1.6;
        noise(px, py, 700);
        burst(px + Math.cos(aim) * 28, py + Math.sin(aim) * 28, new Color(255, 200, 120), 8);
        if (volley >= REV_VOLLEY) { lockout = REV_LOCKOUT; volley = 0; }
    }

    void startGrab(Enemy e, double ang, double shove) {
        boolean brute = e.type == 2;
        e.grabbing = true; e.ang = ang; e.wind = 0; e.lunge = 0;
        grabber = e; grabT = GRAB_TIME; grabPresses = 0; shake = brute ? 14 : 8;
        grabNeedCur = brute ? 10 : GRAB_NEED;
        grabDmgCur = brute ? 50 : GRAB_DMG;
        reloadT = 0; searching = null;
        pvx += Math.cos(ang) * shove; pvy += Math.sin(ang) * shove;
        flinch = 1; flickT = 15;
        burst(px, py, new Color(110, 20, 20), 8);
    }

    void melee(Enemy e, int dmg, double ang) {
        boolean blockedHit = shieldBlocks(ang + Math.PI);
        if (!blockedHit && grabber == null && invuln <= 0 && rnd.nextDouble() < CLINCH_CHANCE) startGrab(e, ang, 1);
        else hurtPlayer(dmg, ang);
    }

    void releaseGrab(boolean knock) {
        if (grabber != null) {
            Enemy z = grabber;
            z.grabbing = false; z.lunge = 0; z.wind = 0;
            if (knock) {
                double a = Math.atan2(z.y - py, z.x - px);
                double f = z.type == 2 ? 4 : 10;
                z.kx = Math.cos(a) * f; z.ky = Math.sin(a) * f;
                z.stun = 60; z.lungeCd = 120;
                pvx -= Math.cos(a) * 2; pvy -= Math.sin(a) * 2;
                burst(z.x, z.y, new Color(110, 20, 20), 8);
            }
        }
        grabber = null; grabT = 0; grabPresses = 0;
    }

    void updateCamera() {
        camX = Math.max(0, Math.min(WW - W, px - W / 2.0));
        camY = Math.max(0, Math.min(WH - H, py - H / 2.0));
    }

    NPC nearestNpc(double range) {
        NPC best = null; double bd = range;
        for (NPC n : npcs) { double d = Math.hypot(n.x - px, n.y - py); if (d < bd) { bd = d; best = n; } }
        return best;
    }

    Loot nearestLoot(double range) {
        Loot best = null; double bd = range;
        for (Loot l : loots) {
            if (l.searched) continue;
            double d = Math.hypot(l.x - px, l.y - py);
            if (d < bd) { bd = d; best = l; }
        }
        return best;
    }

    // =====================================================================
    //  DIALOGUE
    // =====================================================================
    void openDialogue(NPC n) {
        dlgNpc = n; mouseDown = false; searching = null;
        switch (n.role) {
            case LEADER:
                if (leaderIntro) {
                    leaderIntro = false;
                    dlgText = "You're awake. Good. This camp is all that's left of the town. There are still people out there in the dark. "
                            + "I've heard them calling. Find them and bring them here. Hold E to search crates and car trunks for supplies. "
                            + "And watch the bodies in the street... not all of them stay down.";
                } else dlgText = "Still breathing? Good. What do you need?";
                dlgOpts = new String[]{"How are we holding up?", "I need supplies.", "Leave."};
                break;
            case TRADER:
                dlgText = "Scrap for supplies, no credit. You've got " + scrap + " scrap.";
                dlgOpts = traderOpts();
                break;
            case MEDIC:
                dlgText = "Let me take a look at you. And if anyone you bring in has been bitten, get them to me fast.";
                dlgOpts = new String[]{"Patch me up.", "Leave."};
                break;
            default:
                if (n.state == WAITING) {
                    dlgText = n.met ? "You came back! I thought you'd left me here..." : n.greet;
                    n.met = true; n.known = true;
                    dlgOpts = new String[]{"Come with me. There's a camp.", "Stay hidden. I'll come back for you."};
                } else if (n.state == FOLLOW) {
                    dlgText = n.bitten ? "*cough* I'm fine. Really. Let's keep moving." : "I'm right behind you.";
                    dlgOpts = new String[]{"Wait here.", "Stay close."};
                } else {
                    dlgText = "Thank you. I didn't think anyone was coming.";
                    dlgOpts = new String[]{"Rest up."};
                }
        }
    }

    String[] traderOpts() {
        String up = upgrades < UPGRADE_NAME.length ? UPGRADE_NAME[upgrades] + " - " + UPGRADE_COST[upgrades] + " scrap" : "(No upgrades left)";
        return new String[]{"Ammo x30 - 40 scrap", "Medkit (+40 HP) - 60 scrap", up, "Leave."};
    }

    void choose(int i) {
        NPC n = dlgNpc;
        if (n == null || i >= dlgOpts.length) return;
        switch (n.role) {
            case LEADER:
                if (i == 0) {
                    int out = TOTAL_SURVIVORS - rescued - lost;
                    dlgText = "There are " + (5 + rescued) + " of us now. " + (out > 0 ? "I count " + out + " still out there." : "Nobody left out there.")
                            + (lost > 0 ? " We've lost " + lost + "." : "");
                } else if (i == 1) {
                    if (rescued / 3 > leaderRewards) {
                        leaderRewards++; reserve += 60; scrap += 50;
                        dlgText = "You've earned this. Sixty rounds and some scrap from the stores.";
                    } else dlgText = "Bring in more survivors and I'll open the stores. (" + (3 - rescued % 3) + " more)";
                } else dlgNpc = null;
                break;
            case TRADER:
                if (i == 0) {
                    if (scrap >= 40) { scrap -= 40; reserve += 30; dlgText = "Thirty rounds. Make them count."; }
                    else dlgText = "That's 40 scrap. You're short.";
                } else if (i == 1) {
                    if (scrap >= 60) { scrap -= 60; hp = Math.min(100, hp + 40); dlgText = "Clean bandages and painkillers."; }
                    else dlgText = "60 scrap. Medicine isn't cheap.";
                } else if (i == 2) {
                    if (upgrades >= UPGRADE_NAME.length) dlgText = "That's everything I've got.";
                    else if (scrap >= UPGRADE_COST[upgrades]) {
                        scrap -= UPGRADE_COST[upgrades];
                        dlgText = UPGRADE_NAME[upgrades] + ". Pleasure doing business.";
                        upgrades++;
                        applyUpgrades();
                    } else dlgText = "Come back with " + UPGRADE_COST[upgrades] + " scrap.";
                } else { dlgNpc = null; break; }
                dlgOpts = traderOpts();
                dlgText += "  (" + scrap + " scrap left)";
                break;
            case MEDIC:
                if (i == 0) {
                    if (hp >= 100) dlgText = "You're in one piece. Go.";
                    else if (medCd <= 0) { hp = 100; medCd = 90; dlgText = "Hold still... there. Try not to need me again so soon."; }
                    else dlgText = "I'm out of clean dressings. Come back in " + (int) Math.ceil(medCd) + " seconds.";
                } else dlgNpc = null;
                break;
            default:
                if (n.state == WAITING && i == 0) {
                    n.state = FOLLOW;
                    msg(n.name + " is following you." + (n.armed ? " They're armed." : ""));
                } else if (n.state == FOLLOW && i == 0) {
                    n.state = WAITING;
                    msg(n.name + " will wait here.");
                }
                dlgNpc = null;
        }
    }

    // =====================================================================
    //  UPDATE
    // =====================================================================
    void update(double dt) {
        tick++;
        if (screen != PLAY) return;
        for (Iterator<Msg> it = msgs.iterator(); it.hasNext();) if (--it.next().life <= 0) it.remove();
        if (gameOver || won || paused || dlgNpc != null) return;     // time stops while you talk
        elapsed += dt;
        if (shake > 0) shake--;
        if (invuln > 0) invuln--;
        if (shHit > 0) shHit--;
        if (flashT > 0) flashT--;
        if (medCd > 0) medCd -= dt;

        if (flickT > 0) {
            flickT--;
            torchI = rnd.nextInt(4) == 0 ? 0.05 : 0.3 + rnd.nextDouble() * 0.7;
        } else {
            torchI = 1;
            if (flickerOn && rnd.nextDouble() < 0.003) flickT = 8 + rnd.nextInt(22);
        }

        if (adT > 0) { adT -= dt; if (adT <= 0) { adT = 0; adCd = AD_CD; adCrash = AD_CRASH; } }
        else if (adCd > 0) adCd = Math.max(0, adCd - dt);
        if (adCrash > 0) adCrash = Math.max(0, adCrash - dt);
        if (shT > 0) { shT -= dt; if (shT <= 0) lowerShield(); }
        else if (shCd > 0) shCd = Math.max(0, shCd - dt);
        for (int i = 0; i < cyl.length; i++) if (cyl[i] > 0) { cyl[i] = Math.max(0, cyl[i] - dt); break; }
        if (rvCool > 0) rvCool -= dt;
        if (lockout > 0) lockout -= dt;
        if (volley > 0) { volleyIdle += dt; if (volleyIdle > 1.5) volley = 0; }
        if (reloadT > 0) {
            reloadT -= dt;
            if (reloadT <= 0) { int take = Math.min(magSize - mag, reserve); mag += take; reserve -= take; reloadT = 0; }
        }

        if (grabber != null) {
            if (!enemies.contains(grabber) || grabber.down > 0 || grabber.stun > 0) releaseGrab(false);
            else {
                grabT -= dt;
                if (grabT <= 0) {
                    hp -= grabDmgCur; invuln = 30; shake = 16; flinch = 1; flickT = 20;
                    burst(px, py, new Color(150, 20, 20), 22);
                    addDecal(px, py, 22, new Color(90, 10, 10, 130));
                    releaseGrab(true);
                    if (hp <= 0) { die(); return; }
                }
            }
        }

        // ---- player movement ----
        double dx = 0, dy = 0;
        if (keys[KeyEvent.VK_W] || keys[KeyEvent.VK_UP]) dy--;
        if (keys[KeyEvent.VK_S] || keys[KeyEvent.VK_DOWN]) dy++;
        if (keys[KeyEvent.VK_A] || keys[KeyEvent.VK_LEFT]) dx--;
        if (keys[KeyEvent.VK_D] || keys[KeyEvent.VK_RIGHT]) dx++;
        aim = Math.atan2(my + camY - py, mx + camX - px);
        boolean moving = dx != 0 || dy != 0;
        if (exhausted && stamina >= 30) exhausted = false;
        sprinting = keys[KeyEvent.VK_SHIFT] && moving && !exhausted && stamina > 0 && shT <= 0 && grabber == null && adCrash <= 0;
        if (grabber == null && moving) {
            double len = Math.hypot(dx, dy), ux = dx / len, uy = dy / len, max;
            if (sprinting) max = P_SPRINT;
            else {
                max = (mouseDown && adT <= 0) ? P_SPEED_FIRE : P_SPEED;
                double facing = ux * Math.cos(aim) + uy * Math.sin(aim);
                if (facing < 0) max *= 1 + (P_BACKPEDAL - 1) * -facing;
            }
            if (adT > 0) max *= 1.2; else if (adCrash > 0) max *= 0.8;
            if (shT > 0) max = Math.min(max, SH_SPEED);
            pvx += (ux * max - pvx) * P_ACCEL;
            pvy += (uy * max - pvy) * P_ACCEL;
        } else {
            pvx *= P_FRICTION; pvy *= P_FRICTION;
            if (grabber != null) { pvx *= 0.5; pvy *= 0.5; }
        }
        if (sprinting) {
            stamina -= adT > 0 ? STAMINA_DRAIN * 0.5 : STAMINA_DRAIN;
            if (stamina <= 0) { stamina = 0; exhausted = true; }
        } else stamina = Math.min(100, stamina + (adT > 0 ? STAMINA_REGEN * 2 : STAMINA_REGEN));
        double ox = px, oy = py;
        resolve(px + pvx, py + pvy, 12, false);
        px = rx; py = ry;
        if (Math.abs(px - (ox + pvx)) > 0.01) pvx *= 0.5;
        if (Math.abs(py - (oy + pvy)) > 0.01) pvy *= 0.5;
        updateCamera();

        double spd = Math.hypot(pvx, pvy);
        if (spd > 0.25) {
            double mAng = Math.atan2(pvy, pvx);
            double back = Math.cos(mAng - aim) < -0.2 ? Math.PI : 0;
            double target = mAng + back;
            legAng += Math.atan2(Math.sin(target - legAng), Math.cos(target - legAng)) * 0.3;
            double prev = stride;
            stride += spd * 0.13;
            if (Math.floor(prev / Math.PI) != Math.floor(stride / Math.PI) && spd > 1.5) {
                double side = (Math.floor(stride / Math.PI) % 2 == 0) ? 1 : -1;
                dust(px + Math.cos(legAng + Math.PI / 2) * 5 * side, py + Math.sin(legAng + Math.PI / 2) * 5 * side, 2);
            }
        } else stride += (Math.round(stride / Math.PI) * Math.PI - stride) * 0.25;
        if (recoil > 0) recoil = recoil < 0.2 ? 0 : recoil * 0.72;
        if (flinch > 0) flinch = Math.max(0, flinch - 0.08);

        // ---- weapons ----
        if (shootCool > 0) shootCool--;
        if (mouseDown && shootCool == 0 && shT <= 0 && reloadT <= 0 && !sprinting && searching == null) {
            if (mag > 0) {
                double spread = adT > 0 ? 0.03 : 0.08 + Math.min(spd, 3.4) * 0.025;
                fireBullet(px + Math.cos(aim) * 26, py + Math.sin(aim) * 26, aim + (rnd.nextDouble() - 0.5) * spread, 12, true, false, RIFLE_DMG);
                mag--;
                shootCool = adT > 0 ? 6 : 8;
                recoil = Math.max(recoil, 3.2);
                flashT = Math.max(flashT, 2);
                pvx -= Math.cos(aim) * 0.12; pvy -= Math.sin(aim) * 0.12;
                noise(px, py, 520);
                burst(px + Math.cos(aim) * 30, py + Math.sin(aim) * 30, new Color(255, 220, 120), 2);
            } else { startReload(); shootCool = 12; }
        }
        if (revQueued) { revQueued = false; tryRevolver(); }

        // ---- searching ----
        if (searching != null) {
            if (!keys[KeyEvent.VK_E] || grabber != null || Math.hypot(searching.x - px, searching.y - py) > 55) searching = null;
            else {
                searchT += dt;
                if (searchT >= SEARCH_TIME) { Loot l = searching; searching = null; resolveLoot(l); }
            }
        }

        updateNpcs(dt);
        for (Enemy e : enemies) {
            updateEnemy(e);
            if (!e.dormant && !e.grabbing) { resolve(e.x, e.y, e.type == 2 ? 20 : 12, true); e.x = rx; e.y = ry; }
        }
        if (gameOver) return;
        for (int i = 0; i < enemies.size(); i++) {
            Enemy a = enemies.get(i);
            if (a.dormant) continue;
            for (int j = i + 1; j < enemies.size(); j++) {
                Enemy b = enemies.get(j);
                if (b.dormant) continue;
                double ddx = b.x - a.x, ddy = b.y - a.y;
                if (Math.abs(ddx) > 40 || Math.abs(ddy) > 40) continue;
                double d = Math.hypot(ddx, ddy), min = (a.type == 2 || b.type == 2) ? 36 : 22;
                if (!a.grabbing && !b.grabbing && d > 0.01 && d < min) {
                    double push = (min - d) / 2 / d * 0.3;
                    a.x -= ddx * push; a.y -= ddy * push;
                    b.x += ddx * push; b.y += ddy * push;
                }
            }
        }

        updateBullets();
        if (gameOver) return;

        for (Iterator<Enemy> it = enemies.iterator(); it.hasNext();) {
            Enemy e = it.next();
            if (e.hp <= 0) {
                it.remove();
                kills++;
                score += e.type == 0 ? 100 : e.type == 3 ? 120 : e.type == 1 ? 150 : 1000;
                burst(e.x, e.y, new Color(120, 20, 20), 16);
                addDecal(e.x, e.y, e.type == 2 ? 40 : 20 + rnd.nextInt(8), e.type == 1 ? new Color(70, 110, 20, 120) : new Color(90, 10, 10, 120));
                if (e.type == 2) { dropAt(e.x, e.y, 0); dropAt(e.x, e.y, 1); dropAt(e.x, e.y, 2); }
                else {
                    if (rnd.nextInt(100) < 6) dropAt(e.x, e.y, 0);
                    if (rnd.nextInt(100) < (mag + reserve < 40 ? 35 : 15)) dropAt(e.x, e.y, 1);
                    if (rnd.nextInt(100) < 20) dropAt(e.x, e.y, 2);
                }
            } else if (!e.dormant && !e.alert && Math.hypot(e.x - px, e.y - py) > 1700) it.remove();
        }

        for (Iterator<Pickup> it = pickups.iterator(); it.hasNext();) {
            Pickup p = it.next();
            if (--p.life <= 0) { it.remove(); continue; }
            if (Math.hypot(px - p.x, py - p.y) < 20) {
                if (p.kind == 0) hp = Math.min(100, hp + 25);
                else if (p.kind == 1) reserve += AMMO_BOX;
                else scrap += 15 + rnd.nextInt(16);
                burst(p.x, p.y, p.kind == 0 ? new Color(230, 60, 90) : new Color(200, 180, 90), 8);
                it.remove();
            }
        }
        for (Iterator<Particle> it = parts.iterator(); it.hasNext();) {
            Particle p = it.next();
            p.x += p.vx; p.y += p.vy; p.vx *= 0.94; p.vy *= 0.94;
            if (--p.life <= 0) it.remove();
        }

        // ---- the dead keep coming: spawn out of sight ----
        if (--spawnT <= 0) {
            spawnT = 30;
            int active = 0;
            for (Enemy e : enemies) if (!e.dormant) active++;
            int cap = Math.min(42, 14 + (int) (elapsed / 60) * 2);
            if (active < cap) {
                for (int t = 0; t < 15; t++) {
                    double a = rnd.nextDouble() * Math.PI * 2, d = 700 + rnd.nextDouble() * 450;
                    double x = px + Math.cos(a) * d, y = py + Math.sin(a) * d;
                    if (!freeAt(x, y, 18, true)) continue;
                    int type = randomType();
                    spawnEnemyAt(type, x, y);
                    if (type == 2) msg("Something big is moving out there...");
                    break;
                }
            }
        }

        // ---- the camp: autosave when you arrive ----
        boolean nowInCamp = inCamp();
        if (nowInCamp && !wasInCamp) saveGame(false);
        wasInCamp = nowInCamp;

        if (!won && rescued + lost >= TOTAL_SURVIVORS) {
            boolean anyFollowing = false;
            for (NPC n : npcs) if (n.role == SURVIVOR && n.state == FOLLOW) anyFollowing = true;
            if (!anyFollowing) { won = true; recordRun("dawn"); refreshTitle(); }
        }
    }

    void resolveLoot(Loot l) {
        l.searched = true;
        double v = rnd.nextDouble();
        if (l.kind == 1 && v < 0.08) {
            Enemy e = spawnEnemyAt(rnd.nextBoolean() ? 0 : 3, l.x, l.y);
            e.alert = true; e.rising = 18;
            shake = 10; flickT = 15;
            msg("Something was waiting inside the car!");
            return;
        }
        if (v < 0.40) { int a = 12 + rnd.nextInt(19); reserve += a; msg("Found " + a + " rounds."); }
        else if (v < 0.65) { int s = 15 + rnd.nextInt(41); scrap += s; msg("Found " + s + " scrap."); }
        else if (v < 0.78) { dropAt(px, py, 0); msg("Found a medkit."); }
        else msg(l.kind == 1 ? "The trunk is empty." : "Nothing useful.");
    }

    void updateNpcs(double dt) {
        for (Iterator<NPC> it = npcs.iterator(); it.hasNext();) {
            NPC n = it.next();
            n.anim += 0.05;
            if (n.callT > 0) n.callT--;
            if (n.flash > 0) n.flash--;
            if (n.role != SURVIVOR) { n.ang = Math.atan2(CAMP_Y - n.y, CAMP_X - n.x); continue; }
            double dp = Math.hypot(px - n.x, py - n.y);
            if (n.state == WAITING) {
                if (dp < 200) n.ang = Math.atan2(py - n.y, px - n.x);
                if (!n.met && dp < 560 && n.callT <= 0 && rnd.nextDouble() < 0.006) { n.callT = 110; n.known = true; }
            } else if (n.state == FOLLOW) {
                n.ang = Math.atan2(py - n.y, px - n.x);
                double mAng = n.ang;
                if (n.detourT > 0) { n.detourT--; mAng = n.detourAng; }
                if (dp > 55) {
                    double sp = dp > 160 ? 3.9 : 3.0;
                    n.x += Math.cos(mAng) * sp; n.y += Math.sin(mAng) * sp;
                    n.anim += 0.15;
                }
                resolve(n.x, n.y, 11, false); n.x = rx; n.y = ry;
                if (++n.stuckCheck >= 40) {
                    if (dp > 80 && Math.hypot(n.x - n.lastX, n.y - n.lastY) < 10) { n.detourT = 45; n.detourAng = n.ang + (rnd.nextBoolean() ? 1.6 : -1.6); }
                    n.lastX = n.x; n.lastY = n.y; n.stuckCheck = 0;
                }
                if (n.armed && --n.shootCd <= 0) {
                    Enemy best = null; double bd = 240;
                    for (Enemy e : enemies) {
                        if (e.dormant || e.down > 0 || e.rising > 0) continue;
                        double d = Math.hypot(e.x - n.x, e.y - n.y);
                        if (d < bd) { bd = d; best = e; }
                    }
                    if (best != null) {
                        double a = Math.atan2(best.y - n.y, best.x - n.x);
                        n.ang = a;
                        fireBullet(n.x + Math.cos(a) * 14, n.y + Math.sin(a) * 14, a + (rnd.nextDouble() - 0.5) * 0.12, 12, true, false, 2);
                        noise(n.x, n.y, 400);
                        n.flash = 4; n.shootCd = 50 + rnd.nextInt(25);
                    } else n.shootCd = 10;
                }
                if (n.bitten) {
                    n.bittenT -= dt;
                    if ((tick + n.seed) % 160 == 0) burst(n.x + Math.cos(n.ang) * 8, n.y + Math.sin(n.ang) * 8, new Color(120, 130, 90), 3);
                    if (n.bittenT < 35 && !n.warned) { n.warned = true; msg(n.name + " looks pale and feverish... get them to the medic, fast."); }
                    if (n.bittenT <= 0) {
                        Enemy z = spawnEnemyAt(0, n.x, n.y);
                        z.alert = true; z.rising = 30;
                        lost++; shake = 8;
                        n.state = DEAD;
                        msg(n.name + " has turned!");
                        it.remove();
                        continue;
                    }
                }
                if (n.hp <= 0) {
                    lost++;
                    n.state = DEAD;
                    addDecal(n.x, n.y, 20, new Color(90, 10, 10, 140));
                    burst(n.x, n.y, new Color(140, 20, 20), 14);
                    msg(n.name + " is dead.");
                    it.remove();
                    continue;
                }
                if (Math.hypot(n.x - CAMP_X, n.y - CAMP_Y) < CAMP_R - 20) {
                    n.state = SAFE; rescued++; score += 500; scrap += 50; reserve += 20;
                    double a = rnd.nextDouble() * Math.PI * 2, rr = 60 + rnd.nextDouble() * 120;
                    n.homeX = CAMP_X + Math.cos(a) * rr; n.homeY = CAMP_Y + Math.sin(a) * rr;
                    msg(n.name + " is safe at the camp.  (+50 scrap, +20 rounds)");
                    if (n.bitten) { n.bitten = false; msg("Dr. Hale treats " + n.name + "'s bite just in time."); }
                    if (inCamp()) saveGame(false);
                }
            } else {                                                      // SAFE: drift around the camp
                double d = Math.hypot(n.homeX - n.x, n.homeY - n.y);
                if (d > 4) { n.ang = Math.atan2(n.homeY - n.y, n.homeX - n.x); n.x += Math.cos(n.ang) * 1.2; n.y += Math.sin(n.ang) * 1.2; n.anim += 0.1; }
                else if (rnd.nextDouble() < 0.003) {
                    double a = rnd.nextDouble() * Math.PI * 2, rr = 60 + rnd.nextDouble() * 120;
                    n.homeX = CAMP_X + Math.cos(a) * rr; n.homeY = CAMP_Y + Math.sin(a) * rr;
                } else n.ang = Math.atan2(CAMP_Y - n.y, CAMP_X - n.x);
            }
        }
    }

    void updateEnemy(Enemy e) {
        if (e.hit > 0) e.hit--;
        if (e.dormant) {                                                   // playing dead
            if (Math.hypot(px - e.x, py - e.y) < 70 || e.hp < e.maxHp) {
                e.dormant = false; e.rising = 40;
                shake = Math.max(shake, 6);
                burst(e.x, e.y, new Color(90, 15, 15), 10);
            }
            return;
        }
        if (e.rising > 0) {
            if (--e.rising == 0) { e.alert = true; e.wind = 8; e.lungeCd = 0; }
            return;
        }
        e.x += e.kx; e.y += e.ky;
        e.kx *= 0.88; e.ky *= 0.88;
        if (e.down > 0) { e.down--; return; }
        if (e.stun > 0) { e.stun--; return; }

        double ang = Math.atan2(py - e.y, px - e.x), dist = Math.hypot(px - e.x, py - e.y);
        boolean brute = e.type == 2;
        e.anim += 0.15;
        if (e.atk > 0) e.atk--;

        if (!e.alert) {
            if (dist < 110 || (torchI > 0.3 && inTorch(e.x, e.y))) e.alert = true;
        } else if (dist > 1100 && !e.grabbing) e.alert = false;
        if (!e.alert) {
            if (--e.wanderT <= 0) { e.wanderAng = rnd.nextDouble() * Math.PI * 2; e.wanderT = 100 + rnd.nextInt(160); }
            e.ang = e.wanderAng;
            e.x += Math.cos(e.wanderAng) * 0.35; e.y += Math.sin(e.wanderAng) * 0.35;
            e.anim -= 0.1;
            return;
        }
        e.ang = ang;

        if (e.grabbing) {
            double hold = brute ? 30 : 20;
            e.x = px - Math.cos(e.ang) * hold; e.y = py - Math.sin(e.ang) * hold;
            return;
        }
        if (e.wind > 0) {
            if (--e.wind <= 0) { e.lunge = brute ? 16 : 14; e.lungeAng = ang; }
            return;
        }
        if (e.lunge > 0) {
            e.lunge--;
            double ls = brute ? 7 : e.type == 3 ? 10 : 9;
            e.x += Math.cos(e.lungeAng) * ls; e.y += Math.sin(e.lungeAng) * ls;
            if (dist < (brute ? 44 : 26)) {
                e.lunge = 0;
                if (shieldBlocks(Math.atan2(e.y - py, e.x - px))) {
                    double f = brute ? 3 : 8;
                    e.kx = -Math.cos(e.lungeAng) * f; e.ky = -Math.sin(e.lungeAng) * f;
                    e.stun = brute ? 25 : 50; e.lungeCd = 90;
                    pvx += Math.cos(e.lungeAng) * (brute ? 4 : 1.5); pvy += Math.sin(e.lungeAng) * (brute ? 4 : 1.5);
                    blockSpark((e.x + px) / 2, (e.y + py) / 2);
                } else if (grabber == null) startGrab(e, ang, 3);
                else { e.stun = 20; e.lungeCd = 60; }
            } else if (e.lunge <= 0) { e.stun = 35; e.lungeCd = 90; }
            return;
        }

        if (e.type != 1) {                                                 // go for a survivor if one is closer
            NPC tn = null; double td = dist;
            for (NPC n : npcs) {
                if (n.role != SURVIVOR || n.state != FOLLOW) continue;
                double d = Math.hypot(n.x - e.x, n.y - e.y);
                if (d < td && d < 170) { td = d; tn = n; }
            }
            if (tn != null) {
                double a = Math.atan2(tn.y - e.y, tn.x - e.x);
                e.ang = a;
                double sp = speedOf(e);
                if (td > 20) { e.x += Math.cos(a) * sp; e.y += Math.sin(a) * sp; }
                if (td < 26 && e.atk <= 0) {
                    tn.hp -= brute ? 20 : e.type == 0 ? 8 : 6;
                    e.atk = 50;
                    burst(tn.x, tn.y, new Color(150, 20, 20), 8);
                }
                return;
            }
        }

        double mAng = ang;                                                 // chase, detouring around walls
        if (e.detourT > 0) { e.detourT--; mAng = e.detourAng; }
        if (++e.stuckCheck >= 40) {
            if (dist > 45 && Math.hypot(e.x - e.lastX, e.y - e.lastY) < 8) { e.detourT = 45; e.detourAng = ang + (rnd.nextBoolean() ? 1.6 : -1.6); }
            e.lastX = e.x; e.lastY = e.y; e.stuckCheck = 0;
        }
        if (e.type == 0 || e.type == 3) {
            double sp = speedOf(e);
            if (dist > 22) { e.x += Math.cos(mAng) * sp; e.y += Math.sin(mAng) * sp; }
            if (dist < 28 && e.atk <= 0) { melee(e, e.type == 0 ? 12 : 9, ang); e.atk = e.type == 0 ? 50 : 38; }
        } else if (e.type == 1) {
            double want = 240, sp = 1.3;
            if (dist > want) { e.x += Math.cos(mAng) * sp; e.y += Math.sin(mAng) * sp; }
            else if (dist < want - 70) { e.x -= Math.cos(ang) * sp; e.y -= Math.sin(ang) * sp; }
            else { e.x += Math.cos(ang + Math.PI / 2) * sp * 0.7; e.y += Math.sin(ang + Math.PI / 2) * sp * 0.7; }
            if (dist < 28 && e.atk <= 0) { melee(e, 8, ang); e.atk = 50; }
            if (--e.cool <= 0 && dist < 420) {
                fireBullet(e.x, e.y, ang + (rnd.nextDouble() - 0.5) * 0.25, 4.6, false, false, 10);
                e.cool = Math.max(65, 130 - danger() * 4) + rnd.nextInt(50);
            }
        } else {
            if (dist > 40) { e.x += Math.cos(mAng) * speedOf(e); e.y += Math.sin(mAng) * speedOf(e); }
            if (dist < 50 && e.atk <= 0) { melee(e, 30, ang); e.atk = 70; }
            if (--e.cool <= 0 && dist > 110 && dist < 450) {
                for (int i = -2; i <= 2; i++) fireBullet(e.x, e.y, ang + i * 0.2, 4.2, false, false, 12);
                e.cool = 200;
            }
        }
        if (e.lungeCd > 0) e.lungeCd--;
        else if (grabber == null && dist > (brute ? 52 : 34) && dist < (brute ? 120 : 85)) {
            e.lungeCd = 90;
            double ch = e.type == 1 ? 0.25 : brute ? 0.35 : LUNGE_CHANCE;
            if (rnd.nextDouble() < ch) e.wind = brute ? 28 : 18;
        }
    }

    double speedOf(Enemy e) {
        int d = danger();
        switch (e.type) {
            case 0: return 1.05 + Math.min(d * 0.035, 0.7);
            case 3: return 2.4 + Math.min(d * 0.045, 0.9);
            case 2: return 1.0;
            default: return 1.3;
        }
    }

    void updateBullets() {
        for (Iterator<Bullet> it = bullets.iterator(); it.hasNext();) {
            Bullet b = it.next();
            b.x += b.vx; b.y += b.vy; b.life--;
            if (b.life <= 0 || b.x < 0 || b.y < 0 || b.x > WW || b.y > WH) { it.remove(); continue; }
            if (blocked(b.x, b.y)) {
                burst(b.x, b.y, b.friendly ? new Color(200, 190, 160) : new Color(120, 200, 40), 3);
                it.remove();
                continue;
            }
            if (b.friendly) {
                for (Enemy e : enemies) {
                    double r = e.type == 2 ? 28 : 16;
                    if (Math.abs(b.x - e.x) < r && Math.abs(b.y - e.y) < r && Math.hypot(b.x - e.x, b.y - e.y) < r) {
                        e.hp -= b.dmg; e.hit = 5;
                        burst(b.x, b.y, new Color(110, 20, 20), b.special ? 8 : 3);
                        if (b.special && !e.dormant) {
                            double ka = Math.atan2(b.vy, b.vx);
                            if (e.type == 2) {
                                e.kx = Math.cos(ka) * 2; e.ky = Math.sin(ka) * 2;
                                e.stun = Math.max(e.stun, 45);
                            } else {
                                e.kx = Math.cos(ka) * 9; e.ky = Math.sin(ka) * 9;
                                if (rnd.nextDouble() < 0.55) e.down = 240; else e.stun = 100;
                            }
                            e.wind = 0; e.lunge = 0;
                            shake = Math.max(shake, 4);
                        }
                        e.alert = true;
                        it.remove();
                        break;
                    }
                }
            } else {
                if (Math.hypot(b.x - CAMP_X, b.y - CAMP_Y) < CAMP_R) { it.remove(); continue; }   // camp barricade
                double d = Math.hypot(b.x - px, b.y - py);
                if (d < 24 && shieldBlocks(Math.atan2(b.y - py, b.x - px))) { blockSpark(b.x, b.y); it.remove(); continue; }
                if (d < 14) {
                    hurtPlayer(b.dmg, Math.atan2(b.vy, b.vx));
                    burst(b.x, b.y, new Color(120, 200, 40), 5);
                    it.remove();
                    if (gameOver) return;
                    continue;
                }
                for (NPC n : npcs) {
                    if (n.role == SURVIVOR && n.state == FOLLOW && Math.hypot(b.x - n.x, b.y - n.y) < 13) {
                        n.hp -= b.dmg;
                        burst(b.x, b.y, new Color(120, 200, 40), 5);
                        it.remove();
                        break;
                    }
                }
            }
        }
    }

    // =====================================================================
    //  RENDERING
    // =====================================================================
    boolean inView(double x, double y, double m) {
        return x > camX - m && x < camX + W + m && y > camY - m && y < camY + H + m;
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (screen == TITLE) { drawTitle(g); return; }
        if (screen == HISTORY) { drawHistory(g); return; }

        AffineTransform saved = g.getTransform();
        int sx = 0, sy = 0;
        if (shake > 0) { sx = rnd.nextInt(7) - 3; sy = rnd.nextInt(7) - 3; }
        g.translate(sx - camX, sy - camY);

        drawGround(g);
        for (Decal d : decals) {
            if (!inView(d.x, d.y, 50)) continue;
            g.setColor(d.c);
            g.fill(new Ellipse2D.Double(d.x - d.r, d.y - d.r * 0.7, d.r * 2, d.r * 1.4));
        }
        drawCamp(g);
        for (Corpse c : corpses) if (inView(c.x, c.y, 40)) drawCorpse(g, c.x, c.y, c.ang, c.c, 0);
        for (Enemy e : enemies) if ((e.dormant || e.rising > 0) && inView(e.x, e.y, 40))
            drawCorpse(g, e.x, e.y, e.ang, bodyColor(e.type), e.rising > 0 ? 1.5 : 0);
        for (Loot l : loots) if (l.kind == 0 && inView(l.x, l.y, 30)) drawCrate(g, l);
        for (Tree t : trees) if (inView(t.x, t.y, 20)) { g.setColor(new Color(45, 32, 22)); g.fill(new Ellipse2D.Double(t.x - 6, t.y - 6, 12, 12)); }
        for (Car c : cars) if (inView(c.x, c.y, 60)) drawCar(g, c);
        for (Building b : buildings) if (inView(b.x + b.w / 2, b.y + b.h / 2, Math.max(b.w, b.h))) drawBuilding(g, b);
        for (Lamp l : lamps) if (inView(l.x, l.y, 20)) {
            g.setColor(new Color(20, 20, 22)); g.fill(new Ellipse2D.Double(l.x - 5, l.y - 5, 10, 10));
            g.setColor(new Color(90, 90, 80)); g.fill(new Ellipse2D.Double(l.x - 3, l.y - 3, 6, 6));
        }
        for (Pickup p : pickups) if (inView(p.x, p.y, 20)) drawPickup(g, p);
        for (Particle p : parts) {
            if (!inView(p.x, p.y, 10)) continue;
            g.setColor(new Color(p.c.getRed(), p.c.getGreen(), p.c.getBlue(), Math.min(255, p.life * 14)));
            g.fill(new Ellipse2D.Double(p.x - 2, p.y - 2, 4, 4));
        }
        for (Enemy e : enemies) if (!e.dormant && e.rising <= 0 && e.down > 0 && inView(e.x, e.y, 40)) drawZombie(g, e);
        for (Enemy e : enemies) if (!e.dormant && e.rising <= 0 && e.down <= 0 && inView(e.x, e.y, 40)) drawZombie(g, e);
        for (NPC n : npcs) if (inView(n.x, n.y, 30)) drawNpc(g, n);
        if (!gameOver && (invuln == 0 || (tick / 3) % 2 == 0)) drawPlayer(g);
        for (Bullet b : bullets) if (inView(b.x, b.y, 20)) drawBullet(g, b);
        for (Tree t : trees) if (inView(t.x, t.y, 50)) drawCanopy(g, t);
        g.setTransform(saved);

        drawDarkness(g, sx, sy);
        g.translate(sx - camX, sy - camY);
        drawInTheDark(g);
        g.setTransform(saved);

        drawGrain(g);
        if (adT > 0 || adCrash > 0) drawAdrenaline(g);
        if (hp < 35 && !gameOver) drawLowHealth(g);
        drawHud(g);
        drawCampArrow(g);
        if (grabber != null && !gameOver) drawGrab(g);
        if (dlgNpc != null) drawDialogue(g);
        drawCrosshair(g);
        if (paused) drawPause(g);
        if (gameOver) drawEnd(g, false);
        else if (won) drawEnd(g, true);
    }

    void drawGround(Graphics2D g) {
        double vx0 = camX - 60, vy0 = camY - 60, vx1 = camX + W + 60, vy1 = camY + H + 60;
        g.setColor(new Color(22, 28, 22));
        g.fill(new Rectangle2D.Double(vx0, vy0, vx1 - vx0, vy1 - vy0));
        for (Block b : blocks) {
            if (b.x > vx1 || b.x + b.w < vx0 || b.y > vy1 || b.y + b.h < vy0) continue;
            g.setColor(b.kind == 0 ? new Color(36, 38, 37) : b.kind == 1 ? new Color(19, 26, 19) : b.kind == 2 ? new Color(28, 34, 25) : new Color(26, 31, 24));
            g.fill(new Rectangle2D.Double(b.x, b.y, b.w, b.h));
            if (b.kind == 0) {
                g.setColor(new Color(52, 52, 49));
                g.setStroke(new BasicStroke(14f));
                g.draw(new Rectangle2D.Double(b.x + 7, b.y + 7, b.w - 14, b.h - 14));
            }
        }
        g.setColor(new Color(31, 33, 33));
        for (int c : ROADS) {
            g.fill(new Rectangle2D.Double(c - ROAD_W / 2.0, vy0, ROAD_W, vy1 - vy0));
            g.fill(new Rectangle2D.Double(vx0, c - ROAD_W / 2.0, vx1 - vx0, ROAD_W));
        }
        g.setColor(new Color(64, 64, 60));
        for (int c : ROADS) {
            g.fill(new Rectangle2D.Double(c - ROAD_W / 2.0 - 3, vy0, 3, vy1 - vy0));
            g.fill(new Rectangle2D.Double(c + ROAD_W / 2.0, vy0, 3, vy1 - vy0));
            g.fill(new Rectangle2D.Double(vx0, c - ROAD_W / 2.0 - 3, vx1 - vx0, 3));
            g.fill(new Rectangle2D.Double(vx0, c + ROAD_W / 2.0, vx1 - vx0, 3));
        }
        g.setColor(new Color(105, 94, 48));
        for (int c : ROADS) {
            for (double y = Math.floor(vy0 / 80) * 80; y < vy1; y += 80) if (!nearRoad(y + 32, 0)) g.fill(new Rectangle2D.Double(c - 3, y + 10, 6, 44));
            for (double x = Math.floor(vx0 / 80) * 80; x < vx1; x += 80) if (!nearRoad(x + 32, 0)) g.fill(new Rectangle2D.Double(x + 10, c - 3, 44, 6));
        }
        g.setStroke(new BasicStroke(1.4f));
        for (float[] d : details) {
            if (d[0] < vx0 || d[0] > vx1 || d[1] < vy0 || d[1] > vy1) continue;
            if (d[2] == 0) { g.setColor(new Color(20, 22, 21)); g.draw(new Line2D.Float(d[0], d[1], d[0] + d[3], d[1] + d[4])); }
            else {
                g.setColor(new Color(34, 46, 30));
                g.draw(new Line2D.Float(d[0], d[1], d[0] - 2, d[1] - 6));
                g.draw(new Line2D.Float(d[0], d[1], d[0] + 3, d[1] - 5));
            }
        }
    }

    void drawCamp(Graphics2D g) {
        if (!inView(CAMP_X, CAMP_Y, CAMP_R + 40)) return;
        g.setColor(new Color(44, 38, 30));
        g.fill(new Ellipse2D.Double(CAMP_X - CAMP_R, CAMP_Y - CAMP_R, CAMP_R * 2, CAMP_R * 2));
        for (int i = 0; i < 4; i++) {
            double a = 0.6 + i * 1.55;
            AffineTransform o = g.getTransform();
            g.translate(CAMP_X + Math.cos(a) * 160, CAMP_Y + Math.sin(a) * 160);
            g.rotate(a);
            g.setColor(new Color(0, 0, 0, 90)); g.fill(new Rectangle2D.Double(-22, -16, 50, 38));
            g.setColor(i % 2 == 0 ? new Color(85, 90, 70) : new Color(95, 80, 60)); g.fill(new Rectangle2D.Double(-25, -18, 50, 36));
            g.setColor(new Color(60, 62, 50)); g.setStroke(new BasicStroke(2f)); g.draw(new Line2D.Double(-25, 0, 25, 0));
            g.setTransform(o);
        }
        g.setColor(new Color(80, 60, 35));
        g.fill(new Rectangle2D.Double(CAMP_X + 110, CAMP_Y - 15, 18, 18));
        g.fill(new Rectangle2D.Double(CAMP_X + 112, CAMP_Y + 26, 16, 16));
        g.setColor(new Color(60, 30, 20));
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(CAMP_X - 12, CAMP_Y - 6, CAMP_X + 12, CAMP_Y + 6));
        g.draw(new Line2D.Double(CAMP_X - 12, CAMP_Y + 6, CAMP_X + 12, CAMP_Y - 6));
        for (int i = 0; i < 4; i++) {
            double fr = 9 - i * 2 + rnd.nextDouble() * 3;
            g.setColor(i == 0 ? new Color(200, 70, 20, 200) : i == 1 ? new Color(240, 130, 30, 220) : new Color(255, 210, 90, 230));
            g.fill(new Ellipse2D.Double(CAMP_X - fr + rnd.nextDouble() * 2 - 1, CAMP_Y - fr - i * 2, fr * 2, fr * 2));
        }
        g.setColor(new Color(85, 65, 40));
        g.setStroke(new BasicStroke(3f));
        for (int i = 0; i < 4; i++) {
            double a0 = i * Math.PI / 2 + 0.18, ext = Math.PI / 2 - 0.36;
            g.draw(new Arc2D.Double(CAMP_X - CAMP_R, CAMP_Y - CAMP_R, CAMP_R * 2, CAMP_R * 2, -Math.toDegrees(a0 + ext), Math.toDegrees(ext), Arc2D.OPEN));
            for (double a = a0; a <= a0 + ext; a += 0.12)
                g.fill(new Ellipse2D.Double(CAMP_X + Math.cos(a) * CAMP_R - 3, CAMP_Y + Math.sin(a) * CAMP_R - 3, 6, 6));
        }
    }

    void drawBuilding(Graphics2D g, Building b) {
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(new Rectangle2D.Double(b.x + 6, b.y + 8, b.w, b.h));
        g.setColor(new Color(38, 36, 34));
        g.fill(new Rectangle2D.Double(b.x, b.y, b.w, b.h));
        g.setColor(b.roof);
        g.fill(new Rectangle2D.Double(b.x + 4, b.y + 4, b.w - 8, b.h - 8));
        g.setColor(b.roof.darker());
        g.setStroke(new BasicStroke(2f));
        if (b.w > b.h) g.draw(new Line2D.Double(b.x + 6, b.y + b.h / 2, b.x + b.w - 6, b.y + b.h / 2));
        else g.draw(new Line2D.Double(b.x + b.w / 2, b.y + 6, b.x + b.w / 2, b.y + b.h - 6));
        g.setColor(new Color(70, 52, 32));
        for (double x = b.x + 14; x < b.x + b.w - 24; x += 38) g.fill(new Rectangle2D.Double(x, b.y + b.h - 3, 16, 3));
    }

    void drawCar(Graphics2D g, Car c) {
        AffineTransform o = g.getTransform();
        g.translate(c.x, c.y);
        if (c.h > c.w) g.rotate(Math.PI / 2);
        g.rotate(c.ang);
        double L = Math.max(c.w, c.h), S = Math.min(c.w, c.h);
        g.setColor(new Color(0, 0, 0, 90));
        g.fill(new RoundRectangle2D.Double(-L / 2 + 3, -S / 2 + 4, L, S, 10, 10));
        g.setColor(c.c);
        g.fill(new RoundRectangle2D.Double(-L / 2, -S / 2, L, S, 10, 10));
        g.setColor(new Color(25, 30, 35));
        g.fill(new RoundRectangle2D.Double(-14, -S / 2 + 4, 26, S - 8, 6, 6));
        g.setColor(new Color(15, 15, 15));
        g.fill(new Rectangle2D.Double(-L / 2, -4, 3, 8));
        g.setTransform(o);
    }

    void drawCrate(Graphics2D g, Loot l) {
        g.setColor(l.searched ? new Color(45, 35, 22) : new Color(78, 58, 34));
        g.fill(new Rectangle2D.Double(l.x - 9, l.y - 9, 18, 18));
        g.setColor(l.searched ? new Color(30, 24, 16) : new Color(55, 40, 22));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Rectangle2D.Double(l.x - 9, l.y - 9, 18, 18));
        if (!l.searched) { g.draw(new Line2D.Double(l.x - 9, l.y - 9, l.x + 9, l.y + 9)); g.draw(new Line2D.Double(l.x + 9, l.y - 9, l.x - 9, l.y + 9)); }
    }

    void drawCanopy(Graphics2D g, Tree t) {
        boolean under = Math.hypot(t.x - px, t.y - py) < 45;
        g.setColor(new Color(t.c.getRed(), t.c.getGreen(), t.c.getBlue(), under ? 110 : 238));
        for (int k = 0; k < 3; k++)
            g.fill(new Ellipse2D.Double(t.x + t.bx[k] - t.br[k], t.y + t.by[k] - t.br[k], t.br[k] * 2, t.br[k] * 2));
        g.setColor(new Color(t.c.getRed() + 10, t.c.getGreen() + 14, t.c.getBlue() + 6, under ? 60 : 160));
        g.fill(new Ellipse2D.Double(t.x + t.bx[0] - t.br[0] * 0.5 - 4, t.y + t.by[0] - t.br[0] * 0.5 - 4, t.br[0], t.br[0]));
    }

    /** A body on the ground. Real corpses and zombies playing dead look exactly the same. */
    void drawCorpse(Graphics2D g, double x, double y, double ang, Color body, double jitter) {
        AffineTransform o = g.getTransform();
        g.setColor(new Color(70, 8, 8, 110));
        g.fill(new Ellipse2D.Double(x - 16, y - 10, 34, 22));
        g.translate(x + (jitter > 0 ? rnd.nextDouble() * jitter * 2 - jitter : 0), y);
        g.rotate(ang);
        g.setColor(body.darker());
        g.fill(new Ellipse2D.Double(-16, -8, 28, 16));
        g.setColor(new Color(90, 110, 78));
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(-2, -7, -8, -15));
        g.draw(new Line2D.Double(2, 7, 10, 13));
        g.setColor(new Color(100, 125, 85));
        g.fill(new Ellipse2D.Double(8, -5, 10, 10));
        g.setTransform(o);
    }

    void drawHuman(Graphics2D g, double x, double y, double ang, Color jacket, Color hair, boolean armed, double t, boolean crouch) {
        AffineTransform o = g.getTransform();
        g.setColor(new Color(0, 0, 0, 100));
        g.fill(new Ellipse2D.Double(x - 9, y - 5, 22, 18));
        g.translate(x, y);
        if (crouch) { g.translate(Math.sin(t * 40) * 0.6, 0); g.scale(0.85, 0.85); }
        g.rotate(ang);
        if (armed) { g.setColor(new Color(30, 30, 32)); g.fill(new Rectangle2D.Double(9, 3, 11, 3)); }
        g.setColor(jacket);
        g.fill(new Ellipse2D.Double(-10, -12, 20, 24));
        g.setColor(jacket.darker());
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Ellipse2D.Double(-10, -12, 20, 24));
        double sw = Math.sin(t * 6) * 2;
        g.setColor(jacket);
        g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(1, -9, 9 + sw, -6));
        g.draw(new Line2D.Double(1, 9, 9 - sw, 6));
        g.setColor(new Color(215, 175, 140));
        g.fill(new Ellipse2D.Double(-5.5, -5.5, 11, 11));
        g.setColor(hair);
        g.fill(new Arc2D.Double(-6.5, -6.5, 13, 13, 90, 180, Arc2D.PIE));
        g.setTransform(o);
    }

    void drawNpc(Graphics2D g, NPC n) {
        drawHuman(g, n.x, n.y, n.ang, n.jacket, n.hair, n.armed || n.role == LEADER, n.anim, n.role == SURVIVOR && n.state == WAITING);
        if (n.flash > 0) {
            g.setColor(new Color(255, 220, 120, 200));
            g.fill(new Ellipse2D.Double(n.x + Math.cos(n.ang) * 22 - 4, n.y + Math.sin(n.ang) * 22 - 4, 8, 8));
        }
        if (n.role == SURVIVOR && n.state == FOLLOW && n.hp < 30) {
            g.setColor(new Color(0, 0, 0, 150)); g.fill(new Rectangle2D.Double(n.x - 13, n.y - 22, 26, 4));
            g.setColor(new Color(90, 170, 90)); g.fill(new Rectangle2D.Double(n.x - 13, n.y - 22, 26 * Math.max(0, n.hp) / 30.0, 4));
        }
    }

    // ---- lighting ----
    double lampLevel(Lamp l) {
        if (!l.broken) return 0.75 + Math.sin(tick * 0.05 + l.phase) * 0.03;
        int phase = (tick / 7 + l.phase) % 53;
        if (phase < 3 || (phase > 20 && phase < 22) || (phase > 30 && phase < 44)) return 0;
        return 0.6 + rnd.nextDouble() * 0.15;
    }

    void drawDarkness(Graphics2D g, int sx, int sy) {
        Graphics2D d = dark.createGraphics();
        d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        d.setComposite(AlphaComposite.Src);
        d.setColor(new Color(2, 3, 8, DARK_ALPHA));
        d.fillRect(0, 0, W, H);
        d.translate(sx - camX, sy - camY);
        d.setComposite(AlphaComposite.DstOut);                           // every light erases some darkness
        for (Lamp l : lamps) {
            if (!inView(l.x, l.y, 150)) continue;
            double li = lampLevel(l);
            if (li > 0) light(d, l.x, l.y, 135, (int) (175 * li));
        }
        if (inView(CAMP_X, CAMP_Y, 400)) light(d, CAMP_X, CAMP_Y, 300 + rnd.nextDouble() * 18, 225);
        for (NPC n : npcs) {
            if (!inView(n.x, n.y, 80)) continue;
            if (n.role == SURVIVOR && n.state == WAITING) light(d, n.x, n.y, 34 + rnd.nextDouble() * 6, 120);
            else if (n.role == SURVIVOR && n.state == FOLLOW) light(d, n.x, n.y, 42, 100);
            if (n.flash > 0) light(d, n.x, n.y, 120, 150);
        }
        if (!gameOver) {
            light(d, px, py, AMBIENT_R, 150);
            if (torchI > 0.02) {
                double ox = px + Math.cos(aim) * 14, oy = py + Math.sin(aim) * 14;
                cone(d, ox, oy, torchRange * 1.05, TORCH_HALF * 1.6, (int) (110 * torchI));
                cone(d, ox, oy, torchRange, TORCH_HALF, (int) (238 * torchI));
            }
            if (flashT > 0) light(d, px + Math.cos(aim) * 30, py + Math.sin(aim) * 30, 200, Math.min(255, 45 * flashT));
        }
        for (Bullet b : bullets) if (!b.friendly && inView(b.x, b.y, 30)) light(d, b.x, b.y, 26, 110);
        d.dispose();
        g.drawImage(dark, 0, 0, null);
        if (!gameOver && torchI > 0.02) {
            AffineTransform o = g.getTransform();
            g.translate(sx - camX, sy - camY);
            double ox = px + Math.cos(aim) * 14, oy = py + Math.sin(aim) * 14;
            g.setColor(new Color(255, 215, 150, (int) (16 * torchI)));
            g.fill(coneShape(ox, oy, torchRange, TORCH_HALF));
            g.setTransform(o);
        }
    }

    void light(Graphics2D d, double x, double y, double r, int a) {
        a = Math.max(0, Math.min(255, a));
        RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float((float) x, (float) y), (float) r,
                new float[]{0f, 1f}, new Color[]{new Color(0, 0, 0, a), new Color(0, 0, 0, 0)});
        d.setPaint(rg);
        d.fill(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
    }

    Shape coneShape(double x, double y, double r, double half) {
        return new Arc2D.Double(x - r, y - r, r * 2, r * 2, -Math.toDegrees(aim + half), Math.toDegrees(half * 2), Arc2D.PIE);
    }

    void cone(Graphics2D d, double x, double y, double r, double half, int a) {
        a = Math.max(0, Math.min(255, a));
        RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float((float) x, (float) y), (float) r,
                new float[]{0f, 0.55f, 1f}, new Color[]{new Color(0, 0, 0, a), new Color(0, 0, 0, (int) (a * 0.8)), new Color(0, 0, 0, 0)});
        d.setPaint(rg);
        d.fill(coneShape(x, y, r, half));
    }

    /** Drawn over the darkness: glowing eyes, acid, warnings, voices, prompts. */
    void drawInTheDark(Graphics2D g) {
        for (Enemy e : enemies) {
            if (e.dormant || e.down > 0 || !inView(e.x, e.y, 30)) continue;
            double s = e.type == 2 ? 1.6 : 1.0;
            double c = Math.cos(e.ang), sn = Math.sin(e.ang);
            Color eye = e.type == 3 ? new Color(255, 50, 30) : e.type == 1 ? new Color(170, 255, 60)
                    : e.type == 2 ? new Color(255, 130, 20) : new Color(255, 205, 50);
            boolean blink = ((tick + (int) (e.anim * 40)) % 200) < 6 || (e.rising > 0 && (tick / 4) % 2 == 0);
            if (!blink) {
                for (int side = -1; side <= 1; side += 2) {
                    double ex = e.x + s * (c * 5.5 - sn * 2.5 * side), ey = e.y + s * (sn * 5.5 + c * 2.5 * side);
                    g.setColor(new Color(eye.getRed(), eye.getGreen(), eye.getBlue(), 45));
                    g.fill(new Ellipse2D.Double(ex - 5, ey - 5, 10, 10));
                    g.setColor(eye);
                    g.fill(new Ellipse2D.Double(ex - 1.6, ey - 1.6, 3.2, 3.2));
                }
            }
            if (e.type == 1 && e.rising <= 0) {
                int a = (int) (35 + 20 * Math.sin(e.anim * 1.5));
                g.setColor(new Color(150, 230, 50, a));
                g.fill(new Ellipse2D.Double(e.x - c * 11 - 9, e.y - sn * 11 - 9, 18, 18));
            }
            if (e.wind > 0 || e.rising > 0) {
                g.setFont(new Font("Serif", Font.BOLD, 22));
                g.setColor(new Color(200, 20, 20, (tick / 3) % 2 == 0 ? 255 : 150));
                g.drawString("!", (int) e.x - 4, (int) (e.y - 20 * s));
            }
            if (e.stun > 0) drawStars(g, e.x, e.y - 18 * s);
        }
        for (Bullet b : bullets) {
            if (b.friendly || !inView(b.x, b.y, 20)) continue;
            g.setColor(new Color(150, 230, 50, 70));
            g.fill(new Ellipse2D.Double(b.x - 9, b.y - 9, 18, 18));
        }
        for (Pickup p : pickups) if (inView(p.x, p.y, 10) && (tick + (int) p.x) % 90 < 8) {
            g.setColor(new Color(255, 255, 230, 160));
            g.fill(new Ellipse2D.Double(p.x - 2, p.y - 2, 4, 4));
        }
        for (Loot l : loots) if (!l.searched && inView(l.x, l.y, 10) && Math.hypot(l.x - px, l.y - py) < 450 && (tick + (int) l.y) % 120 < 6) {
            g.setColor(new Color(255, 245, 200, 130));
            g.fill(new Ellipse2D.Double(l.x - 2, l.y - 2, 4, 4));
        }
        for (NPC n : npcs) {
            if (!inView(n.x, n.y, 60)) continue;
            if (n.callT > 0) {
                g.setFont(new Font("Serif", Font.ITALIC, 15));
                String t = CALLS[n.seed % CALLS.length];
                g.setColor(new Color(230, 220, 200, Math.min(255, n.callT * 4)));
                g.drawString(t, (int) n.x - g.getFontMetrics().stringWidth(t) / 2, (int) n.y - 22 - (110 - n.callT) / 8);
            }
            if ((n.role != SURVIVOR || n.state != WAITING || n.met) && Math.hypot(n.x - px, n.y - py) < 220) {
                g.setFont(new Font("SansSerif", Font.PLAIN, 11));
                g.setColor(new Color(200, 200, 190, 170));
                g.drawString(n.name, (int) n.x - g.getFontMetrics().stringWidth(n.name) / 2, (int) n.y + 26);
            }
        }
        if (dlgNpc == null && !gameOver && !won && grabber == null && !paused) {
            NPC n = nearestNpc(60);
            String prompt = null; double tx = 0, ty = 0;
            if (n != null) { prompt = "[E] Talk to " + (n.met || n.role != SURVIVOR ? n.name : "stranger"); tx = n.x; ty = n.y; }
            else {
                Loot l = nearestLoot(48);
                if (l != null) { prompt = "Hold [E] Search " + (l.kind == 1 ? "trunk" : "crate"); tx = l.x; ty = l.y; }
            }
            if (prompt != null) {
                g.setFont(new Font("SansSerif", Font.BOLD, 12));
                int w = g.getFontMetrics().stringWidth(prompt);
                g.setColor(new Color(0, 0, 0, 170));
                g.fill(new RoundRectangle2D.Double(tx - w / 2.0 - 6, ty - 46, w + 12, 18, 6, 6));
                g.setColor(new Color(235, 225, 190));
                g.drawString(prompt, (int) (tx - w / 2.0), (int) ty - 33);
            }
        }
        if (searching != null) {
            g.setColor(new Color(230, 200, 120));
            g.setStroke(new BasicStroke(3f));
            g.draw(new Arc2D.Double(px - 20, py - 20, 40, 40, 90, -360 * Math.min(1, searchT / SEARCH_TIME), Arc2D.OPEN));
        }
    }

    void drawGrain(Graphics2D g) {
        for (int i = 0; i < 500; i++) {
            int v = rnd.nextInt(80);
            g.setColor(new Color(v, v, v, 28));
            g.fillRect(rnd.nextInt(W), rnd.nextInt(H), 2, 2);
        }
    }

    void drawLowHealth(Graphics2D g) {
        double t = (tick % 50) / 50.0;
        double beat = Math.exp(-Math.pow((t - 0.08) * 14, 2));
        int a = (int) (50 + 110 * beat * (1 - hp / 35.0) + 30 * beat);
        RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float(W / 2f, H / 2f), W * 0.6f,
                new float[]{0.6f, 1f}, new Color[]{new Color(120, 0, 0, 0), new Color(120, 0, 0, Math.min(255, a))});
        g.setPaint(rg);
        g.fillRect(0, 0, W, H);
    }

    void drawAdrenaline(Graphics2D g) {
        if (adT > 0) {
            double t = (tick % 36) / 36.0;
            double beat = Math.max(Math.exp(-Math.pow((t - 0.05) * 18, 2)), 0.7 * Math.exp(-Math.pow((t - 0.25) * 18, 2)));
            int a = (int) (60 + 90 * beat);
            RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float(W / 2f, H / 2f), W * 0.62f,
                    new float[]{0.55f, 1f}, new Color[]{new Color(160, 0, 0, 0), new Color(160, 0, 0, a)});
            g.setPaint(rg);
            g.fillRect(0, 0, W, H);
        } else {
            g.setColor(new Color(60, 60, 60, (int) (70 * adCrash / AD_CRASH)));
            g.fillRect(0, 0, W, H);
        }
    }

    void drawPlayer(Graphics2D g) {
        AffineTransform old = g.getTransform();
        double spd = Math.hypot(pvx, pvy);
        double gait = Math.min(1, spd / P_SPEED);
        double swing = Math.sin(stride);
        g.setColor(new Color(0, 0, 0, 105));
        g.fill(new Ellipse2D.Double(px - 10, py - 5, 26 + gait * 3, 22));
        g.translate(px, py);
        if (grabber != null) g.rotate((rnd.nextDouble() - 0.5) * 0.12);

        AffineTransform hips = g.getTransform();
        g.rotate(legAng);
        double stepLen = 12 * gait;
        double back = Math.cos(legAng - Math.atan2(pvy, pvx)) < 0 ? -1 : 1;
        double lf = swing * stepLen * back, rf = -swing * stepLen * back;
        g.setColor(new Color(58, 64, 74));
        g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(0, -6, lf, -6));
        g.draw(new Line2D.Double(0, 6, rf, 6));
        g.setColor(new Color(62, 50, 38));
        g.fill(new RoundRectangle2D.Double(lf - 1, -9.5, 10, 7, 4, 4));
        g.fill(new RoundRectangle2D.Double(rf - 1, 2.5, 10, 7, 4, 4));
        g.setColor(new Color(95, 80, 62));
        g.fill(new Ellipse2D.Double(lf + 5, -8.5, 3, 5));
        g.fill(new Ellipse2D.Double(rf + 5, 3.5, 3, 5));
        g.setTransform(hips);

        double bob = 1 + Math.abs(swing) * 0.035 * gait;
        double sway = swing * 0.07 * gait;
        double hitTwist = flinch * 0.25 * Math.sin(flinch * 20);
        double lowered = sprinting ? 0.6 : (reloadT > 0 || searching != null) ? 0.35 : 0;
        g.rotate(aim + sway + hitTwist);
        g.scale(bob, bob);
        double k = -recoil;
        if (shT > 0) { drawShieldStance(g, k); g.setTransform(old); return; }

        AffineTransform body = g.getTransform();
        g.rotate(lowered);
        g.setColor(new Color(25, 25, 25));
        g.fill(new Rectangle2D.Double(8 + k, -2.5, 22, 5));
        g.setColor(new Color(45, 45, 45));
        g.fill(new Rectangle2D.Double(16 + k, -4, 6, 2));
        if (reloadT <= 0) { g.setColor(new Color(35, 35, 35)); g.fill(new Rectangle2D.Double(17 + k, 2.5, 4, magSize > 30 ? 7 : 5)); }
        g.setColor(new Color(90, 60, 30));
        g.fill(new Rectangle2D.Double(5 + k, -3.5, 10, 7));
        g.setColor(new Color(255, 240, 160, (int) (200 * Math.max(0.2, torchI))));
        g.fill(new Ellipse2D.Double(19 + k, -5.5, 4, 4));
        if (recoil > 2.5) { g.setColor(new Color(255, 220, 120, 200)); g.fill(new Ellipse2D.Double(30 + k, -4, 8, 8)); }
        g.setTransform(body);

        g.setColor(new Color(70, 58, 40));
        g.fill(new RoundRectangle2D.Double(-15, -8, 8, 16, 4, 4));
        g.setColor(new Color(60, 80, 62));
        g.fill(new Ellipse2D.Double(-11, -14, 22, 28));
        g.setColor(new Color(40, 55, 42));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Ellipse2D.Double(-11, -14, 22, 28));
        g.setColor(new Color(50, 68, 52));
        g.draw(new Line2D.Double(-4, -12, -2, 12));

        g.rotate(lowered * 0.6);
        g.setColor(new Color(60, 80, 62));
        g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(2, -10, 17 + k, -2));
        g.draw(new Line2D.Double(2, 10, 11 + k, 2));
        g.setColor(new Color(205, 165, 125));
        g.fill(new Ellipse2D.Double(15 + k, -4, 5, 5));
        g.fill(new Ellipse2D.Double(9 + k, -0.5, 5, 5));
        g.setTransform(body);

        g.setColor(new Color(225, 180, 140));
        g.fill(new Ellipse2D.Double(-6, -6, 12, 12));
        g.setColor(new Color(150, 40, 40));
        g.fill(new Arc2D.Double(-7, -7, 14, 14, 90, 180, Arc2D.PIE));
        g.setTransform(old);
    }

    void drawShieldStance(Graphics2D g, double k) {
        g.setColor(new Color(30, 30, 32));
        g.fill(new Rectangle2D.Double(12 + k, 7, 11, 3));
        g.setColor(new Color(80, 55, 35));
        g.fill(new Rectangle2D.Double(10 + k, 6.5, 4, 4));
        g.setColor(new Color(70, 58, 40));
        g.fill(new RoundRectangle2D.Double(-15, -8, 8, 16, 4, 4));
        g.setColor(new Color(60, 80, 62));
        g.fill(new Ellipse2D.Double(-11, -14, 22, 28));
        g.setColor(new Color(40, 55, 42));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Ellipse2D.Double(-11, -14, 22, 28));
        g.setColor(new Color(60, 80, 62));
        g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(2, -10, 13, -6));
        g.draw(new Line2D.Double(2, 10, 11 + k, 8));
        g.setColor(new Color(205, 165, 125));
        g.fill(new Ellipse2D.Double(9 + k, 6, 5, 5));
        g.setStroke(new BasicStroke(7f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(38, 44, 52));
        g.draw(new Arc2D.Double(-20, -20, 40, 40, -52, 104, Arc2D.OPEN));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.setColor(shHit > 0 ? new Color(255, 240, 200) : new Color(110, 125, 140));
        g.draw(new Arc2D.Double(-23.5, -23.5, 47, 47, -50, 100, Arc2D.OPEN));
        g.setColor(new Color(150, 190, 220, 150));
        g.fill(new Rectangle2D.Double(17, -4, 3, 8));
        if (shT < 1.5) {
            g.setColor(new Color(255, 200, 80, (tick / 4) % 2 == 0 ? 160 : 40));
            g.fill(new Ellipse2D.Double(-3, -16, 4, 4));
        }
        g.setColor(new Color(225, 180, 140));
        g.fill(new Ellipse2D.Double(-6, -6, 12, 12));
        g.setColor(new Color(150, 40, 40));
        g.fill(new Arc2D.Double(-7, -7, 14, 14, 90, 180, Arc2D.PIE));
    }

    Color bodyColor(int type) {
        switch (type) {
            case 0: return new Color(92, 100, 78);
            case 1: return new Color(72, 108, 50);
            case 2: return new Color(78, 54, 62);
            default: return new Color(112, 64, 58);
        }
    }

    void drawZombie(Graphics2D g, Enemy e) {
        double s = e.type == 2 ? 1.6 : 1.0;
        Color body = e.hit > 0 ? new Color(200, 190, 180) : bodyColor(e.type);
        AffineTransform old = g.getTransform();
        g.translate(e.x, e.y);
        g.scale(s, s);
        if (e.down > 0) {
            g.rotate(e.ang);
            g.setColor(new Color(0, 0, 0, 80));
            g.fillOval(-18, -9, 38, 22);
            g.setColor(body.darker());
            g.fillOval(-16, -8, 28, 16);
            g.setColor(new Color(100, 130, 85));
            g.fillOval(8, -5, 10, 10);
            g.setColor(new Color(20, 20, 20));
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(11, -3, 13, -1); g.drawLine(13, -3, 11, -1);
            g.drawLine(11, 1, 13, 3); g.drawLine(13, 1, 11, 3);
            g.setTransform(old);
            drawStars(g, e.x, e.y - 14);
            drawEnemyBar(g, e, s);
            return;
        }
        g.setColor(new Color(0, 0, 0, 90));
        g.fillOval(-14, -8, 28, 24);
        g.rotate(e.ang);
        if (e.wind > 0) g.translate(-3, 0);
        double sway = Math.sin(e.anim) * 3;
        double reach = (e.lunge > 0 || e.grabbing) ? 6 : 0;
        g.setColor(new Color(105, 135, 90));
        g.setStroke(new BasicStroke(e.type == 2 ? 6f : 4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(4, -9, (int) ((e.type == 3 ? 17 : 21 + sway) + reach), -7);
        g.drawLine(4, 9, (int) ((e.type == 3 ? 17 : 21 - sway) + reach), 7);
        g.setColor(body);
        if (e.type == 3) g.fillOval(-10, -10, 22, 20); else g.fillOval(-13, -13, 26, 26);
        g.setColor(new Color(0, 0, 0, 60));
        g.drawLine(-8, -6, 4, -2); g.drawLine(-6, 6, 6, 3);
        g.setColor(new Color(70, 10, 10, 120));
        g.fillOval(-4, 2, 6, 5);
        if (e.type == 1) {
            double pul = 1 + Math.sin(e.anim * 1.5) * 0.12;
            int sr = (int) (9 * pul);
            g.setColor(new Color(170, 230, 60, 220));
            g.fillOval(-18, -sr, sr * 2 - 2, sr * 2);
            g.setColor(new Color(230, 255, 120, 160));
            g.fillOval(-14, -sr / 2, sr, sr);
        }
        if (e.type == 2) {
            g.setColor(new Color(150, 140, 120));
            for (int i = 0; i < 5; i++) {
                double a = Math.PI * 0.6 + i * Math.PI * 0.2;
                g.fillOval((int) (Math.cos(a) * 13) - 3, (int) (Math.sin(a) * 13) - 3, 6, 6);
            }
        }
        g.setColor(new Color(118, 150, 98));
        g.fillOval(-5, -6, 13, 12);
        g.setTransform(old);
        drawEnemyBar(g, e, s);
    }

    void drawStars(Graphics2D g, double x, double y) {
        g.setColor(new Color(255, 230, 80));
        for (int k = 0; k < 3; k++) {
            double a = tick * 0.15 + k * 2.09;
            g.fill(new Ellipse2D.Double(x + Math.cos(a) * 11 - 2, y + Math.sin(a) * 4 - 2, 5, 5));
        }
    }

    void drawEnemyBar(Graphics2D g, Enemy e, double s) {
        if (e.hp >= e.maxHp) return;
        double w = 30 * s, bx = e.x - w / 2, by = e.y - 22 * s;
        g.setColor(new Color(0, 0, 0, 150)); g.fill(new Rectangle2D.Double(bx, by, w, 4));
        g.setColor(new Color(150, 40, 35)); g.fill(new Rectangle2D.Double(bx, by, w * Math.max(0, e.hp) / e.maxHp, 4));
    }

    void drawBullet(Graphics2D g, Bullet b) {
        if (b.friendly) {
            if (b.special) {
                g.setColor(new Color(255, 160, 60, 120));
                g.setStroke(new BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(b.x, b.y, b.x - b.vx * 1.6, b.y - b.vy * 1.6));
                g.setColor(new Color(255, 245, 210));
                g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(b.x, b.y, b.x - b.vx * 1.2, b.y - b.vy * 1.2));
            } else {
                g.setColor(new Color(255, 230, 120));
                g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(b.x, b.y, b.x - b.vx * 0.8, b.y - b.vy * 0.8));
            }
        } else {
            g.setColor(new Color(110, 170, 30, 90));
            g.fill(new Ellipse2D.Double(b.x - b.vx * 1.5 - 3, b.y - b.vy * 1.5 - 3, 6, 6));
            g.setColor(new Color(130, 210, 40));
            g.fill(new Ellipse2D.Double(b.x - 6, b.y - 6, 12, 12));
            g.setColor(new Color(210, 255, 120));
            g.fill(new Ellipse2D.Double(b.x - 3, b.y - 4, 5, 5));
        }
    }

    void drawPickup(Graphics2D g, Pickup p) {
        if (p.life < 150 && (tick / 5) % 2 == 0) return;
        double x = p.x, y = p.y;
        if (p.kind == 0) {
            g.setColor(new Color(205, 205, 195));
            g.fill(new RoundRectangle2D.Double(x - 10, y - 8, 20, 16, 4, 4));
            g.setColor(new Color(170, 35, 45));
            g.fill(new Rectangle2D.Double(x - 6, y - 2, 12, 4));
            g.fill(new Rectangle2D.Double(x - 2, y - 6, 4, 12));
        } else if (p.kind == 1) {
            g.setColor(new Color(70, 75, 45));
            g.fill(new Rectangle2D.Double(x - 10, y - 7, 20, 14));
            g.setColor(new Color(200, 170, 80));
            for (int i = 0; i < 4; i++) g.fill(new Rectangle2D.Double(x - 7 + i * 4, y - 4, 2, 8));
        } else {
            g.setColor(new Color(120, 120, 115));
            g.fill(new Ellipse2D.Double(x - 7, y - 5, 10, 8));
            g.setColor(new Color(150, 140, 120));
            g.fill(new Rectangle2D.Double(x - 1, y - 6, 8, 5));
            g.setColor(new Color(90, 85, 80));
            g.fill(new Ellipse2D.Double(x - 4, y, 9, 6));
        }
    }

    // ---- HUD ----
    void drawHud(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(12, 10, 260, inCamp() ? 122 : 104, 12, 12);
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        g.setColor(new Color(200, 195, 185));
        g.drawString("HEALTH", 24, 31);
        g.setColor(new Color(50, 15, 15)); g.fillRect(100, 20, 155, 13);
        g.setColor(hp > 35 ? new Color(160, 40, 40) : new Color(230, 100, 40));
        g.fillRect(100, 20, (int) (155 * hp / 100.0), 13);
        g.setColor(new Color(200, 195, 185));
        g.drawString("STAMINA", 24, 51);
        g.setColor(new Color(30, 35, 30)); g.fillRect(100, 42, 155, 8);
        g.setColor(exhausted ? new Color(150, 90, 60) : new Color(140, 160, 120));
        g.fillRect(100, 42, (int) (155 * stamina / 100.0), 8);
        g.setColor(new Color(200, 195, 185));
        g.drawString("AMMO", 24, 72);
        g.setColor(mag == 0 && reserve == 0 ? new Color(220, 70, 60) : mag <= 6 ? new Color(230, 170, 70) : new Color(220, 215, 200));
        g.drawString(reloadT > 0 ? "RELOADING..." : mag + " / " + reserve, 100, 72);
        g.setColor(new Color(200, 195, 185));
        g.drawString("SCRAP", 24, 92);
        g.setColor(new Color(190, 185, 160));
        g.drawString(String.valueOf(scrap), 100, 92);
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(150, 145, 135));
        g.drawString("KILLS " + kills + "   SCORE " + score, 150, 92);
        if (inCamp()) {
            g.setColor(new Color(220, 160, 80));
            g.drawString("SAFE AT CAMP - press F5 to save", 24, 112);
        }

        int fy = 142;
        for (NPC n : npcs) {
            if (n.role != SURVIVOR || n.state != FOLLOW) continue;
            g.setColor(new Color(0, 0, 0, 150)); g.fillRoundRect(12, fy - 13, 150, 18, 6, 6);
            g.setColor(new Color(200, 210, 190));
            g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g.drawString(n.name + (n.armed ? " (armed)" : ""), 20, fy);
            g.setColor(new Color(40, 50, 40)); g.fillRect(110, fy - 8, 44, 6);
            g.setColor(new Color(90, 170, 90)); g.fillRect(110, fy - 8, (int) (44 * Math.max(0, n.hp) / 30.0), 6);
            fy += 22;
        }

        int mmx = W - MM - 12, mmy = 12;
        g.setColor(new Color(0, 0, 0, 180)); g.fillRect(mmx - 4, mmy - 4, MM + 8, MM + 44);
        g.drawImage(minimap, mmx, mmy, null);
        double s = MM / (double) WW;
        g.setColor(new Color(255, 255, 255, 40));
        g.drawRect(mmx + (int) (camX * s), mmy + (int) (camY * s), (int) (W * s), (int) (H * s));
        for (NPC n : npcs) {
            if (n.role != SURVIVOR || n.state == SAFE) continue;
            if (n.state == FOLLOW) g.setColor(new Color(110, 220, 110));
            else if (n.known) g.setColor(new Color(240, 220, 90, (tick / 15) % 2 == 0 ? 255 : 110));
            else continue;
            g.fill(new Ellipse2D.Double(mmx + n.x * s - 2, mmy + n.y * s - 2, 4, 4));
        }
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(mmx + px * s - 2.5, mmy + py * s - 2.5, 5, 5));
        g.draw(new Line2D.Double(mmx + px * s, mmy + py * s, mmx + px * s + Math.cos(aim) * 7, mmy + py * s + Math.sin(aim) * 7));
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.setColor(new Color(110, 220, 110));
        g.drawString("RESCUED " + rescued + "/" + TOTAL_SURVIVORS, mmx, mmy + MM + 16);
        g.setColor(new Color(200, 80, 70));
        g.drawString("LOST " + lost, mmx + 115, mmy + MM + 16);
        g.setColor(new Color(170, 165, 155));
        int secs = (int) elapsed;
        g.drawString(String.format("NIGHT  %02d:%02d", secs / 60, secs % 60), mmx, mmy + MM + 34);

        int pw = 150, ph = 56, gap = 10, x0 = (W - (pw * 3 + gap * 2)) / 2, y0 = H - ph - 10;
        abilityPanel(g, x0, y0, pw, ph, "[Q] ADRENALINE", adT, AD_DUR, adCd, AD_CD, new Color(235, 80, 70),
                adCrash > 0 ? String.format("WINDED %.1fs", adCrash) : null);
        abilityPanel(g, x0 + pw + gap, y0, pw, ph, "[C] RIOT SHIELD", shT, SH_DUR, shCd, SH_CD, new Color(170, 185, 200),
                shT > 0 ? String.format("RAISED %.1fs", shT) : null);
        revolverPanel(g, x0 + (pw + gap) * 2, y0, pw, ph);
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(200, 200, 200, 110));
        String help = "WASD move | SHIFT sprint | Click shoot | R reload | E talk / hold E search | Q Adrenaline | C Shield | RMB/F Revolver | ESC pause";
        g.drawString(help, (W - g.getFontMetrics().stringWidth(help)) / 2, H - ph - 18);

        g.setFont(new Font("SansSerif", Font.PLAIN, 13));
        int my0 = H - ph - 34 - msgs.size() * 18;
        for (Msg m : msgs) {
            g.setColor(new Color(230, 220, 195, Math.min(230, m.life * 4)));
            g.drawString(m.t, 20, my0 += 18);
        }
    }

    void drawCampArrow(Graphics2D g) {
        if (Math.hypot(CAMP_X - px, CAMP_Y - py) < 420) return;
        double a = Math.atan2(CAMP_Y - py, CAMP_X - px);
        double ex = W / 2.0 + Math.cos(a) * (W / 2.0 - 60), ey = H / 2.0 + Math.sin(a) * (H / 2.0 - 110);
        AffineTransform o = g.getTransform();
        g.translate(ex, ey);
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(220, 140, 60, 200));
        g.drawString("CAMP", -13, -12);
        g.rotate(a);
        Path2D p = new Path2D.Double();
        p.moveTo(10, 0); p.lineTo(-6, -7); p.lineTo(-6, 7); p.closePath();
        g.fill(p);
        g.setTransform(o);
    }

    void drawDialogue(Graphics2D g) {
        int bx = 150, bw = W - 300;
        g.setFont(new Font("Serif", Font.ITALIC, 15));
        List<String> lines = wrap(g.getFontMetrics(), "\"" + dlgText + "\"", bw - 36);
        int bh = 50 + lines.size() * 19 + 10 + dlgOpts.length * 21 + 24;
        int by = H - 100 - bh;
        g.setColor(new Color(8, 8, 10, 230));
        g.fillRoundRect(bx, by, bw, bh, 12, 12);
        g.setColor(new Color(120, 100, 70));
        g.setStroke(new BasicStroke(1.5f));
        g.drawRoundRect(bx, by, bw, bh, 12, 12);
        NPC n = dlgNpc;
        String title = n.role == LEADER ? "Marsh - camp leader" : n.role == TRADER ? "Dot - trader" : n.role == MEDIC ? "Dr. Hale - medic"
                : n.state == WAITING && !n.met ? "Stranger" : n.name;
        g.setFont(new Font("Serif", Font.BOLD, 18));
        g.setColor(new Color(220, 170, 100));
        g.drawString(title, bx + 18, by + 26);
        g.setFont(new Font("Serif", Font.ITALIC, 15));
        g.setColor(new Color(225, 220, 205));
        int y = by + 50;
        for (String l : lines) { g.drawString(l, bx + 18, y); y += 19; }
        g.setFont(new Font("SansSerif", Font.PLAIN, 14));
        y += 10;
        for (int i = 0; i < dlgOpts.length; i++) {
            g.setColor(new Color(235, 200, 120));
            g.drawString((i + 1) + ")", bx + 24, y);
            g.setColor(new Color(220, 215, 200));
            g.drawString(dlgOpts[i], bx + 48, y);
            y += 21;
        }
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(160, 155, 145));
        g.drawString("press 1-" + dlgOpts.length + " to answer   |   E / ESC to leave", bx + 18, by + bh - 10);
    }

    List<String> wrap(FontMetrics fm, String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (fm.stringWidth(line + word) > width && line.length() > 0) { out.add(line.toString()); line.setLength(0); }
            line.append(word).append(' ');
        }
        out.add(line.toString());
        return out;
    }

    void abilityPanel(Graphics2D g, int x, int y, int w, int h, String name,
                      double active, double dur, double cd, double cdMax, Color c, String override) {
        g.setColor(new Color(0, 0, 0, 175));
        g.fillRoundRect(x, y, w, h, 10, 10);
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        g.setColor(c);
        g.drawString(name, x + 10, y + 20);
        String status; double frac; Color bar;
        if (active > 0) { status = String.format("ACTIVE %.1fs", active); frac = active / dur; bar = c; }
        else if (cd > 0) { status = String.format("COOLDOWN %.0fs", Math.ceil(cd)); frac = 1 - cd / cdMax; bar = new Color(90, 100, 115); }
        else { status = "READY"; frac = 1; bar = new Color(90, 180, 100); }
        if (override != null) status = override;
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.setColor(new Color(215, 215, 210));
        g.drawString(status, x + 10, y + 38);
        g.setColor(new Color(40, 40, 45));
        g.fillRect(x + 10, y + 43, w - 20, 6);
        g.setColor(bar);
        g.fillRect(x + 10, y + 43, (int) ((w - 20) * Math.max(0, Math.min(1, frac))), 6);
    }

    void revolverPanel(Graphics2D g, int x, int y, int w, int h) {
        Color gold = new Color(225, 170, 75);
        g.setColor(new Color(0, 0, 0, 175));
        g.fillRoundRect(x, y, w, h, 10, 10);
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        g.setColor(gold);
        g.drawString("[RMB/F] REQUIEM", x + 10, y + 20);
        for (int i = 0; i < cyl.length; i++) {
            int cx = x + 12 + i * 27, cy = y + 28;
            g.setColor(new Color(40, 40, 45));
            g.fillOval(cx, cy, 18, 18);
            g.setColor(gold);
            if (cyl[i] <= 0) g.fillOval(cx, cy, 18, 18);
            else g.fillArc(cx, cy, 18, 18, 90, -(int) (360 * (1 - cyl[i] / REV_RECHARGE)));
            g.setColor(new Color(220, 200, 150, 140));
            g.setStroke(new BasicStroke(1.2f));
            g.drawOval(cx, cy, 18, 18);
        }
        if (lockout > 0) {
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(255, 120, 90));
            g.drawString("COCKING", x + w - 54, y + 20);
        }
    }

    void drawGrab(Graphics2D g) {
        double spx = px - camX, spy = py - camY;
        int pr = 26 + (tick / 4) % 3 * 2;
        g.setColor(new Color(200, 30, 30, 170));
        g.setStroke(new BasicStroke(3f));
        g.drawOval((int) spx - pr, (int) spy - pr, pr * 2, pr * 2);
        int bw = 150;
        int bx = Math.max(12, Math.min(W - bw - 12, (int) spx - bw / 2));
        int by = Math.max(36, (int) spy - 62);
        g.setColor(new Color(0, 0, 0, 200));
        g.fillRoundRect(bx - 8, by - 28, bw + 16, 54, 10, 10);
        g.setFont(new Font("SansSerif", Font.BOLD, 15));
        String t = "GRABBED! MASH [SPACE]";
        g.setColor(new Color(235, 80, 60));
        g.drawString(t, bx + (bw - g.getFontMetrics().stringWidth(t)) / 2, by - 10);
        g.setColor(new Color(50, 40, 40));
        g.fillRect(bx, by, bw, 9);
        g.setColor(new Color(235, 185, 70));
        g.fillRect(bx, by, (int) (bw * Math.min(1.0, grabPresses / (double) grabNeed())), 9);
        g.setColor(new Color(50, 40, 40));
        g.fillRect(bx, by + 13, bw, 5);
        g.setColor(new Color(200, 45, 45));
        g.fillRect(bx, by + 13, (int) (bw * Math.max(0, grabT / GRAB_TIME)), 5);
    }

    void drawCrosshair(Graphics2D g) {
        g.setColor(new Color(220, 70, 50, 200));
        g.setStroke(new BasicStroke(1.6f));
        g.drawOval(mx - 9, my - 9, 18, 18);
        g.drawLine(mx - 15, my, mx - 5, my); g.drawLine(mx + 5, my, mx + 15, my);
        g.drawLine(mx, my - 15, mx, my - 5); g.drawLine(mx, my + 5, mx, my + 15);
        if (reloadT > 0) {
            g.setColor(new Color(230, 200, 120));
            g.setStroke(new BasicStroke(2.5f));
            g.drawArc(mx - 14, my - 14, 28, 28, 90, -(int) (360 * (1 - reloadT / reloadTime)));
        } else if (mag == 0) {
            g.setFont(new Font("SansSerif", Font.BOLD, 11));
            g.setColor(new Color(230, 90, 70));
            g.drawString(reserve > 0 ? "R" : "EMPTY", mx + 14, my - 12);
        }
    }

    void drawPause(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 190));
        g.fillRect(0, 0, W, H);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 54));
        center(g, "PAUSED", H / 2 - 60, new Color(200, 190, 170));
        g.setFont(new Font("SansSerif", Font.PLAIN, 17));
        center(g, "[ESC] Resume", H / 2, new Color(225, 220, 205));
        center(g, inCamp() ? "[F5] Save" : "You can only save inside the camp", H / 2 + 30, new Color(225, 220, 205));
        center(g, "[T] Quit to title  (progress since your last camp save is lost)", H / 2 + 60, new Color(200, 160, 140));
    }

    void drawEnd(Graphics2D g, boolean dawn) {
        g.setColor(dawn ? new Color(40, 30, 25, 215) : new Color(0, 0, 0, 215));
        g.fillRect(0, 0, W, H);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 64));
        if (dawn) center(g, "DAWN", H / 2 - 80, new Color(230, 170, 90));
        else center(g, "YOU DIDN'T SURVIVE", H / 2 - 80, new Color(160, 30, 30));
        g.setFont(new Font("Serif", Font.PLAIN, 24));
        if (dawn) center(g, "The night is over. You brought " + rescued + " of " + TOTAL_SURVIVORS + " survivors home.", H / 2 - 25, new Color(225, 215, 195));
        else center(g, "Rescued " + rescued + "   |   Lost " + lost + "   |   Kills " + kills, H / 2 - 25, new Color(205, 200, 185));
        center(g, "Score " + score + "   |   Best " + best, H / 2 + 12, new Color(205, 200, 185));
        g.setFont(new Font("SansSerif", Font.BOLD, 17));
        int y = H / 2 + 70;
        if (!dawn && saveInfo != null) { center(g, "[C] Continue from your last camp save", y, new Color(230, 230, 230)); y += 28; }
        center(g, "[N] New night", y, new Color(230, 230, 230));
        center(g, "[T] Title screen", y + 28, new Color(230, 230, 230));
    }

    void drawTitle(Graphics2D g) {
        g.setColor(new Color(6, 7, 9));
        g.fillRect(0, 0, W, H);
        Random r = new Random(3);                                       // eyes watching from the dark
        for (int i = 0; i < 26; i++) {
            double x = r.nextDouble() * W, y = r.nextDouble() * H;
            if (Math.abs(y - H / 2.0) < 170 && Math.abs(x - W / 2.0) < 330) continue;
            if (((tick / 3 + i * 37) % 260) < 8) continue;
            Color c = r.nextInt(4) == 0 ? new Color(255, 60, 30) : new Color(255, 200, 60);
            double drift = Math.sin(tick * 0.01 + i) * 4;
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 60));
            g.fill(new Ellipse2D.Double(x + drift - 9, y - 5, 22, 10));
            g.setColor(c);
            g.fill(new Ellipse2D.Double(x + drift - 3, y - 1.5, 3, 3));
            g.fill(new Ellipse2D.Double(x + drift + 4, y - 1.5, 3, 3));
        }
        drawGrain(g);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 76));
        center(g, "DEAD STREET", H / 2 - 120, new Color(160, 30, 30));
        g.setFont(new Font("Serif", Font.ITALIC, 28));
        center(g, "Last Night", H / 2 - 78, new Color(200, 185, 160));
        g.setFont(new Font("SansSerif", Font.BOLD, 18));
        int y = H / 2 - 10;
        if (saveInfo != null) {
            center(g, "[C] Continue", y, new Color(235, 230, 215));
            g.setFont(new Font("SansSerif", Font.PLAIN, 13));
            int secs = (int) saveInfo.elapsed;
            center(g, String.format("saved %s  -  rescued %d/%d  -  night %02d:%02d", saveInfo.savedAt, saveInfo.rescued, TOTAL_SURVIVORS, secs / 60, secs % 60),
                    y + 20, new Color(160, 150, 135));
            g.setFont(new Font("SansSerif", Font.BOLD, 18));
            y += 52;
        }
        center(g, "[N] New night", y, new Color(235, 230, 215));
        center(g, "[H] Run history", y + 32, new Color(235, 230, 215));
        center(g, "[F] Torch flicker: " + (flickerOn ? "ON" : "OFF"), y + 64, new Color(235, 230, 215));
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        if (db == null) center(g, "SQLite driver not found: saving and run history are disabled. Run with sqlite-jdbc.jar on the classpath.", H - 40, new Color(220, 120, 90));
        else center(g, "Best score: " + best + "    |    progress is saved to deadstreet.db when you reach the camp", H - 40, new Color(140, 135, 125));
    }

    void drawHistory(Graphics2D g) {
        g.setColor(new Color(8, 9, 11));
        g.fillRect(0, 0, W, H);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 46));
        center(g, "Run History", 90, new Color(200, 170, 120));
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        int[] cols = {110, 160, 330, 440, 530, 610, 700};
        String[] heads = {"#", "DATE", "OUTCOME", "RESCUED", "LOST", "KILLS", "SCORE"};
        g.setColor(new Color(170, 160, 140));
        for (int i = 0; i < heads.length; i++) g.drawString(heads[i], cols[i], 150);
        g.drawString("TIME", 790, 150);
        g.setFont(new Font("SansSerif", Font.PLAIN, 14));
        if (history.isEmpty()) center(g, db == null ? "SQLite is not available." : "No runs yet. Survive a night.", 220, new Color(160, 150, 140));
        for (int i = 0; i < history.size(); i++) {
            GameDatabase.RunRecord r = history.get(i);
            int y = 182 + i * 30;
            g.setColor(r.outcome.equals("dawn") ? new Color(230, 190, 120) : new Color(205, 200, 190));
            int secs = (int) r.seconds;
            String[] vals = {String.valueOf(i + 1), r.playedAt, r.outcome.equals("dawn") ? "Survived" : "Died",
                    String.valueOf(r.rescued), String.valueOf(r.lost), String.valueOf(r.kills), String.valueOf(r.score)};
            for (int c = 0; c < vals.length; c++) g.drawString(vals[c], cols[c], y);
            g.drawString(String.format("%02d:%02d", secs / 60, secs % 60), 790, y);
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 15));
        center(g, "[ESC] Back", H - 50, new Color(230, 230, 230));
    }

    void center(Graphics2D g, String s, int y, Color c) {
        g.setColor(c);
        g.drawString(s, (W - g.getFontMetrics().stringWidth(s)) / 2, y);
    }

    // =====================================================================
    //  INPUT
    // =====================================================================
    @Override public void actionPerformed(ActionEvent e) {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - lastNs) / 1e9);
        lastNs = now;
        update(dt);
        repaint();
    }

    @Override public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        if (k >= keys.length) return;
        boolean first = !keys[k];
        keys[k] = true;
        if (!first) return;

        if (screen == TITLE) {
            if (k == KeyEvent.VK_N) startNewNight();
            else if (k == KeyEvent.VK_C && saveInfo != null) loadGame();
            else if (k == KeyEvent.VK_H) {
                history = new ArrayList<>();
                if (db != null) try { history = db.topRuns(10); } catch (SQLException ex) { System.err.println(ex.getMessage()); }
                screen = HISTORY;
            } else if (k == KeyEvent.VK_F) {
                flickerOn = !flickerOn;
                if (db != null) db.setSetting("torch_flicker", flickerOn ? "on" : "off");
            }
            return;
        }
        if (screen == HISTORY) { if (k == KeyEvent.VK_ESCAPE || k == KeyEvent.VK_H) screen = TITLE; return; }
        if (gameOver || won) {
            if (k == KeyEvent.VK_C && gameOver && saveInfo != null) loadGame();
            else if (k == KeyEvent.VK_N) startNewNight();
            else if (k == KeyEvent.VK_T) { refreshTitle(); screen = TITLE; }
            return;
        }
        if (paused) {
            if (k == KeyEvent.VK_ESCAPE) paused = false;
            else if (k == KeyEvent.VK_F5) { if (inCamp()) saveGame(true); else msg("You can only save inside the camp."); }
            else if (k == KeyEvent.VK_T) { paused = false; refreshTitle(); screen = TITLE; }
            return;
        }
        if (dlgNpc != null) {
            if (k >= KeyEvent.VK_1 && k <= KeyEvent.VK_4) choose(k - KeyEvent.VK_1);
            else if (k == KeyEvent.VK_E || k == KeyEvent.VK_ESCAPE) dlgNpc = null;
            return;
        }
        if (k == KeyEvent.VK_ESCAPE) { paused = true; mouseDown = false; return; }
        if (k == KeyEvent.VK_F5) { if (inCamp()) saveGame(true); else msg("You can only save inside the camp."); }
        if (k == KeyEvent.VK_R) startReload();
        if (k == KeyEvent.VK_SPACE && grabber != null) {
            grabPresses++; shake = 3;
            if (grabPresses >= grabNeed()) releaseGrab(true);
        }
        if (k == KeyEvent.VK_Q && adT <= 0 && adCd <= 0) { adT = AD_DUR; adCrash = 0; burst(px, py, new Color(235, 80, 70), 6); }
        if (k == KeyEvent.VK_C) { if (shT > 0) lowerShield(); else if (shCd <= 0) raiseShield(); }
        if (k == KeyEvent.VK_E && grabber == null) {
            NPC n = nearestNpc(60);
            if (n != null) openDialogue(n);
            else {
                Loot l = nearestLoot(48);
                if (l != null) { searching = l; searchT = 0; }
            }
        }
        if (k == KeyEvent.VK_F) revQueued = true;
    }
    @Override public void keyReleased(KeyEvent e) { if (e.getKeyCode() < keys.length) keys[e.getKeyCode()] = false; }
    @Override public void keyTyped(KeyEvent e) {}
    @Override public void mousePressed(MouseEvent e) {
        if (screen != PLAY || dlgNpc != null || paused) return;
        if (e.getButton() == MouseEvent.BUTTON1) mouseDown = true;
        if (e.getButton() == MouseEvent.BUTTON3) revQueued = true;
    }
    @Override public void mouseReleased(MouseEvent e) { if (e.getButton() == MouseEvent.BUTTON1) mouseDown = false; }
    @Override public void mouseMoved(MouseEvent e) { mx = e.getX(); my = e.getY(); }
    @Override public void mouseDragged(MouseEvent e) { mx = e.getX(); my = e.getY(); }
    @Override public void mouseClicked(MouseEvent e) {}
    @Override public void mouseEntered(MouseEvent e) {}
    @Override public void mouseExited(MouseEvent e) {}

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("DEAD STREET: Last Night");
            ZombieShooter game = new ZombieShooter();
            f.setContentPane(game);
            f.pack();
            f.setResizable(false);
            f.setLocationRelativeTo(null);
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent e) { if (game.db != null) game.db.close(); }
            });
            f.getContentPane().setCursor(Toolkit.getDefaultToolkit().createCustomCursor(
                    new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "blank"));
            f.setVisible(true);
            game.requestFocusInWindow();
        });
    }
}

/**
 * All SQLite access for DEAD STREET: Last Night.
 *
 * The world is generated from a seed, so a save only stores the seed plus what has changed:
 * the player, the survivors, searched loot and fake corpses that are no longer lying in the street.
 *
 * Needs the SQLite JDBC driver (sqlite-jdbc.jar) on the classpath. If it is missing, open() returns
 * null and the game runs without saving.
 */
class GameDatabase {
    public static final int CHANGE_LOOT_SEARCHED = 0, CHANGE_CORPSE_GONE = 1;

    public static class SaveData {
        public long seed;
        public double elapsed, px, py, stamina, adCd, shCd, medCd;
        public int hp, mag, reserve, scrap, upgrades, leaderRewards, rescued, lost, kills, score;
        public String savedAt;
    }

    public static class SurvivorData {
        public int index, state, hp;
        public double x, y, bittenT;
        public boolean bitten, met;
    }

    public static class RunRecord {
        public String playedAt, outcome;
        public int rescued, lost, kills, score;
        public double seconds;
    }

    private final Connection conn;

    private GameDatabase(Connection conn) throws SQLException {
        this.conn = conn;
        createTables();
    }

    /** Opens (or creates) the database file. Returns null if SQLite is not available. */
    public static GameDatabase open(String file) {
        try {
            Class.forName("org.sqlite.JDBC");
            return new GameDatabase(DriverManager.getConnection("jdbc:sqlite:" + file));
        } catch (ClassNotFoundException e) {
            System.err.println("SQLite driver not found (add sqlite-jdbc.jar to the classpath). Saving is disabled.");
        } catch (SQLException e) {
            System.err.println("Could not open " + file + ": " + e.getMessage() + ". Saving is disabled.");
        }
        return null;
    }

    private void createTables() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS save_game ("
                    + "slot INTEGER PRIMARY KEY, seed INTEGER NOT NULL, elapsed REAL, px REAL, py REAL, hp INTEGER, stamina REAL,"
                    + "mag INTEGER, reserve INTEGER, scrap INTEGER, upgrades INTEGER, leader_rewards INTEGER,"
                    + "ad_cd REAL, sh_cd REAL, med_cd REAL, rescued INTEGER, lost INTEGER, kills INTEGER, score INTEGER, saved_at TEXT)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS survivor_state ("
                    + "slot INTEGER, idx INTEGER, state INTEGER, x REAL, y REAL, hp INTEGER, bitten INTEGER, bitten_t REAL, met INTEGER,"
                    + "PRIMARY KEY (slot, idx))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS world_changes ("
                    + "slot INTEGER, kind INTEGER, idx INTEGER, PRIMARY KEY (slot, kind, idx))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS run_history ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT, played_at TEXT, outcome TEXT, rescued INTEGER, lost INTEGER,"
                    + "kills INTEGER, score INTEGER, seconds REAL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT)");
        }
    }

    static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    // ---------------- saves ----------------

    /** Replaces the slot's save in one transaction, so a crash never leaves half a save. */
    public void save(int slot, SaveData s, List<SurvivorData> survivors, List<int[]> changes) throws SQLException {
        boolean auto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            deleteRows(slot);
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO save_game (slot, seed, elapsed, px, py, hp, stamina, mag, reserve,"
                    + " scrap, upgrades, leader_rewards, ad_cd, sh_cd, med_cd, rescued, lost, kills, score, saved_at)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                ps.setInt(1, slot); ps.setLong(2, s.seed); ps.setDouble(3, s.elapsed); ps.setDouble(4, s.px); ps.setDouble(5, s.py);
                ps.setInt(6, s.hp); ps.setDouble(7, s.stamina); ps.setInt(8, s.mag); ps.setInt(9, s.reserve); ps.setInt(10, s.scrap);
                ps.setInt(11, s.upgrades); ps.setInt(12, s.leaderRewards); ps.setDouble(13, s.adCd); ps.setDouble(14, s.shCd);
                ps.setDouble(15, s.medCd); ps.setInt(16, s.rescued); ps.setInt(17, s.lost); ps.setInt(18, s.kills); ps.setInt(19, s.score);
                ps.setString(20, now());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO survivor_state (slot, idx, state, x, y, hp, bitten, bitten_t, met)"
                    + " VALUES (?,?,?,?,?,?,?,?,?)")) {
                for (SurvivorData d : survivors) {
                    ps.setInt(1, slot); ps.setInt(2, d.index); ps.setInt(3, d.state); ps.setDouble(4, d.x); ps.setDouble(5, d.y);
                    ps.setInt(6, d.hp); ps.setInt(7, d.bitten ? 1 : 0); ps.setDouble(8, d.bittenT); ps.setInt(9, d.met ? 1 : 0);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO world_changes (slot, kind, idx) VALUES (?,?,?)")) {
                for (int[] c : changes) { ps.setInt(1, slot); ps.setInt(2, c[0]); ps.setInt(3, c[1]); ps.addBatch(); }
                ps.executeBatch();
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(auto);
        }
    }

    private void deleteRows(int slot) throws SQLException {
        for (String table : new String[]{"save_game", "survivor_state", "world_changes"}) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM " + table + " WHERE slot = ?")) {
                ps.setInt(1, slot);
                ps.executeUpdate();
            }
        }
    }

    public void deleteSave(int slot) throws SQLException {
        boolean auto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try { deleteRows(slot); conn.commit(); }
        catch (SQLException e) { conn.rollback(); throw e; }
        finally { conn.setAutoCommit(auto); }
    }

    public SaveData loadSave(int slot) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM save_game WHERE slot = ?")) {
            ps.setInt(1, slot);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                SaveData s = new SaveData();
                s.seed = rs.getLong("seed"); s.elapsed = rs.getDouble("elapsed"); s.px = rs.getDouble("px"); s.py = rs.getDouble("py");
                s.hp = rs.getInt("hp"); s.stamina = rs.getDouble("stamina"); s.mag = rs.getInt("mag"); s.reserve = rs.getInt("reserve");
                s.scrap = rs.getInt("scrap"); s.upgrades = rs.getInt("upgrades"); s.leaderRewards = rs.getInt("leader_rewards");
                s.adCd = rs.getDouble("ad_cd"); s.shCd = rs.getDouble("sh_cd"); s.medCd = rs.getDouble("med_cd");
                s.rescued = rs.getInt("rescued"); s.lost = rs.getInt("lost"); s.kills = rs.getInt("kills"); s.score = rs.getInt("score");
                s.savedAt = rs.getString("saved_at");
                return s;
            }
        }
    }

    public List<SurvivorData> loadSurvivors(int slot) throws SQLException {
        List<SurvivorData> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM survivor_state WHERE slot = ? ORDER BY idx")) {
            ps.setInt(1, slot);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SurvivorData d = new SurvivorData();
                    d.index = rs.getInt("idx"); d.state = rs.getInt("state"); d.x = rs.getDouble("x"); d.y = rs.getDouble("y");
                    d.hp = rs.getInt("hp"); d.bitten = rs.getInt("bitten") == 1; d.bittenT = rs.getDouble("bitten_t"); d.met = rs.getInt("met") == 1;
                    out.add(d);
                }
            }
        }
        return out;
    }

    /** Each entry is {kind, index}. */
    public List<int[]> loadChanges(int slot) throws SQLException {
        List<int[]> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT kind, idx FROM world_changes WHERE slot = ?")) {
            ps.setInt(1, slot);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new int[]{rs.getInt(1), rs.getInt(2)});
            }
        }
        return out;
    }

    // ---------------- run history ----------------

    public void addRun(RunRecord r) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO run_history (played_at, outcome, rescued, lost, kills, score, seconds)"
                + " VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, now()); ps.setString(2, r.outcome); ps.setInt(3, r.rescued); ps.setInt(4, r.lost);
            ps.setInt(5, r.kills); ps.setInt(6, r.score); ps.setDouble(7, r.seconds);
            ps.executeUpdate();
        }
    }

    public List<RunRecord> topRuns(int limit) throws SQLException {
        List<RunRecord> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM run_history ORDER BY score DESC, seconds DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    RunRecord r = new RunRecord();
                    r.playedAt = rs.getString("played_at"); r.outcome = rs.getString("outcome");
                    r.rescued = rs.getInt("rescued"); r.lost = rs.getInt("lost"); r.kills = rs.getInt("kills");
                    r.score = rs.getInt("score"); r.seconds = rs.getDouble("seconds");
                    out.add(r);
                }
            }
        }
        return out;
    }

    public int bestScore() throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(score), 0) FROM run_history")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    // ---------------- settings ----------------

    public String getSetting(String key, String def) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT value FROM settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : def; }
        } catch (SQLException e) {
            return def;
        }
    }

    public void setSetting(String key, String value) {
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)")) {
            ps.setString(1, key); ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Could not store setting " + key + ": " + e.getMessage());
        }
    }

    public void close() {
        try { conn.close(); } catch (SQLException ignored) { }
    }
}
