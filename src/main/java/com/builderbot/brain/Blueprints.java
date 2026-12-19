package com.builderbot.brain;

import com.builderbot.BuilderBotMod;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Exact copies of machines: block states plus each block's settings (belt links, filters, arm
 * targets...), minus anything that holds items, so rebuilding never duplicates your stuff.
 */
public final class Blueprints {

    /** Saved data keys that hold items, fluids or live power state: never copied. */
    private static final Set<String> STRIP = Set.of(
            "Items", "Inventory", "InputInventory", "OutputInventory", "InputItems", "OutputItems", "HeldItem",
            "OutputBuffer", "Buffer", "ProcessingItem", "Processing", "TankContent", "Tanks", "Fluid", "FluidContent",
            "Contents", "RecordItem", "Book", "LootTable", "LootTableSeed", "BurnTime", "CookTime", "CookTimeTotal",
            "Speed", "Source", "Network", "Stress", "Capacity", "Overstressed", "Fuel", "FuelLevel");

    /** A block's settings as saved data, with contents removed (null if it has nothing worth keeping). */
    @Nullable
    public static CompoundTag capture(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return null;
        CompoundTag t;
        try {
            t = be.saveWithoutMetadata();
        } catch (Exception e) {
            return null;
        }
        for (String k : STRIP) t.remove(k);
        t.remove("x");
        t.remove("y");
        t.remove("z");
        t.remove("id");
        return t.isEmpty() ? null : t;
    }

    /** Put saved settings back into a freshly placed block. */
    public static void apply(ServerLevel level, BlockPos pos, BlockState state, @Nullable CompoundTag data) {
        if (data == null) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return;
        CompoundTag t = data.copy();
        t.putInt("x", pos.getX());
        t.putInt("y", pos.getY());
        t.putInt("z", pos.getZ());
        try {
            be.load(t);
            be.setChanged();
            level.sendBlockUpdated(pos, state, state, 3);
        } catch (Exception e) {
            BuilderBotMod.LOG.warn("Couldn't restore settings for {} at {}", state, pos, e);
        }
    }

    /** The machine exactly where it was. */
    public static List<BuildTask.Placement> inPlace(LearnedMachine m) {
        List<BuildTask.Placement> out = new ArrayList<>();
        m.blocks().forEach((p, st) -> out.add(new BuildTask.Placement(p, st, m.data().get(p))));
        return out;
    }

    /**
     * The machine moved so its bottom-center sits at {@code anchor}, turned by {@code rot}.
     * Positions saved inside block settings (belt controllers, arm targets) are moved along with it.
     */
    public static List<BuildTask.Placement> copyAt(LearnedMachine m, BlockPos anchor, Rotation rot) {
        BlockPos origin = new BlockPos(m.center().getX(), m.minY(), m.center().getZ());
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rot).setMirror(Mirror.NONE);
        UnaryOperator<BlockPos> move = p -> StructureTemplate.calculateRelativePosition(settings, p.subtract(origin)).offset(anchor);
        int r = m.radius() + 2;
        BlockPos min = m.center().offset(-r, -r, -r), max = m.center().offset(r, r, r);

        List<BuildTask.Placement> out = new ArrayList<>();
        m.blocks().forEach((p, st) -> {
            CompoundTag data = m.data().get(p);
            if (data != null) data = movePositions(data.copy(), move, min, max);
            out.add(new BuildTask.Placement(move.apply(p), st.rotate(rot), data));
        });
        return out;
    }

    /** Any {X,Y,Z} position inside the machine's area gets moved; everything else is left alone. */
    private static CompoundTag movePositions(CompoundTag t, UnaryOperator<BlockPos> move, BlockPos min, BlockPos max) {
        if (t.size() == 3 && t.contains("X", Tag.TAG_INT) && t.contains("Y", Tag.TAG_INT) && t.contains("Z", Tag.TAG_INT)) {
            BlockPos p = NbtUtils.readBlockPos(t);
            if (inside(p, min, max)) return NbtUtils.writeBlockPos(move.apply(p));
            return t;
        }
        for (String k : new ArrayList<>(t.getAllKeys())) {
            Tag v = t.get(k);
            if (v instanceof CompoundTag c) t.put(k, movePositions(c, move, min, max));
            else if (v instanceof ListTag l) {
                for (int i = 0; i < l.size(); i++) {
                    if (l.get(i) instanceof CompoundTag c) l.set(i, movePositions(c, move, min, max));
                }
            }
        }
        return t;
    }

    private static boolean inside(BlockPos p, BlockPos min, BlockPos max) {
        return p.getX() >= min.getX() && p.getX() <= max.getX() && p.getY() >= min.getY() && p.getY() <= max.getY()
                && p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
    }

    /** Also save the machine as a normal schematic file (usable with Create's Schematicannon). */
    @Nullable
    public static Path exportSchematic(LearnedMachine m) {
        if (m.blocks().isEmpty()) return null;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : m.blocks().keySet()) {
            minX = Math.min(minX, p.getX()); minY = Math.min(minY, p.getY()); minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX()); maxY = Math.max(maxY, p.getY()); maxZ = Math.max(maxZ, p.getZ());
        }
        BlockPos min = new BlockPos(minX, minY, minZ);
        Map<BlockState, Integer> index = new HashMap<>();
        ListTag palette = new ListTag();
        ListTag blocks = new ListTag();
        for (Map.Entry<BlockPos, BlockState> e : m.blocks().entrySet()) {
            Integer i = index.get(e.getValue());
            if (i == null) {
                i = palette.size();
                index.put(e.getValue(), i);
                palette.add(NbtUtils.writeBlockState(e.getValue()));
            }
            BlockPos rel = e.getKey().subtract(min);
            CompoundTag b = new CompoundTag();
            ListTag pos = new ListTag();
            pos.add(IntTag.valueOf(rel.getX()));
            pos.add(IntTag.valueOf(rel.getY()));
            pos.add(IntTag.valueOf(rel.getZ()));
            b.put("pos", pos);
            b.putInt("state", i);
            CompoundTag data = m.data().get(e.getKey());
            if (data != null) b.put("nbt", data.copy());
            blocks.add(b);
        }
        CompoundTag root = new CompoundTag();
        ListTag size = new ListTag();
        size.add(IntTag.valueOf(maxX - minX + 1));
        size.add(IntTag.valueOf(maxY - minY + 1));
        size.add(IntTag.valueOf(maxZ - minZ + 1));
        root.put("size", size);
        root.put("palette", palette);
        root.put("blocks", blocks);
        root.put("entities", new ListTag());
        root.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());

        Path file = FMLPaths.GAMEDIR.get().resolve("schematics").resolve("builderbot_" + m.name().replaceAll("[^A-Za-z0-9_-]", "_") + ".nbt");
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                NbtIo.writeCompressed(root, out);
            }
            return file;
        } catch (Exception e) {
            BuilderBotMod.LOG.warn("Couldn't save schematic for {}", m.name(), e);
            return null;
        }
    }

    private Blueprints() {}
}
