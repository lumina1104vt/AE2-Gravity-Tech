package com.lumina.ae2_gvt.compat.wtlib;

import com.lumina.ae2_gvt.terminal.TwinStarTerminal;
import de.mari_023.ae2wtlib.terminal.IUniversalWirelessTerminalItem;
import de.mari_023.ae2wtlib.wut.WUTHandler;
import net.minecraft.world.item.Item;

/**
 * The wireless twin-star pattern terminal when AE2 Wireless Terminals is loaded: the same item, made as one of its own terminals, so
 * it takes its cards (the quantum bridge card among them) and goes into the universal terminal. Without that mod the plain item is
 * registered under the same id (see {@link TwinStarTerminal}); nothing else in the mod refers to this class.
 */
public final class QuantumTerminal {
    private QuantumTerminal() {
    }

    public static Item createItem() {
        return new QuantumTerminalItem();
    }

    /** Tells ae2wtlib about the terminal. Called from the last-priority ITEMS register event: our item and menu type exist, AE2 still takes hotkeys. */
    public static void register() {
        var item = (IUniversalWirelessTerminalItem) TwinStarTerminal.WIRELESS_ITEM.get();
        WUTHandler.addTerminal("twin_star_pattern",
                (player, locator, stack, returning) -> item.tryOpen(player, locator, stack, returning),
                QuantumTerminalMenuHost::new, TwinStarTerminal.WIRELESS_MENU.get(), item,
                "item.ae2_gvt.wireless_twin_star_pattern_terminal");
    }
}
