package pl.obsibot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

public class ObsiConfig {
    public static ObsiConfig I = new ObsiConfig();

    // --- Kopanie ---
    public int range = 10;
    public int runMinutes = 0;
    public boolean digThrough = true;
    public boolean digBuried = false;
    public int mineLimit = 0;
    public int idleSeconds = 2;
    public int portalSeconds = 10;
    public boolean loop = true;
    public boolean protectPortals = true;
    public String homeCmd = "home";

    // --- Kilof / jedzenie ---
    public boolean antiBreak = true;
    public int minDurability = 20;
    public boolean stopNoPickaxe = true;
    public boolean autoEat = true;
    public int eatBelow = 14;

    // --- Bezpieczenstwo ---
    public boolean logoutOnPlayer = false;
    public int logoutRadius = 64;
    public String friends = "";
    public boolean stopNearPlayer = false;
    public int nearRadius = 20;
    public boolean stopLowHp = true;
    public int hpThreshold = 6;
    public boolean stopOnDamage = true;
    public int damageThreshold = 4;
    public boolean logoutOnLowHp = false;
    public int logoutHp = 4;
    public boolean logoutOnStop = false;
    public boolean stopInLava = true;
    public boolean escapeHome = false;
    public boolean stopFullInv = true;

    // --- Inteligencja ---
    public boolean collectDrops = true;
    public int collectRadius = 8;
    public boolean avoidHazards = true;
    public boolean smartLos = true;
    public int blockedSeconds = 3;
    public boolean smoothAim = true;
    public int aimSpeed = 30;
    public boolean buildUp = true;
    public int buildHeight = 6;
    public boolean buildBridge = true;
    public boolean dropJunk = false;

    // --- Ogolne ---
    public boolean showHud = true;
    public boolean chat = true;
    public boolean alertSound = true;
    public boolean hudStats = true;

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("obsibot.json");
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static void load() {
        try {
            if (Files.exists(path())) {
                ObsiConfig c = new Gson().fromJson(Files.readString(path()), ObsiConfig.class);
                if (c != null) {
                    c.range = clamp(c.range, 1, 10);
                    c.mineLimit = clamp(c.mineLimit, 0, 2000);
                    c.idleSeconds = clamp(c.idleSeconds, 1, 10);
                    c.portalSeconds = clamp(c.portalSeconds, 5, 30);
                    c.minDurability = clamp(c.minDurability, 5, 200);
                    c.eatBelow = clamp(c.eatBelow, 1, 19);
                    c.logoutRadius = clamp(c.logoutRadius, 5, 128);
                    c.nearRadius = clamp(c.nearRadius, 5, 50);
                    c.hpThreshold = clamp(c.hpThreshold, 1, 19);
                    c.collectRadius = clamp(c.collectRadius, 3, 16);
                    c.blockedSeconds = clamp(c.blockedSeconds, 1, 10);
                    c.runMinutes = clamp(c.runMinutes, 0, 240);
                    c.damageThreshold = clamp(c.damageThreshold, 1, 19);
                    c.logoutHp = clamp(c.logoutHp, 1, 19);
                    c.aimSpeed = clamp(c.aimSpeed, 5, 90);
                    c.buildHeight = clamp(c.buildHeight, 1, 15);
                    if (c.homeCmd == null || c.homeCmd.isBlank()) c.homeCmd = "home";
                    if (c.friends == null) c.friends = "";
                    I = c;
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static void save() {
        try {
            Files.writeString(path(), new GsonBuilder().setPrettyPrinting().create().toJson(I));
        } catch (Exception ignored) {
        }
    }
}
