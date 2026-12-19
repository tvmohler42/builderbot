package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Animal pens and crop fields the bot looks after. */
public final class Fields {

    /** A fenced pen. {@code min}/{@code max} are the inside corners; {@code keep} is how many animals to keep. */
    public record Ranch(String name, ResourceLocation animal, BlockPos min, BlockPos max, int keep) {
        @Nullable
        public EntityType<?> type() {
            return ForgeRegistries.ENTITY_TYPES.getValue(animal);
        }

        public AABB box() {
            return new AABB(min.getX(), min.getY() - 1, min.getZ(), max.getX() + 1, max.getY() + 3, max.getZ() + 1);
        }

        public BlockPos middle() {
            return new BlockPos((min.getX() + max.getX()) / 2, min.getY(), (min.getZ() + max.getZ()) / 2);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Name", name);
            t.putString("Animal", animal.toString());
            t.putLong("Min", min.asLong());
            t.putLong("Max", max.asLong());
            t.putInt("Keep", keep);
            return t;
        }

        public static Ranch load(CompoundTag t) {
            return new Ranch(t.getString("Name"), new ResourceLocation(t.getString("Animal")),
                    BlockPos.of(t.getLong("Min")), BlockPos.of(t.getLong("Max")), t.getInt("Keep"));
        }
    }

    /** Farmland blocks and the seed planted on them. */
    public record CropFarm(String name, Item seed, List<BlockPos> plots) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("Name", name);
            t.putString("Seed", BuiltInRegistries.ITEM.getKey(seed).toString());
            t.putLongArray("Plots", plots.stream().mapToLong(BlockPos::asLong).toArray());
            return t;
        }

        public static CropFarm load(CompoundTag t) {
            List<BlockPos> plots = new ArrayList<>();
            for (long l : t.getLongArray("Plots")) plots.add(BlockPos.of(l));
            return new CropFarm(t.getString("Name"), BuiltInRegistries.ITEM.get(new ResourceLocation(t.getString("Seed"))), plots);
        }
    }

    private Fields() {}
}
