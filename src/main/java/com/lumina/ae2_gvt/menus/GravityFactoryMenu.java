package com.lumina.ae2_gvt.menus;

import java.util.IdentityHashMap;
import java.util.Map;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.util.ConfigInventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import appeng.menu.AEBaseMenu;
import appeng.menu.guisync.GuiSync;
import appeng.menu.slot.AppEngSlot;
import appeng.menu.slot.OutputSlot;
import com.lumina.ae2_gvt.blockentities.GravityFactoryBlockEntity;
import com.lumina.ae2_gvt.blocks.GravityFactory;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;

public class GravityFactoryMenu extends AEBaseMenu {
    /** AE2's toolbox: the cards of a carried Network Tool, put into the machine from here. */
    private final appeng.menu.ToolboxMenu toolbox;
    private static final String SET_EJECT = "setEject";
    private static final String RETURN_INPUTS = "returnInputs";
    private final GravityFactoryBlockEntity factory;
    /** the factory's input and output slots, and what each shows */
    private final Map<Slot, Held> held = new IdentityHashMap<>();

    private record Held(ConfigInventory inventory, int index) {
    }

    /** 0 … 1000 */
    @GuiSync(10)
    public int progress;
    @GuiSync(11)
    public long energy;
    @GuiSync(12)
    public long energyCapacity;
    @GuiSync(13)
    public long parallel = 1;
    @GuiSync(14)
    public boolean ejecting;

    public GravityFactoryMenu(MenuType<?> menuType, int id, Inventory playerInventory, GravityFactoryBlockEntity factory) {
        super(menuType, id, playerInventory, factory);
        this.factory = factory;
        registerClientAction(SET_EJECT, Boolean.class, this::setEjecting);
        registerClientAction(RETURN_INPUTS, this::returnInputs);
        var inputs = factory.getInputs().createMenuWrapper();
        for (int i = 0; i < inputs.size(); i++) {
            Slot slot = this.addSlot(new AppEngSlot(inputs, i), GravityFactory.INPUT_ROWS[i / GravityFactory.ROW_SLOTS]);
            held.put(slot, new Held(factory.getInputs(), i));
        }
        var outputs = factory.getOutputs().createMenuWrapper();
        for (int i = 0; i < outputs.size(); i++) {
            Slot slot = this.addSlot(new OutputSlot(outputs, i, null), GravityFactory.OUTPUT_ROWS[i / GravityFactory.ROW_SLOTS]);
            held.put(slot, new Held(factory.getOutputs(), i));
        }
        this.addSlot(new AppEngSlot(factory.getCatalyst(), 0), GravityFactory.CATALYST);
        setupUpgrades(factory.getUpgrades());
        toolbox = new appeng.menu.ToolboxMenu(this);
        this.createPlayerInventorySlots(playerInventory);
    }

    /**
     * A slot holding more than a stack shows AE2's amount icon, which can't be picked up: with an empty
     * cursor a left click takes one stack of it, a right click half a stack, a shift click moves one stack
     * into the player's inventory.
     */
    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        Slot slot = slotId >= 0 && slotId < slots.size() ? slots.get(slotId) : null;
        Held there = slot == null ? null : held.get(slot);
        boolean pickUp = type == ClickType.PICKUP && (button == 0 || button == 1) && getCarried().isEmpty();
        if (there != null && (pickUp || type == ClickType.QUICK_MOVE)) {
            GenericStack shown = GenericStack.unwrapItemStack(slot.getItem());
            if (shown != null && shown.what() instanceof AEItemKey) {
                if (isServerSide())    // the client waits to be told
                    takeStack(there, pickUp && button == 1, type == ClickType.QUICK_MOVE, player);
                return;
            }
        }
        super.clicked(slotId, button, type, player);
    }

    private void takeStack(Held from, boolean half, boolean toInventory, Player player) {
        if (!(from.inventory().getKey(from.index()) instanceof AEItemKey key))
            return;
        int n = (int) Math.min(key.toStack().getMaxStackSize(), from.inventory().getAmount(from.index()));
        if (half)
            n = (n + 1) / 2;
        n = (int) from.inventory().extract(from.index(), key, n, Actionable.MODULATE);
        if (n <= 0)
            return;
        ItemStack stack = key.toStack(n);
        if (!toInventory) {
            setCarried(stack);
            return;
        }
        // the player's slots are the last ones added
        int first = slots.size();
        while (first > 0 && slots.get(first - 1).container == player.getInventory())
            first--;
        moveItemStackTo(stack, first, slots.size(), false);
        if (!stack.isEmpty())    // no room: back where it was
            from.inventory().insert(from.index(), key, stack.getCount(), Actionable.MODULATE);
    }

    /** The eject button: pushes the outputs into the blocks around the factory. */
    public void setEjecting(boolean on) {
        if (isClientSide()) {
            ejecting = on;
            sendClientAction(SET_EJECT, on);
        } else {
            factory.setEjecting(on);
        }
    }

    /** The return button: the input slots' contents go back into the network. */
    public void returnInputs() {
        if (isClientSide())
            sendClientAction(RETURN_INPUTS);
        else
            factory.returnInputs();
    }

    public appeng.menu.ToolboxMenu getToolbox() {
        return toolbox;
    }

    @Override
    public void broadcastChanges() {
        if (isServerSide()) {
            toolbox.tick();
            progress = factory.progressPermille();
            energy = factory.energyStored();
            energyCapacity = factory.energyCapacity();
            parallel = factory.parallel();
            ejecting = factory.isEjecting();
        }
        super.broadcastChanges();
    }
}
