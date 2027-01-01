import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Starts, restores and records runs; maps game state to the unchanged SQLite save format. */
final class GameSession {
    private final GameEngine engine;
    private final GameState state;

    GameSession(GameEngine engine) {
        this.engine = engine;
        this.state = engine.state;
    }

    void refreshTitle() {
        state.saveInfo = null;
        if (state.db == null) return;
        try {
            state.saveInfo = state.db.loadSave(GameConfig.SLOT);
            state.best = state.db.bestScore();
        } catch (SQLException e) { System.err.println("Could not read save: " + e.getMessage()); }
    }

    void reset(long seed) {
        state.bullets.clear(); state.enemies.clear(); state.pickups.clear(); state.parts.clear(); state.decals.clear(); state.msgs.clear();
        state.elapsed = 0;
        state.worldSeed = seed;
        engine.world.generateWorld(seed);
        state.px = GameConfig.CAMP_X + 40; state.py = GameConfig.CAMP_Y + 70; state.hp = 100; state.score = 0; state.kills = 0;
        state.pvx = state.pvy = 0; state.stride = 0; state.legAng = 0; state.recoil = 0; state.flinch = 0;
        state.stamina = 100; state.sprinting = false; state.exhausted = false;
        state.scrap = 20; state.upgrades = 0; state.leaderRewards = 0; state.medCd = 0;
        applyUpgrades();
        state.mag = state.magSize; state.reserve = GameConfig.START_RESERVE; state.reloadT = 0;
        state.flashT = 0; state.flickT = 0; state.torchI = 1; state.spawnT = 0;
        state.rescued = 0; state.lost = 0; state.won = false; state.gameOver = false; state.runRecorded = false; state.paused = false;
        state.shootCool = 0; state.invuln = 0; state.shake = 0; state.shHit = 0;
        state.adT = state.adCd = state.adCrash = state.shT = state.shCd = 0;
        for (int i = 0; i < state.cyl.length; i++) state.cyl[i] = 0;
        state.volley = 0; state.volleyIdle = 0; state.lockout = 0; state.rvCool = 0; state.revQueued = false; state.mouseDown = false;
        state.grabber = null; state.grabT = 0; state.grabPresses = 0;
        state.searching = null; state.searchT = 0; state.dlgNpc = null;
        for (int i = 0; i < 18; i++) {                               // the night is already crawling
            for (int t = 0; t < 30; t++) {
                double x = 80 + state.rnd.nextDouble() * (GameConfig.WW - 160), y = 80 + state.rnd.nextDouble() * (GameConfig.WH - 160);
                if (Math.hypot(x - GameConfig.CAMP_X, y - GameConfig.CAMP_Y) > 900 && engine.world.freeAt(x, y, 16, true)) { engine.combat.spawnEnemyAt(engine.combat.randomType(), x, y); break; }
            }
        }
        engine.world.updateCamera();
        state.wasInCamp = true;
        state.screen = GameConfig.PLAY;
    }

    void applyUpgrades() {
        state.magSize = state.upgrades >= 1 ? 45 : 30;
        state.torchRange = state.upgrades >= 2 ? 440 : 330;
        state.reloadTime = state.upgrades >= 3 ? 1.4 : 2.2;
    }

    void startNewNight() {
        reset(state.rnd.nextLong());
        state.leaderIntro = true;
        engine.dialogue.openDialogue(state.leader);
        if (state.db == null) msg("SQLite driver not found: saving is disabled this session.");
    }

    void loadGame() {
        if (state.db == null) return;
        try {
            GameDatabase.SaveData s = state.db.loadSave(GameConfig.SLOT);
            if (s == null) { refreshTitle(); return; }
            List<GameDatabase.SurvivorData> survivors = state.db.loadSurvivors(GameConfig.SLOT);
            List<int[]> changes = state.db.loadChanges(GameConfig.SLOT);
            reset(s.seed);
            state.elapsed = s.elapsed; state.px = s.px; state.py = s.py; state.hp = s.hp; state.stamina = s.stamina;
            state.upgrades = s.upgrades; applyUpgrades();
            state.mag = s.mag; state.reserve = s.reserve; state.scrap = s.scrap; state.leaderRewards = s.leaderRewards;
            state.adCd = s.adCd; state.shCd = s.shCd; state.medCd = s.medCd;
            state.rescued = s.rescued; state.lost = s.lost; state.kills = s.kills; state.score = s.score;
            for (int[] c : changes) {
                if (c[0] == GameDatabase.CHANGE_LOOT_SEARCHED && c[1] < state.loots.size()) state.loots.get(c[1]).searched = true;
                else if (c[0] == GameDatabase.CHANGE_CORPSE_GONE && c[1] < state.fakeList.size()) state.enemies.remove(state.fakeList.get(c[1]));
            }
            for (GameDatabase.SurvivorData d : survivors) {
                if (d.index >= state.survivorList.size()) continue;
                NPC n = state.survivorList.get(d.index);
                n.state = d.state; n.x = d.x; n.y = d.y; n.hp = d.hp; n.bitten = d.bitten; n.bittenT = d.bittenT;
                n.met = d.met; n.known = d.met; n.homeX = d.x; n.homeY = d.y; n.lastX = d.x; n.lastY = d.y;
                if (n.state == GameConfig.DEAD) state.npcs.remove(n);
            }
            state.leaderIntro = false;
            engine.world.updateCamera();
            state.wasInCamp = engine.world.inCamp();
            msg("Save loaded (" + s.savedAt + ").");
        } catch (SQLException e) {
            msg("Could not load the save: " + e.getMessage());
        }
    }

    void saveGame(boolean manual) {
        if (state.db == null) { if (manual) msg("Saving is unavailable: the SQLite driver was not found."); return; }
        GameDatabase.SaveData s = new GameDatabase.SaveData();
        s.seed = state.worldSeed; s.elapsed = state.elapsed; s.px = state.px; s.py = state.py; s.hp = state.hp; s.stamina = state.stamina;
        s.mag = state.mag; s.reserve = state.reserve; s.scrap = state.scrap; s.upgrades = state.upgrades; s.leaderRewards = state.leaderRewards;
        s.adCd = state.adT > 0 ? GameConfig.AD_CD : state.adCd; s.shCd = state.shT > 0 ? GameConfig.SH_CD : state.shCd; s.medCd = Math.max(0, state.medCd);
        s.rescued = state.rescued; s.lost = state.lost; s.kills = state.kills; s.score = state.score;
        List<GameDatabase.SurvivorData> sv = new ArrayList<>();
        for (int i = 0; i < state.survivorList.size(); i++) {
            NPC n = state.survivorList.get(i);
            GameDatabase.SurvivorData d = new GameDatabase.SurvivorData();
            d.index = i; d.state = n.state; d.x = n.x; d.y = n.y; d.hp = n.hp; d.bitten = n.bitten; d.bittenT = n.bittenT; d.met = n.met;
            sv.add(d);
        }
        List<int[]> changes = new ArrayList<>();
        for (int i = 0; i < state.loots.size(); i++) if (state.loots.get(i).searched) changes.add(new int[]{GameDatabase.CHANGE_LOOT_SEARCHED, i});
        for (int i = 0; i < state.fakeList.size(); i++) {
            Enemy e = state.fakeList.get(i);
            if (!e.dormant || !state.enemies.contains(e)) changes.add(new int[]{GameDatabase.CHANGE_CORPSE_GONE, i});
        }
        try {
            state.db.save(GameConfig.SLOT, s, sv, changes);
            msg(manual ? "Game saved." : "Autosaved at the camp.");
        } catch (SQLException e) {
            msg("Save failed: " + e.getMessage());
        }
    }

    void recordRun(String outcome) {
        if (state.runRecorded) return;
        state.runRecorded = true;
        state.best = Math.max(state.best, state.score);
        if (state.db == null) return;
        try {
            GameDatabase.RunRecord r = new GameDatabase.RunRecord();
            r.outcome = outcome; r.rescued = state.rescued; r.lost = state.lost; r.kills = state.kills; r.score = state.score; r.seconds = state.elapsed;
            state.db.addRun(r);
            if (outcome.equals("dawn")) state.db.deleteSave(GameConfig.SLOT);               // the night is over: nothing to continue
        } catch (SQLException e) { System.err.println("Could not record the run: " + e.getMessage()); }
    }

    void msg(String t) { state.msgs.add(new Msg(t)); if (state.msgs.size() > 5) state.msgs.remove(0); }

}
