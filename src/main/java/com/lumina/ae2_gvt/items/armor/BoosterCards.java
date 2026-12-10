package com.lumina.ae2_gvt.items.armor;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.blockentity.networking.WirelessAccessPointBlockEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * What AE Infinity Booster's cards in a wireless access point allow: the infinity card any distance, the dimension card any
 * distance in any dimension. The mod's items are looked up by id, so it is not needed to compile.
 */
record BoosterCards(boolean infinity, boolean dimension) {
    private static final ResourceLocation INFINITY = ResourceLocation.fromNamespaceAndPath("aeinfinitybooster", "infinity_card");
    private static final ResourceLocation DIMENSION = ResourceLocation.fromNamespaceAndPath("aeinfinitybooster", "dimension_card");
    private static final BoosterCards NONE = new BoosterCards(false, false);

    static BoosterCards in(IWirelessAccessPoint point) {
        if (!(point instanceof WirelessAccessPointBlockEntity access))
            return NONE;
        boolean infinity = false, dimension = false;
        var inventory = access.getInternalInventory();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack.isEmpty())
                continue;
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            infinity |= id.equals(INFINITY);
            dimension |= id.equals(DIMENSION);
        }
        return infinity || dimension ? new BoosterCards(infinity, dimension) : NONE;
    }
}
