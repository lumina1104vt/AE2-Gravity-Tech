package com.lumina.ae2_gvt.blockentities;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.PowerUnits;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.UpgradeInventories;
import appeng.core.definitions.AEItems;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackInv;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import appeng.util.ConfigInventory;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.InternalInventoryHost;
import appeng.util.inv.filter.IAEItemFilter;
import appeng.blockentity.grid.AENetworkBlockEntity;
import com.lumina.ae2_gvt.graviton.GravitonKey;
import com.lumina.ae2_gvt.blocks.Blocks;
import com.lumina.ae2_gvt.items.Items;
import com.lumina.ae2_gvt.recipes.BorrowedRecipes;
import com.lumina.ae2_gvt.recipes.GravityProcessingRecipe;
import com.lumina.ae2_gvt.recipes.PatternMatch;
import com.lumina.ae2_gvt.recipes.Recipes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import com.lumina.twinstar.algorithm.ae2.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;

/**
 * 引力加工工廠: runs {@code ae2_gvt:gravity_processing} recipes on its 12 input slots into its 12
 * output slots, on FE. A slot is an AE2 generic one and holds {@link #SLOT_UNITS} units of anything: that many
 * items, that many buckets of a fluid. A recipe is found when the inputs change; it runs while its results fit and
 * there is energy for the next tick (energy / time each tick), and stops (keeping its progress) when
 * there isn't. A recipe's gravitons / anti-gravitons are taken from the ME network (cabled from any
 * side) when it finishes; it waits on its last tick until the network has them. Pipes and hoppers put items into the inputs and take them from the outputs, from any
 * side; FE comes in from any side.
 * <p>
 * Parallel: each chaos matter in the catalyst slot doubles the copies of the recipe that run at once, as far as
 * the inputs, the outputs and the gravitons go; none is used up. A run of N costs N times the materials,
 * energy and gravitons and takes the same time. The energy buffer grows with it.
 * <p>
 * Pattern providers: one against the factory hands it the whole pattern ({@link ICraftingMachine}), so the
 * recipe is the one that makes what the pattern says, not a guess from the slots. The orders wait in a queue
 * (the same recipe again, or a multiplied pattern of it, adds to its order); the first one that can run runs,
 * for no more than what was ordered. Only without orders is a recipe guessed from the slots.
 * <p>
 * Upgrades: up to 4 AE2 acceleration cards, each one more run step a tick (5× with all four); a
 * recipe still takes the same energy in all.
 */
public class GravityFactoryBlockEntity extends AENetworkBlockEntity implements InternalInventoryHost, IUpgradeableObject,
        ICraftingMachine {
    public static final int MAX_SPEED_CARDS = 4;
    public static final long ENERGY_CAPACITY = 10_000_000, ENERGY_INPUT = 1_000_000;   // FE, FE/t, without chaos matter
    public static final int MAX_CHAOS_MATTER = 16;
    /** What a slot holds: items, or buckets and the like. */
    public static final long SLOT_UNITS = 262_144;

    private final ConfigInventory inputs = slots(12, this::onSlotsChanged);
    private final ConfigInventory outputs = slots(12, this::onSlotsChanged);
    private final AppEngInternalInventory catalyst = new AppEngInternalInventory(this, 1, MAX_CHAOS_MATTER, new IAEItemFilter() {
        @Override
        public boolean allowInsert(InternalInventory inv, int slot, ItemStack stack) {
            return stack.is(Items.CHAOS_MATTER.get());
        }
    });
    private final Buffer energy = new Buffer();
    private final IItemHandler pipes = new PipeHandler(new GenericStackItemStorage(inputs), new GenericStackItemStorage(outputs));
    private final IFluidHandler fluidPipes = new FluidPipes(new GenericStackFluidStorage(inputs),
            new GenericStackFluidStorage(outputs));
    private final IUpgradeInventory upgrades = UpgradeInventories.forMachine(Blocks.GRAVITY_FACTORY.get(), MAX_SPEED_CARDS, this::setChanged);

    /** ticks run of the current recipe */
    private int progress;
    /** copies of the recipe in this run */
    private long runs = 1;
    private @Nullable RecipeHolder<GravityProcessingRecipe> recipe;
    /** what pattern providers ordered and is still to do, first come first */
    private final List<Order> orders = new ArrayList<>();
    /** look for a recipe again (the inputs or outputs changed) */
    private boolean recheck = true;
    /** Pushes the outputs into the blocks around it (items and fluids). */
    private boolean ejecting;
    private static final int EJECT_EVERY_TICKS = 10;
    /** Items one block takes from one slot in one pass; fluids go as far as the tank takes them. */
    private static final int EJECT_ITEMS = 4096;

    public GravityFactoryBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntities.GRAVITY_FACTORY.get(), pos, state);
        getMainNode().setVisualRepresentation(Blocks.GRAVITY_FACTORY.get());
        for (AEKeyType type : AEKeyTypes.getAll()) {
            inputs.setCapacity(type, type.getAmountPerUnit() * SLOT_UNITS);
            outputs.setCapacity(type, type.getAmountPerUnit() * SLOT_UNITS);
        }
    }

    /** Slots that hold more than a stack (1.20.1's {@code ConfigInventory.storage} stops at one). */
    private static ConfigInventory slots(int size, Runnable listener) {
        return new ConfigInventory(null, GenericStackInv.Mode.STORAGE, size, listener, true) {
        };
    }

    public ConfigInventory getInputs() {
        return inputs;
    }

    public ConfigInventory getOutputs() {
        return outputs;
    }

    private void onSlotsChanged() {
        recheck = true;
        saveChanges();
    }

    public InternalInventory getCatalyst() {
        return catalyst;
    }

    public IEnergyStorage getEnergy() {
        return energy;
    }

    public long energyStored() {
        return energy.stored;
    }

    public long energyCapacity() {
        return energy.capacity();
    }

    public IItemHandler getPipeHandler() {
        return pipes;
    }

    public IFluidHandler getFluidHandler() {
        return fluidPipes;
    }

    @Override
    public IUpgradeInventory getUpgrades() {
        return upgrades;
    }

    /** Progress of the current recipe, 0 … 1000. */
    public int progressPermille() {
        return recipe == null || recipe.value().time() <= 0 ? 0 : Math.min(1000, progress * 1000 / recipe.value().time());
    }

    // ── pattern providers ──

    @Override
    public PatternContainerGroup getCraftingMachineInfo() {
        return new PatternContainerGroup(AEItemKey.of(Blocks.GRAVITY_FACTORY.get()),
                Blocks.GRAVITY_FACTORY.get().getName(), List.<Component>of());
    }

    /** Always: a provider told no here would put the items in as a pipe does. A busy factory refuses the push. */
    @Override
    public boolean acceptsPlans() {
        return true;
    }

    @Override
    public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputHolder, Direction ejectionDirection) {
        if (level == null || level.isClientSide())
            return false;
        dropEmptyOrders(level);
        Map<AEKey, Long> pushed = PatternMatch.sum(inputHolder);
        RecipeHolder<GravityProcessingRecipe> match = null;
        long ordered = 0;
        for (var holder : PatternMatch.candidates(level, List.of(pattern.getOutputs()))) {
            ordered = PatternMatch.runs(holder.value(), List.of(pattern.getOutputs()), pushed, inputs);
            if (ordered > 0) {
                match = holder;
                break;
            }
        }
        if (match == null)
            return false;
        if (!fits(pushed))
            return false;
        Order order = order(match.id());
        if (order == null)
            orders.add(order = new Order(match.id()));
        order.runs += ordered;
        for (var entry : pushed.entrySet())
            inputs.insert(entry.getKey(), entry.getValue(), Actionable.MODULATE, IActionSource.ofMachine(this));
        recheck = true;
        saveChanges();
        return true;
    }

    /** All of it fits into the input slots together. */
    private boolean fits(Map<AEKey, Long> pushed) {
        int empty = 0;      // the next empty slot not yet given away
        for (var entry : pushed.entrySet()) {
            AEKey key = entry.getKey();
            long left = entry.getValue(), room = inputs.getMaxAmount(key);
            for (int i = 0; i < inputs.size() && left > 0; i++)
                if (key.equals(inputs.getKey(i)))
                    left -= Math.max(0, room - inputs.getAmount(i));
            for (; left > 0 && empty < inputs.size(); empty++)
                if (inputs.getKey(empty) == null)
                    left -= room;
            if (left > 0)
                return false;
        }
        return true;
    }

    private @Nullable Order order(ResourceLocation id) {
        for (Order order : orders)
            if (order.recipe.equals(id))
                return order;
        return null;
    }

    /** The order of the recipe being run, if it is an ordered one. */
    private @Nullable Order runningOrder() {
        return recipe == null ? null : order(recipe.id());
    }

    /**
     * Ends the orders that can't go on: the recipe is gone, or its materials were taken out (a missing
     * catalyst only makes it wait).
     */
    private void dropEmptyOrders(Level level) {
        for (Iterator<Order> all = orders.iterator(); all.hasNext(); ) {
            var holder = all.next().holder(level);
            if (holder != null) {
                GravityProcessingRecipe r = holder.value();
                var materials = new GravityProcessingRecipe(r.id(), r.ingredients(), r.results(), r.time(), r.energy(),
                        r.gravitons(), r.antigravitons(), r.fluidIngredients(), r.fluidResults(), List.of());
                if (materials.take(input(), 1) != null)
                    continue;
            }
            all.remove();
            setChanged();
        }
    }

    /**
     * The ordered recipe to run: the one half done, else the first in the queue that can run now, else the
     * first (it waits).
     */
    private @Nullable RecipeHolder<GravityProcessingRecipe> nextOrdered(Level level) {
        if (progress > 0 && runningOrder() != null)
            return recipe;
        for (Order order : orders) {
            var holder = order.holder(level);
            if (holder != null && canRun(holder.value(), 1))
                return holder;
        }
        return orders.get(0).holder(level);
    }

    // ── processing ──

    public static void serverTick(Level level, BlockPos pos, BlockState state, GravityFactoryBlockEntity factory) {
        factory.tick(level);
    }

    private void tick(Level level) {
        if (ejecting && level.getGameTime() % EJECT_EVERY_TICKS == 0)
            eject(level);
        if (recheck) {
            recheck = false;
            RecipeHolder<GravityProcessingRecipe> found = find(level);
            if (found != recipe) {
                recipe = found;
                progress = 0;
            }
        }
        if (recipe == null)
            return;
        drawPower();
        // one step per tick, one more for each acceleration card (5 with four)
        int steps = 1 + upgrades.getInstalledUpgrades(AEItems.SPEED_CARD);
        for (int i = 0; i < steps && recipe != null; i++)
            if (!step(level, recipe.value()))
                break;
    }

    /** The return button: whatever the input slots hold goes back into the network, as far as it takes it. */
    public void returnInputs() {
        if (!getMainNode().isActive() || getMainNode().getGrid() == null)
            return;
        var storage = getMainNode().getGrid().getStorageService().getInventory();
        for (int i = 0; i < inputs.size(); i++) {
            AEKey key = inputs.getKey(i);
            if (key == null)
                continue;
            long back = storage.insert(key, inputs.getAmount(i), Actionable.MODULATE, IActionSource.ofMachine(this));
            if (back > 0)
                inputs.extract(i, key, back, Actionable.MODULATE);
        }
    }

    public boolean isEjecting() {
        return ejecting;
    }

    public void setEjecting(boolean on) {
        if (ejecting != on) {
            ejecting = on;
            setChanged();
        }
    }

    /** Pushes what the outputs hold into the items and tanks of the blocks next to it. */
    private void eject(Level level) {
        for (Direction side : Direction.values()) {
            BlockPos at = worldPosition.relative(side);
            var neighbour = level.getBlockEntity(at);
            if (neighbour == null)
                continue;
            IItemHandler items = neighbour.getCapability(ForgeCapabilities.ITEM_HANDLER, side.getOpposite()).orElse(null);
            IFluidHandler fluids = neighbour.getCapability(ForgeCapabilities.FLUID_HANDLER, side.getOpposite()).orElse(null);
            if (items == null && fluids == null)
                continue;
            for (int slot = 0; slot < outputs.size(); slot++) {
                AEKey key = outputs.getKey(slot);
                if (key instanceof AEItemKey item && items != null)
                    ejectItems(items, slot, item);
                else if (key instanceof AEFluidKey fluid && fluids != null)
                    ejectFluid(fluids, slot, fluid);
            }
        }
    }

    private void ejectItems(IItemHandler to, int slot, AEItemKey key) {
        int max = key.toStack().getMaxStackSize();
        long left = outputs.getAmount(slot);
        for (int sent = 0; sent < EJECT_ITEMS && left > 0; ) {
            int n = (int) Math.min(max, left);
            ItemStack rest = ItemHandlerHelper.insertItemStacked(to, key.toStack(n), false);
            int moved = n - rest.getCount();
            if (moved <= 0)
                return;
            outputs.extract(slot, key, moved, Actionable.MODULATE);
            left -= moved;
            sent += moved;
        }
    }

    private void ejectFluid(IFluidHandler to, int slot, AEFluidKey key) {
        int filled = to.fill(key.toStack((int) Math.min(Integer.MAX_VALUE, outputs.getAmount(slot))), IFluidHandler.FluidAction.EXECUTE);
        if (filled > 0)
            outputs.extract(slot, key, filled, Actionable.MODULATE);
    }

    /** The most copies of a recipe the chaos matter allows at once. */
    public long parallel() {
        return 1L << Math.min(MAX_CHAOS_MATTER, catalyst.getStackInSlot(0).getCount());
    }

    /** Tops the buffer up from the ME network it is cabled to, as much as the buffer takes in a tick. */
    private void drawPower() {
        long room = Math.min(ENERGY_INPUT * parallel(), energy.capacity() - energy.stored);
        if (room <= 0 || !getMainNode().isActive() || getMainNode().getGrid() == null)
            return;
        double got = getMainNode().getGrid().getEnergyService().extractAEPower(PowerUnits.FE.convertTo(PowerUnits.AE, room),
                Actionable.MODULATE, PowerMultiplier.CONFIG);
        energy.add((long) PowerUnits.AE.convertTo(PowerUnits.FE, got));
    }

    /** One step of the recipe (its share of the energy); finishes it on the last. False when it can't go on now. */
    private boolean step(Level level, GravityProcessingRecipe r) {
        int time = Math.max(1, r.time());
        if (progress == 0) {
            runs = runsNow(r);
            if (runs == 0) {
                runs = 1;
                // another order may be able to run meanwhile
                if (orders.size() > 1)
                    recheck = true;
                return false;
            }
        }
        // energy for this step: the recipe's share, the rest on the last step
        boolean last = progress == time - 1;
        long total = r.energy() * runs;
        long perStep = total / time + (last ? total % time : 0);
        // gravitons are taken on finishing, but a run only starts when they are there
        if (energy.stored < perStep || last && (!resultsFit(r, runs) || !gravitons(r, runs, Actionable.SIMULATE)))
            return false;
        energy.use(perStep);
        progress++;
        setChanged();
        if (progress < time)
            return true;
        long[] taken = r.take(input(), runs);
        progress = 0;
        Order order = runningOrder();
        if (taken == null) {
            recheck = true;
            return false;
        }
        for (int i = 0; i < taken.length; i++)
            if (taken[i] > 0)
                inputs.extract(i, inputs.getKey(i), taken[i], Actionable.MODULATE);
        gravitons(r, runs, Actionable.MODULATE);
        for (GenericStack out : r.outputs())
            add(outputs, out, runs);
        if (order != null) {
            order.runs -= runs;
            if (order.runs <= 0) {
                orders.remove(order);
                recipe = null;
                recheck = true;
                return false;
            }
        }
        // the same recipe again while the inputs still hold it (the rest of this tick's steps go on)
        if (!r.matches(input(), level))
            recipe = null;
        recheck = true;
        return recipe != null;
    }

    private @Nullable Order order(GravityProcessingRecipe r) {
        for (Order order : orders)
            if (order.holder != null && order.holder.value() == r)
                return order;
        return null;
    }

    /** The copies of the recipe that can run now: as many as the chaos matter allows and all else can bear. */
    private long runsNow(GravityProcessingRecipe r) {
        if (!canRun(r, 1))
            return 0;
        // an order is not run past what was ordered
        Order order = order(r);
        long most = order == null ? parallel() : Math.min(parallel(), order.runs);
        long can = 1, cannot = most + 1;
        while (cannot - can > 1) {
            long n = can + (cannot - can) / 2;
            if (canRun(r, n))
                can = n;
            else
                cannot = n;
        }
        return can;
    }

    private boolean canRun(GravityProcessingRecipe r, long n) {
        return r.take(input(), n) != null && resultsFit(r, n) && gravitons(r, n, Actionable.SIMULATE);
    }

    /** Takes (or, simulated, checks for) the gravitons of that many runs from the network; true if all are there. */
    private boolean gravitons(GravityProcessingRecipe r, long runs, Actionable mode) {
        if (r.gravitons() <= 0 && r.antigravitons() <= 0)
            return true;
        var grid = getMainNode().getGrid();
        if (grid == null || !getMainNode().isActive())
            return false;
        var storage = grid.getStorageService().getInventory();
        var source = IActionSource.ofMachine(this);
        long gravitons = r.gravitons() * runs, antigravitons = r.antigravitons() * runs;
        if (mode == Actionable.SIMULATE)
            return storage.extract(GravitonKey.GRAVITON, gravitons, mode, source) >= gravitons
                    && storage.extract(GravitonKey.ANTIGRAVITON, antigravitons, mode, source) >= antigravitons;
        storage.extract(GravitonKey.GRAVITON, gravitons, mode, source);
        storage.extract(GravitonKey.ANTIGRAVITON, antigravitons, mode, source);
        return true;
    }

    private @Nullable RecipeHolder<GravityProcessingRecipe> find(Level level) {
        GravityProcessingRecipe.Input input = input();
        dropEmptyOrders(level);
        if (!orders.isEmpty())
            return nextOrdered(level);
        if (inputs.isEmpty())
            return null;
        if (recipe != null && recipe.value().matches(input, level))
            return recipe;
        for (RecipeHolder<GravityProcessingRecipe> holder : BorrowedRecipes.own(level))
            if (holder.value().matches(input, level))
                return holder;
        for (RecipeHolder<GravityProcessingRecipe> holder : BorrowedRecipes.of(level))
            if (holder.value().matches(input, level))
                return holder;
        return null;
    }

    private GravityProcessingRecipe.Input input() {
        return new GravityProcessingRecipe.Input(inputs);
    }

    /** The results of that many runs fit into the outputs together. */
    private boolean resultsFit(GravityProcessingRecipe r, long runs) {
        ConfigInventory test = slots(outputs.size(), () -> {});
        for (AEKeyType type : AEKeyTypes.getAll())
            test.setCapacity(type, outputs.getCapacity(type));
        for (int i = 0; i < outputs.size(); i++)
            test.setStack(i, outputs.getStack(i));
        for (GenericStack out : r.outputs())
            if (!add(test, out, runs))
                return false;
        return true;
    }

    /** That many runs' worth of a result into the slots; false if not all went in. */
    private boolean add(ConfigInventory slots, GenericStack result, long runs) {
        long amount = result.amount() * runs;
        return slots.insert(result.what(), amount, Actionable.MODULATE, IActionSource.ofMachine(this)) == amount;
    }

    @Override
    public void saveChanges() {
        setChanged();
    }

    @Override
    public void onChangeInventory(InternalInventory inv, int slot) {
        recheck = true;
    }

    @Override
    public boolean isClientSide() {
        return level != null && level.isClientSide();
    }

    @Override
    public void saveAdditional(CompoundTag output) {
        super.saveAdditional(output);
        inputs.writeToChildTag(output, "input_stacks");
        outputs.writeToChildTag(output, "output_stacks");
        catalyst.writeToNBT(output, "catalyst");
        upgrades.writeToNBT(output, "upgrades");
        output.putLong("energy", energy.stored);
        output.putBoolean("eject", ejecting);
        output.putInt("progress", progress);
        output.putLong("runs", runs);
        ListTag queue = new ListTag();
        for (Order order : orders) {
            CompoundTag tag = new CompoundTag();
            tag.putString("recipe", order.recipe.toString());
            tag.putLong("runs", order.runs);
            queue.add(tag);
        }
        output.put("orders", queue);
    }

    @Override
    public void loadTag(CompoundTag input) {
        super.loadTag(input);
        inputs.readFromChildTag(input, "input_stacks");
        outputs.readFromChildTag(input, "output_stacks");
        // factories saved with plain item slots
        loadOldSlots(input, "inputs", inputs);
        loadOldSlots(input, "outputs", outputs);
        catalyst.readFromNBT(input, "catalyst");
        upgrades.readFromNBT(input, "upgrades");
        energy.stored = input.getLong("energy");
        ejecting = input.getBoolean("eject");
        progress = input.getInt("progress");
        runs = Math.max(1, input.getLong("runs"));
        orders.clear();
        for (Tag entry : input.getList("orders", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) entry;
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("recipe"));
            if (id != null && tag.getLong("runs") > 0) {
                Order order = new Order(id);
                order.runs = tag.getLong("runs");
                orders.add(order);
            }
        }
        recheck = true;
    }

    private void loadOldSlots(CompoundTag input, String name, ConfigInventory slots) {
        if (!input.contains(name))
            return;
        AppEngInternalInventory old = new AppEngInternalInventory(slots.size());
        old.readFromNBT(input, name);
        for (int i = 0; i < old.size(); i++) {
            ItemStack stack = old.getStackInSlot(i);
            if (!stack.isEmpty())
                slots.insert(AEItemKey.of(stack), stack.getCount(), Actionable.MODULATE, IActionSource.ofMachine(this));
        }
    }

    public void dropContents(Level level, BlockPos pos) {
        for (ConfigInventory slots : new ConfigInventory[] {inputs, outputs}) {
            List<ItemStack> drops = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++)
                if (slots.getKey(i) instanceof AEItemKey item)
                    item.addDrops(slots.getAmount(i), drops, level, pos);
            drops.forEach(stack -> Block.popResource(level, pos, stack));
            slots.clear();
        }
        for (InternalInventory inv : new InternalInventory[] {catalyst, upgrades}) {
            for (ItemStack stack : inv) {
                if (!stack.isEmpty()) {
                    Block.popResource(level, pos, stack);
                }
            }
            inv.clear();
        }
    }

    /** A recipe a pattern provider ordered, and the runs of it still to do. */
    private static final class Order {
        final ResourceLocation recipe;
        long runs;
        /** the recipe of that id, in the recipes it was looked up in */
        private @Nullable RecipeHolder<GravityProcessingRecipe> holder;
        private @Nullable RecipeManager from;

        Order(ResourceLocation recipe) {
            this.recipe = recipe;
        }

        @Nullable
        RecipeHolder<GravityProcessingRecipe> holder(Level level) {
            if (from != level.getRecipeManager()) {
                from = level.getRecipeManager();
                holder = null;
                for (var list : List.of(BorrowedRecipes.own(level), BorrowedRecipes.of(level)))
                    for (var found : list)
                        if (holder == null && found.id().equals(recipe))
                            holder = found;
            }
            return holder;
        }
    }

    /** FE in from cables, none out (the factory spends it itself). */
    private final class Buffer implements IEnergyStorage {
        long stored;

        long capacity() {
            return ENERGY_CAPACITY * parallel();
        }

        void add(long amount) {
            stored += amount;
            setChanged();
        }

        void use(long amount) {
            stored -= Math.min(amount, stored);
        }

        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            int got = (int) Math.min(toReceive, Math.min(ENERGY_INPUT * parallel(), Math.max(0, capacity() - stored)));
            if (got > 0 && !simulate)
                add(got);
            return got;
        }

        @Override
        public int extractEnergy(int amount, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            return (int) Math.min(stored, Integer.MAX_VALUE);
        }

        @Override
        public int getMaxEnergyStored() {
            return (int) Math.min(capacity(), Integer.MAX_VALUE);
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    }

    /** What fluid pipes see: filling goes into the inputs, draining comes from the outputs. */
    private record FluidPipes(IFluidHandler in, IFluidHandler out) implements IFluidHandler {
        @Override
        public int getTanks() {
            return in.getTanks() + out.getTanks();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tank < in.getTanks() ? in.getFluidInTank(tank) : out.getFluidInTank(tank - in.getTanks());
        }

        @Override
        public int getTankCapacity(int tank) {
            return tank < in.getTanks() ? in.getTankCapacity(tank) : out.getTankCapacity(tank - in.getTanks());
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return tank < in.getTanks() && in.isFluidValid(tank, stack);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return in.fill(resource, action);
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return out.drain(resource, action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            return out.drain(maxDrain, action);
        }
    }

    /** What pipes see: the 12 inputs (put in only), then the 12 outputs (take out only). */
    private record PipeHandler(IItemHandler in, IItemHandler out) implements IItemHandler {
        @Override
        public int getSlots() {
            return in.getSlots() + out.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot < in.getSlots() ? in.getStackInSlot(slot) : out.getStackInSlot(slot - in.getSlots());
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return slot < in.getSlots() ? in.insertItem(slot, stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot < in.getSlots() ? ItemStack.EMPTY : out.extractItem(slot - in.getSlots(), amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot < in.getSlots() ? in.getSlotLimit(slot) : out.getSlotLimit(slot - in.getSlots());
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < in.getSlots() && in.isItemValid(slot, stack);
        }
    }

    // ── capabilities (1.20.1: the block entity answers for them) ──

    @Override
    public <T> net.minecraftforge.common.util.LazyOptional<T> getCapability(net.minecraftforge.common.capabilities.Capability<T> cap,
                                                                            @org.jetbrains.annotations.Nullable net.minecraft.core.Direction side) {
        if (cap == net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER)
            return net.minecraftforge.common.util.LazyOptional.of(this::getPipeHandler).cast();
        if (cap == net.minecraftforge.common.capabilities.ForgeCapabilities.ENERGY)
            return net.minecraftforge.common.util.LazyOptional.of(this::getEnergy).cast();
        if (cap == net.minecraftforge.common.capabilities.ForgeCapabilities.FLUID_HANDLER)
            return net.minecraftforge.common.util.LazyOptional.of(this::getFluidHandler).cast();
        // pattern providers hand it the whole pattern
        if (cap == appeng.capabilities.Capabilities.CRAFTING_MACHINE)
            return net.minecraftforge.common.util.LazyOptional.of(() -> (ICraftingMachine) this).cast();
        if (cap == appeng.capabilities.Capabilities.GENERIC_INTERNAL_INV)
            return net.minecraftforge.common.util.LazyOptional.of(this::getInputs).cast();
        return super.getCapability(cap, side);
    }
}
