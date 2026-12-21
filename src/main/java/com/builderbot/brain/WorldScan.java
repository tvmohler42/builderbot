package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A snapshot of the area around the bot: storage containers, Create machines, and natural
 * blocks it is allowed to mine (logs, stone, dirt, sand, gravel, ores from any mod...).
 */
public class WorldScan {
    public static final Set<String> MACHINE_IDS = Set.of(
            "create:mechanical_press", "create:mechanical_mixer", "create:millstone",
            "create:crushing_wheel_controller", "create:mechanical_saw", "create:mechanical_crafter",
            "create:basin", "create:depot",
            "minecraft:nether_portal", "minecraft:end_portal",
            // progression landmarks (placed ones count as "have")
            "create:water_wheel", "create:large_water_wheel", "create:windmill_bearing", "create:steam_engine", "create:blaze_burner",
            "create:deployer", "create:mechanical_arm", "create:track_station", "create:shaft", "create:cogwheel", "create:brass_casing",
            "minecraft:enchanting_table", "minecraft:brewing_stand");

    private static final Map<BlockState, Set<Item>> DROP_CACHE = new HashMap<>();

    private final ServerLevel level;
    private final Map<Item, List<BlockPos>> sources = new HashMap<>();
    private final List<BlockPos> containers = new ArrayList<>();
    private final Map<String, List<BlockPos>> machines = new HashMap<>();

    /** Places the bot may actually dig (not near your base's builds, not in protected areas). Null = anywhere. */
    @Nullable private final java.util.function.BiPredicate<BlockPos, BlockState> mayDig;

    public WorldScan(ServerLevel level, BlockPos center, @Nullable BlockPos exMin, @Nullable BlockPos exMax, Set<BlockPos> allowed) {
        this(level, center, exMin, exMax, allowed, null);
    }

    public WorldScan(ServerLevel level, BlockPos center, @Nullable BlockPos exMin, @Nullable BlockPos exMax, Set<BlockPos> allowed,
                     @Nullable java.util.function.BiPredicate<BlockPos, BlockState> mayDig) {
        this.level = level;
        this.mayDig = mayDig;
        int r = BotConfig.SCAN_RADIUS.get();
        int h = BotConfig.SCAN_HEIGHT.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = -h; y <= h; y++) {
                    m.set(center.getX() + x, center.getY() + y, center.getZ() + z);
                    if (!level.isLoaded(m)) continue;
                    BlockState st = level.getBlockState(m);
                    if (st.isAir()) continue;
                    ResourceLocation id = ForgeRegistries.BLOCKS.getKey(st.getBlock());
                    String ids = id == null ? "" : id.toString();

                    if (MACHINE_IDS.contains(ids)) {
                        machines.computeIfAbsent(ids, k -> new ArrayList<>()).add(m.immutable());
                    } else if (st.hasBlockEntity() && Storage.isAllowed(level, m, allowed) && handler(level, m, null) != null) {
                        containers.add(m.immutable()); // only chests you approved, never anyone else's
                    }

                    boolean inBuild = exMin != null && exMax != null
                            && m.getX() >= exMin.getX() && m.getX() <= exMax.getX()
                            && m.getY() >= exMin.getY() && m.getY() <= exMax.getY()
                            && m.getZ() >= exMin.getZ() && m.getZ() <= exMax.getZ();
                    if (!inBuild && isNatural(st) && exposed(m) && (!st.is(BlockTags.LOGS) || partOfTree(m)) && (mayDig == null || mayDig.test(m, st))) {
                        for (Item it : drops(level, st, m)) {
                            sources.computeIfAbsent(it, k -> new ArrayList<>()).add(m.immutable());
                        }
                    }
                }
            }
        }
        // every chest you approved counts, however far away (as long as it's loaded), not just the ones close by
        Set<BlockPos> seen = new HashSet<>(containers);
        for (BlockPos p : allowed) {
            if (seen.contains(p) || !level.isLoaded(p)) continue;
            if (handler(level, p, null) != null) { containers.add(p.immutable()); seen.add(p); }
        }
    }

    // ---------------------------------------------------------------- natural resources

    /** Only mine blocks that are clearly part of nature, so the bot never eats your house. */
    /** Bark blocks (jungle wood, crimson hyphae) and stripped logs never grow on trees: they're always someone's build. */
    public static boolean madeWood(BlockState st) {
        String path = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(st.getBlock()).getPath();
        return path.startsWith("stripped_") || path.endsWith("_wood") || path.endsWith("_hyphae");
    }

    public static boolean isNatural(BlockState st) {
        if (st.hasBlockEntity()) return false;
        if (st.is(BlockTags.LOGS) && madeWood(st)) return false;
        if (st.is(BlockTags.LEAVES)) {
            return !(st.hasProperty(LeavesBlock.PERSISTENT) && st.getValue(LeavesBlock.PERSISTENT));
        }
        return st.is(BlockTags.LOGS) || st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(BlockTags.BASE_STONE_NETHER)
                || st.is(BlockTags.DIRT) || st.is(BlockTags.SAND) || st.is(Tags.Blocks.GRAVEL)
                || st.is(Tags.Blocks.ORES) || st.is(Blocks.CLAY);
    }

    /** Natural ground the bot may tunnel through: rock, dirt, sand, ores, nether and end stone. */
    public static boolean isNaturalTerrain(BlockState st) {
        if (isNatural(st)) return true;
        if (st.hasBlockEntity()) return false;
        if (moddedStone(st)) return true;
        return st.is(Tags.Blocks.STONE) || st.is(Tags.Blocks.NETHERRACK) || st.is(Tags.Blocks.END_STONES)
                || st.is(BlockTags.TERRACOTTA) || st.is(Blocks.SANDSTONE) || st.is(Blocks.RED_SANDSTONE)
                || st.is(Blocks.CALCITE) || st.is(Blocks.TUFF) || st.is(Blocks.DRIPSTONE_BLOCK) || st.is(Blocks.SMOOTH_BASALT)
                || st.is(Blocks.MAGMA_BLOCK) || st.is(Blocks.SOUL_SAND) || st.is(Blocks.SOUL_SOIL) || st.is(Blocks.MOSS_BLOCK)
                || st.is(Blocks.MUD) || st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.ICE) || st.is(Blocks.PACKED_ICE)
                || st.is(Blocks.AMETHYST_BLOCK) || st.is(Blocks.COBWEB) || st.is(Blocks.BEDROCK);
    }

    /**
     * Other mods' natural stone (Create's limestone, scoria, crimsite, asurine, ochrum, veridium; marble, slate...):
     * judged by name, so polished/brick/cut building versions still count as built.
     */
    private static final java.util.Map<net.minecraft.world.level.block.Block, Boolean> MODDED = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean moddedStone(BlockState st) {
        return MODDED.computeIfAbsent(st.getBlock(), bl -> {
            var id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(bl);
            if (id == null || id.getNamespace().equals("minecraft")) return false;
            String p = id.getPath();
            if (p.matches(".*(brick|polished|smooth|cut_|chiseled|tile|pillar|slab|stairs|wall|lamp|layered|paved|pressure|button|fence|door|glass|planks|_block_of|block_of_).*")) return false;
            if (p.endsWith("_ore") || p.contains("_ore_") || p.startsWith("raw_")) return true;
            return p.matches("(cobbled_)?(limestone|scoria|scorchia|crimsite|asurine|ochrum|veridium|marble|slate|basalt|tuff|calcite|deepslate|granite|diorite|andesite|"
                    + "jasper|shale|gabbro|blueschist|greenschist|travertine|chalk|mud_stone|mudstone|soapstone|gneiss|schist|limestone_rock|dacite|rhyolite|"
                    + "conglomerate|dolomite|sandstone|red_sandstone|stone|rock|dirt|gravel|sand|clay|silt|loam|permafrost|ash|cinder)([a-z_]*)?")
                    && !p.contains("_bricks") && !p.contains("polished");
        });
    }

    /** Something a player most likely put there (planks, glass, crops, chests, doors...). */
    public static boolean looksBuilt(BlockState st) {
        if (st.isAir() || !st.getFluidState().isEmpty()) return false;
        if (isNaturalTerrain(st) || st.is(BlockTags.LOGS)) return false;
        if (st.is(BlockTags.LEAVES)) return !isNatural(st);
        if (st.canBeReplaced() || st.is(BlockTags.FLOWERS) || st.is(BlockTags.SAPLINGS)) return false; // grass, snow layers, vines
        return !(st.is(Blocks.BROWN_MUSHROOM) || st.is(Blocks.RED_MUSHROOM) || st.is(Blocks.POINTED_DRIPSTONE)
                || st.is(Blocks.SCULK) || st.is(Blocks.SCULK_VEIN) || st.is(Blocks.MOSS_CARPET)
                || st.is(Blocks.SMALL_AMETHYST_BUD) || st.is(Blocks.MEDIUM_AMETHYST_BUD)
                || st.is(Blocks.LARGE_AMETHYST_BUD) || st.is(Blocks.AMETHYST_CLUSTER) || st.is(Blocks.BUDDING_AMETHYST));
    }

    /** A log only counts as a tree if natural leaves are close by (so it never chops someone's log cabin). */
    private boolean partOfTree(BlockPos p) {
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, 0, -2), p.offset(2, 6, 2))) {
            BlockState s = level.getBlockState(q);
            if (s.is(BlockTags.LEAVES) && isNatural(s)) return true;
        }
        return false;
    }

    private boolean exposed(BlockPos p) {
        for (Direction d : Direction.values()) {
            if (level.getBlockState(p.relative(d)).isAir()) return true;
        }
        return false;
    }

    public static Set<Item> drops(ServerLevel level, BlockState st, BlockPos pos) {
        Set<Item> s = DROP_CACHE.get(st);
        if (s == null) {
            s = new HashSet<>();
            ItemStack tool = new ItemStack(Items.NETHERITE_PICKAXE);
            for (int i = 0; i < 4; i++) { // a few rolls, so random drops (saplings, flint...) are seen
                for (ItemStack d : Block.getDrops(st, level, pos, null, null, tool)) {
                    if (!d.isEmpty()) s.add(d.getItem());
                }
            }
            DROP_CACHE.put(st, s);
        }
        return s;
    }

    public boolean hasSource(Item item) {
        List<BlockPos> l = sources.get(item);
        return l != null && !l.isEmpty();
    }

    /** Is any source of this item out in the open (a side touching air or water), not sealed inside rock? */
    public boolean hasOpenSource(Item item) {
        List<BlockPos> l = sources.get(item);
        if (l == null) return false;
        int n = 0;
        for (BlockPos p : l) {
            if (++n > 96) break;
            if (open(level, p)) return true;
        }
        return false;
    }

    static boolean open(net.minecraft.world.level.Level lv, BlockPos p) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            var n = lv.getBlockState(p.relative(d));
            if (n.isAir() || n.canBeReplaced()) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- far search (whole loaded area)

    private static final Map<Item, Set<net.minecraft.world.level.block.Block>> BLOCKS_FOR = new HashMap<>();
    private final Map<Item, List<BlockPos>> far = new HashMap<>();

    /** Natural blocks that drop this item (stone, ores, logs, sand...). */
    private Set<net.minecraft.world.level.block.Block> blocksFor(Item item) {
        return BLOCKS_FOR.computeIfAbsent(item, it -> {
            Set<net.minecraft.world.level.block.Block> s = new HashSet<>();
            for (net.minecraft.world.level.block.Block bl : net.minecraftforge.registries.ForgeRegistries.BLOCKS) {
                BlockState st = bl.defaultBlockState();
                if (!isNaturalTerrain(st) && !st.is(BlockTags.LOGS)) continue;
                if (st.is(BlockTags.LOGS) && madeWood(st)) continue;
                try {
                    if (drops(level, st, BlockPos.ZERO).contains(it)) s.add(bl);
                } catch (Exception ignored) {
                }
            }
            return s;
        });
    }

    /**
     * Where this item can be dug up anywhere in the loaded world around {@code from} (up to
     * {@code chunks} chunks away), nearest first. Fast: whole chunk sections without it are skipped.
     */
    public List<BlockPos> farSources(Item item, BlockPos from, int chunks) {
        List<BlockPos> cached = far.get(item);
        if (cached != null) return cached;
        Set<net.minecraft.world.level.block.Block> want = blocksFor(item);
        List<BlockPos> out = new ArrayList<>();
        if (!want.isEmpty()) {
            int cx0 = from.getX() >> 4, cz0 = from.getZ() >> 4;
            // nearest chunks first (ring by ring), and stop once there's plenty to choose from
            outer:
            for (int ring = 0; ring <= chunks; ring++) {
              for (int cx = cx0 - ring; cx <= cx0 + ring; cx++) {
                for (int cz = cz0 - ring; cz <= cz0 + ring; cz++) {
                    if (Math.max(Math.abs(cx - cx0), Math.abs(cz - cz0)) != ring) continue;
                    if (out.size() >= 64) break outer;
                    if (!level.hasChunk(cx, cz)) continue;
                    net.minecraft.world.level.chunk.LevelChunk ch = level.getChunk(cx, cz);
                    net.minecraft.world.level.chunk.LevelChunkSection[] secs = ch.getSections();
                    for (int si = 0; si < secs.length; si++) {
                        if (out.size() >= 64) break outer;
                        net.minecraft.world.level.chunk.LevelChunkSection sec = secs[si];
                        if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(st -> want.contains(st.getBlock()))) continue;
                        int baseY = level.getSectionYFromSectionIndex(si) << 4;
                        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                            BlockState st = sec.getBlockState(x, y, z);
                            if (!want.contains(st.getBlock())) continue;
                            BlockPos p = new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z);
                            if (st.is(BlockTags.LOGS) && !partOfTree(p)) continue;
                            if (mayDig != null && !mayDig.test(p, st)) continue; // your builds and protected areas don't count
                            if (exposed(p)) out.add(p);
                        }
                    }
                }
              }
            }
        }
        out.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(from)));
        if (out.size() > 512) out = new ArrayList<>(out.subList(0, 512));
        far.put(item, out);
        return out;
    }

    private Boolean anyTree;

    /** Is there any real tree (any wood, any mod) within reach? */
    public boolean anyTreeNearby(BlockPos from, int chunks) {
        if (anyTree != null) return anyTree;
        for (Item it : sources.keySet()) if (new net.minecraft.world.item.ItemStack(it).is(net.minecraft.tags.ItemTags.LOGS)) return anyTree = true;
        int cx0 = from.getX() >> 4, cz0 = from.getZ() >> 4;
        for (int ring = 0; ring <= chunks; ring++)
            for (int cx = cx0 - ring; cx <= cx0 + ring; cx++)
                for (int cz = cz0 - ring; cz <= cz0 + ring; cz++) {
                    if (Math.max(Math.abs(cx - cx0), Math.abs(cz - cz0)) != ring || !level.hasChunk(cx, cz)) continue;
                    net.minecraft.world.level.chunk.LevelChunkSection[] secs = level.getChunk(cx, cz).getSections();
                    for (int si = 0; si < secs.length; si++) {
                        net.minecraft.world.level.chunk.LevelChunkSection sec = secs[si];
                        if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(st -> st.is(BlockTags.LOGS) && !madeWood(st))) continue;
                        int baseY = level.getSectionYFromSectionIndex(si) << 4;
                        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                            BlockState st = sec.getBlockState(x, y, z);
                            if (!st.is(BlockTags.LOGS) || madeWood(st)) continue;
                            BlockPos p = new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z);
                            if (mayDig != null && !mayDig.test(p, st)) continue;
                            if (partOfTree(p)) return anyTree = true;
                        }
                    }
                }
        return anyTree = false;
    }

    public boolean hasFarSource(Item item, BlockPos from) {
        return !farSources(item, from, 8).isEmpty();
    }

    /** Nearest still-valid block that drops the item, or null. */
    @Nullable
    public BlockPos nextSource(Item item, BlockPos from) {
        List<BlockPos> l = sources.get(item);
        if (l == null) return null;
        l.removeIf(p -> {
            BlockState st = level.getBlockState(p);
            return st.isAir() || !isNatural(st) || !drops(level, st, p).contains(item);
        });
        return l.stream().min(Comparator.comparingDouble(p -> p.distSqr(from))).orElse(null);
    }

    public void removeSource(BlockPos pos) {
        for (List<BlockPos> l : sources.values()) l.remove(pos);
    }

    // ---------------------------------------------------------------- storage

    @Nullable
    public static IItemHandler handler(ServerLevel level, BlockPos pos, @Nullable Direction side) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return null;
        IItemHandler h = be.getCapability(ForgeCapabilities.ITEM_HANDLER, side).resolve().orElse(null);
        if (h == null && side != null) h = be.getCapability(ForgeCapabilities.ITEM_HANDLER, null).resolve().orElse(null);
        return h;
    }

    /** Total of every item in nearby storage. */
    public Map<Item, Integer> storageTotals() {
        Map<Item, Integer> totals = new HashMap<>();
        for (BlockPos p : containers) {
            IItemHandler h = handler(level, p, null);
            if (h == null) continue;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (!s.isEmpty()) totals.merge(s.getItem(), s.getCount(), Integer::sum);
            }
        }
        return totals;
    }

    @Nullable
    public BlockPos containerWith(Item item, BlockPos from, Set<BlockPos> skip) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : containers) {
            if (skip.contains(p)) continue;
            IItemHandler h = handler(level, p, null);
            if (h == null) continue;
            for (int i = 0; i < h.getSlots(); i++) {
                if (h.getStackInSlot(i).is(item)) {
                    double d = p.distSqr(from);
                    if (d < bestD) { bestD = d; best = p; }
                    break;
                }
            }
        }
        return best;
    }

    /** Takes up to n of an item out of a container into the bot. Returns the amount taken. */
    public int takeFrom(BlockPos pos, Item item, int n, BotBrain brain) {
        IItemHandler h = handler(level, pos, null);
        if (h == null) return 0;
        Integer keep = brain.bot.getReserved().get(item); // your safety rules: never use the last N (or any)
        if (keep != null) {
            if (keep < 0) return 0;
            n = Math.min(n, Math.max(0, Storage.countInStorage(brain, item) - keep));
            if (n <= 0) return 0;
        }
        int left = n;
        for (int i = 0; i < h.getSlots() && left > 0; i++) {
            if (!h.getStackInSlot(i).is(item)) continue;
            ItemStack got = h.extractItem(i, Math.min(left, 64), false);
            left -= got.getCount();
            brain.add(got);
        }
        return n - left;
    }

    // ---------------------------------------------------------------- machines

    public List<BlockPos> machines(String id) {
        return machines.getOrDefault(id, List.of());
    }

    public boolean hasMachine(String id) {
        return !machines(id).isEmpty();
    }

    @Nullable
    public BlockPos nearestMachine(String id, BlockPos from) {
        return machines(id).stream().min(Comparator.comparingDouble(p -> p.distSqr(from))).orElse(null);
    }

    public static boolean isBlock(ServerLevel level, BlockPos pos, String id) {
        ResourceLocation rl = ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock());
        return rl != null && rl.toString().equals(id);
    }

    /** Drops stale entries (e.g. a machine that was broken since the scan). */
    public void forget(BlockPos pos) {
        containers.remove(pos);
        for (Iterator<List<BlockPos>> it = machines.values().iterator(); it.hasNext(); ) it.next().remove(pos);
    }
}
