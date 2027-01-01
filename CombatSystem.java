import java.awt.Color;
import java.util.Iterator;

/** Handles enemies, weapons, abilities, damage, projectiles and combat effects. */
final class CombatSystem {
    private final GameEngine engine;
    private final GameState state;

    CombatSystem(GameEngine engine) {
        this.engine = engine;
        this.state = engine.state;
    }

    int danger() { return 1 + (int) (state.elapsed / 90); }

    int randomType() {
        int d = danger();
        if (state.elapsed > 180 && state.rnd.nextDouble() < 0.04) return 2;
        int roll = state.rnd.nextInt(100);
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
        e.cool = 60 + state.rnd.nextInt(80);
        e.anim = state.rnd.nextDouble() * 6;
        e.lungeCd = 60 + state.rnd.nextInt(60);
        e.wanderAng = state.rnd.nextDouble() * Math.PI * 2;
        e.lastX = x; e.lastY = y;
        state.enemies.add(e);
        return e;
    }

    void noise(double x, double y, double r) {
        for (Enemy e : state.enemies) if (!e.dormant && Math.hypot(e.x - x, e.y - y) < r) e.alert = true;
    }

    boolean inTorch(double x, double y) {
        double d = Math.hypot(x - state.px, y - state.py);
        if (d > state.torchRange) return false;
        double a = Math.atan2(y - state.py, x - state.px);
        return Math.abs(Math.atan2(Math.sin(a - state.aim), Math.cos(a - state.aim))) < GameConfig.TORCH_HALF * 1.2;
    }

    boolean shieldBlocks(double srcDir) {
        if (state.shT <= 0) return false;
        return Math.abs(Math.atan2(Math.sin(srcDir - state.aim), Math.cos(srcDir - state.aim))) < GameConfig.SH_ARC;
    }

    int grabNeed() { return state.adT > 0 ? (state.grabNeedCur + 1) / 2 : state.grabNeedCur; }

    void raiseShield() {
        state.shT = GameConfig.SH_DUR;
        state.reloadT = 0;
        for (Enemy e : state.enemies) {
            if (e.dormant) continue;
            double d = Math.hypot(e.x - state.px, e.y - state.py);
            if (d < 48 && shieldBlocks(Math.atan2(e.y - state.py, e.x - state.px)) && !e.grabbing) {
                double a = Math.atan2(e.y - state.py, e.x - state.px);
                double f = e.type == 2 ? 2 : 7;
                e.kx = Math.cos(a) * f; e.ky = Math.sin(a) * f;
                e.stun = Math.max(e.stun, e.type == 2 ? 15 : 40);
                e.wind = 0; e.lunge = 0;
                burst(e.x, e.y, new Color(200, 200, 190), 5);
            }
        }
        if (state.grabber != null) releaseGrab(true);
        state.shake = Math.max(state.shake, 3);
    }

    void lowerShield() { state.shT = 0; state.shCd = GameConfig.SH_CD; }

    void blockSpark(double x, double y) { state.shHit = 8; burst(x, y, new Color(230, 220, 180), 4); }

    void startReload() {
        if (state.reloadT <= 0 && state.mag < state.magSize && state.reserve > 0 && state.shT <= 0) state.reloadT = state.reloadTime;
    }

    void fireBullet(double x, double y, double ang, double speed, boolean friendly, boolean special, int dmg) {
        Bullet b = new Bullet();
        b.x = x; b.y = y; b.vx = Math.cos(ang) * speed; b.vy = Math.sin(ang) * speed;
        b.friendly = friendly; b.special = special; b.dmg = dmg;
        b.life = friendly ? 75 : 140;
        state.bullets.add(b);
    }

    void burst(double x, double y, Color c, int n) {
        for (int i = 0; i < n; i++) {
            Particle p = new Particle();
            double a = state.rnd.nextDouble() * Math.PI * 2, s = 1 + state.rnd.nextDouble() * 3;
            p.x = x; p.y = y; p.vx = Math.cos(a) * s; p.vy = Math.sin(a) * s;
            p.life = 15 + state.rnd.nextInt(15); p.c = c;
            state.parts.add(p);
        }
    }

    void dust(double x, double y, int n) {
        for (int i = 0; i < n; i++) {
            Particle p = new Particle();
            double a = state.rnd.nextDouble() * Math.PI * 2, s = 0.2 + state.rnd.nextDouble() * 0.6;
            p.x = x; p.y = y; p.vx = Math.cos(a) * s; p.vy = Math.sin(a) * s;
            p.life = 8 + state.rnd.nextInt(8); p.c = new Color(110, 105, 95);
            state.parts.add(p);
        }
    }

    void addDecal(double x, double y, double r, Color c) {
        Decal d = new Decal();
        d.x = x; d.y = y; d.r = r; d.c = c;
        state.decals.add(d);
        if (state.decals.size() > 300) state.decals.remove(0);
    }

    void dropAt(double x, double y, int kind) {
        Pickup p = new Pickup();
        p.kind = kind;
        engine.world.resolve(x + state.rnd.nextInt(24) - 12, y + state.rnd.nextInt(24) - 12, 8, false);
        p.x = state.rx; p.y = state.ry;
        state.pickups.add(p);
    }

    void hurtPlayer(int dmg, double fromAng) {
        if (state.gameOver) return;
        if (shieldBlocks(fromAng + Math.PI)) {
            double push = Math.min(3, 0.5 + dmg * 0.08);
            state.pvx += Math.cos(fromAng) * push; state.pvy += Math.sin(fromAng) * push;
            blockSpark(state.px - Math.cos(fromAng) * 18, state.py - Math.sin(fromAng) * 18);
            state.shake = Math.max(state.shake, dmg >= 20 ? 6 : 2);
            return;
        }
        if (state.invuln > 0) return;
        if (state.adT > 0) dmg = Math.max(1, (int) Math.round(dmg * GameConfig.AD_DMG_TAKEN));
        state.hp -= dmg; state.invuln = 30; state.shake = 8;
        double push = Math.min(4.5, 1.2 + dmg * 0.12);
        state.pvx += Math.cos(fromAng) * push; state.pvy += Math.sin(fromAng) * push;
        state.flinch = 1;
        state.flickT = Math.max(state.flickT, 10);
        burst(state.px, state.py, new Color(150, 20, 20), 12);
        if (state.hp <= 0) die();
    }

    void die() {
        state.hp = 0; state.gameOver = true; state.dlgNpc = null; state.searching = null;
        engine.session.recordRun("death");
        engine.session.refreshTitle();
    }

    void tryRevolver() {
        if (state.rvCool > 0 || state.lockout > 0 || state.sprinting) return;
        int slot = -1;
        for (int i = 0; i < state.cyl.length; i++) if (state.cyl[i] <= 0) { slot = i; break; }
        if (slot < 0) return;
        fireBullet(state.px + Math.cos(state.aim) * 24, state.py + Math.sin(state.aim) * 24, state.aim, 17, true, true, GameConfig.REV_DMG);
        state.cyl[slot] = GameConfig.REV_RECHARGE;
        state.volley++; state.volleyIdle = 0; state.rvCool = GameConfig.REV_DELAY; state.shake = 5;
        state.recoil = 8; state.flashT = 6;
        state.pvx -= Math.cos(state.aim) * 1.6; state.pvy -= Math.sin(state.aim) * 1.6;
        noise(state.px, state.py, 700);
        burst(state.px + Math.cos(state.aim) * 28, state.py + Math.sin(state.aim) * 28, new Color(255, 200, 120), 8);
        if (state.volley >= GameConfig.REV_VOLLEY) { state.lockout = GameConfig.REV_LOCKOUT; state.volley = 0; }
    }

    void startGrab(Enemy e, double ang, double shove) {
        boolean brute = e.type == 2;
        e.grabbing = true; e.ang = ang; e.wind = 0; e.lunge = 0;
        state.grabber = e; state.grabT = GameConfig.GRAB_TIME; state.grabPresses = 0; state.shake = brute ? 14 : 8;
        state.grabNeedCur = brute ? 10 : GameConfig.GRAB_NEED;
        state.grabDmgCur = brute ? 50 : GameConfig.GRAB_DMG;
        state.reloadT = 0; state.searching = null;
        state.pvx += Math.cos(ang) * shove; state.pvy += Math.sin(ang) * shove;
        state.flinch = 1; state.flickT = 15;
        burst(state.px, state.py, new Color(110, 20, 20), 8);
    }

    void melee(Enemy e, int dmg, double ang) {
        boolean blockedHit = shieldBlocks(ang + Math.PI);
        if (!blockedHit && state.grabber == null && state.invuln <= 0 && state.rnd.nextDouble() < GameConfig.CLINCH_CHANCE) startGrab(e, ang, 1);
        else hurtPlayer(dmg, ang);
    }

    void releaseGrab(boolean knock) {
        if (state.grabber != null) {
            Enemy z = state.grabber;
            z.grabbing = false; z.lunge = 0; z.wind = 0;
            if (knock) {
                double a = Math.atan2(z.y - state.py, z.x - state.px);
                double f = z.type == 2 ? 4 : 10;
                z.kx = Math.cos(a) * f; z.ky = Math.sin(a) * f;
                z.stun = 60; z.lungeCd = 120;
                state.pvx -= Math.cos(a) * 2; state.pvy -= Math.sin(a) * 2;
                burst(z.x, z.y, new Color(110, 20, 20), 8);
            }
        }
        state.grabber = null; state.grabT = 0; state.grabPresses = 0;
    }

    void updateEnemy(Enemy e) {
        if (e.hit > 0) e.hit--;
        if (e.dormant) {                                                   // playing dead
            if (Math.hypot(state.px - e.x, state.py - e.y) < 70 || e.hp < e.maxHp) {
                e.dormant = false; e.rising = 40;
                state.shake = Math.max(state.shake, 6);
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

        double ang = Math.atan2(state.py - e.y, state.px - e.x), dist = Math.hypot(state.px - e.x, state.py - e.y);
        boolean brute = e.type == 2;
        e.anim += 0.15;
        if (e.atk > 0) e.atk--;

        if (!e.alert) {
            if (dist < 110 || (state.torchI > 0.3 && inTorch(e.x, e.y))) e.alert = true;
        } else if (dist > 1100 && !e.grabbing) e.alert = false;
        if (!e.alert) {
            if (--e.wanderT <= 0) { e.wanderAng = state.rnd.nextDouble() * Math.PI * 2; e.wanderT = 100 + state.rnd.nextInt(160); }
            e.ang = e.wanderAng;
            e.x += Math.cos(e.wanderAng) * 0.35; e.y += Math.sin(e.wanderAng) * 0.35;
            e.anim -= 0.1;
            return;
        }
        e.ang = ang;

        if (e.grabbing) {
            double hold = brute ? 30 : 20;
            e.x = state.px - Math.cos(e.ang) * hold; e.y = state.py - Math.sin(e.ang) * hold;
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
                if (shieldBlocks(Math.atan2(e.y - state.py, e.x - state.px))) {
                    double f = brute ? 3 : 8;
                    e.kx = -Math.cos(e.lungeAng) * f; e.ky = -Math.sin(e.lungeAng) * f;
                    e.stun = brute ? 25 : 50; e.lungeCd = 90;
                    state.pvx += Math.cos(e.lungeAng) * (brute ? 4 : 1.5); state.pvy += Math.sin(e.lungeAng) * (brute ? 4 : 1.5);
                    blockSpark((e.x + state.px) / 2, (e.y + state.py) / 2);
                } else if (state.grabber == null) startGrab(e, ang, 3);
                else { e.stun = 20; e.lungeCd = 60; }
            } else if (e.lunge <= 0) { e.stun = 35; e.lungeCd = 90; }
            return;
        }

        if (e.type != 1) {                                                 // go for a survivor if one is closer
            NPC tn = null; double td = dist;
            for (NPC n : state.npcs) {
                if (n.role != GameConfig.SURVIVOR || n.state != GameConfig.FOLLOW) continue;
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
            if (dist > 45 && Math.hypot(e.x - e.lastX, e.y - e.lastY) < 8) { e.detourT = 45; e.detourAng = ang + (state.rnd.nextBoolean() ? 1.6 : -1.6); }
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
                fireBullet(e.x, e.y, ang + (state.rnd.nextDouble() - 0.5) * 0.25, 4.6, false, false, 10);
                e.cool = Math.max(65, 130 - danger() * 4) + state.rnd.nextInt(50);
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
        else if (state.grabber == null && dist > (brute ? 52 : 34) && dist < (brute ? 120 : 85)) {
            e.lungeCd = 90;
            double ch = e.type == 1 ? 0.25 : brute ? 0.35 : GameConfig.LUNGE_CHANCE;
            if (state.rnd.nextDouble() < ch) e.wind = brute ? 28 : 18;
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
        for (Iterator<Bullet> it = state.bullets.iterator(); it.hasNext();) {
            Bullet b = it.next();
            b.x += b.vx; b.y += b.vy; b.life--;
            if (b.life <= 0 || b.x < 0 || b.y < 0 || b.x > GameConfig.WW || b.y > GameConfig.WH) { it.remove(); continue; }
            if (engine.world.blocked(b.x, b.y)) {
                burst(b.x, b.y, b.friendly ? new Color(200, 190, 160) : new Color(120, 200, 40), 3);
                it.remove();
                continue;
            }
            if (b.friendly) {
                for (Enemy e : state.enemies) {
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
                                if (state.rnd.nextDouble() < 0.55) e.down = 240; else e.stun = 100;
                            }
                            e.wind = 0; e.lunge = 0;
                            state.shake = Math.max(state.shake, 4);
                        }
                        e.alert = true;
                        it.remove();
                        break;
                    }
                }
            } else {
                if (Math.hypot(b.x - GameConfig.CAMP_X, b.y - GameConfig.CAMP_Y) < GameConfig.CAMP_R) { it.remove(); continue; }   // camp barricade
                double d = Math.hypot(b.x - state.px, b.y - state.py);
                if (d < 24 && shieldBlocks(Math.atan2(b.y - state.py, b.x - state.px))) { blockSpark(b.x, b.y); it.remove(); continue; }
                if (d < 14) {
                    hurtPlayer(b.dmg, Math.atan2(b.vy, b.vx));
                    burst(b.x, b.y, new Color(120, 200, 40), 5);
                    it.remove();
                    if (state.gameOver) return;
                    continue;
                }
                for (NPC n : state.npcs) {
                    if (n.role == GameConfig.SURVIVOR && n.state == GameConfig.FOLLOW && Math.hypot(b.x - n.x, b.y - n.y) < 13) {
                        n.hp -= b.dmg;
                        burst(b.x, b.y, new Color(120, 200, 40), 5);
                        it.remove();
                        break;
                    }
                }
            }
        }
    }

    Color bodyColor(int type) {
        switch (type) {
            case 0: return new Color(92, 100, 78);
            case 1: return new Color(72, 108, 50);
            case 2: return new Color(78, 54, 62);
            default: return new Color(112, 64, 58);
        }
    }

}
