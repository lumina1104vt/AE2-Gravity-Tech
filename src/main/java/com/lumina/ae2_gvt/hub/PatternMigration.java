package com.lumina.ae2_gvt.hub;

import java.util.ArrayList;
import java.util.List;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AESmithingTablePattern;
import appeng.crafting.pattern.AEStonecuttingPattern;
import appeng.helpers.patternprovider.PatternContainer;
import com.lumina.ae2_gvt.blockentities.cpu.TwinStarHostBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Moves the molecular assembler patterns (crafting table, stonecutter, smithing table) of a network's pattern providers into a
 * hub. Processing patterns stay: they belong to the machine their provider faces. A provider hidden from the pattern access
 * terminal is left alone, which is how a player keeps one out of this.
 */
public final class PatternMigration {
    private PatternMigration() {
    }

    /** @return how many patterns moved; a full hub leaves the rest where they are */
    public static int moveCraftingPatterns(TwinStarHubBlockEntity hub) {
        IGrid grid = hub.getGrid();
        if (grid == null || hub.getLevel() == null)
            return 0;
        // listed first: taking a pattern out changes the provider while we would still be walking the grid
        List<InternalInventory> sources = new ArrayList<>();
        for (Class<?> machineClass : grid.getMachineClasses())
            if (PatternContainer.class.isAssignableFrom(machineClass))
                for (Object machine : grid.getActiveMachines(machineClass))
                    if (machine instanceof PatternContainer container && !(machine instanceof TwinStarHostBlockEntity)
                            && container.isVisibleInTerminal())
                        sources.add(container.getTerminalPatternInventory());
        int moved = 0;
        for (InternalInventory source : sources)
            for (int slot = 0; slot < source.size(); slot++) {
                ItemStack stack = source.getStackInSlot(slot);
                if (stack.isEmpty() || !isAssemblerPattern(PatternDetailsHelper.decodePattern(stack, hub.getLevel())))
                    continue;
                if (!hub.getInsertOnlyHandler().insertItem(0, stack.copyWithCount(1), false).isEmpty())
                    return moved;
                source.extractItem(slot, 1, false);
                moved++;
            }
        return moved;
    }

    /**
     * Takes a freshly encoded pattern into a running hub of the grid.
     *
     * @return null if it stays where it is without a word (not an assembler pattern, no running hub with room); otherwise what
     *         to tell the player, with {@code true} when the hub took it
     */
    public static @Nullable Boolean upload(IGrid grid, Level level, ItemStack stack) {
        IPatternDetails details = PatternDetailsHelper.decodePattern(stack, level);
        if (!isAssemblerPattern(details))
            return null;
        List<TwinStarHostBlockEntity> hubs = new ArrayList<>();
        for (Class<?> machineClass : grid.getMachineClasses())
            if (TwinStarHostBlockEntity.class.isAssignableFrom(machineClass))
                for (Object machine : grid.getActiveMachines(machineClass))
                    if (machine instanceof TwinStarHostBlockEntity hub && hub.isHostActive())
                        hubs.add(hub);
        for (TwinStarHostBlockEntity hub : hubs)
            for (IPatternDetails stored : hub.getAvailablePatterns())
                if (stored.getDefinition().equals(details.getDefinition()))
                    return false;
        for (TwinStarHostBlockEntity hub : hubs)
            if (hub.getInsertOnlyHandler().insertItem(0, stack.copyWithCount(1), false).isEmpty())
                return true;
        return null;
    }

    private static boolean isAssemblerPattern(IPatternDetails details) {
        return details instanceof AECraftingPattern || details instanceof AEStonecuttingPattern
                || details instanceof AESmithingTablePattern;
    }
}
