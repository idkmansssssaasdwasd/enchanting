package me.server.fusiontable;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All fusion rules (same behaviour as the Paper version). */
public final class FusionRules {

    public record Outcome(boolean ok, String message, ItemStack result, int xpLevels, boolean legendary) {
        static Outcome fail(String m) {
            return new Outcome(false, m, ItemStack.EMPTY, 0, false);
        }
    }

    private FusionRules() {}

    public static String weaponClass(ItemStack s) {
        String n = Registries.ITEM.getId(s.getItem()).getPath();
        if (n.endsWith("_sword")) return "sword";
        if (n.endsWith("_axe")) return "axe";
        if (n.endsWith("_spear")) return "spear";
        return switch (n) {
            case "mace" -> "mace";
            case "trident" -> "trident";
            case "bow" -> "bow";
            case "crossbow" -> "crossbow";
            default -> null;
        };
    }

    public static int fusions(ItemStack s) {
        NbtComponent nbt = s.get(DataComponentTypes.CUSTOM_DATA);
        return nbt == null ? 0 : nbt.copyNbt().getInt("fusions", 0);
    }

    public static String pretty(String id) {
        String k = id.substring(id.indexOf(':') + 1).replace('_', ' ');
        return Character.toUpperCase(k.charAt(0)) + k.substring(1);
    }

    private static boolean conflicts(RegistryEntry<Enchantment> a, RegistryEntry<Enchantment> b) {
        return a.value().exclusiveSet().contains(b) || b.value().exclusiveSet().contains(a);
    }

    public static Outcome compute(FusionConfig cfg, ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) return Outcome.fail("Put a base weapon and a sacrifice weapon in.");
        String classA = weaponClass(a);
        String classB = weaponClass(b);
        if (classA == null || classB == null) return Outcome.fail("Weapons only (no armor or tools).");
        if (!cfg.allowDifferentWeaponTypes && !classA.equals(classB)) return Outcome.fail("Both weapons must be the same type.");
        if (a.getCount() != 1 || b.getCount() != 1) return Outcome.fail("One weapon per slot.");

        int newCount = Math.max(fusions(a), fusions(b)) + 1;
        if (newCount > cfg.maxFusionsPerWeapon) {
            return Outcome.fail("Fully fused already (max " + cfg.maxFusionsPerWeapon + ").");
        }

        // --- merge ---
        Map<String, RegistryEntry<Enchantment>> entries = new LinkedHashMap<>();
        Map<String, Integer> levels = new LinkedHashMap<>();
        for (var en : a.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT).getEnchantmentEntries()) {
            String id = en.getKey().getIdAsString();
            entries.put(id, en.getKey());
            levels.put(id, en.getIntValue());
        }
        Map<String, Integer> original = new LinkedHashMap<>(levels);
        List<String> skipped = new ArrayList<>();

        for (var en : b.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT).getEnchantmentEntries()) {
            RegistryEntry<Enchantment> e = en.getKey();
            String id = e.getIdAsString();
            int lvl = en.getIntValue();

            Integer cap = cfg.capFor(id, classA);
            if (cap == null) continue;
            if (!cfg.anyEnchantOnAnyWeapon && !e.value().isSupportedItem(a) && !cfg.isExtra(classA, id)) continue;

            boolean conflict = false;
            for (var other : entries.entrySet()) {
                if (!other.getKey().equals(id) && conflicts(e, other.getValue())) {
                    conflict = true;
                    break;
                }
            }
            if (conflict) {
                skipped.add(pretty(id));
                continue;
            }

            Integer cur = levels.get(id);
            int nl;
            if (cur == null) nl = lvl;
            else if (cur == lvl) nl = lvl + 1;
            else nl = Math.max(cur, lvl);
            entries.put(id, e);
            levels.put(id, Math.min(nl, cap));
        }

        if (levels.equals(original)) {
            return Outcome.fail("Sacrifice adds nothing" + (skipped.isEmpty() ? "." : " (conflicts: " + String.join(", ", skipped) + ")."));
        }

        // --- stops ---
        int total = levels.values().stream().mapToInt(Integer::intValue).sum();
        if (total > cfg.maxTotalLevels) {
            return Outcome.fail("Too powerful: " + total + " total levels (max " + cfg.maxTotalLevels + ").");
        }

        int over = 0;
        for (var en : levels.entrySet()) {
            if (en.getValue() > entries.get(en.getKey()).value().getMaxLevel()) over++;
        }
        if (over > cfg.maxEnchantsOverVanilla) {
            return Outcome.fail("Only " + cfg.maxEnchantsOverVanilla + " enchant(s) may go above vanilla max.");
        }

        for (String line : cfg.bannedPairs) {
            String[] parts = line.split("\\+");
            if (parts.length != 2) continue;
            String[] pa = parts[0].trim().split(":");
            String[] pb = parts[1].trim().split(":");
            if (pa.length != 2 || pb.length != 2) continue;
            try {
                String ida = FusionConfig.norm(pa[0]);
                String idb = FusionConfig.norm(pb[0]);
                int ma = Integer.parseInt(pa[1].trim());
                int mb = Integer.parseInt(pb[1].trim());
                Integer la = levels.get(ida);
                Integer lb = levels.get(idb);
                if (la != null && lb != null && la >= ma && lb >= mb) {
                    return Outcome.fail("Banned combo: " + pretty(ida) + " " + ma + "+ with " + pretty(idb) + " " + mb + "+.");
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // --- cost ---
        int xp = cfg.xpLevelsBase + cfg.xpLevelsPerFusion * (newCount - 1) + cfg.xpLevelsPerOverVanilla * over;

        // --- result ---
        ItemStack result = a.copy();
        ItemEnchantmentsComponent.Builder builder = new ItemEnchantmentsComponent.Builder(ItemEnchantmentsComponent.DEFAULT);
        for (var en : levels.entrySet()) builder.set(entries.get(en.getKey()), en.getValue());
        result.set(DataComponentTypes.ENCHANTMENTS, builder.build());

        int max = result.getMaxDamage();
        if (max > 0) {
            int add = (int) (max * cfg.durabilityLossPercent / 100.0);
            result.setDamage(Math.min(max - 1, result.getDamage() + add));
        }

        NbtComponent.set(DataComponentTypes.CUSTOM_DATA, result, tag -> tag.putInt("fusions", newCount));

        List<Text> lore = new ArrayList<>(result.getOrDefault(DataComponentTypes.LORE, LoreComponent.DEFAULT).lines());
        lore.removeIf(t -> t.getString().startsWith("Fused "));
        lore.add(Text.literal("Fused " + newCount + "/" + cfg.maxFusionsPerWeapon)
                .setStyle(Style.EMPTY.withColor(Formatting.LIGHT_PURPLE).withItalic(false)));
        result.set(DataComponentTypes.LORE, new LoreComponent(lore));

        String note = skipped.isEmpty() ? "" : " (skipped conflicts: " + String.join(", ", skipped) + ")";
        return new Outcome(true, "Ready" + note, result, xp, over > 0);
    }
}
