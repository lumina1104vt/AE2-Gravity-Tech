package com.lumina.ae2_gvt.compat.wtlib;

import appeng.menu.implementations.MenuTypeBuilder;
import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.terminal.TwinStarPatternTermMenu;
import com.lumina.ae2_gvt.terminal.TwinStarTerminal;
import de.mari_023.ae2wtlib.api.gui.Icon;
import de.mari_023.ae2wtlib.api.registration.AddTerminalEvent;
import de.mari_023.ae2wtlib.api.terminal.ItemWT;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;

/**
 * The wireless twin-star pattern terminal when AE2 Wireless Terminals is loaded: the same item, made as one of its own terminals, so
 * it takes its cards (the quantum bridge card among them) and goes into the universal terminal. Without that mod the plain item is
 * registered under the same id (see {@link TwinStarTerminal}); nothing else in the mod refers to this class.
 */
public final class QuantumTerminal {
    private static final String ID = "wireless_" + TwinStarTerminal.ID;

    /** Made up front: ae2wtlib asks for the menu type during registration, before it is bound. */
    private static final MenuType<TwinStarPatternTermMenu> MENU_TYPE = MenuTypeBuilder.<TwinStarPatternTermMenu, QuantumTerminalMenuHost>create(
            TwinStarPatternTermMenu::new, QuantumTerminalMenuHost.class)
            .buildUnregistered(ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, ID));

    private QuantumTerminal() {
    }

    public static MenuType<TwinStarPatternTermMenu> menuType() {
        return MENU_TYPE;
    }

    public static ItemWT createItem() {
        return new QuantumTerminalItem();
    }

    /** Tells ae2wtlib about the terminal (it collects them while the registries are filled). */
    public static void register() {
        AddTerminalEvent.register(event -> event.builder("twin_star_pattern", QuantumTerminalMenuHost::new, MENU_TYPE,
                (ItemWT) TwinStarTerminal.WIRELESS_ITEM.get(), Icon.PATTERN_ENCODING)
                .translationKey("item.ae2_gvt." + ID).upgradeCount(4).addTerminal());
    }
}
