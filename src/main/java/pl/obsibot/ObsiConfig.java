package pl.obsibot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

public class ObsiConfig {
    public int range = 10;            // zasieg kopania 1-10
    public String homeCmd = "home";   // komenda powrotu (bez /)
    public int idleSeconds = 2;       // ile sekund bez obsydianu zanim pojdzie /home
    public int portalSeconds = 10;    // max czas czekania w portalu
    public boolean loop = true;       // true = home + portal w kolko, false = stop po skopaniu
    public boolean stopLowHp = true;  // stop przy niskim HP
    public int hpThreshold = 6;       // prog HP (pol serc)
    public boolean stopFullInv = true;// stop gdy ekwipunek pelny
    public boolean showHud = true;    // maly status w rogu ekranu
    public boolean chat = true;       // komunikaty na czacie
    public boolean protectPortals = true; // nie kop ramek portali (dziala tylko poza Netherem)

    public static ObsiConfig I = new ObsiConfig();

    static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("obsibot.json"); }

    public static void load() {
        try {
            if (Files.exists(path())) {
                ObsiConfig c = new Gson().fromJson(Files.readString(path()), ObsiConfig.class);
                if (c != null) I = c;
            }
        } catch (Exception ignored) {}
        I.range = Math.max(1, Math.min(10, I.range));
        I.idleSeconds = Math.max(1, Math.min(10, I.idleSeconds));
        I.portalSeconds = Math.max(5, Math.min(30, I.portalSeconds));
        I.hpThreshold = Math.max(1, Math.min(19, I.hpThreshold));
        if (I.homeCmd == null || I.homeCmd.isBlank()) I.homeCmd = "home";
    }

    public static void save() {
        try {
            Files.writeString(path(), new GsonBuilder().setPrettyPrinting().create().toJson(I));
        } catch (Exception ignored) {}
    }
}
