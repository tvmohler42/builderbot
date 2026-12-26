package com.builderbot;

import com.builderbot.brain.BuildTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Reads schematic files. Create's schematics are standard structure .nbt files kept in
 * .minecraft/schematics (yours) and schematics/uploaded/&lt;player&gt;/ (after using a Schematic Table).
 */
public final class Schematics {

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("schematics");
    }

    public static List<String> list() {
        Path root = root();
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(root)) return out;
        try (Stream<Path> s = Files.walk(root, 3)) {
            s.filter(p -> p.toString().endsWith(".nbt"))
                    .forEach(p -> out.add(root.relativize(p).toString().replace('\\', '/')));
        } catch (IOException ignored) {
        }
        return out;
    }

    /** Find a schematic by name, path, or file name. Never leaves the schematics folder. */
    @Nullable
    public static Path resolve(String name, @Nullable String owner) {
        Path root = root().toAbsolutePath().normalize();
        List<Path> tries = new ArrayList<>();
        String withExt = name.endsWith(".nbt") ? name : name + ".nbt";
        if (owner != null) tries.add(root.resolve("uploaded").resolve(owner).resolve(withExt));
        tries.add(root.resolve(withExt));
        for (Path p : tries) {
            Path n = p.toAbsolutePath().normalize();
            if (n.startsWith(root) && Files.isRegularFile(n)) return n;
        }
        // search by file name anywhere under schematics/, then by a loose match on the name
        String fileName = Path.of(withExt).getFileName().toString();
        String loose = simplify(name.replace(".nbt", ""));
        try (Stream<Path> s = Files.walk(root, 4)) {
            List<Path> all = s.filter(p -> p.toString().endsWith(".nbt")).toList();
            for (Path p : all) if (p.getFileName().toString().equalsIgnoreCase(fileName)) return p;
            for (Path p : all) if (simplify(p.getFileName().toString().replace(".nbt", "")).equals(loose)) return p;
            for (Path p : all) if (!loose.isEmpty() && simplify(p.getFileName().toString()).contains(loose)) return p;
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String simplify(String s) {
        return s.toLowerCase().replaceAll("^(a|an|the|my) ", "").replaceAll("[^a-z0-9]", "");
    }

    public static List<BuildTask.Placement> load(Path file, BlockPos anchor, Rotation rotation, Mirror mirror) throws IOException {
        CompoundTag tag;
        try (InputStream in = Files.newInputStream(file)) {
            tag = NbtIo.readCompressed(in);
        }

        ListTag paletteTag;
        if (tag.contains("palettes", Tag.TAG_LIST)) {
            paletteTag = tag.getList("palettes", Tag.TAG_LIST).getList(0);
        } else {
            paletteTag = tag.getList("palette", Tag.TAG_COMPOUND);
        }
        List<BlockState> palette = new ArrayList<>();
        for (int i = 0; i < paletteTag.size(); i++) {
            palette.add(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), paletteTag.getCompound(i)));
        }

        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rotation).setMirror(mirror);
        ListTag blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
        List<BuildTask.Placement> out = new ArrayList<>(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag b = blocks.getCompound(i);
            int si = b.getInt("state");
            if (si < 0 || si >= palette.size()) continue;
            BlockState st = palette.get(si);
            if (st.is(Blocks.STRUCTURE_VOID)) continue;
            ListTag pos = b.getList("pos", Tag.TAG_INT);
            BlockPos local = new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2));
            BlockPos world = StructureTemplate.calculateRelativePosition(settings, local).offset(anchor);
            // the block's saved settings (a port set to output, a sign's text...), without inventories: a schematic never hands out free items
            CompoundTag data = null;
            if (b.contains("nbt", Tag.TAG_COMPOUND)) {
                data = b.getCompound("nbt").copy();
                for (String k : new String[]{"Items", "Inventory", "inventory", "Item", "HeldItem", "Contents", "TankContent", "Tanks", "Fluid", "Energy", "energy",
                        "EnergyContent", "Buffer", "FuelLevel", "fuel", "Fuel", "Waste", "waste", "LootTable"}) data.remove(k);
                if (data.isEmpty()) data = null;
            }
            out.add(new BuildTask.Placement(world, st.mirror(mirror).rotate(rotation), data));
        }
        return out;
    }

    /** A decoration saved in a schematic (item frame, painting, armor stand), placed once the blocks are done. */
    public record EntitySpawn(net.minecraft.world.phys.Vec3 pos, CompoundTag tag) {}

    private static final java.util.Set<String> DECOR = java.util.Set.of("minecraft:item_frame", "minecraft:glow_item_frame", "minecraft:painting", "minecraft:armor_stand");

    /** Decorations only, and always empty: frames without items, stands without armor (a schematic never hands out free items). */
    public static List<EntitySpawn> loadEntities(Path file, BlockPos anchor, Rotation rotation, Mirror mirror) throws IOException {
        CompoundTag tag;
        try (InputStream in = Files.newInputStream(file)) { tag = NbtIo.readCompressed(in); }
        List<EntitySpawn> out = new ArrayList<>();
        ListTag ents = tag.getList("entities", Tag.TAG_COMPOUND);
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rotation).setMirror(mirror);
        for (int i = 0; i < ents.size(); i++) {
            CompoundTag e = ents.getCompound(i);
            CompoundTag nbt = e.getCompound("nbt").copy();
            if (!DECOR.contains(nbt.getString("id"))) continue;
            ListTag pos = e.getList("pos", Tag.TAG_DOUBLE);
            if (pos.size() < 3) continue;
            net.minecraft.world.phys.Vec3 local = new net.minecraft.world.phys.Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2));
            net.minecraft.world.phys.Vec3 world = StructureTemplate.transform(local, mirror, rotation, BlockPos.ZERO).add(anchor.getX(), anchor.getY(), anchor.getZ());
            for (String k : new String[]{"Item", "ArmorItems", "HandItems", "UUID", "Passengers", "Leash", "Pos", "Motion"}) nbt.remove(k);
            out.add(new EntitySpawn(world, nbt));
        }
        return out;
    }

    /** Puts the decorations in the world, turned the same way as the build. Returns how many went up. */
    public static int spawnEntities(net.minecraft.server.level.ServerLevel level, List<EntitySpawn> list, Rotation rotation, Mirror mirror) {
        int n = 0;
        for (EntitySpawn s : list) {
            CompoundTag t = s.tag().copy();
            ListTag p = new ListTag();
            p.add(net.minecraft.nbt.DoubleTag.valueOf(s.pos().x)); p.add(net.minecraft.nbt.DoubleTag.valueOf(s.pos().y)); p.add(net.minecraft.nbt.DoubleTag.valueOf(s.pos().z));
            t.put("Pos", p);
            BlockPos bp = BlockPos.containing(s.pos());
            if (t.contains("TileX")) { t.putInt("TileX", bp.getX()); t.putInt("TileY", bp.getY()); t.putInt("TileZ", bp.getZ()); }
            var made = net.minecraft.world.entity.EntityType.create(t, level);
            if (made.isEmpty()) continue;
            var ent = made.get();
            float yaw = ent.rotate(rotation);
            yaw += ent.mirror(mirror) - ent.getYRot();
            ent.moveTo(s.pos().x, s.pos().y, s.pos().z, yaw, ent.getXRot());
            if (ent instanceof net.minecraft.world.entity.decoration.HangingEntity h && !h.survives()) continue;   // nothing to hang on
            // don't stack a second copy on top of one that's already there
            boolean dupe = !level.getEntitiesOfClass(ent.getClass(), ent.getBoundingBox().inflate(0.05), o -> o.getType() == ent.getType()).isEmpty();
            if (dupe) continue;
            if (level.addFreshEntity(ent)) n++;
        }
        return n;
    }

    private Schematics() {}
}
