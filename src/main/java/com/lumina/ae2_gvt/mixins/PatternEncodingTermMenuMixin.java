package com.lumina.ae2_gvt.mixins;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.me.items.PatternEncodingTermMenu;
import com.lumina.ae2_gvt.hub.PatternMigration;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A crafting pattern encoded on a network with a running hub goes straight into it (any AE2 pattern encoding terminal). */
@Mixin(value = PatternEncodingTermMenu.class, remap = false)
public abstract class PatternEncodingTermMenuMixin {
    @Inject(method = "encode", at = @At("TAIL"))
    private void ae2_gvt$uploadToHub(CallbackInfo ci) {
        AEBaseMenu menu = (AEBaseMenu) (Object) this;
        if (menu.isClientSide() || !(menu.getTarget() instanceof IActionHost host))
            return;
        IGridNode node = host.getActionableNode();
        IGrid grid = node == null ? null : node.getGrid();
        if (grid == null)
            return;
        for (Slot slot : menu.getSlots(SlotSemantics.ENCODED_PATTERN)) {
            Boolean taken = PatternMigration.upload(grid, menu.getPlayer().level(), slot.getItem());
            if (taken == null)
                continue;
            if (taken)
                slot.set(net.minecraft.world.item.ItemStack.EMPTY);
            menu.getPlayer().sendSystemMessage(Component.translatable(taken
                    ? "gui.ae2_gvt.twin_star_hub.upload.done" : "gui.ae2_gvt.twin_star_hub.upload.duplicate"));
        }
    }
}
