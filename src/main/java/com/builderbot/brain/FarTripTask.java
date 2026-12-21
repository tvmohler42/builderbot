package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Nothing like it around here (no trees, no sheep, no sand)? Find the nearest biome that has it, teleport there,
 * gather it, and teleport back. Used when local gathering has no way to get a raw material.
 */
public class FarTripTask extends Task {
    private final Item item;
    private final int count;
    private int phase, ticks;
    private BlockPos origin, target;
    private net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> originDim;

    public FarTripTask(Item item, int count) {
        this.item = item;
        this.count = count;
    }

    /** Which biomes have this raw material on the surface, or null if a far trip won't help. */
    @Nullable
    public static Predicate<Holder<Biome>> biomesFor(Item it) {
        ItemStack s = new ItemStack(it);
        String path = BuiltInRegistries.ITEM.getKey(it).getPath();
        if (s.is(ItemTags.LOGS) || s.is(ItemTags.SAPLINGS) || s.is(ItemTags.LEAVES) || it == Items.APPLE || it == Items.STICK) {
            if (path.startsWith("spruce")) return h -> h.is(BiomeTags.IS_TAIGA);
            if (path.startsWith("jungle")) return h -> h.is(BiomeTags.IS_JUNGLE);
            if (path.startsWith("acacia")) return h -> h.is(BiomeTags.IS_SAVANNA);
            if (path.startsWith("mangrove")) return h -> h.is(net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP);
            if (path.startsWith("cherry")) return h -> h.is(net.minecraft.world.level.biome.Biomes.CHERRY_GROVE);
            if (path.startsWith("dark_oak")) return h -> h.is(net.minecraft.world.level.biome.Biomes.DARK_FOREST);
            if (path.startsWith("birch")) return h -> h.is(net.minecraft.world.level.biome.Biomes.BIRCH_FOREST) || h.is(net.minecraft.world.level.biome.Biomes.FOREST);
            return h -> h.is(BiomeTags.IS_FOREST);
        }
        if (s.is(ItemTags.WOOL) || it == Items.MUTTON || it == Items.BEEF || it == Items.LEATHER || it == Items.PORKCHOP
                || it == Items.CHICKEN || it == Items.FEATHER || it == Items.EGG || s.is(ItemTags.SMALL_FLOWERS))
            return h -> h.is(net.minecraftforge.common.Tags.Biomes.IS_PLAINS) || h.is(BiomeTags.IS_FOREST);
        if (s.is(ItemTags.SAND) || it == Items.CACTUS) return h -> h.is(net.minecraftforge.common.Tags.Biomes.IS_DESERT) || h.is(BiomeTags.IS_BEACH);
        if (it == Items.CLAY_BALL || it == Items.CLAY || it == Items.SUGAR_CANE) return h -> h.is(BiomeTags.IS_RIVER) || h.is(BiomeTags.IS_BEACH);
        if (it == Items.PUMPKIN || it == Items.MELON_SLICE || it == Items.MELON || it == Items.SWEET_BERRIES) return h -> h.is(BiomeTags.IS_TAIGA) || h.is(BiomeTags.IS_JUNGLE) || h.is(net.minecraftforge.common.Tags.Biomes.IS_PLAINS);
        if (it == Items.BAMBOO || it == Items.COCOA_BEANS) return h -> h.is(BiomeTags.IS_JUNGLE);
        if (it == Items.SNOWBALL || it == Items.ICE) return h -> h.is(net.minecraftforge.common.Tags.Biomes.IS_SNOWY);
        if (it == Items.GRAVEL || it == Items.FLINT) return h -> h.is(BiomeTags.IS_RIVER) || h.is(BiomeTags.IS_BEACH) || h.is(BiomeTags.IS_MOUNTAIN);
        return null;
    }

    @Override
    public Status tick(BotBrain b) {
        ServerLevel l = b.level();
        switch (phase) {
            case 0 -> {
                Predicate<Holder<Biome>> want = biomesFor(item);
                if (want == null) return fail(b, "a trip won't help for " + BotBrain.name(item));
                if (l.dimension() != net.minecraft.world.level.Level.OVERWORLD) return fail(b, "I can only go on resource trips in the Overworld");
                origin = b.bot.blockPosition();
                originDim = l.dimension();
                var found = l.findClosestBiome3d(want, origin, 3200, 64, 64);
                if (found == null) return fail(b, "there's nowhere within 3200 blocks with " + BotBrain.name(item));
                target = found.getFirst();
                b.say("No " + BotBrain.name(item) + " around here, so I'm teleporting to some " + Places.direction(origin, target) + " away. Back soon!");
                l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(target), 3, target);
                phase = 1;
            }
            case 1 -> { // let it load, land on the surface
                l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(target), 3, target);
                if (!l.hasChunk(target.getX() >> 4, target.getZ() >> 4)) { if (++ticks > 300) return fail(b, "that area wouldn't load"); return Status.RUNNING; }
                BlockPos land = l.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target);
                if (!l.getFluidState(land.below()).isEmpty()) land = land.above(); // over water: hover a moment, it'll fly/swim to shore
                b.bot.getNavigation().stop();
                b.bot.teleportTo(land.getX() + 0.5, land.getY(), land.getZ() + 0.5);
                b.rescan();
                ticks = 0;
                phase = 2;
            }
            case 2 -> { // chunks around settle for a moment, then gather here
                if (++ticks < 40) return Status.RUNNING;
                b.rescan();
                Planner.invalidate();
                int want = b.count(item) + count;
                ObtainTask t = new ObtainTask(item, want).noAi();
                if (!b.push(t)) { phase = 4; return Status.RUNNING; }
                phase = 3;
            }
            case 3 -> {
                Boolean ok = takeChildResult();
                if (ok == null) return Status.RUNNING;
                phase = 4;
            }
            default -> { // home again
                if (b.bot.level().dimension() == originDim) {
                    l.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(origin), 2, origin);
                    if (!b.teleportNear(origin)) b.bot.teleportTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5);
                }
                b.rescan();
                Planner.invalidate();
                int got = b.count(item);
                b.say(got > 0 ? "Back with " + got + " " + BotBrain.name(item) + "." : "I couldn't get any " + BotBrain.name(item) + " there either.");
                return got > 0 ? Status.DONE : fail(b, "couldn't find " + BotBrain.name(item) + " even on a trip");
            }
        }
        return Status.RUNNING;
    }

    @Override
    public String describe() { return "going on a trip for " + BotBrain.name(item); }
}
