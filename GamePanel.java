import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Dimension;
import java.awt.Graphics;

/** Swing host: owns the timer, input listeners and painting lifecycle. */
final class GamePanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private final GameEngine engine;
    private final GameRenderer renderer;
    private final Timer timer;
    private long lastNs = System.nanoTime();

    GamePanel() {
        engine = new GameEngine(GameDatabase.open("deadstreet.db"));
        renderer = new GameRenderer(engine);
        GameInput input = new GameInput(engine);
        setPreferredSize(new Dimension(GameConfig.W, GameConfig.H));
        setFocusable(true);
        addKeyListener(input);
        addMouseListener(input);
        addMouseMotionListener(input);
        timer = new Timer(16, event -> {
            long now = System.nanoTime();
            double dt = Math.min(0.05, (now - lastNs) / 1e9);
            lastNs = now;
            engine.update(dt);
            repaint();
        });
        timer.start();
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        renderer.render(g);
    }

    void close() {
        timer.stop();
        engine.close();
    }
}
