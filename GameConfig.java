/** Immutable game tuning values and dialogue text. */
final class GameConfig {
    private GameConfig() {}
    static final int W = 960, H = 680;

    // ---- world ----
    static final int WW = 4200, WH = 4200;
    static final int[] ROADS = {350, 1250, 2150, 3050, 3900};
    static final int ROAD_W = 110;
    static final double CAMP_X = 1700, CAMP_Y = 1700, CAMP_R = 250;
    static final int TOTAL_SURVIVORS = 12, FAKE_CORPSES = 32, MM = 170, SLOT = 1;
    static final int LEADER = 0, TRADER = 1, MEDIC = 2, SURVIVOR = 3;
    static final int WAITING = 0, FOLLOW = 1, SAFE = 2, DEAD = 3;
    static final int TITLE = 0, PLAY = 1, HISTORY = 2;

    // ---- abilities (seconds) ----
    static final double AD_DUR = 6, AD_CD = 40, AD_CRASH = 3, AD_DMG_TAKEN = 0.7;
    static final double SH_DUR = 6, SH_CD = 25, SH_ARC = Math.toRadians(70), SH_SPEED = 2.2;

    // ---- weapons ----
    static final int START_RESERVE = 120, RIFLE_DMG = 2, AMMO_BOX = 30;
    static final int REV_CAP = 5, REV_VOLLEY = 3, REV_DMG = 10;
    static final double REV_RECHARGE = 4.5, REV_LOCKOUT = 3.0, REV_DELAY = 0.35;
    static final int[] UPGRADE_COST = {150, 120, 150};
    static final String[] UPGRADE_NAME = {"Extended magazine (45 rds)", "Brighter torch", "Quick hands (fast reload)"};

    // ---- grabs ----
    static final double LUNGE_CHANCE = 0.30, CLINCH_CHANCE = 0.25, GRAB_TIME = 1.2;
    static final int GRAB_NEED = 6, GRAB_DMG = 35;

    // ---- movement (per frame) ----
    static final double P_SPEED = 3.4, P_SPRINT = 4.8, P_SPEED_FIRE = 2.5;
    static final double P_ACCEL = 0.22, P_FRICTION = 0.78, P_BACKPEDAL = 0.75;
    static final double STAMINA_DRAIN = 0.45, STAMINA_REGEN = 0.32;

    // ---- lighting ----
    static final int DARK_ALPHA = 248;
    static final double TORCH_HALF = Math.toRadians(24), AMBIENT_R = 75, SEARCH_TIME = 1.5;

    static final String[] NAMES = {"Maya", "Tom", "Priya", "Eli", "Rosa", "Jamal", "Ines", "Ken", "Sofia", "Dale", "Amara", "Viktor"};
    static final String[] GREETS = {
            "Oh thank god. I thought I was the last one alive.",
            "Don't shoot! I'm not one of them!",
            "Please, get me out of here. They've been circling all night.",
            "Is it over? Are they gone?",
            "I've been hiding here for two days. I ran out of water yesterday.",
            "Are you from the camp? Did Marsh send you?",
            "I heard your gun. I didn't know if I should call out.",
            "My family... no. Not now. Just get me somewhere safe."};
    static final String[] CALLS = {"Help!", "Is someone there?", "Please... help me!", "Over here!"};

}
