package com.lumina.ae2_gvt.blocks;

import appeng.api.util.DimensionalBlockPos;
import appeng.util.InteractionUtil;
import appeng.util.Platform;
import com.lumina.ae2_gvt.AE2GravityTech;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Sneak + AE2 wrench takes a block apart. AE2's own hook only handles blocks whose block entity is an AEBaseBlockEntity, so the plain
 * blocks (frames, units, glass, the elevator, the hub structure) listed in {@code #ae2_gvt:wrench_dismantlable} are handled here.
 */
public final class WrenchDismantle {
    private static final TagKey<Block> DISMANTLABLE = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, "wrench_dismantlable"));

    private WrenchDismantle() {
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (event.isCanceled() || player.isSpectator() || !InteractionUtil.isInAlternateUseMode(player)
                || !InteractionUtil.canWrenchDisassemble(player.getItemInHand(event.getHand()))) {
            return;
        }
        var level = event.getLevel();
        var pos = event.getPos();
        if (!level.getBlockState(pos).is(DISMANTLABLE)) {
            return;
        }
        if (!level.isClientSide() && Platform.hasPermissions(new DimensionalBlockPos(level, pos), player)) {
            level.destroyBlock(pos, true, player);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide()));
    }
}
