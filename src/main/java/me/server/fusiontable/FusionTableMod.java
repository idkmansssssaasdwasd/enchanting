package me.server.fusiontable;

import com.mojang.serialization.Codec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

public final class FusionTableMod implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("fusiontable");
    public static FusionConfig CONFIG;

    /** Marks a placed Enchanting Table block entity as a Fusion Table (saved with the block entity). */
    public static final AttachmentType<Boolean> TABLE =
            AttachmentRegistry.createPersistent(Identifier.of("fusiontable", "table"), Codec.BOOL);

    private record Pending(ServerWorld world, BlockPos pos) {}
    private static final List<Pending> PENDING = new ArrayList<>();

    @Override
    public void onInitialize() {
        CONFIG = FusionConfig.load();

        // Using / placing
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world.isClient() || !(player instanceof ServerPlayerEntity sp) || !(world instanceof ServerWorld sw)) {
                return ActionResult.PASS;
            }
            ItemStack held = player.getStackInHand(hand);
            BlockPos clicked = hit.getBlockPos();

            if (isTable(world, clicked)) {
                if (player.isSneaking() && !held.isEmpty()) return ActionResult.PASS; // allow placing blocks
                if (hand != Hand.MAIN_HAND) return ActionResult.SUCCESS;
                if (CONFIG.disabledWorlds.contains(sw.getRegistryKey().getValue().toString())) {
                    sp.sendMessage(Text.literal("The Fusion Table is disabled in this world.").formatted(Formatting.RED), false);
                    return ActionResult.SUCCESS;
                }
                FusionMenu.open(sp, sw, clicked);
                return ActionResult.SUCCESS;
            }

            // Holding a Fusion Table item: remember where it would be placed, tag it next tick.
            if (isTableItem(held)) {
                BlockPos target = new ItemPlacementContext(player, hand, held, hit).getBlockPos();
                if (!world.getBlockState(target).isOf(Blocks.ENCHANTING_TABLE)) {
                    PENDING.add(new Pending(sw, target));
                }
            }
            return ActionResult.PASS;
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (PENDING.isEmpty()) return;
            for (Pending p : PENDING) {
                if (p.world().getBlockState(p.pos()).isOf(Blocks.ENCHANTING_TABLE)) {
                    BlockEntity be = p.world().getBlockEntity(p.pos());
                    if (be != null) {
                        be.setAttached(TABLE, true);
                        be.markDirty();
                    }
                }
            }
            PENDING.clear();
        });

        // Breaking: give the custom item back (needs the right tool, like a normal Enchanting Table)
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, be) -> {
            if (world.isClient() || be == null || !state.isOf(Blocks.ENCHANTING_TABLE) || !be.hasAttached(TABLE)) {
                return true;
            }
            if (player.isCreative()) return true; // creative: normal break, no drop
            boolean drops = player.canHarvest(state);
            world.breakBlock(pos, false, player);
            if (drops) Block.dropStack(world, pos, createTable());
            return false;
        });
    }

    // ---------- table item / block ----------

    public static boolean isTable(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (!state.isOf(Blocks.ENCHANTING_TABLE)) return false;
        BlockEntity be = world.getBlockEntity(pos);
        return be != null && be.hasAttached(TABLE);
    }

    public static boolean isTableItem(ItemStack stack) {
        if (stack.isEmpty() || !stack.isOf(Items.ENCHANTING_TABLE)) return false;
        NbtComponent nbt = stack.get(DataComponentTypes.CUSTOM_DATA);
        return nbt != null && nbt.copyNbt().contains("fusion_table");
    }

    /** Same stack the crafting recipe produces. */
    public static ItemStack createTable() {
        ItemStack s = new ItemStack(Items.ENCHANTING_TABLE);
        s.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Fusion Table")
                .setStyle(Style.EMPTY.withColor(Formatting.LIGHT_PURPLE).withItalic(false)));
        s.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        s.set(DataComponentTypes.LORE, new LoreComponent(List.of(
                Text.literal("Fuse the enchantments of two weapons.")
                        .setStyle(Style.EMPTY.withColor(Formatting.GRAY).withItalic(false)),
                Text.literal("Place it, then right-click.")
                        .setStyle(Style.EMPTY.withColor(Formatting.DARK_GRAY).withItalic(false)))));
        NbtComponent.set(DataComponentTypes.CUSTOM_DATA, s, tag -> tag.putInt("fusion_table", 1));
        return s;
    }
}
