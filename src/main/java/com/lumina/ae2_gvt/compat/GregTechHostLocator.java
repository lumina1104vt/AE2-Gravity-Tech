package com.lumina.ae2_gvt.compat;

import com.lumina.twinstar.api.HostLocator;
import com.lumina.twinstar.api.HostLocators;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Tells the usage monitor where a GregTech machine stands (a machine, or a trait of one such as the node holder that ME
 * hatches take part in the network by). GregTech is not compiled against: its three methods are looked up by name once, here,
 * and called through method handles after that; if it has changed, this says so once at start-up and registers nothing.
 */
final class GregTechHostLocator implements HostLocator {
    private final Class<?> machine, trait;
    private final MethodHandle pos, level, owner;

    private GregTechHostLocator(Class<?> machine, Class<?> trait, MethodHandle pos, MethodHandle level, MethodHandle owner) {
        this.machine = machine;
        this.trait = trait;
        this.pos = pos;
        this.level = level;
        this.owner = owner;
    }

    static void register() {
        try {
            ClassLoader loader = GregTechHostLocator.class.getClassLoader();
            Class<?> machine = Class.forName("com.gregtechceu.gtceu.api.machine.MetaMachine", false, loader);
            Class<?> trait = Class.forName("com.gregtechceu.gtceu.api.machine.trait.MachineTrait", false, loader);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodHandle pos = lookup.findVirtual(machine, "getPos", MethodType.methodType(BlockPos.class))
                    .asType(MethodType.methodType(BlockPos.class, Object.class));
            MethodHandle level = lookup.findVirtual(machine, "getLevel", MethodType.methodType(Level.class))
                    .asType(MethodType.methodType(Level.class, Object.class));
            MethodHandle owner = lookup.findVirtual(trait, "getMachine", MethodType.methodType(machine))
                    .asType(MethodType.methodType(Object.class, Object.class));
            HostLocators.register(new GregTechHostLocator(machine, trait, pos, level, owner));
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().warn("GregTech is here but not as expected; its machines are not placed in the monitor", e);
        }
    }

    @Override
    public @Nullable Object machineOf(Object host) {
        if (!trait.isInstance(host))
            return null;
        try {
            return owner.invokeExact(host);
        } catch (Throwable t) {
            if (t instanceof Error error)
                throw error;
            return null;
        }
    }

    @Override
    public @Nullable GlobalPos locate(Object host) {
        Object m = machine.isInstance(host) ? host : machineOf(host);
        if (m == null)
            return null;
        try {
            BlockPos at = (BlockPos) pos.invokeExact(m);
            Level where = (Level) level.invokeExact(m);
            return at == null || where == null || where.isClientSide() ? null : GlobalPos.of(where.dimension(), at.immutable());
        } catch (Throwable t) {
            if (t instanceof Error error)
                throw error;
            return null;
        }
    }
}
