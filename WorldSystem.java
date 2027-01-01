import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Generates the seeded world, resolves obstacles and handles spatial queries. */
final class WorldSystem {
    private final GameEngine engine;
    private final GameState state;

    WorldSystem(GameEngine engine) {
        this.engine = engine;
        this.state = engine.state;
    }

    boolean inCamp() { return Math.hypot(state.px - GameConfig.CAMP_X, state.py - GameConfig.CAMP_Y) < GameConfig.CAMP_R - 15; }

    void generateWorld(long seed) {
        Random r = new Random(seed);
        state.blocks.clear(); state.buildings.clear(); state.solids.clear(); state.trees.clear(); state.cars.clear(); state.lamps.clear();
        state.loots.clear(); state.corpses.clear(); state.details.clear(); state.npcs.clear(); state.survivorList.clear(); state.fakeList.clear();

        List<double[]> spans = new ArrayList<>();
        double prev = 0;
        for (int c : GameConfig.ROADS) { spans.add(new double[]{prev, c - GameConfig.ROAD_W / 2.0}); prev = c + GameConfig.ROAD_W / 2.0; }
        spans.add(new double[]{prev, GameConfig.WW});
        for (double[] sx : spans) for (double[] sy : spans) {
            Block b = new Block();
            b.x = sx[0]; b.w = sx[1] - sx[0]; b.y = sy[0]; b.h = sy[1] - sy[0];
            if (GameConfig.CAMP_X > b.x && GameConfig.CAMP_X < b.x + b.w && GameConfig.CAMP_Y > b.y && GameConfig.CAMP_Y < b.y + b.h) b.kind = 3;
            else { double v = r.nextDouble(); b.kind = v < 0.5 ? 0 : v < 0.85 ? 1 : 2; }
            state.blocks.add(b);
        }

        Color[] roofs = {new Color(70, 52, 45), new Color(55, 58, 62), new Color(62, 60, 50), new Color(48, 55, 50), new Color(75, 65, 55)};
        for (Block b : state.blocks) {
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
                        state.buildings.add(bd);
                        state.solids.add(new double[]{bd.x, bd.y, bd.x + bd.w, bd.y + bd.h});
                        if (r.nextDouble() < 0.4) {
                            Loot l = new Loot();
                            l.kind = 0; l.x = xx + 15 + r.nextDouble() * (bw - 30); l.y = yy + bh + 16;
                            state.loots.add(l);
                        }
                    }
                    xx += bw + 45 + r.nextInt(40);
                }
                yy += rowH + 50 + r.nextInt(30);
            }
        }
        for (Block b : state.blocks) {
            int n = b.kind == 1 ? (int) (b.w * b.h / 8500) : b.kind == 2 ? (int) (b.w * b.h / 60000) : b.kind == 3 ? 30 : 0;
            for (int i = 0; i < n; i++) {
                for (int t = 0; t < 12; t++) {
                    double x = b.x + 20 + r.nextDouble() * (b.w - 40), y = b.y + 20 + r.nextDouble() * (b.h - 40);
                    if (b.kind == 3 && Math.hypot(x - GameConfig.CAMP_X, y - GameConfig.CAMP_Y) < GameConfig.CAMP_R + 70) continue;
                    boolean ok = true;
                    for (Tree o : state.trees) if (Math.abs(o.x - x) < 40 && Math.abs(o.y - y) < 40) { ok = false; break; }
                    if (!ok) continue;
                    Tree tr = new Tree();
                    tr.x = x; tr.y = y;
                    for (int k = 0; k < 3; k++) {
                        tr.bx[k] = r.nextDouble() * 24 - 12; tr.by[k] = r.nextDouble() * 24 - 12; tr.br[k] = 20 + r.nextDouble() * 14;
                    }
                    tr.c = new Color(18 + r.nextInt(12), 34 + r.nextInt(16), 20 + r.nextInt(10));
                    state.trees.add(tr);
                    break;
                }
            }
        }
        Color[] carCols = {new Color(70, 60, 55), new Color(60, 70, 80), new Color(80, 55, 55), new Color(55, 70, 60), new Color(75, 75, 60)};
        for (int c : GameConfig.ROADS) {
            for (int along = 120; along < GameConfig.WW - 120; along += 250) {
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
                    state.cars.add(car);
                    state.solids.add(new double[]{car.x - car.w / 2, car.y - car.h / 2, car.x + car.w / 2, car.y + car.h / 2});
                    if (trunk) {
                        Loot l = new Loot();
                        l.kind = 1;
                        if (dir == 0) { l.x = car.x; l.y = car.y + car.h / 2 + 14; } else { l.x = car.x - car.w / 2 - 14; l.y = car.y; }
                        state.loots.add(l);
                    }
                }
            }
            for (int along = 200; along < GameConfig.WW - 100; along += 400) {
                if (nearRoad(along, 80)) continue;
                for (int dir = 0; dir < 2; dir++) {
                    Lamp lp = new Lamp();
                    if (dir == 0) { lp.x = c + GameConfig.ROAD_W / 2.0 + 8; lp.y = along; } else { lp.x = along; lp.y = c + GameConfig.ROAD_W / 2.0 + 8; }
                    lp.broken = r.nextDouble() < 0.35;
                    lp.phase = r.nextInt(53);
                    if (r.nextDouble() < 0.6) state.lamps.add(lp);
                }
            }
        }
        Color[] bodyCols = {engine.combat.bodyColor(0), engine.combat.bodyColor(3), engine.combat.bodyColor(0), new Color(85, 80, 75)};
        for (int i = 0; i < 70; i++) {
            for (int t = 0; t < 20; t++) {
                double x = 60 + r.nextDouble() * (GameConfig.WW - 120), y = 60 + r.nextDouble() * (GameConfig.WH - 120);
                if (Math.hypot(x - GameConfig.CAMP_X, y - GameConfig.CAMP_Y) < GameConfig.CAMP_R + 120 || !freeAt(x, y, 20, true)) continue;
                Corpse cp = new Corpse();
                cp.x = x; cp.y = y; cp.ang = r.nextDouble() * Math.PI * 2; cp.c = bodyCols[r.nextInt(bodyCols.length)];
                state.corpses.add(cp);
                break;
            }
        }
        for (int i = 0; i < 2600; i++) {
            float x = r.nextFloat() * GameConfig.WW, y = r.nextFloat() * GameConfig.WH;
            int kind = onRoad(x, y) || blockAt(x, y) == 0 ? 0 : 1;
            state.details.add(new float[]{x, y, kind, r.nextFloat() * 40 - 20, r.nextFloat() * 30 - 15});
        }

        // camp people
        state.leader = npc(GameConfig.LEADER, "Marsh", GameConfig.CAMP_X - 70, GameConfig.CAMP_Y - 40, new Color(110, 40, 35), new Color(60, 60, 60));
        npc(GameConfig.TRADER, "Dot", GameConfig.CAMP_X + 95, GameConfig.CAMP_Y + 10, new Color(90, 80, 50), new Color(140, 90, 40));
        npc(GameConfig.MEDIC, "Dr. Hale", GameConfig.CAMP_X - 25, GameConfig.CAMP_Y + 95, new Color(200, 200, 195), new Color(30, 25, 20));
        for (int i = 0; i < 2; i++) {
            NPC n = npc(GameConfig.SURVIVOR, i == 0 ? "Old Pete" : "Lena", GameConfig.CAMP_X + (i == 0 ? 60 : -110), GameConfig.CAMP_Y + (i == 0 ? -100 : 50),
                    new Color(70, 70, 90), new Color(150, 150, 150));
            n.state = GameConfig.SAFE; n.met = true;
        }
        // survivors out in the dark
        List<String> names = new ArrayList<>();
        Collections.addAll(names, GameConfig.NAMES);
        Collections.shuffle(names, r);
        Color[] jackets = {new Color(70, 90, 120), new Color(120, 90, 60), new Color(90, 60, 90), new Color(60, 100, 90), new Color(130, 120, 70), new Color(100, 50, 50)};
        Color[] hairs = {new Color(40, 30, 20), new Color(20, 20, 20), new Color(120, 80, 40), new Color(160, 140, 90), new Color(90, 30, 20)};
        int tries = 0;
        while (state.survivorList.size() < GameConfig.TOTAL_SURVIVORS) {
            tries++;
            Block b = state.blocks.get(r.nextInt(state.blocks.size()));
            if (b.kind != 0 && b.kind != 1 && tries < 6000) continue;
            if (b.kind == 3) continue;
            double x = b.x + 30 + r.nextDouble() * (b.w - 60), y = b.y + 30 + r.nextDouble() * (b.h - 60);
            if (Math.hypot(x - GameConfig.CAMP_X, y - GameConfig.CAMP_Y) < 800 || !freeAt(x, y, 22, true)) continue;
            boolean far = true;
            if (tries < 4000) for (NPC o : state.survivorList) if (Math.hypot(o.x - x, o.y - y) < 500) { far = false; break; }
            if (!far) continue;
            NPC n = npc(GameConfig.SURVIVOR, names.get(state.survivorList.size()), x, y, jackets[r.nextInt(jackets.length)], hairs[r.nextInt(hairs.length)]);
            n.bitten = r.nextDouble() < 0.25;
            n.armed = !n.bitten && r.nextDouble() < 0.4;
            n.bittenT = 100;
            n.greet = n.bitten ? "I'm fine! It's just a scratch, I swear. Please, take me with you."
                    : GameConfig.GREETS[r.nextInt(GameConfig.GREETS.length)] + (n.armed ? " I've got a pistol and a few rounds. I can help." : "");
            n.ang = r.nextDouble() * Math.PI * 2;
            state.survivorList.add(n);
        }
        // fake corpses: zombies lying still among the dead
        for (int i = 0; i < GameConfig.FAKE_CORPSES; i++) {
            for (int t = 0; t < 30; t++) {
                double x = 60 + r.nextDouble() * (GameConfig.WW - 120), y = 60 + r.nextDouble() * (GameConfig.WH - 120);
                if (Math.hypot(x - GameConfig.CAMP_X, y - GameConfig.CAMP_Y) < 650 || !freeAt(x, y, 20, true)) continue;
                if (!onRoad(x, y) && blockAt(x, y) != 0) continue;
                Enemy e = engine.combat.spawnEnemyAt(r.nextDouble() < 0.7 ? 0 : 3, x, y);
                e.dormant = true; e.ang = r.nextDouble() * Math.PI * 2;
                state.fakeList.add(e);
                break;
            }
        }
        buildMinimap();
    }

    NPC npc(int role, String name, double x, double y, Color jacket, Color hair) {
        NPC n = new NPC();
        n.role = role; n.name = name; n.x = x; n.y = y; n.jacket = jacket; n.hair = hair;
        n.seed = state.rnd.nextInt(1000); n.homeX = x; n.homeY = y; n.lastX = x; n.lastY = y;
        state.npcs.add(n);
        return n;
    }

    boolean nearRoad(double v, double margin) {
        for (int c : GameConfig.ROADS) if (Math.abs(v - c) < GameConfig.ROAD_W / 2.0 + margin) return true;
        return false;
    }

    boolean onRoad(double x, double y) {
        for (int c : GameConfig.ROADS) if (Math.abs(x - c) < GameConfig.ROAD_W / 2.0 || Math.abs(y - c) < GameConfig.ROAD_W / 2.0) return true;
        return false;
    }

    int blockAt(double x, double y) {
        for (Block b : state.blocks) if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h) return b.kind;
        return -1;
    }

    boolean freeAt(double x, double y, double r, boolean avoidCamp) {
        if (x < r + 20 || y < r + 20 || x > GameConfig.WW - r - 20 || y > GameConfig.WH - r - 20) return false;
        for (double[] s : state.solids) if (x + r > s[0] && x - r < s[2] && y + r > s[1] && y - r < s[3]) return false;
        for (Tree t : state.trees) if (Math.abs(t.x - x) < r + 10 && Math.abs(t.y - y) < r + 10) return false;
        return !avoidCamp || Math.hypot(x - GameConfig.CAMP_X, y - GameConfig.CAMP_Y) > GameConfig.CAMP_R + r + 20;
    }

    void resolve(double x, double y, double r, boolean avoidCamp) {
        for (double[] s : state.solids) {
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
        for (Tree t : state.trees) {
            if (Math.abs(t.x - x) > r + 8 || Math.abs(t.y - y) > r + 8) continue;
            double dx = x - t.x, dy = y - t.y, d = Math.hypot(dx, dy);
            if (d < r + 7 && d > 0.0001) { x = t.x + dx / d * (r + 7); y = t.y + dy / d * (r + 7); }
        }
        if (avoidCamp) {
            double dx = x - GameConfig.CAMP_X, dy = y - GameConfig.CAMP_Y, d = Math.hypot(dx, dy);
            if (d < GameConfig.CAMP_R + r && d > 0.0001) { x = GameConfig.CAMP_X + dx / d * (GameConfig.CAMP_R + r); y = GameConfig.CAMP_Y + dy / d * (GameConfig.CAMP_R + r); }
        }
        state.rx = Math.max(r, Math.min(GameConfig.WW - r, x));
        state.ry = Math.max(r, Math.min(GameConfig.WH - r, y));
    }

    boolean blocked(double x, double y) {
        for (double[] s : state.solids) if (x > s[0] && x < s[2] && y > s[1] && y < s[3]) return true;
        for (Tree t : state.trees) if (Math.abs(t.x - x) < 8 && Math.abs(t.y - y) < 8 && Math.hypot(t.x - x, t.y - y) < 7) return true;
        return false;
    }

    void buildMinimap() {
        state.minimap = new BufferedImage(GameConfig.MM, GameConfig.MM, BufferedImage.TYPE_INT_ARGB);
        Graphics2D m = state.minimap.createGraphics();
        double s = GameConfig.MM / (double) GameConfig.WW;
        m.setColor(new Color(14, 18, 14));
        m.fillRect(0, 0, GameConfig.MM, GameConfig.MM);
        for (Block b : state.blocks) {
            m.setColor(b.kind == 0 ? new Color(42, 42, 45) : b.kind == 1 ? new Color(18, 40, 20) : b.kind == 2 ? new Color(30, 38, 26) : new Color(28, 34, 26));
            m.fill(new Rectangle2D.Double(b.x * s, b.y * s, b.w * s, b.h * s));
        }
        m.setColor(new Color(72, 72, 68));
        for (int c : GameConfig.ROADS) {
            m.fill(new Rectangle2D.Double((c - GameConfig.ROAD_W / 2.0) * s, 0, GameConfig.ROAD_W * s, GameConfig.MM));
            m.fill(new Rectangle2D.Double(0, (c - GameConfig.ROAD_W / 2.0) * s, GameConfig.MM, GameConfig.ROAD_W * s));
        }
        m.setColor(new Color(95, 92, 88));
        for (Building b : state.buildings) m.fill(new Rectangle2D.Double(b.x * s, b.y * s, Math.max(1, b.w * s), Math.max(1, b.h * s)));
        m.setColor(new Color(200, 120, 50));
        m.draw(new Ellipse2D.Double((GameConfig.CAMP_X - GameConfig.CAMP_R) * s, (GameConfig.CAMP_Y - GameConfig.CAMP_R) * s, GameConfig.CAMP_R * 2 * s, GameConfig.CAMP_R * 2 * s));
        m.dispose();
    }

    void updateCamera() {
        state.camX = Math.max(0, Math.min(GameConfig.WW - GameConfig.W, state.px - GameConfig.W / 2.0));
        state.camY = Math.max(0, Math.min(GameConfig.WH - GameConfig.H, state.py - GameConfig.H / 2.0));
    }

    NPC nearestNpc(double range) {
        NPC best = null; double bd = range;
        for (NPC n : state.npcs) { double d = Math.hypot(n.x - state.px, n.y - state.py); if (d < bd) { bd = d; best = n; } }
        return best;
    }

    Loot nearestLoot(double range) {
        Loot best = null; double bd = range;
        for (Loot l : state.loots) {
            if (l.searched) continue;
            double d = Math.hypot(l.x - state.px, l.y - state.py);
            if (d < bd) { bd = d; best = l; }
        }
        return best;
    }

}
