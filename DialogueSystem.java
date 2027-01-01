import java.awt.Color;
import java.util.Iterator;

/** Handles survivor interactions, dialogue choices, loot and NPC behavior. */
final class DialogueSystem {
    private final GameEngine engine;
    private final GameState state;

    DialogueSystem(GameEngine engine) {
        this.engine = engine;
        this.state = engine.state;
    }

    void openDialogue(NPC n) {
        state.dlgNpc = n; state.mouseDown = false; state.searching = null;
        switch (n.role) {
            case GameConfig.LEADER:
                if (state.leaderIntro) {
                    state.leaderIntro = false;
                    state.dlgText = "You're awake. Good. This camp is all that's left of the town. There are still people out there in the dark. "
                            + "I've heard them calling. Find them and bring them here. Hold E to search crates and car trunks for supplies. "
                            + "And watch the bodies in the street... not all of them stay down.";
                } else state.dlgText = "Still breathing? Good. What do you need?";
                state.dlgOpts = new String[]{"How are we holding up?", "I need supplies.", "Leave."};
                break;
            case GameConfig.TRADER:
                state.dlgText = "Scrap for supplies, no credit. You've got " + state.scrap + " scrap.";
                state.dlgOpts = traderOpts();
                break;
            case GameConfig.MEDIC:
                state.dlgText = "Let me take a look at you. And if anyone you bring in has been bitten, get them to me fast.";
                state.dlgOpts = new String[]{"Patch me up.", "Leave."};
                break;
            default:
                if (n.state == GameConfig.WAITING) {
                    state.dlgText = n.met ? "You came back! I thought you'd left me here..." : n.greet;
                    n.met = true; n.known = true;
                    state.dlgOpts = new String[]{"Come with me. There's a camp.", "Stay hidden. I'll come back for you."};
                } else if (n.state == GameConfig.FOLLOW) {
                    state.dlgText = n.bitten ? "*cough* I'm fine. Really. Let's keep moving." : "I'm right behind you.";
                    state.dlgOpts = new String[]{"Wait here.", "Stay close."};
                } else {
                    state.dlgText = "Thank you. I didn't think anyone was coming.";
                    state.dlgOpts = new String[]{"Rest up."};
                }
        }
    }

    String[] traderOpts() {
        String up = state.upgrades < GameConfig.UPGRADE_NAME.length ? GameConfig.UPGRADE_NAME[state.upgrades] + " - " + GameConfig.UPGRADE_COST[state.upgrades] + " scrap" : "(No upgrades left)";
        return new String[]{"Ammo x30 - 40 scrap", "Medkit (+40 HP) - 60 scrap", up, "Leave."};
    }

    void choose(int i) {
        NPC n = state.dlgNpc;
        if (n == null || i >= state.dlgOpts.length) return;
        switch (n.role) {
            case GameConfig.LEADER:
                if (i == 0) {
                    int out = GameConfig.TOTAL_SURVIVORS - state.rescued - state.lost;
                    state.dlgText = "There are " + (5 + state.rescued) + " of us now. " + (out > 0 ? "I count " + out + " still out there." : "Nobody left out there.")
                            + (state.lost > 0 ? " We've lost " + state.lost + "." : "");
                } else if (i == 1) {
                    if (state.rescued / 3 > state.leaderRewards) {
                        state.leaderRewards++; state.reserve += 60; state.scrap += 50;
                        state.dlgText = "You've earned this. Sixty rounds and some scrap from the stores.";
                    } else state.dlgText = "Bring in more survivors and I'll open the stores. (" + (3 - state.rescued % 3) + " more)";
                } else state.dlgNpc = null;
                break;
            case GameConfig.TRADER:
                if (i == 0) {
                    if (state.scrap >= 40) { state.scrap -= 40; state.reserve += 30; state.dlgText = "Thirty rounds. Make them count."; }
                    else state.dlgText = "That's 40 scrap. You're short.";
                } else if (i == 1) {
                    if (state.scrap >= 60) { state.scrap -= 60; state.hp = Math.min(100, state.hp + 40); state.dlgText = "Clean bandages and painkillers."; }
                    else state.dlgText = "60 scrap. Medicine isn't cheap.";
                } else if (i == 2) {
                    if (state.upgrades >= GameConfig.UPGRADE_NAME.length) state.dlgText = "That's everything I've got.";
                    else if (state.scrap >= GameConfig.UPGRADE_COST[state.upgrades]) {
                        state.scrap -= GameConfig.UPGRADE_COST[state.upgrades];
                        state.dlgText = GameConfig.UPGRADE_NAME[state.upgrades] + ". Pleasure doing business.";
                        state.upgrades++;
                        engine.session.applyUpgrades();
                    } else state.dlgText = "Come back with " + GameConfig.UPGRADE_COST[state.upgrades] + " scrap.";
                } else { state.dlgNpc = null; break; }
                state.dlgOpts = traderOpts();
                state.dlgText += "  (" + state.scrap + " scrap left)";
                break;
            case GameConfig.MEDIC:
                if (i == 0) {
                    if (state.hp >= 100) state.dlgText = "You're in one piece. Go.";
                    else if (state.medCd <= 0) { state.hp = 100; state.medCd = 90; state.dlgText = "Hold still... there. Try not to need me again so soon."; }
                    else state.dlgText = "I'm out of clean dressings. Come back in " + (int) Math.ceil(state.medCd) + " seconds.";
                } else state.dlgNpc = null;
                break;
            default:
                if (n.state == GameConfig.WAITING && i == 0) {
                    n.state = GameConfig.FOLLOW;
                    engine.session.msg(n.name + " is following you." + (n.armed ? " They're armed." : ""));
                } else if (n.state == GameConfig.FOLLOW && i == 0) {
                    n.state = GameConfig.WAITING;
                    engine.session.msg(n.name + " will wait here.");
                }
                state.dlgNpc = null;
        }
    }

    void resolveLoot(Loot l) {
        l.searched = true;
        double v = state.rnd.nextDouble();
        if (l.kind == 1 && v < 0.08) {
            Enemy e = engine.combat.spawnEnemyAt(state.rnd.nextBoolean() ? 0 : 3, l.x, l.y);
            e.alert = true; e.rising = 18;
            state.shake = 10; state.flickT = 15;
            engine.session.msg("Something was waiting inside the car!");
            return;
        }
        if (v < 0.40) { int a = 12 + state.rnd.nextInt(19); state.reserve += a; engine.session.msg("Found " + a + " rounds."); }
        else if (v < 0.65) { int s = 15 + state.rnd.nextInt(41); state.scrap += s; engine.session.msg("Found " + s + " scrap."); }
        else if (v < 0.78) { engine.combat.dropAt(state.px, state.py, 0); engine.session.msg("Found a medkit."); }
        else engine.session.msg(l.kind == 1 ? "The trunk is empty." : "Nothing useful.");
    }

    void updateNpcs(double dt) {
        for (Iterator<NPC> it = state.npcs.iterator(); it.hasNext();) {
            NPC n = it.next();
            n.anim += 0.05;
            if (n.callT > 0) n.callT--;
            if (n.flash > 0) n.flash--;
            if (n.role != GameConfig.SURVIVOR) { n.ang = Math.atan2(GameConfig.CAMP_Y - n.y, GameConfig.CAMP_X - n.x); continue; }
            double dp = Math.hypot(state.px - n.x, state.py - n.y);
            if (n.state == GameConfig.WAITING) {
                if (dp < 200) n.ang = Math.atan2(state.py - n.y, state.px - n.x);
                if (!n.met && dp < 560 && n.callT <= 0 && state.rnd.nextDouble() < 0.006) { n.callT = 110; n.known = true; }
            } else if (n.state == GameConfig.FOLLOW) {
                n.ang = Math.atan2(state.py - n.y, state.px - n.x);
                double mAng = n.ang;
                if (n.detourT > 0) { n.detourT--; mAng = n.detourAng; }
                if (dp > 55) {
                    double sp = dp > 160 ? 3.9 : 3.0;
                    n.x += Math.cos(mAng) * sp; n.y += Math.sin(mAng) * sp;
                    n.anim += 0.15;
                }
                engine.world.resolve(n.x, n.y, 11, false); n.x = state.rx; n.y = state.ry;
                if (++n.stuckCheck >= 40) {
                    if (dp > 80 && Math.hypot(n.x - n.lastX, n.y - n.lastY) < 10) { n.detourT = 45; n.detourAng = n.ang + (state.rnd.nextBoolean() ? 1.6 : -1.6); }
                    n.lastX = n.x; n.lastY = n.y; n.stuckCheck = 0;
                }
                if (n.armed && --n.shootCd <= 0) {
                    Enemy best = null; double bd = 240;
                    for (Enemy e : state.enemies) {
                        if (e.dormant || e.down > 0 || e.rising > 0) continue;
                        double d = Math.hypot(e.x - n.x, e.y - n.y);
                        if (d < bd) { bd = d; best = e; }
                    }
                    if (best != null) {
                        double a = Math.atan2(best.y - n.y, best.x - n.x);
                        n.ang = a;
                        engine.combat.fireBullet(n.x + Math.cos(a) * 14, n.y + Math.sin(a) * 14, a + (state.rnd.nextDouble() - 0.5) * 0.12, 12, true, false, 2);
                        engine.combat.noise(n.x, n.y, 400);
                        n.flash = 4; n.shootCd = 50 + state.rnd.nextInt(25);
                    } else n.shootCd = 10;
                }
                if (n.bitten) {
                    n.bittenT -= dt;
                    if ((state.tick + n.seed) % 160 == 0) engine.combat.burst(n.x + Math.cos(n.ang) * 8, n.y + Math.sin(n.ang) * 8, new Color(120, 130, 90), 3);
                    if (n.bittenT < 35 && !n.warned) { n.warned = true; engine.session.msg(n.name + " looks pale and feverish... get them to the medic, fast."); }
                    if (n.bittenT <= 0) {
                        Enemy z = engine.combat.spawnEnemyAt(0, n.x, n.y);
                        z.alert = true; z.rising = 30;
                        state.lost++; state.shake = 8;
                        n.state = GameConfig.DEAD;
                        engine.session.msg(n.name + " has turned!");
                        it.remove();
                        continue;
                    }
                }
                if (n.hp <= 0) {
                    state.lost++;
                    n.state = GameConfig.DEAD;
                    engine.combat.addDecal(n.x, n.y, 20, new Color(90, 10, 10, 140));
                    engine.combat.burst(n.x, n.y, new Color(140, 20, 20), 14);
                    engine.session.msg(n.name + " is dead.");
                    it.remove();
                    continue;
                }
                if (Math.hypot(n.x - GameConfig.CAMP_X, n.y - GameConfig.CAMP_Y) < GameConfig.CAMP_R - 20) {
                    n.state = GameConfig.SAFE; state.rescued++; state.score += 500; state.scrap += 50; state.reserve += 20;
                    double a = state.rnd.nextDouble() * Math.PI * 2, rr = 60 + state.rnd.nextDouble() * 120;
                    n.homeX = GameConfig.CAMP_X + Math.cos(a) * rr; n.homeY = GameConfig.CAMP_Y + Math.sin(a) * rr;
                    engine.session.msg(n.name + " is safe at the camp.  (+50 scrap, +20 rounds)");
                    if (n.bitten) { n.bitten = false; engine.session.msg("Dr. Hale treats " + n.name + "'s bite just in time."); }
                    if (engine.world.inCamp()) engine.session.saveGame(false);
                }
            } else {                                                      // SAFE: drift around the camp
                double d = Math.hypot(n.homeX - n.x, n.homeY - n.y);
                if (d > 4) { n.ang = Math.atan2(n.homeY - n.y, n.homeX - n.x); n.x += Math.cos(n.ang) * 1.2; n.y += Math.sin(n.ang) * 1.2; n.anim += 0.1; }
                else if (state.rnd.nextDouble() < 0.003) {
                    double a = state.rnd.nextDouble() * Math.PI * 2, rr = 60 + state.rnd.nextDouble() * 120;
                    n.homeX = GameConfig.CAMP_X + Math.cos(a) * rr; n.homeY = GameConfig.CAMP_Y + Math.sin(a) * rr;
                } else n.ang = Math.atan2(GameConfig.CAMP_Y - n.y, GameConfig.CAMP_X - n.x);
            }
        }
    }

}
