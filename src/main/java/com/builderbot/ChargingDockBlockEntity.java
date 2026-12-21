package com.builderbot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.EnergyStorage;
import net.minecraftforge.energy.IEnergyStorage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

public class ChargingDockBlockEntity extends BlockEntity {
    public static final int CAPACITY = 500_000, MAX_IN = 5_000;
    private static final Map<ResourceKey<Level>, Set<BlockPos>> DOCKS = new HashMap<>();

    private final EnergyStorage energy = new EnergyStorage(CAPACITY, MAX_IN, CAPACITY) {
        @Override public int receiveEnergy(int max, boolean sim) { int r = super.receiveEnergy(max, sim); if (r > 0 && !sim) setChanged(); return r; }
        @Override public int extractEnergy(int max, boolean sim) { int r = super.extractEnergy(max, sim); if (r > 0 && !sim) setChanged(); return r; }
    };
    private final LazyOptional<IEnergyStorage> cap = LazyOptional.of(() -> energy);

    public ChargingDockBlockEntity(BlockPos pos, BlockState state) {
        super(BuilderBotMod.DOCK_BE.get(), pos, state);
    }

    public EnergyStorage storage() { return energy; }

    /** Fuel by hand, bypassing the per-tick input limit. */
    public void addFuel(int fe) {
        int room = energy.getMaxEnergyStored() - energy.getEnergyStored();
        int add = Math.min(room, fe);
        if (add <= 0) return;
        load(withEnergy(energy.getEnergyStored() + add));
        setChanged();
    }

    private CompoundTag withEnergy(int e) { CompoundTag t = new CompoundTag(); t.putInt("Energy", e); return t; }

    /** Forge Energy a fuel item is worth (0 = not a fuel the dock takes). */
    public static int fuelValue(ItemStack s) {
        if (s.is(Items.COAL) || s.is(Items.CHARCOAL)) return 20_000;
        if (s.is(Items.COAL_BLOCK)) return 180_000;
        if (s.is(Items.REDSTONE)) return 5_000;
        if (s.is(Items.REDSTONE_BLOCK)) return 45_000;
        if (s.is(Items.BLAZE_ROD)) return 30_000;
        if (s.is(Items.LAVA_BUCKET)) return 100_000;
        return 0;
    }

    @Override public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) DOCKS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(worldPosition.immutable());
    }

    @Override public void setRemoved() {
        super.setRemoved();
        if (level != null) forget(level, worldPosition);
    }

    static void forget(Level level, BlockPos pos) {
        Set<BlockPos> s = DOCKS.get(level.dimension());
        if (s != null) s.remove(pos);
    }

    /** Loaded docks in this dimension. */
    public static List<BlockPos> docks(Level level) {
        return new ArrayList<>(DOCKS.getOrDefault(level.dimension(), Set.of()));
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.put("Energy", energy.serializeNBT());
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("Energy")) energy.deserializeNBT(tag.get("Energy"));
    }

    @Override public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> c, @Nullable Direction side) {
        if (c == ForgeCapabilities.ENERGY) return cap.cast();
        return super.getCapability(c, side);
    }

    @Override public void invalidateCaps() { super.invalidateCaps(); cap.invalidate(); }
}
