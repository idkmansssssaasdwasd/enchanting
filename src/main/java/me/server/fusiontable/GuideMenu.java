package me.server.fusiontable;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Read-only guide menu, opened from the book inside the Fusion Table. Reads everything from the config. */
public final class GuideMenu extends GenericContainerScreenHandler {

    private enum Page { HOME, HOW, ENCHANTS, LIMITS, RECIPE }

    private static final int BACK = 49, CLOSE = 53;

    private final SimpleInventory inv;
    private final ServerPlayerEntity player;
    private final ServerWorld world;
    private Page page = Page.HOME;

    private GuideMenu(int syncId, PlayerInventory pinv, SimpleInventory inv, ServerPlayerEntity player, ServerWorld world) {
        super(ScreenHandlerType.GENERIC_9X6, syncId, pinv, inv, 6);
        this.inv = inv;
        this.player = player;
        this.world = world;
    }

    public static void open(ServerPlayerEntity p, ServerWorld w) {
        p.openHandledScreen(new SimpleNamedScreenHandlerFactory((syncId, pinv, pl) -> {
            GuideMenu g = new GuideMenu(syncId, pinv, new SimpleInventory(54), p, w);
            g.render(Page.HOME);
            return g;
        }, Text.literal("Fusion Guide").formatted(Formatting.LIGHT_PURPLE, Formatting.BOLD)));
    }

    @Override
    public void onSlotClick(int slot, int button, SlotActionType type, PlayerEntity p) {
        if (slot >= 0 && slot < 54 && type == SlotActionType.PICKUP) {
            if (slot == CLOSE) {
                world.getServer().execute(player::closeHandledScreen);
            } else if (page != Page.HOME) {
                if (slot == BACK) render(Page.HOME);
            } else {
                switch (slot) {
                    case 19 -> render(Page.HOW);
                    case 21 -> render(Page.ENCHANTS);
                    case 23 -> render(Page.LIMITS);
                    case 25 -> render(Page.RECIPE);
                    default -> { }
                }
            }
        }
        sendContentUpdates();
        syncState(); // read-only: always resync, never move items
    }

    @Override
    public ItemStack quickMove(PlayerEntity p, int slot) {
        return ItemStack.EMPTY;
    }

    // ---------- rendering ----------

    private void put(int slot, Item item, String name, Formatting color, String... lore) {
        inv.setStack(slot, Menus.icon(item, name, color, lore));
    }

    private void render(Page p) {
        page = p;
        ItemStack border = Menus.icon(Items.PURPLE_STAINED_GLASS_PANE, " ", Formatting.WHITE);
        ItemStack inner = Menus.icon(Items.BLACK_STAINED_GLASS_PANE, " ", Formatting.WHITE);
        for (int i = 0; i < 54; i++) {
            boolean edge = i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8;
            inv.setStack(i, (edge ? border : inner).copy());
        }
        put(CLOSE, Items.BARRIER, "Close", Formatting.RED);
        if (p != Page.HOME) put(BACK, Items.ARROW, "Back", Formatting.YELLOW, "Return to the guide menu.");

        switch (p) {
            case HOME -> {
                put(4, Items.ENCHANTING_TABLE, "Fusion Table", Formatting.LIGHT_PURPLE,
                        "Merge the enchantments of two", "weapons into one stronger weapon.");
                put(19, Items.WRITABLE_BOOK, "How it works", Formatting.GREEN, "Step by step usage.");
                put(21, Items.ENCHANTED_BOOK, "Fusable enchantments", Formatting.LIGHT_PURPLE, "What can be fused and the", "maximum level for each.");
                put(23, Items.ANVIL, "Limits, costs & nerfs", Formatting.RED, "The rules that stop broken items.");
                put(25, Items.CRAFTING_TABLE, "Table recipe", Formatting.GOLD, "How to craft a Fusion Table.");
            }
            case HOW -> how();
            case ENCHANTS -> enchants();
            case LIMITS -> limits();
            case RECIPE -> recipe();
        }
    }

    private void how() {
        put(11, Items.ENCHANTING_TABLE, "1. Place the table", Formatting.GREEN,
                "Place your Fusion Table and", "right-click it.", "Sneak + item in hand places blocks.");
        put(13, Items.DIAMOND_SWORD, "2. Insert weapons", Formatting.GREEN,
                "Left slot: base weapon (kept)", "Right slot: sacrifice (consumed)", "Any weapon type can be mixed.");
        put(15, Items.EMERALD, "3. Pay and fuse", Formatting.GREEN,
                "Check the preview, then press", "the emerald. It costs XP and a", "catalyst item.");
        put(29, Items.EXPERIENCE_BOTTLE, "Combining levels", Formatting.YELLOW,
                "Same level: +1 (up to the cap)", "Different levels: highest wins", "New enchants are copied over.");
        put(31, Items.IRON_SWORD, "Weapons only", Formatting.YELLOW,
                "Swords, axes, spears, maces,", "bows, crossbows and tridents.", "No armor or tools.");
        put(33, Items.TNT, "Failure", Formatting.RED,
                "A fusion can fail. You lose the", "sacrifice, XP and catalyst.", "Your base weapon is safe.",
                "Tip: toggle the Stabilizer to", "lower the fail chance.");
    }

    private void enchants() {
        put(10, Items.DIAMOND_SWORD, "Swords", Formatting.LIGHT_PURPLE, list("sword", new ItemStack(Items.DIAMOND_SWORD)));
        put(12, Items.DIAMOND_AXE, "Axes", Formatting.LIGHT_PURPLE, list("axe", new ItemStack(Items.DIAMOND_AXE)));
        Item spear = Registries.ITEM.get(Identifier.of("minecraft", "diamond_spear"));
        ItemStack spearStack = new ItemStack(spear == Items.AIR ? Items.DIAMOND_SWORD : spear);
        put(14, spear == Items.AIR ? Items.STICK : spear, "Spears", Formatting.LIGHT_PURPLE, list("spear", spearStack));
        put(16, Items.MACE, "Maces", Formatting.LIGHT_PURPLE, list("mace", new ItemStack(Items.MACE)));
        put(29, Items.BOW, "Bows", Formatting.LIGHT_PURPLE, list("bow", new ItemStack(Items.BOW)));
        put(31, Items.CROSSBOW, "Crossbows", Formatting.LIGHT_PURPLE, list("crossbow", new ItemStack(Items.CROSSBOW)));
        put(33, Items.TRIDENT, "Tridents", Formatting.LIGHT_PURPLE, list("trident", new ItemStack(Items.TRIDENT)));
    }

    private String[] list(String cls, ItemStack sample) {
        FusionConfig cfg = FusionTableMod.CONFIG;
        var registry = world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
        List<String> lines = new ArrayList<>();
        for (String key : cfg.fusableEnchants.keySet()) {
            String id = FusionConfig.norm(key);
            Integer cap = cfg.capFor(id, cls);
            var entry = registry.getEntry(Identifier.of(id));
            if (cap == null || entry.isEmpty()) continue;
            Enchantment e = entry.get().value();
            if (!e.isSupportedItem(sample) && !cfg.isExtra(cls, id)) continue;
            String extra = cap > e.getMaxLevel() ? " (vanilla " + e.getMaxLevel() + ")" : "";
            lines.add(FusionRules.pretty(id) + ": max " + cap + extra);
        }
        if (lines.isEmpty()) lines.add("Nothing configured.");
        return lines.toArray(new String[0]);
    }

    private void limits() {
        FusionConfig c = FusionTableMod.CONFIG;
        put(11, Items.NETHER_STAR, "Lifetime limit", Formatting.YELLOW,
                "A weapon can be fused at most", c.maxFusionsPerWeapon + " times.");
        put(13, Items.EXPERIENCE_BOTTLE, "Power budget", Formatting.YELLOW,
                "All enchant levels added together", "may not exceed " + c.maxTotalLevels + ".");
        put(15, Items.ENCHANTED_BOOK, "Over-vanilla limit", Formatting.YELLOW,
                "Only " + c.maxEnchantsOverVanilla + " enchant(s) may be", "above their normal max level.");
        put(29, Items.DAMAGED_ANVIL, "Nerfs", Formatting.RED,
                "Durability loss: " + c.durabilityLossPercent + "% per fusion",
                "Fail chance: " + c.failChancePercent + "%",
                "Cooldown: " + c.cooldownSeconds + "s");
        put(31, Items.GOLD_INGOT, "Cost", Formatting.GOLD,
                "Base: " + c.xpLevelsBase + " XP levels",
                "+" + c.xpLevelsPerFusion + " per previous fusion",
                "+" + c.xpLevelsPerOverVanilla + " per over-vanilla enchant",
                "Catalyst: " + c.catalystAmount + "x " + Menus.item(c.catalyst).getName().getString());
        List<String> banned = new ArrayList<>();
        banned.add("Refused when both are at/above:");
        for (String line : c.bannedPairs) banned.add(line.replace("+", " + ").replace(":", " ").replace('_', ' '));
        put(33, Items.BARRIER, "Banned combos", Formatting.RED, banned.toArray(new String[0]));
    }

    private void recipe() {
        int[][] grid = {{10, 11, 12}, {19, 20, 21}, {28, 29, 30}};
        String[][] rows = {{"NSN"}, {"DED"}, {"OOO"}};
        Item[] items = {Items.NETHERITE_INGOT, Items.NETHER_STAR, Items.NETHERITE_INGOT,
                Items.DIAMOND_BLOCK, Items.ENCHANTING_TABLE, Items.DIAMOND_BLOCK,
                Items.CRYING_OBSIDIAN, Items.CRYING_OBSIDIAN, Items.CRYING_OBSIDIAN};
        put(4, Items.CRAFTING_TABLE, "Fusion Table recipe", Formatting.GOLD,
                "Shaped recipe, craft it in a", "normal crafting table.");
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                Item it = items[r * 3 + c];
                put(grid[r][c], it, it.getName().getString(), Formatting.WHITE);
            }
        }
        put(23, Items.ARROW, "becomes", Formatting.GRAY);
        inv.setStack(25, FusionTableMod.createTable());
    }
}
