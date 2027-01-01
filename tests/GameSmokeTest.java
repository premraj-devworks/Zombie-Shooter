import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Headless regression checks. Pass --sqlite to require the JDBC integration checks. */
public final class GameSmokeTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        GameEngine engine = new GameEngine(null);
        GameState state = engine.state;
        check(state.screen == GameConfig.TITLE, "Initial screen");
        state.rnd.setSeed(9832);
        engine.session.reset(54321);
        check(state.screen == GameConfig.PLAY && engine.world.inCamp(), "Start at camp");
        check(state.survivorList.size() == GameConfig.TOTAL_SURVIVORS, "Survivor count");
        check(state.fakeList.size() == GameConfig.FAKE_CORPSES, "Fake corpse count");
        check(state.hp == 100 && state.mag == 30 && state.reserve == 120, "Starting stats");
        state.keys[KeyEvent.VK_W] = true;
        state.keys[KeyEvent.VK_D] = true;
        for (int i = 0; i < 40; i++) engine.update(.016);
        state.keys[KeyEvent.VK_W] = state.keys[KeyEvent.VK_D] = false;
        state.mouseDown = true;
        for (int i = 0; i < 80; i++) engine.update(.016);
        state.mouseDown = false;
        engine.combat.startReload();
        for (int i = 0; i < 160; i++) engine.update(.016);
        // Recorded from the original implementation for the same seeded inputs.
        check(Math.abs(state.px - 1831.9119767868244) < 1e-7, "Player x parity");
        check(Math.abs(state.py - 1673.8334777586292) < 1e-7, "Player y parity");
        check(state.hp == 100 && state.mag == 30 && state.reserve == 110, "Combat and reload parity");
        check(state.npcs.size() == 17 && state.enemies.size() == 46 && state.loots.size() == 54, "World parity");
        double elapsed = state.elapsed;
        state.paused = true;
        engine.update(.016);
        check(state.elapsed == elapsed, "Pause freezes gameplay");
        state.paused = false;
        engine.dialogue.openDialogue(state.leader);
        engine.update(.016);
        check(state.elapsed == elapsed, "Dialogue freezes gameplay");
        state.dlgNpc = null;
        BufferedImage frame = new BufferedImage(GameConfig.W, GameConfig.H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            GameRenderer renderer = new GameRenderer(engine);
            renderer.render(graphics);
            check(frame.getRGB(100, 100) != 0, "Gameplay rendering");
            state.screen = GameConfig.TITLE;
            renderer.render(graphics);
            state.screen = GameConfig.HISTORY;
            renderer.render(graphics);
        } finally {
            graphics.dispose();
            engine.close();
        }
        System.out.println("PASS: seeded gameplay, combat, reload, pause, dialogue and headless rendering");
        if (args.length > 0 && args[0].equals("--sqlite")) testDatabase();
        else System.out.println("SKIP: SQLite integration (rerun with --sqlite and JDBC on classpath)");
    }

    private static void testDatabase() throws Exception {
        Path dbFile = Files.createTempFile("deadstreet-smoke-", ".db");
        GameDatabase db = null;
        GameEngine engine = null;
        try {
            db = GameDatabase.open(dbFile.toString());
            check(db != null, "SQLite JDBC available");
            engine = new GameEngine(db);
            engine.session.reset(54321);
            GameState s = engine.state;
            s.hp = 73;
            s.score = 42;
            s.loots.get(0).searched = true;
            s.survivorList.get(0).met = true;
            s.survivorList.get(0).hp = 19;
            engine.session.saveGame(true);
            GameDatabase.SaveData save = db.loadSave(GameConfig.SLOT);
            check(save != null && save.seed == 54321 && save.hp == 73, "Stored save");
            check(db.loadSurvivors(GameConfig.SLOT).size() == GameConfig.TOTAL_SURVIVORS, "Stored survivors");
            List<int[]> changes = db.loadChanges(GameConfig.SLOT);
            check(changes.stream().anyMatch(c -> c[0] == GameDatabase.CHANGE_LOOT_SEARCHED && c[1] == 0), "Stored loot");
            engine.session.reset(999);
            engine.session.loadGame();
            check(s.worldSeed == 54321 && s.hp == 73 && s.score == 42, "Restored game");
            check(s.loots.get(0).searched && s.survivorList.get(0).met && s.survivorList.get(0).hp == 19, "Restored world state");
            db.setSetting("torch_flicker", "off");
            check(db.getSetting("torch_flicker", "on").equals("off"), "Stored settings");
            engine.session.recordRun("death");
            check(db.bestScore() == 42 && db.topRuns(10).size() == 1, "Run history");
            db.deleteSave(GameConfig.SLOT);
            check(db.loadSave(GameConfig.SLOT) == null && db.loadSurvivors(GameConfig.SLOT).isEmpty(), "Deleted save");
            System.out.println("PASS: SQLite save, load, settings, history and deletion");
        } finally {
            if (engine != null) engine.close();
            else if (db != null) db.close();
            Files.deleteIfExists(dbFile);
        }
    }
}
