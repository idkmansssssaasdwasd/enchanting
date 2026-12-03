package me.server.fusiontable;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** The Fusion Table UI: a server-side chest menu, so vanilla clients can use it. */
public final class FusionMenu extends GenericContainerScreenHandler {

    static final int BASE = 10, SAC = 12, OUT = 14, BTN = 16, GUIDE = 20, STAB = 24;
    private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();

    private final ServerPlayerEntity player;
    private final ServerWorld world;
    private final BlockPos tablePos;
    private final SimpleInventory inv;
    private boolean stabilizer;

    private FusionMenu(int syncId, PlayerInventory pinv, SimpleInventory inv,
                       ServerPlayerEntity player, ServerWorld world, BlockPos pos) {
        super(ScreenHandlerType.GENERIC_9X3, syncId, pinv, inv, 3);
        this.inv = inv;
        this.player = player;
        this.world = world;
        this.tablePos = pos;
    }

    public static void open(ServerPlayerEntity p, ServerWorld w, BlockPos pos) {
        p.openHandledScreen(new SimpleNamedScreenHandlerFactory((syncId, pinv, pl) -> {
            SimpleInventory inv = new SimpleInventory(27);
            FusionMenu m = new FusionMenu(syncId, pinv, inv, p, w, pos);
            m.setup();
            return m;
        }, Text.literal("Fusion Table").formatted(Formatting.LIGHT_PURPLE, Formatting.BOLD)));
    }

    private void setup() {
        ItemStack border = Menus.icon(Items.PURPLE_STAINED_GLASS_PANE, " ", Formatting.WHITE);
        ItemStack inner = Menus.icon(Items.BLACK_STAINED_GLASS_PANE, " ", Formatting.WHITE);
        for (int i = 0; i < 27; i++) inv.setStack(i, (i < 9 || i >= 18) ? border.copy() : inner.copy());
        inv.setStack(1, Menus.icon(Items.PURPLE_STAINED_GLASS_PANE, "Base weapon", Formatting.LIGHT_PURPLE,
                "Keeps its identity.", "Place it in the slot below."));
        inv.setStack(3, Menus.icon(Items.RED_STAINED_GLASS_PANE, "Sacrifice weapon", Formatting.RED,
                "Donates enchants, is consumed.", "Can be a different weapon type."));
        inv.setStack(GUIDE, Menus.icon(Items.BOOK, "Guide", Formatting.AQUA, "Rules, enchant list, limits", "and the table recipe."));
        inv.setStack(BASE, ItemStack.EMPTY);
        inv.setStack(SAC, ItemStack.EMPTY);
        update();
    }

    // ---------- clicks ----------

    @Override
    public void onSlotClick(int slot, int button, SlotActionType type, PlayerEntity p) {
        // no shift-click, double-click or drag: they could push items into locked slots
        if (type == SlotActionType.QUICK_MOVE || type == SlotActionType.PICKUP_ALL || type == SlotActionType.QUICK_CRAFT) {
            syncState();
            return;
        }
        if (slot < 0 || slot >= 27) { // outside the menu or own inventory
            super.onSlotClick(slot, button, type, p);
            update();
            sendContentUpdates();
            return;
        }
        if (slot == BASE || slot == SAC) {
            super.onSlotClick(slot, button, type, p);
            update();
            sendContentUpdates();
            return;
        }

        if (slot == BTN) confirm();
        else if (slot == GUIDE) world.getServer().execute(() -> GuideMenu.open(player, world));
        else if (slot == STAB) {
            stabilizer = !stabilizer;
            update();
        }
        syncState(); // cancel everything else and resync the cursor
    }

    @Override
    public ItemStack quickMove(PlayerEntity p, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void onClosed(PlayerEntity p) {
        for (int s : new int[]{BASE, SAC}) {
            ItemStack st = inv.getStack(s);
            if (!st.isEmpty()) {
                inv.setStack(s, ItemStack.EMPTY);
                player.getInventory().offerOrDrop(st);
            }
        }
        super.onClosed(p);
    }

    // ---------- fusing ----------

    private void say(String msg, Formatting color) {
        player.sendMessage(Text.literal(msg).formatted(color), false);
    }

    private void confirm() {
        FusionConfig cfg = FusionTableMod.CONFIG;
        FusionRules.Outcome o = FusionRules.compute(cfg, inv.getStack(BASE), inv.getStack(SAC));
        if (!o.ok()) {
            say(o.message(), Formatting.RED);
            return;
        }

        long now = System.currentTimeMillis();
        long cd = cfg.cooldownSeconds * 1000L;
        long last = COOLDOWNS.getOrDefault(player.getUuid(), 0L);
        if (now - last < cd) {
            say("Cooldown: wait " + ((cd - (now - last) + 999) / 1000) + "s.", Formatting.RED);
            return;
        }
        if (player.experienceLevel < o.xpLevels()) {
            say("You need " + o.xpLevels() + " XP levels.", Formatting.RED);
            return;
        }
        Item catalyst = Menus.item(cfg.catalyst);
        if (Menus.count(player.getInventory(), catalyst) < cfg.catalystAmount) {
            say("You need " + cfg.catalystAmount + "x " + catalyst.getName().getString() + ".", Formatting.RED);
            return;
        }
        Item stab = Menus.item(cfg.stabilizer);
        if (stabilizer && Menus.count(player.getInventory(), stab) < cfg.stabilizerAmount) {
            say("You need " + cfg.stabilizerAmount + "x " + stab.getName().getString() + " for the Stabilizer (or turn it off).", Formatting.RED);
            return;
        }

        // pay
        if (stabilizer) Menus.remove(player.getInventory(), stab, cfg.stabilizerAmount);
        Menus.remove(player.getInventory(), catalyst, cfg.catalystAmount);
        player.addExperienceLevels(-o.xpLevels());
        COOLDOWNS.put(player.getUuid(), now);

        double fail = cfg.failChancePercent * (stabilizer ? cfg.stabilizerFailMultiplier : 1.0);
        double px = player.getX(), py = player.getY() + 1, pz = player.getZ();

        if (ThreadLocalRandom.current().nextDouble() * 100.0 < fail) {
            inv.setStack(SAC, ItemStack.EMPTY);
            say("The fusion failed! Your sacrifice weapon was destroyed.", Formatting.RED);
            world.playSound(null, tablePos, SoundEvents.BLOCK_ANVIL_DESTROY, SoundCategory.BLOCKS, 1f, 0.8f);
            if (cfg.particles) world.spawnParticles(ParticleTypes.SMOKE, px, py, pz, 40, 0.4, 0.6, 0.4, 0.02);
        } else {
            inv.setStack(BASE, ItemStack.EMPTY);
            inv.setStack(SAC, ItemStack.EMPTY);
            player.getInventory().offerOrDrop(o.result());
            say("Fusion successful!", Formatting.GREEN);
            world.playSound(null, tablePos, SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 1f, 1.2f);
            if (cfg.particles) world.spawnParticles(ParticleTypes.ENCHANT, px, py, pz, 80, 0.5, 0.8, 0.5, 0.6);
            if (cfg.broadcastLegendary && o.legendary()) {
                world.getServer().getPlayerManager().broadcast(
                        Text.literal(player.getName().getString() + " forged a legendary weapon at the Fusion Table!")
                                .formatted(Formatting.LIGHT_PURPLE), false);
            }
        }
        update();
    }

    // ---------- preview ----------

    private void update() {
        FusionConfig cfg = FusionTableMod.CONFIG;
        Item stabItem = Menus.item(cfg.stabilizer);
        ItemStack stabIcon = Menus.icon(stabItem, "Stabilizer: " + (stabilizer ? "ON" : "OFF"),
                stabilizer ? Formatting.GREEN : Formatting.RED,
                "Click to toggle.",
                "Uses " + cfg.stabilizerAmount + "x " + stabItem.getName().getString() + " per attempt.",
                "Fail chance x" + cfg.stabilizerFailMultiplier + ".");
        stabIcon.set(net.minecraft.component.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, stabilizer);
        inv.setStack(STAB, stabIcon);

        FusionRules.Outcome o = FusionRules.compute(cfg, inv.getStack(BASE), inv.getStack(SAC));
        if (o.ok()) {
            inv.setStack(OUT, o.result().copy());
            double fail = Math.round(cfg.failChancePercent * (stabilizer ? cfg.stabilizerFailMultiplier : 1.0) * 10) / 10.0;
            inv.setStack(BTN, Menus.icon(Items.EMERALD, "Fuse!", Formatting.GREEN,
                    "Cost: " + o.xpLevels() + " XP levels",
                    "Catalyst: " + cfg.catalystAmount + "x " + Menus.item(cfg.catalyst).getName().getString(),
                    "Fail chance: " + fail + "%",
                    "Durability loss: " + cfg.durabilityLossPercent + "%",
                    o.message()));
        } else {
            inv.setStack(OUT, Menus.icon(Items.BARRIER, "Can't fuse", Formatting.RED, o.message()));
            inv.setStack(BTN, Menus.icon(Items.RED_STAINED_GLASS_PANE, "Can't fuse", Formatting.RED, o.message()));
        }
    }
}
