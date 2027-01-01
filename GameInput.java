import java.awt.Color;
import java.awt.event.*;
import java.sql.SQLException;
import java.util.ArrayList;

/** Translates keyboard and mouse events into game actions. */
final class GameInput implements KeyListener, MouseListener, MouseMotionListener {
    private final GameEngine engine;
    private final GameState state;

    GameInput(GameEngine engine) {
        this.engine = engine;
        this.state = engine.state;
    }

    @Override public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        if (k >= state.keys.length) return;
        boolean first = !state.keys[k];
        state.keys[k] = true;
        if (!first) return;

        if (state.screen == GameConfig.TITLE) {
            if (k == KeyEvent.VK_N) engine.session.startNewNight();
            else if (k == KeyEvent.VK_C && state.saveInfo != null) engine.session.loadGame();
            else if (k == KeyEvent.VK_H) {
                state.history = new ArrayList<>();
                if (state.db != null) try { state.history = state.db.topRuns(10); } catch (SQLException ex) { System.err.println(ex.getMessage()); }
                state.screen = GameConfig.HISTORY;
            } else if (k == KeyEvent.VK_F) {
                state.flickerOn = !state.flickerOn;
                if (state.db != null) state.db.setSetting("torch_flicker", state.flickerOn ? "on" : "off");
            }
            return;
        }
        if (state.screen == GameConfig.HISTORY) { if (k == KeyEvent.VK_ESCAPE || k == KeyEvent.VK_H) state.screen = GameConfig.TITLE; return; }
        if (state.gameOver || state.won) {
            if (k == KeyEvent.VK_C && state.gameOver && state.saveInfo != null) engine.session.loadGame();
            else if (k == KeyEvent.VK_N) engine.session.startNewNight();
            else if (k == KeyEvent.VK_T) { engine.session.refreshTitle(); state.screen = GameConfig.TITLE; }
            return;
        }
        if (state.paused) {
            if (k == KeyEvent.VK_ESCAPE) state.paused = false;
            else if (k == KeyEvent.VK_F5) { if (engine.world.inCamp()) engine.session.saveGame(true); else engine.session.msg("You can only save inside the camp."); }
            else if (k == KeyEvent.VK_T) { state.paused = false; engine.session.refreshTitle(); state.screen = GameConfig.TITLE; }
            return;
        }
        if (state.dlgNpc != null) {
            if (k >= KeyEvent.VK_1 && k <= KeyEvent.VK_4) engine.dialogue.choose(k - KeyEvent.VK_1);
            else if (k == KeyEvent.VK_E || k == KeyEvent.VK_ESCAPE) state.dlgNpc = null;
            return;
        }
        if (k == KeyEvent.VK_ESCAPE) { state.paused = true; state.mouseDown = false; return; }
        if (k == KeyEvent.VK_F5) { if (engine.world.inCamp()) engine.session.saveGame(true); else engine.session.msg("You can only save inside the camp."); }
        if (k == KeyEvent.VK_R) engine.combat.startReload();
        if (k == KeyEvent.VK_SPACE && state.grabber != null) {
            state.grabPresses++; state.shake = 3;
            if (state.grabPresses >= engine.combat.grabNeed()) engine.combat.releaseGrab(true);
        }
        if (k == KeyEvent.VK_Q && state.adT <= 0 && state.adCd <= 0) { state.adT = GameConfig.AD_DUR; state.adCrash = 0; engine.combat.burst(state.px, state.py, new Color(235, 80, 70), 6); }
        if (k == KeyEvent.VK_C) { if (state.shT > 0) engine.combat.lowerShield(); else if (state.shCd <= 0) engine.combat.raiseShield(); }
        if (k == KeyEvent.VK_E && state.grabber == null) {
            NPC n = engine.world.nearestNpc(60);
            if (n != null) engine.dialogue.openDialogue(n);
            else {
                Loot l = engine.world.nearestLoot(48);
                if (l != null) { state.searching = l; state.searchT = 0; }
            }
        }
        if (k == KeyEvent.VK_F) state.revQueued = true;
    }

    @Override public void keyReleased(KeyEvent e) { if (e.getKeyCode() < state.keys.length) state.keys[e.getKeyCode()] = false; }

    @Override public void keyTyped(KeyEvent e) {}

    @Override public void mousePressed(MouseEvent e) {
        if (state.screen != GameConfig.PLAY || state.dlgNpc != null || state.paused) return;
        if (e.getButton() == MouseEvent.BUTTON1) state.mouseDown = true;
        if (e.getButton() == MouseEvent.BUTTON3) state.revQueued = true;
    }

    @Override public void mouseReleased(MouseEvent e) { if (e.getButton() == MouseEvent.BUTTON1) state.mouseDown = false; }

    @Override public void mouseMoved(MouseEvent e) { state.mx = e.getX(); state.my = e.getY(); }

    @Override public void mouseDragged(MouseEvent e) { state.mx = e.getX(); state.my = e.getY(); }

    @Override public void mouseClicked(MouseEvent e) {}

    @Override public void mouseEntered(MouseEvent e) {}

    @Override public void mouseExited(MouseEvent e) {}

}
