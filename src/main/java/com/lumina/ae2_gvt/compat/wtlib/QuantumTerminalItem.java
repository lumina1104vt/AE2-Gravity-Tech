package com.lumina.ae2_gvt.compat.wtlib;

import appeng.core.localization.PlayerMessages;
import appeng.menu.locator.MenuLocator;
import com.lumina.ae2_gvt.terminal.TwinStarTerminal;
import de.mari_023.ae2wtlib.terminal.ItemWT;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

/**
 * The twin-star pattern terminal as one of AE2 Wireless Terminals' own: its upgrade slots (the quantum bridge card among them),
 * its universal terminal. It exists only when that mod is there. Like the plain wireless one it opens only when it is connected.
 */
public class QuantumTerminalItem extends ItemWT {
    @Override
    public MenuType<?> getMenuType() {
        return TwinStarTerminal.WIRELESS_MENU.get();
    }

    @Override
    public MenuType<?> getMenuType(ItemStack stack) {
        return TwinStarTerminal.WIRELESS_MENU.get();
    }

    @Override
    public boolean open(Player player, ItemStack stack, MenuLocator locator, boolean returningFromSubmenu) {
        if (!player.level().isClientSide() && !stack.isEmpty()) {
            if (!player.isCreative() && getAECurrentPower(stack) <= 0) {
                player.displayClientMessage(Component.translatable("ae2_gvt.wireless_terminal.no_power"), true);
                return false;
            }
            if (getMenuHost(player, locator, stack) instanceof QuantumTerminalMenuHost host) {
                if (host.getActionableNode() == null) {
                    player.displayClientMessage(PlayerMessages.DeviceNotLinked.text(), true);
                    return false;
                }
                if (!host.rangeCheck()) {
                    player.displayClientMessage(PlayerMessages.OutOfRange.text(), true);
                    return false;
                }
            }
        }
        return super.open(player, stack, locator, returningFromSubmenu);
    }
}
