package com.builderbot.brain;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Finding structures (villages, fortresses, temples...) the way /locate does. */
public final class Places {
    /** Friendly names -> structure ids, by dimension. */
    public static final Map<String, String> OVERWORLD = new LinkedHashMap<>(), NETHER = new LinkedHashMap<>(), END = new LinkedHashMap<>();
    static {
        OVERWORLD.put("village", "minecraft:village_plains");
        OVERWORLD.put("desert village", "minecraft:village_desert");
        OVERWORLD.put("savanna village", "minecraft:village_savanna");
        OVERWORLD.put("taiga village", "minecraft:village_taiga");
        OVERWORLD.put("snowy village", "minecraft:village_snowy");
        OVERWORLD.put("pillager outpost", "minecraft:pillager_outpost");
        OVERWORLD.put("desert temple", "minecraft:desert_pyramid");
        OVERWORLD.put("jungle temple", "minecraft:jungle_pyramid");
        OVERWORLD.put("witch hut", "minecraft:swamp_hut");
        OVERWORLD.put("igloo", "minecraft:igloo");
        OVERWORLD.put("shipwreck", "minecraft:shipwreck");
        OVERWORLD.put("ocean monument", "minecraft:monument");
        OVERWORLD.put("woodland mansion", "minecraft:mansion");
        OVERWORLD.put("stronghold", "minecraft:stronghold");
        OVERWORLD.put("mineshaft", "minecraft:mineshaft");
        OVERWORLD.put("ancient city", "minecraft:ancient_city");
        OVERWORLD.put("ruined portal", "minecraft:ruined_portal");
        OVERWORLD.put("trail ruins", "minecraft:trail_ruins");
        OVERWORLD.put("buried treasure", "minecraft:buried_treasure");
        NETHER.put("fortress", "minecraft:fortress");
        NETHER.put("bastion", "minecraft:bastion_remnant");
        NETHER.put("nether ruined portal", "minecraft:ruined_portal_nether");
        END.put("end city", "minecraft:end_city");
    }

    public static Map<String, String> forLevel(ServerLevel l) {
        if (l.dimension() == net.minecraft.world.level.Level.NETHER) return NETHER;
        if (l.dimension() == net.minecraft.world.level.Level.END) return END;
        return OVERWORLD;
    }

    /** Which dimension a place is in ("fortress" -> the Nether). */
    public static ResourceKey<net.minecraft.world.level.Level> dimensionOf(String name) {
        if (NETHER.containsKey(name)) return net.minecraft.world.level.Level.NETHER;
        if (END.containsKey(name)) return net.minecraft.world.level.Level.END;
        return net.minecraft.world.level.Level.OVERWORLD;
    }

    @Nullable
    public static String match(String q) {
        String s = q.toLowerCase().replace("nether fortress", "fortress").replace("bastion remnant", "bastion").replace("temple", "temple").trim();
        for (Map<String, String> m : java.util.List.of(OVERWORLD, NETHER, END)) {
            if (m.containsKey(s)) return s;
        }
        for (Map<String, String> m : java.util.List.of(NETHER, END, OVERWORLD)) {
            for (String k : m.keySet()) if (s.contains(k) || k.contains(s)) return k;
        }
        return null;
    }

    /** Nearest structure of this kind within {@code chunks} chunks, like /locate. Null if none (or unknown). */
    @Nullable
    public static BlockPos locate(ServerLevel l, String name, BlockPos from, int chunks) {
        String id = forLevel(l).get(name);
        if (id == null) return null;
        Optional<Holder.Reference<Structure>> h = l.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getHolder(ResourceKey.create(Registries.STRUCTURE, new ResourceLocation(id)));
        if (h.isEmpty()) return null;
        Pair<BlockPos, Holder<Structure>> found = l.getChunkSource().getGenerator()
                .findNearestMapStructure(l, HolderSet.direct(h.get()), from, chunks, false);
        return found == null ? null : found.getFirst();
    }

    @Nullable
    public static Structure structure(ServerLevel l, String name) {
        String id = forLevel(l).get(name);
        if (id == null) return null;
        return l.registryAccess().registryOrThrow(Registries.STRUCTURE).get(new ResourceLocation(id));
    }

    /** "north-east, 340 blocks". */
    public static String direction(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        String ns = dz < -Math.abs(dx) / 2 ? "north" : dz > Math.abs(dx) / 2 ? "south" : "";
        String ew = dx > Math.abs(dz) / 2 ? "east" : dx < -Math.abs(dz) / 2 ? "west" : "";
        String dir = ns.isEmpty() ? ew : ew.isEmpty() ? ns : ns + "-" + ew;
        return (dir.isEmpty() ? "here" : dir) + ", " + (int) Math.sqrt((double) dx * dx + (double) dz * dz) + " blocks";
    }

    private Places() {}
}
