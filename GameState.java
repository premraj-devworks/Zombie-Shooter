import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Mutable session data shared by systems on the Swing event-dispatch thread. */
final class GameState {
    final Random rnd = new Random();
    final boolean[] keys = new boolean[256];
    int mx = GameConfig.W / 2, my = GameConfig.H / 2;
    boolean mouseDown, revQueued;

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
    int screen = GameConfig.TITLE;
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
    final double[] cyl = new double[GameConfig.REV_CAP];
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

}
