package me.server.fusiontable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loaded from config/fusiontable.json (created with these defaults on first start). */
public final class FusionConfig {

    public int maxFusionsPerWeapon = 3;
    public int maxTotalLevels = 18;
    public int maxEnchantsOverVanilla = 1;
    public double durabilityLossPercent = 20;
    public double failChancePercent = 10;
    public int cooldownSeconds = 30;
    public int xpLevelsBase = 10;
    public int xpLevelsPerFusion = 5;
    public int xpLevelsPerOverVanilla = 5;
    public String catalyst = "minecraft:netherite_scrap";
    public int catalystAmount = 1;
    public String stabilizer = "minecraft:echo_shard";
    public int stabilizerAmount = 1;
    public double stabilizerFailMultiplier = 0.3;
    /** true = any weapon may be fused with any other weapon (e.g. mace + trident). */
    public boolean allowDifferentWeaponTypes = true;
    /** true = any fusable enchant may be put on any weapon (e.g. Channeling on a mace). */
    public boolean anyEnchantOnAnyWeapon = true;
    public boolean particles = true;
    public boolean broadcastLegendary = true;
    public List<String> disabledWorlds = new ArrayList<>();

    /** enchant -> max level reachable by fusion */
    public Map<String, Integer> fusableEnchants = new LinkedHashMap<>();
    /** weapon class -> enchants it may receive even if vanilla would not allow them */
    public Map<String, List<String>> classExtraEnchants = new LinkedHashMap<>();
    /** weapon class -> enchant -> cap override */
    public Map<String, Map<String, Integer>> classCapOverrides = new LinkedHashMap<>();
    /** "enchant:minLevel+enchant:minLevel" */
    public List<String> bannedPairs = new ArrayList<>();

    public FusionConfig() {
        String[][] caps = {
                {"sharpness", "6"}, {"smite", "6"}, {"bane_of_arthropods", "6"}, {"fire_aspect", "3"},
                {"knockback", "3"}, {"looting", "4"}, {"sweeping_edge", "4"}, {"unbreaking", "4"}, {"mending", "1"},
                {"lunge", "3"},
                {"density", "6"}, {"breach", "5"}, {"wind_burst", "4"},
                {"power", "6"}, {"punch", "3"}, {"flame", "1"}, {"infinity", "1"}, {"quick_charge", "4"},
                {"piercing", "5"}, {"multishot", "1"},
                {"impaling", "6"}, {"loyalty", "4"}, {"riptide", "4"}, {"channeling", "1"}
        };
        for (String[] c : caps) fusableEnchants.put(c[0], Integer.parseInt(c[1]));

        classExtraEnchants.put("spear", new ArrayList<>(List.of("breach")));
        classCapOverrides.put("spear", new LinkedHashMap<>(Map.of("breach", 3)));

        bannedPairs.addAll(List.of(
                "density:1+breach:1",
                "sharpness:6+fire_aspect:2", "sharpness:6+looting:3", "sharpness:6+mending:1",
                "smite:6+mending:1", "bane_of_arthropods:6+mending:1",
                "power:6+flame:1", "power:6+mending:1",
                "density:6+wind_burst:3", "density:5+unbreaking:4",
                "impaling:6+mending:1", "knockback:3+fire_aspect:2", "unbreaking:4+mending:1",
                "quick_charge:4+piercing:4",
                "lunge:3+breach:3", "lunge:3+fire_aspect:2", "lunge:3+knockback:2"));
    }

    // ----- helpers -----

    public static String norm(String id) {
        id = id.trim().toLowerCase();
        return id.contains(":") ? id : "minecraft:" + id;
    }

    public Integer capFor(String id, String weaponClass) {
        Map<String, Integer> o = classCapOverrides.get(weaponClass);
        if (o != null) {
            for (Map.Entry<String, Integer> e : o.entrySet()) {
                if (norm(e.getKey()).equals(id)) return e.getValue();
            }
        }
        for (Map.Entry<String, Integer> e : fusableEnchants.entrySet()) {
            if (norm(e.getKey()).equals(id)) return e.getValue();
        }
        return null;
    }

    public boolean isExtra(String weaponClass, String id) {
        List<String> l = classExtraEnchants.get(weaponClass);
        if (l == null) return false;
        for (String s : l) if (norm(s).equals(id)) return true;
        return false;
    }

    // ----- IO -----

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static FusionConfig load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("fusiontable.json");
        try {
            if (Files.exists(file)) {
                FusionConfig c = GSON.fromJson(Files.readString(file), FusionConfig.class);
                if (c != null) return c;
            }
        } catch (Exception ex) {
            FusionTableMod.LOGGER.warn("Could not read fusiontable.json, using defaults", ex);
        }
        FusionConfig def = new FusionConfig();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(def));
        } catch (IOException ex) {
            FusionTableMod.LOGGER.warn("Could not write fusiontable.json", ex);
        }
        return def;
    }
}
