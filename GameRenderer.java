import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Draws the world, lighting, menus and HUD without owning the game loop. */
final class GameRenderer {
    private final GameEngine engine;
    private final GameState state;
    private final BufferedImage dark = new BufferedImage(GameConfig.W, GameConfig.H, BufferedImage.TYPE_INT_ARGB);

    GameRenderer(GameEngine engine) {
        this.engine = engine;
        this.state = engine.state;
    }

    boolean inView(double x, double y, double m) {
        return x > state.camX - m && x < state.camX + GameConfig.W + m && y > state.camY - m && y < state.camY + GameConfig.H + m;
    }

    void render(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (state.screen == GameConfig.TITLE) { drawTitle(g); return; }
        if (state.screen == GameConfig.HISTORY) { drawHistory(g); return; }

        AffineTransform saved = g.getTransform();
        int sx = 0, sy = 0;
        if (state.shake > 0) { sx = state.rnd.nextInt(7) - 3; sy = state.rnd.nextInt(7) - 3; }
        g.translate(sx - state.camX, sy - state.camY);

        drawGround(g);
        for (Decal d : state.decals) {
            if (!inView(d.x, d.y, 50)) continue;
            g.setColor(d.c);
            g.fill(new Ellipse2D.Double(d.x - d.r, d.y - d.r * 0.7, d.r * 2, d.r * 1.4));
        }
        drawCamp(g);
        for (Corpse c : state.corpses) if (inView(c.x, c.y, 40)) drawCorpse(g, c.x, c.y, c.ang, c.c, 0);
        for (Enemy e : state.enemies) if ((e.dormant || e.rising > 0) && inView(e.x, e.y, 40))
            drawCorpse(g, e.x, e.y, e.ang, engine.combat.bodyColor(e.type), e.rising > 0 ? 1.5 : 0);
        for (Loot l : state.loots) if (l.kind == 0 && inView(l.x, l.y, 30)) drawCrate(g, l);
        for (Tree t : state.trees) if (inView(t.x, t.y, 20)) { g.setColor(new Color(45, 32, 22)); g.fill(new Ellipse2D.Double(t.x - 6, t.y - 6, 12, 12)); }
        for (Car c : state.cars) if (inView(c.x, c.y, 60)) drawCar(g, c);
        for (Building b : state.buildings) if (inView(b.x + b.w / 2, b.y + b.h / 2, Math.max(b.w, b.h))) drawBuilding(g, b);
        for (Lamp l : state.lamps) if (inView(l.x, l.y, 20)) {
            g.setColor(new Color(20, 20, 22)); g.fill(new Ellipse2D.Double(l.x - 5, l.y - 5, 10, 10));
            g.setColor(new Color(90, 90, 80)); g.fill(new Ellipse2D.Double(l.x - 3, l.y - 3, 6, 6));
        }
        for (Pickup p : state.pickups) if (inView(p.x, p.y, 20)) drawPickup(g, p);
        for (Particle p : state.parts) {
            if (!inView(p.x, p.y, 10)) continue;
            g.setColor(new Color(p.c.getRed(), p.c.getGreen(), p.c.getBlue(), Math.min(255, p.life * 14)));
            g.fill(new Ellipse2D.Double(p.x - 2, p.y - 2, 4, 4));
        }
        for (Enemy e : state.enemies) if (!e.dormant && e.rising <= 0 && e.down > 0 && inView(e.x, e.y, 40)) drawZombie(g, e);
        for (Enemy e : state.enemies) if (!e.dormant && e.rising <= 0 && e.down <= 0 && inView(e.x, e.y, 40)) drawZombie(g, e);
        for (NPC n : state.npcs) if (inView(n.x, n.y, 30)) drawNpc(g, n);
        if (!state.gameOver && (state.invuln == 0 || (state.tick / 3) % 2 == 0)) drawPlayer(g);
        for (Bullet b : state.bullets) if (inView(b.x, b.y, 20)) drawBullet(g, b);
        for (Tree t : state.trees) if (inView(t.x, t.y, 50)) drawCanopy(g, t);
        g.setTransform(saved);

        drawDarkness(g, sx, sy);
        g.translate(sx - state.camX, sy - state.camY);
        drawInTheDark(g);
        g.setTransform(saved);

        drawGrain(g);
        if (state.adT > 0 || state.adCrash > 0) drawAdrenaline(g);
        if (state.hp < 35 && !state.gameOver) drawLowHealth(g);
        drawHud(g);
        drawCampArrow(g);
        if (state.grabber != null && !state.gameOver) drawGrab(g);
        if (state.dlgNpc != null) drawDialogue(g);
        drawCrosshair(g);
        if (state.paused) drawPause(g);
        if (state.gameOver) drawEnd(g, false);
        else if (state.won) drawEnd(g, true);
    }

    void drawGround(Graphics2D g) {
        double vx0 = state.camX - 60, vy0 = state.camY - 60, vx1 = state.camX + GameConfig.W + 60, vy1 = state.camY + GameConfig.H + 60;
        g.setColor(new Color(22, 28, 22));
        g.fill(new Rectangle2D.Double(vx0, vy0, vx1 - vx0, vy1 - vy0));
        for (Block b : state.blocks) {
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
        for (int c : GameConfig.ROADS) {
            g.fill(new Rectangle2D.Double(c - GameConfig.ROAD_W / 2.0, vy0, GameConfig.ROAD_W, vy1 - vy0));
            g.fill(new Rectangle2D.Double(vx0, c - GameConfig.ROAD_W / 2.0, vx1 - vx0, GameConfig.ROAD_W));
        }
        g.setColor(new Color(64, 64, 60));
        for (int c : GameConfig.ROADS) {
            g.fill(new Rectangle2D.Double(c - GameConfig.ROAD_W / 2.0 - 3, vy0, 3, vy1 - vy0));
            g.fill(new Rectangle2D.Double(c + GameConfig.ROAD_W / 2.0, vy0, 3, vy1 - vy0));
            g.fill(new Rectangle2D.Double(vx0, c - GameConfig.ROAD_W / 2.0 - 3, vx1 - vx0, 3));
            g.fill(new Rectangle2D.Double(vx0, c + GameConfig.ROAD_W / 2.0, vx1 - vx0, 3));
        }
        g.setColor(new Color(105, 94, 48));
        for (int c : GameConfig.ROADS) {
            for (double y = Math.floor(vy0 / 80) * 80; y < vy1; y += 80) if (!engine.world.nearRoad(y + 32, 0)) g.fill(new Rectangle2D.Double(c - 3, y + 10, 6, 44));
            for (double x = Math.floor(vx0 / 80) * 80; x < vx1; x += 80) if (!engine.world.nearRoad(x + 32, 0)) g.fill(new Rectangle2D.Double(x + 10, c - 3, 44, 6));
        }
        g.setStroke(new BasicStroke(1.4f));
        for (float[] d : state.details) {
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
        if (!inView(GameConfig.CAMP_X, GameConfig.CAMP_Y, GameConfig.CAMP_R + 40)) return;
        g.setColor(new Color(44, 38, 30));
        g.fill(new Ellipse2D.Double(GameConfig.CAMP_X - GameConfig.CAMP_R, GameConfig.CAMP_Y - GameConfig.CAMP_R, GameConfig.CAMP_R * 2, GameConfig.CAMP_R * 2));
        for (int i = 0; i < 4; i++) {
            double a = 0.6 + i * 1.55;
            AffineTransform o = g.getTransform();
            g.translate(GameConfig.CAMP_X + Math.cos(a) * 160, GameConfig.CAMP_Y + Math.sin(a) * 160);
            g.rotate(a);
            g.setColor(new Color(0, 0, 0, 90)); g.fill(new Rectangle2D.Double(-22, -16, 50, 38));
            g.setColor(i % 2 == 0 ? new Color(85, 90, 70) : new Color(95, 80, 60)); g.fill(new Rectangle2D.Double(-25, -18, 50, 36));
            g.setColor(new Color(60, 62, 50)); g.setStroke(new BasicStroke(2f)); g.draw(new Line2D.Double(-25, 0, 25, 0));
            g.setTransform(o);
        }
        g.setColor(new Color(80, 60, 35));
        g.fill(new Rectangle2D.Double(GameConfig.CAMP_X + 110, GameConfig.CAMP_Y - 15, 18, 18));
        g.fill(new Rectangle2D.Double(GameConfig.CAMP_X + 112, GameConfig.CAMP_Y + 26, 16, 16));
        g.setColor(new Color(60, 30, 20));
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(GameConfig.CAMP_X - 12, GameConfig.CAMP_Y - 6, GameConfig.CAMP_X + 12, GameConfig.CAMP_Y + 6));
        g.draw(new Line2D.Double(GameConfig.CAMP_X - 12, GameConfig.CAMP_Y + 6, GameConfig.CAMP_X + 12, GameConfig.CAMP_Y - 6));
        for (int i = 0; i < 4; i++) {
            double fr = 9 - i * 2 + state.rnd.nextDouble() * 3;
            g.setColor(i == 0 ? new Color(200, 70, 20, 200) : i == 1 ? new Color(240, 130, 30, 220) : new Color(255, 210, 90, 230));
            g.fill(new Ellipse2D.Double(GameConfig.CAMP_X - fr + state.rnd.nextDouble() * 2 - 1, GameConfig.CAMP_Y - fr - i * 2, fr * 2, fr * 2));
        }
        g.setColor(new Color(85, 65, 40));
        g.setStroke(new BasicStroke(3f));
        for (int i = 0; i < 4; i++) {
            double a0 = i * Math.PI / 2 + 0.18, ext = Math.PI / 2 - 0.36;
            g.draw(new Arc2D.Double(GameConfig.CAMP_X - GameConfig.CAMP_R, GameConfig.CAMP_Y - GameConfig.CAMP_R, GameConfig.CAMP_R * 2, GameConfig.CAMP_R * 2, -Math.toDegrees(a0 + ext), Math.toDegrees(ext), Arc2D.OPEN));
            for (double a = a0; a <= a0 + ext; a += 0.12)
                g.fill(new Ellipse2D.Double(GameConfig.CAMP_X + Math.cos(a) * GameConfig.CAMP_R - 3, GameConfig.CAMP_Y + Math.sin(a) * GameConfig.CAMP_R - 3, 6, 6));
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
        boolean under = Math.hypot(t.x - state.px, t.y - state.py) < 45;
        g.setColor(new Color(t.c.getRed(), t.c.getGreen(), t.c.getBlue(), under ? 110 : 238));
        for (int k = 0; k < 3; k++)
            g.fill(new Ellipse2D.Double(t.x + t.bx[k] - t.br[k], t.y + t.by[k] - t.br[k], t.br[k] * 2, t.br[k] * 2));
        g.setColor(new Color(t.c.getRed() + 10, t.c.getGreen() + 14, t.c.getBlue() + 6, under ? 60 : 160));
        g.fill(new Ellipse2D.Double(t.x + t.bx[0] - t.br[0] * 0.5 - 4, t.y + t.by[0] - t.br[0] * 0.5 - 4, t.br[0], t.br[0]));
    }

    void drawCorpse(Graphics2D g, double x, double y, double ang, Color body, double jitter) {
        AffineTransform o = g.getTransform();
        g.setColor(new Color(70, 8, 8, 110));
        g.fill(new Ellipse2D.Double(x - 16, y - 10, 34, 22));
        g.translate(x + (jitter > 0 ? state.rnd.nextDouble() * jitter * 2 - jitter : 0), y);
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
        drawHuman(g, n.x, n.y, n.ang, n.jacket, n.hair, n.armed || n.role == GameConfig.LEADER, n.anim, n.role == GameConfig.SURVIVOR && n.state == GameConfig.WAITING);
        if (n.flash > 0) {
            g.setColor(new Color(255, 220, 120, 200));
            g.fill(new Ellipse2D.Double(n.x + Math.cos(n.ang) * 22 - 4, n.y + Math.sin(n.ang) * 22 - 4, 8, 8));
        }
        if (n.role == GameConfig.SURVIVOR && n.state == GameConfig.FOLLOW && n.hp < 30) {
            g.setColor(new Color(0, 0, 0, 150)); g.fill(new Rectangle2D.Double(n.x - 13, n.y - 22, 26, 4));
            g.setColor(new Color(90, 170, 90)); g.fill(new Rectangle2D.Double(n.x - 13, n.y - 22, 26 * Math.max(0, n.hp) / 30.0, 4));
        }
    }

    double lampLevel(Lamp l) {
        if (!l.broken) return 0.75 + Math.sin(state.tick * 0.05 + l.phase) * 0.03;
        int phase = (state.tick / 7 + l.phase) % 53;
        if (phase < 3 || (phase > 20 && phase < 22) || (phase > 30 && phase < 44)) return 0;
        return 0.6 + state.rnd.nextDouble() * 0.15;
    }

    void drawDarkness(Graphics2D g, int sx, int sy) {
        Graphics2D d = dark.createGraphics();
        d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        d.setComposite(AlphaComposite.Src);
        d.setColor(new Color(2, 3, 8, GameConfig.DARK_ALPHA));
        d.fillRect(0, 0, GameConfig.W, GameConfig.H);
        d.translate(sx - state.camX, sy - state.camY);
        d.setComposite(AlphaComposite.DstOut);                           // every light erases some darkness
        for (Lamp l : state.lamps) {
            if (!inView(l.x, l.y, 150)) continue;
            double li = lampLevel(l);
            if (li > 0) light(d, l.x, l.y, 135, (int) (175 * li));
        }
        if (inView(GameConfig.CAMP_X, GameConfig.CAMP_Y, 400)) light(d, GameConfig.CAMP_X, GameConfig.CAMP_Y, 300 + state.rnd.nextDouble() * 18, 225);
        for (NPC n : state.npcs) {
            if (!inView(n.x, n.y, 80)) continue;
            if (n.role == GameConfig.SURVIVOR && n.state == GameConfig.WAITING) light(d, n.x, n.y, 34 + state.rnd.nextDouble() * 6, 120);
            else if (n.role == GameConfig.SURVIVOR && n.state == GameConfig.FOLLOW) light(d, n.x, n.y, 42, 100);
            if (n.flash > 0) light(d, n.x, n.y, 120, 150);
        }
        if (!state.gameOver) {
            light(d, state.px, state.py, GameConfig.AMBIENT_R, 150);
            if (state.torchI > 0.02) {
                double ox = state.px + Math.cos(state.aim) * 14, oy = state.py + Math.sin(state.aim) * 14;
                cone(d, ox, oy, state.torchRange * 1.05, GameConfig.TORCH_HALF * 1.6, (int) (110 * state.torchI));
                cone(d, ox, oy, state.torchRange, GameConfig.TORCH_HALF, (int) (238 * state.torchI));
            }
            if (state.flashT > 0) light(d, state.px + Math.cos(state.aim) * 30, state.py + Math.sin(state.aim) * 30, 200, Math.min(255, 45 * state.flashT));
        }
        for (Bullet b : state.bullets) if (!b.friendly && inView(b.x, b.y, 30)) light(d, b.x, b.y, 26, 110);
        d.dispose();
        g.drawImage(dark, 0, 0, null);
        if (!state.gameOver && state.torchI > 0.02) {
            AffineTransform o = g.getTransform();
            g.translate(sx - state.camX, sy - state.camY);
            double ox = state.px + Math.cos(state.aim) * 14, oy = state.py + Math.sin(state.aim) * 14;
            g.setColor(new Color(255, 215, 150, (int) (16 * state.torchI)));
            g.fill(coneShape(ox, oy, state.torchRange, GameConfig.TORCH_HALF));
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
        return new Arc2D.Double(x - r, y - r, r * 2, r * 2, -Math.toDegrees(state.aim + half), Math.toDegrees(half * 2), Arc2D.PIE);
    }

    void cone(Graphics2D d, double x, double y, double r, double half, int a) {
        a = Math.max(0, Math.min(255, a));
        RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float((float) x, (float) y), (float) r,
                new float[]{0f, 0.55f, 1f}, new Color[]{new Color(0, 0, 0, a), new Color(0, 0, 0, (int) (a * 0.8)), new Color(0, 0, 0, 0)});
        d.setPaint(rg);
        d.fill(coneShape(x, y, r, half));
    }

    void drawInTheDark(Graphics2D g) {
        for (Enemy e : state.enemies) {
            if (e.dormant || e.down > 0 || !inView(e.x, e.y, 30)) continue;
            double s = e.type == 2 ? 1.6 : 1.0;
            double c = Math.cos(e.ang), sn = Math.sin(e.ang);
            Color eye = e.type == 3 ? new Color(255, 50, 30) : e.type == 1 ? new Color(170, 255, 60)
                    : e.type == 2 ? new Color(255, 130, 20) : new Color(255, 205, 50);
            boolean blink = ((state.tick + (int) (e.anim * 40)) % 200) < 6 || (e.rising > 0 && (state.tick / 4) % 2 == 0);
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
                g.setColor(new Color(200, 20, 20, (state.tick / 3) % 2 == 0 ? 255 : 150));
                g.drawString("!", (int) e.x - 4, (int) (e.y - 20 * s));
            }
            if (e.stun > 0) drawStars(g, e.x, e.y - 18 * s);
        }
        for (Bullet b : state.bullets) {
            if (b.friendly || !inView(b.x, b.y, 20)) continue;
            g.setColor(new Color(150, 230, 50, 70));
            g.fill(new Ellipse2D.Double(b.x - 9, b.y - 9, 18, 18));
        }
        for (Pickup p : state.pickups) if (inView(p.x, p.y, 10) && (state.tick + (int) p.x) % 90 < 8) {
            g.setColor(new Color(255, 255, 230, 160));
            g.fill(new Ellipse2D.Double(p.x - 2, p.y - 2, 4, 4));
        }
        for (Loot l : state.loots) if (!l.searched && inView(l.x, l.y, 10) && Math.hypot(l.x - state.px, l.y - state.py) < 450 && (state.tick + (int) l.y) % 120 < 6) {
            g.setColor(new Color(255, 245, 200, 130));
            g.fill(new Ellipse2D.Double(l.x - 2, l.y - 2, 4, 4));
        }
        for (NPC n : state.npcs) {
            if (!inView(n.x, n.y, 60)) continue;
            if (n.callT > 0) {
                g.setFont(new Font("Serif", Font.ITALIC, 15));
                String t = GameConfig.CALLS[n.seed % GameConfig.CALLS.length];
                g.setColor(new Color(230, 220, 200, Math.min(255, n.callT * 4)));
                g.drawString(t, (int) n.x - g.getFontMetrics().stringWidth(t) / 2, (int) n.y - 22 - (110 - n.callT) / 8);
            }
            if ((n.role != GameConfig.SURVIVOR || n.state != GameConfig.WAITING || n.met) && Math.hypot(n.x - state.px, n.y - state.py) < 220) {
                g.setFont(new Font("SansSerif", Font.PLAIN, 11));
                g.setColor(new Color(200, 200, 190, 170));
                g.drawString(n.name, (int) n.x - g.getFontMetrics().stringWidth(n.name) / 2, (int) n.y + 26);
            }
        }
        if (state.dlgNpc == null && !state.gameOver && !state.won && state.grabber == null && !state.paused) {
            NPC n = engine.world.nearestNpc(60);
            String prompt = null; double tx = 0, ty = 0;
            if (n != null) { prompt = "[E] Talk to " + (n.met || n.role != GameConfig.SURVIVOR ? n.name : "stranger"); tx = n.x; ty = n.y; }
            else {
                Loot l = engine.world.nearestLoot(48);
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
        if (state.searching != null) {
            g.setColor(new Color(230, 200, 120));
            g.setStroke(new BasicStroke(3f));
            g.draw(new Arc2D.Double(state.px - 20, state.py - 20, 40, 40, 90, -360 * Math.min(1, state.searchT / GameConfig.SEARCH_TIME), Arc2D.OPEN));
        }
    }

    void drawGrain(Graphics2D g) {
        for (int i = 0; i < 500; i++) {
            int v = state.rnd.nextInt(80);
            g.setColor(new Color(v, v, v, 28));
            g.fillRect(state.rnd.nextInt(GameConfig.W), state.rnd.nextInt(GameConfig.H), 2, 2);
        }
    }

    void drawLowHealth(Graphics2D g) {
        double t = (state.tick % 50) / 50.0;
        double beat = Math.exp(-Math.pow((t - 0.08) * 14, 2));
        int a = (int) (50 + 110 * beat * (1 - state.hp / 35.0) + 30 * beat);
        RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float(GameConfig.W / 2f, GameConfig.H / 2f), GameConfig.W * 0.6f,
                new float[]{0.6f, 1f}, new Color[]{new Color(120, 0, 0, 0), new Color(120, 0, 0, Math.min(255, a))});
        g.setPaint(rg);
        g.fillRect(0, 0, GameConfig.W, GameConfig.H);
    }

    void drawAdrenaline(Graphics2D g) {
        if (state.adT > 0) {
            double t = (state.tick % 36) / 36.0;
            double beat = Math.max(Math.exp(-Math.pow((t - 0.05) * 18, 2)), 0.7 * Math.exp(-Math.pow((t - 0.25) * 18, 2)));
            int a = (int) (60 + 90 * beat);
            RadialGradientPaint rg = new RadialGradientPaint(new Point2D.Float(GameConfig.W / 2f, GameConfig.H / 2f), GameConfig.W * 0.62f,
                    new float[]{0.55f, 1f}, new Color[]{new Color(160, 0, 0, 0), new Color(160, 0, 0, a)});
            g.setPaint(rg);
            g.fillRect(0, 0, GameConfig.W, GameConfig.H);
        } else {
            g.setColor(new Color(60, 60, 60, (int) (70 * state.adCrash / GameConfig.AD_CRASH)));
            g.fillRect(0, 0, GameConfig.W, GameConfig.H);
        }
    }

    void drawPlayer(Graphics2D g) {
        AffineTransform old = g.getTransform();
        double spd = Math.hypot(state.pvx, state.pvy);
        double gait = Math.min(1, spd / GameConfig.P_SPEED);
        double swing = Math.sin(state.stride);
        g.setColor(new Color(0, 0, 0, 105));
        g.fill(new Ellipse2D.Double(state.px - 10, state.py - 5, 26 + gait * 3, 22));
        g.translate(state.px, state.py);
        if (state.grabber != null) g.rotate((state.rnd.nextDouble() - 0.5) * 0.12);

        AffineTransform hips = g.getTransform();
        g.rotate(state.legAng);
        double stepLen = 12 * gait;
        double back = Math.cos(state.legAng - Math.atan2(state.pvy, state.pvx)) < 0 ? -1 : 1;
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
        double hitTwist = state.flinch * 0.25 * Math.sin(state.flinch * 20);
        double lowered = state.sprinting ? 0.6 : (state.reloadT > 0 || state.searching != null) ? 0.35 : 0;
        g.rotate(state.aim + sway + hitTwist);
        g.scale(bob, bob);
        double k = -state.recoil;
        if (state.shT > 0) { drawShieldStance(g, k); g.setTransform(old); return; }

        AffineTransform body = g.getTransform();
        g.rotate(lowered);
        g.setColor(new Color(25, 25, 25));
        g.fill(new Rectangle2D.Double(8 + k, -2.5, 22, 5));
        g.setColor(new Color(45, 45, 45));
        g.fill(new Rectangle2D.Double(16 + k, -4, 6, 2));
        if (state.reloadT <= 0) { g.setColor(new Color(35, 35, 35)); g.fill(new Rectangle2D.Double(17 + k, 2.5, 4, state.magSize > 30 ? 7 : 5)); }
        g.setColor(new Color(90, 60, 30));
        g.fill(new Rectangle2D.Double(5 + k, -3.5, 10, 7));
        g.setColor(new Color(255, 240, 160, (int) (200 * Math.max(0.2, state.torchI))));
        g.fill(new Ellipse2D.Double(19 + k, -5.5, 4, 4));
        if (state.recoil > 2.5) { g.setColor(new Color(255, 220, 120, 200)); g.fill(new Ellipse2D.Double(30 + k, -4, 8, 8)); }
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
        g.setColor(state.shHit > 0 ? new Color(255, 240, 200) : new Color(110, 125, 140));
        g.draw(new Arc2D.Double(-23.5, -23.5, 47, 47, -50, 100, Arc2D.OPEN));
        g.setColor(new Color(150, 190, 220, 150));
        g.fill(new Rectangle2D.Double(17, -4, 3, 8));
        if (state.shT < 1.5) {
            g.setColor(new Color(255, 200, 80, (state.tick / 4) % 2 == 0 ? 160 : 40));
            g.fill(new Ellipse2D.Double(-3, -16, 4, 4));
        }
        g.setColor(new Color(225, 180, 140));
        g.fill(new Ellipse2D.Double(-6, -6, 12, 12));
        g.setColor(new Color(150, 40, 40));
        g.fill(new Arc2D.Double(-7, -7, 14, 14, 90, 180, Arc2D.PIE));
    }

    void drawZombie(Graphics2D g, Enemy e) {
        double s = e.type == 2 ? 1.6 : 1.0;
        Color body = e.hit > 0 ? new Color(200, 190, 180) : engine.combat.bodyColor(e.type);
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
            double a = state.tick * 0.15 + k * 2.09;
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
        if (p.life < 150 && (state.tick / 5) % 2 == 0) return;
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

    void drawHud(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(12, 10, 260, engine.world.inCamp() ? 122 : 104, 12, 12);
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        g.setColor(new Color(200, 195, 185));
        g.drawString("HEALTH", 24, 31);
        g.setColor(new Color(50, 15, 15)); g.fillRect(100, 20, 155, 13);
        g.setColor(state.hp > 35 ? new Color(160, 40, 40) : new Color(230, 100, 40));
        g.fillRect(100, 20, (int) (155 * state.hp / 100.0), 13);
        g.setColor(new Color(200, 195, 185));
        g.drawString("STAMINA", 24, 51);
        g.setColor(new Color(30, 35, 30)); g.fillRect(100, 42, 155, 8);
        g.setColor(state.exhausted ? new Color(150, 90, 60) : new Color(140, 160, 120));
        g.fillRect(100, 42, (int) (155 * state.stamina / 100.0), 8);
        g.setColor(new Color(200, 195, 185));
        g.drawString("AMMO", 24, 72);
        g.setColor(state.mag == 0 && state.reserve == 0 ? new Color(220, 70, 60) : state.mag <= 6 ? new Color(230, 170, 70) : new Color(220, 215, 200));
        g.drawString(state.reloadT > 0 ? "RELOADING..." : state.mag + " / " + state.reserve, 100, 72);
        g.setColor(new Color(200, 195, 185));
        g.drawString("SCRAP", 24, 92);
        g.setColor(new Color(190, 185, 160));
        g.drawString(String.valueOf(state.scrap), 100, 92);
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(150, 145, 135));
        g.drawString("KILLS " + state.kills + "   SCORE " + state.score, 150, 92);
        if (engine.world.inCamp()) {
            g.setColor(new Color(220, 160, 80));
            g.drawString("SAFE AT CAMP - press F5 to save", 24, 112);
        }

        int fy = 142;
        for (NPC n : state.npcs) {
            if (n.role != GameConfig.SURVIVOR || n.state != GameConfig.FOLLOW) continue;
            g.setColor(new Color(0, 0, 0, 150)); g.fillRoundRect(12, fy - 13, 150, 18, 6, 6);
            g.setColor(new Color(200, 210, 190));
            g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g.drawString(n.name + (n.armed ? " (armed)" : ""), 20, fy);
            g.setColor(new Color(40, 50, 40)); g.fillRect(110, fy - 8, 44, 6);
            g.setColor(new Color(90, 170, 90)); g.fillRect(110, fy - 8, (int) (44 * Math.max(0, n.hp) / 30.0), 6);
            fy += 22;
        }

        int mmx = GameConfig.W - GameConfig.MM - 12, mmy = 12;
        g.setColor(new Color(0, 0, 0, 180)); g.fillRect(mmx - 4, mmy - 4, GameConfig.MM + 8, GameConfig.MM + 44);
        g.drawImage(state.minimap, mmx, mmy, null);
        double s = GameConfig.MM / (double) GameConfig.WW;
        g.setColor(new Color(255, 255, 255, 40));
        g.drawRect(mmx + (int) (state.camX * s), mmy + (int) (state.camY * s), (int) (GameConfig.W * s), (int) (GameConfig.H * s));
        for (NPC n : state.npcs) {
            if (n.role != GameConfig.SURVIVOR || n.state == GameConfig.SAFE) continue;
            if (n.state == GameConfig.FOLLOW) g.setColor(new Color(110, 220, 110));
            else if (n.known) g.setColor(new Color(240, 220, 90, (state.tick / 15) % 2 == 0 ? 255 : 110));
            else continue;
            g.fill(new Ellipse2D.Double(mmx + n.x * s - 2, mmy + n.y * s - 2, 4, 4));
        }
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(mmx + state.px * s - 2.5, mmy + state.py * s - 2.5, 5, 5));
        g.draw(new Line2D.Double(mmx + state.px * s, mmy + state.py * s, mmx + state.px * s + Math.cos(state.aim) * 7, mmy + state.py * s + Math.sin(state.aim) * 7));
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.setColor(new Color(110, 220, 110));
        g.drawString("RESCUED " + state.rescued + "/" + GameConfig.TOTAL_SURVIVORS, mmx, mmy + GameConfig.MM + 16);
        g.setColor(new Color(200, 80, 70));
        g.drawString("LOST " + state.lost, mmx + 115, mmy + GameConfig.MM + 16);
        g.setColor(new Color(170, 165, 155));
        int secs = (int) state.elapsed;
        g.drawString(String.format("NIGHT  %02d:%02d", secs / 60, secs % 60), mmx, mmy + GameConfig.MM + 34);

        int pw = 150, ph = 56, gap = 10, x0 = (GameConfig.W - (pw * 3 + gap * 2)) / 2, y0 = GameConfig.H - ph - 10;
        abilityPanel(g, x0, y0, pw, ph, "[Q] ADRENALINE", state.adT, GameConfig.AD_DUR, state.adCd, GameConfig.AD_CD, new Color(235, 80, 70),
                state.adCrash > 0 ? String.format("WINDED %.1fs", state.adCrash) : null);
        abilityPanel(g, x0 + pw + gap, y0, pw, ph, "[C] RIOT SHIELD", state.shT, GameConfig.SH_DUR, state.shCd, GameConfig.SH_CD, new Color(170, 185, 200),
                state.shT > 0 ? String.format("RAISED %.1fs", state.shT) : null);
        revolverPanel(g, x0 + (pw + gap) * 2, y0, pw, ph);
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(200, 200, 200, 110));
        String help = "WASD move | SHIFT sprint | Click shoot | R reload | E talk / hold E search | Q Adrenaline | C Shield | RMB/F Revolver | ESC pause";
        g.drawString(help, (GameConfig.W - g.getFontMetrics().stringWidth(help)) / 2, GameConfig.H - ph - 18);

        g.setFont(new Font("SansSerif", Font.PLAIN, 13));
        int my0 = GameConfig.H - ph - 34 - state.msgs.size() * 18;
        for (Msg m : state.msgs) {
            g.setColor(new Color(230, 220, 195, Math.min(230, m.life * 4)));
            g.drawString(m.t, 20, my0 += 18);
        }
    }

    void drawCampArrow(Graphics2D g) {
        if (Math.hypot(GameConfig.CAMP_X - state.px, GameConfig.CAMP_Y - state.py) < 420) return;
        double a = Math.atan2(GameConfig.CAMP_Y - state.py, GameConfig.CAMP_X - state.px);
        double ex = GameConfig.W / 2.0 + Math.cos(a) * (GameConfig.W / 2.0 - 60), ey = GameConfig.H / 2.0 + Math.sin(a) * (GameConfig.H / 2.0 - 110);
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
        int bx = 150, bw = GameConfig.W - 300;
        g.setFont(new Font("Serif", Font.ITALIC, 15));
        List<String> lines = wrap(g.getFontMetrics(), "\"" + state.dlgText + "\"", bw - 36);
        int bh = 50 + lines.size() * 19 + 10 + state.dlgOpts.length * 21 + 24;
        int by = GameConfig.H - 100 - bh;
        g.setColor(new Color(8, 8, 10, 230));
        g.fillRoundRect(bx, by, bw, bh, 12, 12);
        g.setColor(new Color(120, 100, 70));
        g.setStroke(new BasicStroke(1.5f));
        g.drawRoundRect(bx, by, bw, bh, 12, 12);
        NPC n = state.dlgNpc;
        String title = n.role == GameConfig.LEADER ? "Marsh - camp leader" : n.role == GameConfig.TRADER ? "Dot - trader" : n.role == GameConfig.MEDIC ? "Dr. Hale - medic"
                : n.state == GameConfig.WAITING && !n.met ? "Stranger" : n.name;
        g.setFont(new Font("Serif", Font.BOLD, 18));
        g.setColor(new Color(220, 170, 100));
        g.drawString(title, bx + 18, by + 26);
        g.setFont(new Font("Serif", Font.ITALIC, 15));
        g.setColor(new Color(225, 220, 205));
        int y = by + 50;
        for (String l : lines) { g.drawString(l, bx + 18, y); y += 19; }
        g.setFont(new Font("SansSerif", Font.PLAIN, 14));
        y += 10;
        for (int i = 0; i < state.dlgOpts.length; i++) {
            g.setColor(new Color(235, 200, 120));
            g.drawString((i + 1) + ")", bx + 24, y);
            g.setColor(new Color(220, 215, 200));
            g.drawString(state.dlgOpts[i], bx + 48, y);
            y += 21;
        }
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(160, 155, 145));
        g.drawString("press 1-" + state.dlgOpts.length + " to answer   |   E / ESC to leave", bx + 18, by + bh - 10);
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
        for (int i = 0; i < state.cyl.length; i++) {
            int cx = x + 12 + i * 27, cy = y + 28;
            g.setColor(new Color(40, 40, 45));
            g.fillOval(cx, cy, 18, 18);
            g.setColor(gold);
            if (state.cyl[i] <= 0) g.fillOval(cx, cy, 18, 18);
            else g.fillArc(cx, cy, 18, 18, 90, -(int) (360 * (1 - state.cyl[i] / GameConfig.REV_RECHARGE)));
            g.setColor(new Color(220, 200, 150, 140));
            g.setStroke(new BasicStroke(1.2f));
            g.drawOval(cx, cy, 18, 18);
        }
        if (state.lockout > 0) {
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(255, 120, 90));
            g.drawString("COCKING", x + w - 54, y + 20);
        }
    }

    void drawGrab(Graphics2D g) {
        double spx = state.px - state.camX, spy = state.py - state.camY;
        int pr = 26 + (state.tick / 4) % 3 * 2;
        g.setColor(new Color(200, 30, 30, 170));
        g.setStroke(new BasicStroke(3f));
        g.drawOval((int) spx - pr, (int) spy - pr, pr * 2, pr * 2);
        int bw = 150;
        int bx = Math.max(12, Math.min(GameConfig.W - bw - 12, (int) spx - bw / 2));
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
        g.fillRect(bx, by, (int) (bw * Math.min(1.0, state.grabPresses / (double) engine.combat.grabNeed())), 9);
        g.setColor(new Color(50, 40, 40));
        g.fillRect(bx, by + 13, bw, 5);
        g.setColor(new Color(200, 45, 45));
        g.fillRect(bx, by + 13, (int) (bw * Math.max(0, state.grabT / GameConfig.GRAB_TIME)), 5);
    }

    void drawCrosshair(Graphics2D g) {
        g.setColor(new Color(220, 70, 50, 200));
        g.setStroke(new BasicStroke(1.6f));
        g.drawOval(state.mx - 9, state.my - 9, 18, 18);
        g.drawLine(state.mx - 15, state.my, state.mx - 5, state.my); g.drawLine(state.mx + 5, state.my, state.mx + 15, state.my);
        g.drawLine(state.mx, state.my - 15, state.mx, state.my - 5); g.drawLine(state.mx, state.my + 5, state.mx, state.my + 15);
        if (state.reloadT > 0) {
            g.setColor(new Color(230, 200, 120));
            g.setStroke(new BasicStroke(2.5f));
            g.drawArc(state.mx - 14, state.my - 14, 28, 28, 90, -(int) (360 * (1 - state.reloadT / state.reloadTime)));
        } else if (state.mag == 0) {
            g.setFont(new Font("SansSerif", Font.BOLD, 11));
            g.setColor(new Color(230, 90, 70));
            g.drawString(state.reserve > 0 ? "R" : "EMPTY", state.mx + 14, state.my - 12);
        }
    }

    void drawPause(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 190));
        g.fillRect(0, 0, GameConfig.W, GameConfig.H);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 54));
        center(g, "PAUSED", GameConfig.H / 2 - 60, new Color(200, 190, 170));
        g.setFont(new Font("SansSerif", Font.PLAIN, 17));
        center(g, "[ESC] Resume", GameConfig.H / 2, new Color(225, 220, 205));
        center(g, engine.world.inCamp() ? "[F5] Save" : "You can only save inside the camp", GameConfig.H / 2 + 30, new Color(225, 220, 205));
        center(g, "[T] Quit to title  (progress since your last camp save is lost)", GameConfig.H / 2 + 60, new Color(200, 160, 140));
    }

    void drawEnd(Graphics2D g, boolean dawn) {
        g.setColor(dawn ? new Color(40, 30, 25, 215) : new Color(0, 0, 0, 215));
        g.fillRect(0, 0, GameConfig.W, GameConfig.H);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 64));
        if (dawn) center(g, "DAWN", GameConfig.H / 2 - 80, new Color(230, 170, 90));
        else center(g, "YOU DIDN'T SURVIVE", GameConfig.H / 2 - 80, new Color(160, 30, 30));
        g.setFont(new Font("Serif", Font.PLAIN, 24));
        if (dawn) center(g, "The night is over. You brought " + state.rescued + " of " + GameConfig.TOTAL_SURVIVORS + " survivors home.", GameConfig.H / 2 - 25, new Color(225, 215, 195));
        else center(g, "Rescued " + state.rescued + "   |   Lost " + state.lost + "   |   Kills " + state.kills, GameConfig.H / 2 - 25, new Color(205, 200, 185));
        center(g, "Score " + state.score + "   |   Best " + state.best, GameConfig.H / 2 + 12, new Color(205, 200, 185));
        g.setFont(new Font("SansSerif", Font.BOLD, 17));
        int y = GameConfig.H / 2 + 70;
        if (!dawn && state.saveInfo != null) { center(g, "[C] Continue from your last camp save", y, new Color(230, 230, 230)); y += 28; }
        center(g, "[N] New night", y, new Color(230, 230, 230));
        center(g, "[T] Title screen", y + 28, new Color(230, 230, 230));
    }

    void drawTitle(Graphics2D g) {
        g.setColor(new Color(6, 7, 9));
        g.fillRect(0, 0, GameConfig.W, GameConfig.H);
        Random r = new Random(3);                                       // eyes watching from the dark
        for (int i = 0; i < 26; i++) {
            double x = r.nextDouble() * GameConfig.W, y = r.nextDouble() * GameConfig.H;
            if (Math.abs(y - GameConfig.H / 2.0) < 170 && Math.abs(x - GameConfig.W / 2.0) < 330) continue;
            if (((state.tick / 3 + i * 37) % 260) < 8) continue;
            Color c = r.nextInt(4) == 0 ? new Color(255, 60, 30) : new Color(255, 200, 60);
            double drift = Math.sin(state.tick * 0.01 + i) * 4;
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 60));
            g.fill(new Ellipse2D.Double(x + drift - 9, y - 5, 22, 10));
            g.setColor(c);
            g.fill(new Ellipse2D.Double(x + drift - 3, y - 1.5, 3, 3));
            g.fill(new Ellipse2D.Double(x + drift + 4, y - 1.5, 3, 3));
        }
        drawGrain(g);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 76));
        center(g, "DEAD STREET", GameConfig.H / 2 - 120, new Color(160, 30, 30));
        g.setFont(new Font("Serif", Font.ITALIC, 28));
        center(g, "Last Night", GameConfig.H / 2 - 78, new Color(200, 185, 160));
        g.setFont(new Font("SansSerif", Font.BOLD, 18));
        int y = GameConfig.H / 2 - 10;
        if (state.saveInfo != null) {
            center(g, "[C] Continue", y, new Color(235, 230, 215));
            g.setFont(new Font("SansSerif", Font.PLAIN, 13));
            int secs = (int) state.saveInfo.elapsed;
            center(g, String.format("saved %s  -  rescued %d/%d  -  night %02d:%02d", state.saveInfo.savedAt, state.saveInfo.rescued, GameConfig.TOTAL_SURVIVORS, secs / 60, secs % 60),
                    y + 20, new Color(160, 150, 135));
            g.setFont(new Font("SansSerif", Font.BOLD, 18));
            y += 52;
        }
        center(g, "[N] New night", y, new Color(235, 230, 215));
        center(g, "[H] Run history", y + 32, new Color(235, 230, 215));
        center(g, "[F] Torch flicker: " + (state.flickerOn ? "ON" : "OFF"), y + 64, new Color(235, 230, 215));
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        if (state.db == null) center(g, "SQLite driver not found: saving and run history are disabled. Run with sqlite-jdbc.jar on the classpath.", GameConfig.H - 40, new Color(220, 120, 90));
        else center(g, "Best score: " + state.best + "    |    progress is saved to deadstreet.db when you reach the camp", GameConfig.H - 40, new Color(140, 135, 125));
    }

    void drawHistory(Graphics2D g) {
        g.setColor(new Color(8, 9, 11));
        g.fillRect(0, 0, GameConfig.W, GameConfig.H);
        g.setFont(new Font("Serif", Font.BOLD | Font.ITALIC, 46));
        center(g, "Run History", 90, new Color(200, 170, 120));
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        int[] cols = {110, 160, 330, 440, 530, 610, 700};
        String[] heads = {"#", "DATE", "OUTCOME", "RESCUED", "LOST", "KILLS", "SCORE"};
        g.setColor(new Color(170, 160, 140));
        for (int i = 0; i < heads.length; i++) g.drawString(heads[i], cols[i], 150);
        g.drawString("TIME", 790, 150);
        g.setFont(new Font("SansSerif", Font.PLAIN, 14));
        if (state.history.isEmpty()) center(g, state.db == null ? "SQLite is not available." : "No runs yet. Survive a night.", 220, new Color(160, 150, 140));
        for (int i = 0; i < state.history.size(); i++) {
            GameDatabase.RunRecord r = state.history.get(i);
            int y = 182 + i * 30;
            g.setColor(r.outcome.equals("dawn") ? new Color(230, 190, 120) : new Color(205, 200, 190));
            int secs = (int) r.seconds;
            String[] vals = {String.valueOf(i + 1), r.playedAt, r.outcome.equals("dawn") ? "Survived" : "Died",
                    String.valueOf(r.rescued), String.valueOf(r.lost), String.valueOf(r.kills), String.valueOf(r.score)};
            for (int c = 0; c < vals.length; c++) g.drawString(vals[c], cols[c], y);
            g.drawString(String.format("%02d:%02d", secs / 60, secs % 60), 790, y);
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 15));
        center(g, "[ESC] Back", GameConfig.H - 50, new Color(230, 230, 230));
    }

    void center(Graphics2D g, String s, int y, Color c) {
        g.setColor(c);
        g.drawString(s, (GameConfig.W - g.getFontMetrics().stringWidth(s)) / 2, y);
    }

}
