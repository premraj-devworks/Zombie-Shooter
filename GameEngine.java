import java.awt.Color;
import java.awt.event.KeyEvent;
import java.util.Iterator;

/** Coordinates each frame of gameplay and owns the game systems. */
final class GameEngine {
    final GameState state = new GameState();
    final GameSession session = new GameSession(this);
    final WorldSystem world = new WorldSystem(this);
    final CombatSystem combat = new CombatSystem(this);
    final DialogueSystem dialogue = new DialogueSystem(this);

    GameEngine(GameDatabase db) {
        state.db = db;
        if (db != null) state.flickerOn = !"off".equals(db.getSetting("torch_flicker", "on"));
        session.refreshTitle();
    }

    void close() {
        if (state.db != null) state.db.close();
    }

    void update(double dt) {
        state.tick++;
        if (state.screen != GameConfig.PLAY) return;
        for (Iterator<Msg> it = state.msgs.iterator(); it.hasNext();) if (--it.next().life <= 0) it.remove();
        if (state.gameOver || state.won || state.paused || state.dlgNpc != null) return;     // time stops while you talk
        state.elapsed += dt;
        if (state.shake > 0) state.shake--;
        if (state.invuln > 0) state.invuln--;
        if (state.shHit > 0) state.shHit--;
        if (state.flashT > 0) state.flashT--;
        if (state.medCd > 0) state.medCd -= dt;

        if (state.flickT > 0) {
            state.flickT--;
            state.torchI = state.rnd.nextInt(4) == 0 ? 0.05 : 0.3 + state.rnd.nextDouble() * 0.7;
        } else {
            state.torchI = 1;
            if (state.flickerOn && state.rnd.nextDouble() < 0.003) state.flickT = 8 + state.rnd.nextInt(22);
        }

        if (state.adT > 0) { state.adT -= dt; if (state.adT <= 0) { state.adT = 0; state.adCd = GameConfig.AD_CD; state.adCrash = GameConfig.AD_CRASH; } }
        else if (state.adCd > 0) state.adCd = Math.max(0, state.adCd - dt);
        if (state.adCrash > 0) state.adCrash = Math.max(0, state.adCrash - dt);
        if (state.shT > 0) { state.shT -= dt; if (state.shT <= 0) combat.lowerShield(); }
        else if (state.shCd > 0) state.shCd = Math.max(0, state.shCd - dt);
        for (int i = 0; i < state.cyl.length; i++) if (state.cyl[i] > 0) { state.cyl[i] = Math.max(0, state.cyl[i] - dt); break; }
        if (state.rvCool > 0) state.rvCool -= dt;
        if (state.lockout > 0) state.lockout -= dt;
        if (state.volley > 0) { state.volleyIdle += dt; if (state.volleyIdle > 1.5) state.volley = 0; }
        if (state.reloadT > 0) {
            state.reloadT -= dt;
            if (state.reloadT <= 0) { int take = Math.min(state.magSize - state.mag, state.reserve); state.mag += take; state.reserve -= take; state.reloadT = 0; }
        }

        if (state.grabber != null) {
            if (!state.enemies.contains(state.grabber) || state.grabber.down > 0 || state.grabber.stun > 0) combat.releaseGrab(false);
            else {
                state.grabT -= dt;
                if (state.grabT <= 0) {
                    state.hp -= state.grabDmgCur; state.invuln = 30; state.shake = 16; state.flinch = 1; state.flickT = 20;
                    combat.burst(state.px, state.py, new Color(150, 20, 20), 22);
                    combat.addDecal(state.px, state.py, 22, new Color(90, 10, 10, 130));
                    combat.releaseGrab(true);
                    if (state.hp <= 0) { combat.die(); return; }
                }
            }
        }

        // ---- player movement ----
        double dx = 0, dy = 0;
        if (state.keys[KeyEvent.VK_W] || state.keys[KeyEvent.VK_UP]) dy--;
        if (state.keys[KeyEvent.VK_S] || state.keys[KeyEvent.VK_DOWN]) dy++;
        if (state.keys[KeyEvent.VK_A] || state.keys[KeyEvent.VK_LEFT]) dx--;
        if (state.keys[KeyEvent.VK_D] || state.keys[KeyEvent.VK_RIGHT]) dx++;
        state.aim = Math.atan2(state.my + state.camY - state.py, state.mx + state.camX - state.px);
        boolean moving = dx != 0 || dy != 0;
        if (state.exhausted && state.stamina >= 30) state.exhausted = false;
        state.sprinting = state.keys[KeyEvent.VK_SHIFT] && moving && !state.exhausted && state.stamina > 0 && state.shT <= 0 && state.grabber == null && state.adCrash <= 0;
        if (state.grabber == null && moving) {
            double len = Math.hypot(dx, dy), ux = dx / len, uy = dy / len, max;
            if (state.sprinting) max = GameConfig.P_SPRINT;
            else {
                max = (state.mouseDown && state.adT <= 0) ? GameConfig.P_SPEED_FIRE : GameConfig.P_SPEED;
                double facing = ux * Math.cos(state.aim) + uy * Math.sin(state.aim);
                if (facing < 0) max *= 1 + (GameConfig.P_BACKPEDAL - 1) * -facing;
            }
            if (state.adT > 0) max *= 1.2; else if (state.adCrash > 0) max *= 0.8;
            if (state.shT > 0) max = Math.min(max, GameConfig.SH_SPEED);
            state.pvx += (ux * max - state.pvx) * GameConfig.P_ACCEL;
            state.pvy += (uy * max - state.pvy) * GameConfig.P_ACCEL;
        } else {
            state.pvx *= GameConfig.P_FRICTION; state.pvy *= GameConfig.P_FRICTION;
            if (state.grabber != null) { state.pvx *= 0.5; state.pvy *= 0.5; }
        }
        if (state.sprinting) {
            state.stamina -= state.adT > 0 ? GameConfig.STAMINA_DRAIN * 0.5 : GameConfig.STAMINA_DRAIN;
            if (state.stamina <= 0) { state.stamina = 0; state.exhausted = true; }
        } else state.stamina = Math.min(100, state.stamina + (state.adT > 0 ? GameConfig.STAMINA_REGEN * 2 : GameConfig.STAMINA_REGEN));
        double ox = state.px, oy = state.py;
        world.resolve(state.px + state.pvx, state.py + state.pvy, 12, false);
        state.px = state.rx; state.py = state.ry;
        if (Math.abs(state.px - (ox + state.pvx)) > 0.01) state.pvx *= 0.5;
        if (Math.abs(state.py - (oy + state.pvy)) > 0.01) state.pvy *= 0.5;
        world.updateCamera();

        double spd = Math.hypot(state.pvx, state.pvy);
        if (spd > 0.25) {
            double mAng = Math.atan2(state.pvy, state.pvx);
            double back = Math.cos(mAng - state.aim) < -0.2 ? Math.PI : 0;
            double target = mAng + back;
            state.legAng += Math.atan2(Math.sin(target - state.legAng), Math.cos(target - state.legAng)) * 0.3;
            double prev = state.stride;
            state.stride += spd * 0.13;
            if (Math.floor(prev / Math.PI) != Math.floor(state.stride / Math.PI) && spd > 1.5) {
                double side = (Math.floor(state.stride / Math.PI) % 2 == 0) ? 1 : -1;
                combat.dust(state.px + Math.cos(state.legAng + Math.PI / 2) * 5 * side, state.py + Math.sin(state.legAng + Math.PI / 2) * 5 * side, 2);
            }
        } else state.stride += (Math.round(state.stride / Math.PI) * Math.PI - state.stride) * 0.25;
        if (state.recoil > 0) state.recoil = state.recoil < 0.2 ? 0 : state.recoil * 0.72;
        if (state.flinch > 0) state.flinch = Math.max(0, state.flinch - 0.08);

        // ---- weapons ----
        if (state.shootCool > 0) state.shootCool--;
        if (state.mouseDown && state.shootCool == 0 && state.shT <= 0 && state.reloadT <= 0 && !state.sprinting && state.searching == null) {
            if (state.mag > 0) {
                double spread = state.adT > 0 ? 0.03 : 0.08 + Math.min(spd, 3.4) * 0.025;
                combat.fireBullet(state.px + Math.cos(state.aim) * 26, state.py + Math.sin(state.aim) * 26, state.aim + (state.rnd.nextDouble() - 0.5) * spread, 12, true, false, GameConfig.RIFLE_DMG);
                state.mag--;
                state.shootCool = state.adT > 0 ? 6 : 8;
                state.recoil = Math.max(state.recoil, 3.2);
                state.flashT = Math.max(state.flashT, 2);
                state.pvx -= Math.cos(state.aim) * 0.12; state.pvy -= Math.sin(state.aim) * 0.12;
                combat.noise(state.px, state.py, 520);
                combat.burst(state.px + Math.cos(state.aim) * 30, state.py + Math.sin(state.aim) * 30, new Color(255, 220, 120), 2);
            } else { combat.startReload(); state.shootCool = 12; }
        }
        if (state.revQueued) { state.revQueued = false; combat.tryRevolver(); }

        // ---- searching ----
        if (state.searching != null) {
            if (!state.keys[KeyEvent.VK_E] || state.grabber != null || Math.hypot(state.searching.x - state.px, state.searching.y - state.py) > 55) state.searching = null;
            else {
                state.searchT += dt;
                if (state.searchT >= GameConfig.SEARCH_TIME) { Loot l = state.searching; state.searching = null; dialogue.resolveLoot(l); }
            }
        }

        dialogue.updateNpcs(dt);
        for (Enemy e : state.enemies) {
            combat.updateEnemy(e);
            if (!e.dormant && !e.grabbing) { world.resolve(e.x, e.y, e.type == 2 ? 20 : 12, true); e.x = state.rx; e.y = state.ry; }
        }
        if (state.gameOver) return;
        for (int i = 0; i < state.enemies.size(); i++) {
            Enemy a = state.enemies.get(i);
            if (a.dormant) continue;
            for (int j = i + 1; j < state.enemies.size(); j++) {
                Enemy b = state.enemies.get(j);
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

        combat.updateBullets();
        if (state.gameOver) return;

        for (Iterator<Enemy> it = state.enemies.iterator(); it.hasNext();) {
            Enemy e = it.next();
            if (e.hp <= 0) {
                it.remove();
                state.kills++;
                state.score += e.type == 0 ? 100 : e.type == 3 ? 120 : e.type == 1 ? 150 : 1000;
                combat.burst(e.x, e.y, new Color(120, 20, 20), 16);
                combat.addDecal(e.x, e.y, e.type == 2 ? 40 : 20 + state.rnd.nextInt(8), e.type == 1 ? new Color(70, 110, 20, 120) : new Color(90, 10, 10, 120));
                if (e.type == 2) { combat.dropAt(e.x, e.y, 0); combat.dropAt(e.x, e.y, 1); combat.dropAt(e.x, e.y, 2); }
                else {
                    if (state.rnd.nextInt(100) < 6) combat.dropAt(e.x, e.y, 0);
                    if (state.rnd.nextInt(100) < (state.mag + state.reserve < 40 ? 35 : 15)) combat.dropAt(e.x, e.y, 1);
                    if (state.rnd.nextInt(100) < 20) combat.dropAt(e.x, e.y, 2);
                }
            } else if (!e.dormant && !e.alert && Math.hypot(e.x - state.px, e.y - state.py) > 1700) it.remove();
        }

        for (Iterator<Pickup> it = state.pickups.iterator(); it.hasNext();) {
            Pickup p = it.next();
            if (--p.life <= 0) { it.remove(); continue; }
            if (Math.hypot(state.px - p.x, state.py - p.y) < 20) {
                if (p.kind == 0) state.hp = Math.min(100, state.hp + 25);
                else if (p.kind == 1) state.reserve += GameConfig.AMMO_BOX;
                else state.scrap += 15 + state.rnd.nextInt(16);
                combat.burst(p.x, p.y, p.kind == 0 ? new Color(230, 60, 90) : new Color(200, 180, 90), 8);
                it.remove();
            }
        }
        for (Iterator<Particle> it = state.parts.iterator(); it.hasNext();) {
            Particle p = it.next();
            p.x += p.vx; p.y += p.vy; p.vx *= 0.94; p.vy *= 0.94;
            if (--p.life <= 0) it.remove();
        }

        // ---- the dead keep coming: spawn out of sight ----
        if (--state.spawnT <= 0) {
            state.spawnT = 30;
            int active = 0;
            for (Enemy e : state.enemies) if (!e.dormant) active++;
            int cap = Math.min(42, 14 + (int) (state.elapsed / 60) * 2);
            if (active < cap) {
                for (int t = 0; t < 15; t++) {
                    double a = state.rnd.nextDouble() * Math.PI * 2, d = 700 + state.rnd.nextDouble() * 450;
                    double x = state.px + Math.cos(a) * d, y = state.py + Math.sin(a) * d;
                    if (!world.freeAt(x, y, 18, true)) continue;
                    int type = combat.randomType();
                    combat.spawnEnemyAt(type, x, y);
                    if (type == 2) session.msg("Something big is moving out there...");
                    break;
                }
            }
        }

        // ---- the camp: autosave when you arrive ----
        boolean nowInCamp = world.inCamp();
        if (nowInCamp && !state.wasInCamp) session.saveGame(false);
        state.wasInCamp = nowInCamp;

        if (!state.won && state.rescued + state.lost >= GameConfig.TOTAL_SURVIVORS) {
            boolean anyFollowing = false;
            for (NPC n : state.npcs) if (n.role == GameConfig.SURVIVOR && n.state == GameConfig.FOLLOW) anyFollowing = true;
            if (!anyFollowing) { state.won = true; session.recordRun("dawn"); session.refreshTitle(); }
        }
    }

}
