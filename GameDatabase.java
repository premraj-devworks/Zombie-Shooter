import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * All SQLite access for DEAD STREET: Last Night.
 *
 * The world is generated from a seed, so a save only stores the seed plus what has changed:
 * the player, the survivors, searched loot and fake corpses that are no longer lying in the street.
 *
 * Needs the SQLite JDBC driver (sqlite-jdbc.jar) on the classpath. If it is missing, open() returns
 * null and the game runs without saving.
 */
class GameDatabase {
    public static final int CHANGE_LOOT_SEARCHED = 0, CHANGE_CORPSE_GONE = 1;

    public static class SaveData {
        public long seed;
        public double elapsed, px, py, stamina, adCd, shCd, medCd;
        public int hp, mag, reserve, scrap, upgrades, leaderRewards, rescued, lost, kills, score;
        public String savedAt;
    }

    public static class SurvivorData {
        public int index, state, hp;
        public double x, y, bittenT;
        public boolean bitten, met;
    }

    public static class RunRecord {
        public String playedAt, outcome;
        public int rescued, lost, kills, score;
        public double seconds;
    }

    private final Connection conn;

    private GameDatabase(Connection conn) throws SQLException {
        this.conn = conn;
        createTables();
    }

    /** Opens (or creates) the database file. Returns null if SQLite is not available. */
    public static GameDatabase open(String file) {
        try {
            Class.forName("org.sqlite.JDBC");
            return new GameDatabase(DriverManager.getConnection("jdbc:sqlite:" + file));
        } catch (ClassNotFoundException e) {
            System.err.println("SQLite driver not found (add sqlite-jdbc.jar to the classpath). Saving is disabled.");
        } catch (SQLException e) {
            System.err.println("Could not open " + file + ": " + e.getMessage() + ". Saving is disabled.");
        }
        return null;
    }

    private void createTables() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS save_game ("
                    + "slot INTEGER PRIMARY KEY, seed INTEGER NOT NULL, elapsed REAL, px REAL, py REAL, hp INTEGER, stamina REAL,"
                    + "mag INTEGER, reserve INTEGER, scrap INTEGER, upgrades INTEGER, leader_rewards INTEGER,"
                    + "ad_cd REAL, sh_cd REAL, med_cd REAL, rescued INTEGER, lost INTEGER, kills INTEGER, score INTEGER, saved_at TEXT)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS survivor_state ("
                    + "slot INTEGER, idx INTEGER, state INTEGER, x REAL, y REAL, hp INTEGER, bitten INTEGER, bitten_t REAL, met INTEGER,"
                    + "PRIMARY KEY (slot, idx))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS world_changes ("
                    + "slot INTEGER, kind INTEGER, idx INTEGER, PRIMARY KEY (slot, kind, idx))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS run_history ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT, played_at TEXT, outcome TEXT, rescued INTEGER, lost INTEGER,"
                    + "kills INTEGER, score INTEGER, seconds REAL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT)");
        }
    }

    static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    // ---------------- saves ----------------

    /** Replaces the slot's save in one transaction, so a crash never leaves half a save. */
    public void save(int slot, SaveData s, List<SurvivorData> survivors, List<int[]> changes) throws SQLException {
        boolean auto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            deleteRows(slot);
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO save_game (slot, seed, elapsed, px, py, hp, stamina, mag, reserve,"
                    + " scrap, upgrades, leader_rewards, ad_cd, sh_cd, med_cd, rescued, lost, kills, score, saved_at)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                ps.setInt(1, slot); ps.setLong(2, s.seed); ps.setDouble(3, s.elapsed); ps.setDouble(4, s.px); ps.setDouble(5, s.py);
                ps.setInt(6, s.hp); ps.setDouble(7, s.stamina); ps.setInt(8, s.mag); ps.setInt(9, s.reserve); ps.setInt(10, s.scrap);
                ps.setInt(11, s.upgrades); ps.setInt(12, s.leaderRewards); ps.setDouble(13, s.adCd); ps.setDouble(14, s.shCd);
                ps.setDouble(15, s.medCd); ps.setInt(16, s.rescued); ps.setInt(17, s.lost); ps.setInt(18, s.kills); ps.setInt(19, s.score);
                ps.setString(20, now());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO survivor_state (slot, idx, state, x, y, hp, bitten, bitten_t, met)"
                    + " VALUES (?,?,?,?,?,?,?,?,?)")) {
                for (SurvivorData d : survivors) {
                    ps.setInt(1, slot); ps.setInt(2, d.index); ps.setInt(3, d.state); ps.setDouble(4, d.x); ps.setDouble(5, d.y);
                    ps.setInt(6, d.hp); ps.setInt(7, d.bitten ? 1 : 0); ps.setDouble(8, d.bittenT); ps.setInt(9, d.met ? 1 : 0);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO world_changes (slot, kind, idx) VALUES (?,?,?)")) {
                for (int[] c : changes) { ps.setInt(1, slot); ps.setInt(2, c[0]); ps.setInt(3, c[1]); ps.addBatch(); }
                ps.executeBatch();
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(auto);
        }
    }

    private void deleteRows(int slot) throws SQLException {
        for (String table : new String[]{"save_game", "survivor_state", "world_changes"}) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM " + table + " WHERE slot = ?")) {
                ps.setInt(1, slot);
                ps.executeUpdate();
            }
        }
    }

    public void deleteSave(int slot) throws SQLException {
        boolean auto = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try { deleteRows(slot); conn.commit(); }
        catch (SQLException e) { conn.rollback(); throw e; }
        finally { conn.setAutoCommit(auto); }
    }

    public SaveData loadSave(int slot) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM save_game WHERE slot = ?")) {
            ps.setInt(1, slot);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                SaveData s = new SaveData();
                s.seed = rs.getLong("seed"); s.elapsed = rs.getDouble("elapsed"); s.px = rs.getDouble("px"); s.py = rs.getDouble("py");
                s.hp = rs.getInt("hp"); s.stamina = rs.getDouble("stamina"); s.mag = rs.getInt("mag"); s.reserve = rs.getInt("reserve");
                s.scrap = rs.getInt("scrap"); s.upgrades = rs.getInt("upgrades"); s.leaderRewards = rs.getInt("leader_rewards");
                s.adCd = rs.getDouble("ad_cd"); s.shCd = rs.getDouble("sh_cd"); s.medCd = rs.getDouble("med_cd");
                s.rescued = rs.getInt("rescued"); s.lost = rs.getInt("lost"); s.kills = rs.getInt("kills"); s.score = rs.getInt("score");
                s.savedAt = rs.getString("saved_at");
                return s;
            }
        }
    }

    public List<SurvivorData> loadSurvivors(int slot) throws SQLException {
        List<SurvivorData> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM survivor_state WHERE slot = ? ORDER BY idx")) {
            ps.setInt(1, slot);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SurvivorData d = new SurvivorData();
                    d.index = rs.getInt("idx"); d.state = rs.getInt("state"); d.x = rs.getDouble("x"); d.y = rs.getDouble("y");
                    d.hp = rs.getInt("hp"); d.bitten = rs.getInt("bitten") == 1; d.bittenT = rs.getDouble("bitten_t"); d.met = rs.getInt("met") == 1;
                    out.add(d);
                }
            }
        }
        return out;
    }

    /** Each entry is {kind, index}. */
    public List<int[]> loadChanges(int slot) throws SQLException {
        List<int[]> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT kind, idx FROM world_changes WHERE slot = ?")) {
            ps.setInt(1, slot);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new int[]{rs.getInt(1), rs.getInt(2)});
            }
        }
        return out;
    }

    // ---------------- run history ----------------

    public void addRun(RunRecord r) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("INSERT INTO run_history (played_at, outcome, rescued, lost, kills, score, seconds)"
                + " VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, now()); ps.setString(2, r.outcome); ps.setInt(3, r.rescued); ps.setInt(4, r.lost);
            ps.setInt(5, r.kills); ps.setInt(6, r.score); ps.setDouble(7, r.seconds);
            ps.executeUpdate();
        }
    }

    public List<RunRecord> topRuns(int limit) throws SQLException {
        List<RunRecord> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM run_history ORDER BY score DESC, seconds DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    RunRecord r = new RunRecord();
                    r.playedAt = rs.getString("played_at"); r.outcome = rs.getString("outcome");
                    r.rescued = rs.getInt("rescued"); r.lost = rs.getInt("lost"); r.kills = rs.getInt("kills");
                    r.score = rs.getInt("score"); r.seconds = rs.getDouble("seconds");
                    out.add(r);
                }
            }
        }
        return out;
    }

    public int bestScore() throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(score), 0) FROM run_history")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    // ---------------- settings ----------------

    public String getSetting(String key, String def) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT value FROM settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : def; }
        } catch (SQLException e) {
            return def;
        }
    }

    public void setSetting(String key, String value) {
        try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)")) {
            ps.setString(1, key); ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Could not store setting " + key + ": " + e.getMessage());
        }
    }

    public void close() {
        try { conn.close(); } catch (SQLException ignored) { }
    }
}
