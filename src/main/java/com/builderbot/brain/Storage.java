package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.common.Tags;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The bot's home storage: chests and barrels near its home spot (not counting farm containers). */
public final class Storage {

    public static final String[] CATEGORY_NAMES = {
            "Tools & armor", "Ores & metals", "Food", "Wood & plants", "Blocks", "Mob drops", "Modded", "Misc"};

    /** The chests you've approved (/bot chest add or area). Double chests count once. Nothing else is touched. */
    public static List<BlockPos> containers(BotBrain b) {
        ServerLevel l = b.level();
        Set<BlockPos> approved = new HashSet<>(b.bot.getChests());
        approved.addAll(zoneContainers(l, b.bot.getZones()));
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : approved) {
            if (WorldScan.handler(l, p, null) == null) continue;
            BlockState st = l.getBlockState(p);
            if (st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                BlockPos partner = p.relative(ChestBlock.getConnectedDirection(st));
                // both halves share one inventory: keep just one of them
                if (approved.contains(partner) && st.getValue(ChestBlock.TYPE) == ChestType.LEFT) continue;
            }
            out.add(p);
        }
        out.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ));
        return out;
    }

    /**
     * Every container the bot may take from: approved chests, your armory, your farm containers.
     * (A double chest is allowed if either half was approved.)
     */
    public static Set<BlockPos> allowed(com.builderbot.BuilderBotEntity bot) {
        Set<BlockPos> s = new HashSet<>(bot.getChests());
        if (bot.level() instanceof ServerLevel l) s.addAll(zoneContainers(l, bot.getZones()));
        s.addAll(bot.getArmory());
        bot.getFarms().values().forEach(s::addAll);
        return s;
    }

    /** A storage area drawn with the remote: everything storage-like inside it is the bot's to use. */
    public record Zone(String name, BlockPos min, BlockPos max) {
        public boolean contains(BlockPos p) {
            return p.getX() >= min.getX() && p.getX() <= max.getX() && p.getY() >= min.getY() && p.getY() <= max.getY()
                    && p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
        }

        public Zone renamed(String n) { return new Zone(n, min, max); }

        public static Zone of(String name, BlockPos a, BlockPos b) {
            return new Zone(name, new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ())),
                    new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ())));
        }
    }

    /** Chests, barrels and storage blocks inside the storage areas. */
    public static Set<BlockPos> zoneContainers(ServerLevel l, List<Zone> zones) {
        Set<BlockPos> out = new HashSet<>();
        for (Zone z : zones) {
            for (int cx = z.min().getX() >> 4; cx <= z.max().getX() >> 4; cx++) {
                for (int cz = z.min().getZ() >> 4; cz <= z.max().getZ() >> 4; cz++) {
                    if (!l.hasChunk(cx, cz)) continue;
                    for (net.minecraft.world.level.block.entity.BlockEntity be : l.getChunk(cx, cz).getBlockEntities().values()) {
                        if (z.contains(be.getBlockPos()) && isStorageBlock(be)) out.add(be.getBlockPos().immutable());
                    }
                }
            }
        }
        return out;
    }

    /** Chests, barrels, shulker boxes and modded storage (vaults, crates, drawers); not machines or furnaces. */
    public static boolean isStorageBlock(net.minecraft.world.level.block.entity.BlockEntity be) {
        if (!be.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, null).isPresent()) return false;
        if (be instanceof net.minecraft.world.level.block.entity.ChestBlockEntity
                || be instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity
                || be instanceof net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity) return true;
        net.minecraft.resources.ResourceLocation id = ForgeRegistries.BLOCK_ENTITY_TYPES.getKey(be.getType());
        if (id == null) return false;
        String path = id.getPath();
        return path.contains("chest") || path.contains("barrel") || path.contains("vault") || path.contains("crate") || path.contains("drawer");
    }

    public static boolean isAllowed(ServerLevel l, BlockPos p, Set<BlockPos> allowed) {
        if (allowed.contains(p)) return true;
        BlockState st = l.getBlockState(p);
        return st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && allowed.contains(p.relative(ChestBlock.getConnectedDirection(st)));
    }

    @Nullable
    public static IItemHandler handler(BotBrain b, BlockPos p) {
        return WorldScan.handler(b.level(), p, Direction.UP);
    }

    /** Best chest for an item: one that already has it and has room, else any with room. Nearest first. */
    @Nullable
    public static BlockPos chestFor(BotBrain b, Item item, Set<BlockPos> skip) {
        return chestFor(b, item, skip, containers(b));
    }

    @Nullable
    public static BlockPos chestFor(BotBrain b, Item item, Set<BlockPos> skip, List<BlockPos> candidates) {
        List<BlockPos> chests = new ArrayList<>(candidates);
        BlockPos from = b.bot.blockPosition();
        chests.sort(Comparator.comparingDouble(p -> p.distSqr(from)));
        ItemStack probe = new ItemStack(item);
        BlockPos any = null;
        for (BlockPos p : chests) {
            if (skip.contains(p)) continue;
            IItemHandler h = handler(b, p);
            if (h == null || !ItemHandlerHelper.insertItemStacked(h, probe.copy(), true).isEmpty()) continue;
            if (contains(h, item)) return p;
            if (any == null) any = p;
        }
        return any;
    }

    public static boolean contains(IItemHandler h, Item item) {
        for (int i = 0; i < h.getSlots(); i++) if (h.getStackInSlot(i).is(item)) return true;
        return false;
    }

    public static boolean hasItems(IItemHandler h) {
        for (int i = 0; i < h.getSlots(); i++) if (!h.getStackInSlot(i).isEmpty()) return true;
        return false;
    }

    /** Move up to {@code max} of an item from the bot into a container. Returns how many moved. */
    public static int insertFromBot(BotBrain b, IItemHandler h, Item item, int max) {
        int moved = 0;
        for (int i = 0; i < b.inv().getContainerSize() && moved < max; i++) {
            ItemStack s = b.inv().getItem(i);
            if (!s.is(item)) continue;
            ItemStack attempt = s.copy();
            attempt.setCount(Math.min(s.getCount(), max - moved));
            ItemStack left = ItemHandlerHelper.insertItemStacked(h, attempt, false);
            int n = attempt.getCount() - left.getCount();
            s.shrink(n);
            moved += n;
            if (n == 0) break; // container is full
        }
        b.inv().setChanged();
        return moved;
    }

    /** Which category an item sorts into. */
    public static int category(ItemStack s) {
        Item it = s.getItem();
        if (it instanceof TieredItem || it instanceof ArmorItem || it instanceof ProjectileWeaponItem
                || it instanceof ShieldItem || it instanceof TridentItem) return 0;
        if (s.is(Tags.Items.ORES) || s.is(Tags.Items.RAW_MATERIALS) || s.is(Tags.Items.INGOTS) || s.is(Tags.Items.GEMS)
                || s.is(Tags.Items.NUGGETS) || s.is(Tags.Items.STORAGE_BLOCKS) || s.is(Tags.Items.DUSTS)) return 1;
        if (it.isEdible()) return 2;
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(it);
        if (id != null && !id.getNamespace().equals("minecraft")) return 6;
        if (s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS) || s.is(ItemTags.SAPLINGS) || s.is(ItemTags.LEAVES)
                || s.is(ItemTags.FLOWERS) || s.is(Tags.Items.SEEDS) || s.is(Tags.Items.CROPS)) return 3;
        if (s.is(Tags.Items.STRING) || s.is(Tags.Items.BONES) || s.is(Tags.Items.GUNPOWDER) || s.is(Tags.Items.FEATHERS)
                || s.is(Tags.Items.LEATHER) || s.is(Tags.Items.ENDER_PEARLS) || s.is(Tags.Items.RODS)) return 5;
        if (it instanceof BlockItem) return 4;
        return 7;
    }

    /** Sort key: category, then mod (for modded items), then name. */
    public static String sortKey(ItemStack s) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(s.getItem());
        int cat = category(s);
        String ns = id == null ? "" : id.getNamespace();
        String path = id == null ? "" : id.getPath();
        return cat + "|" + (cat == 6 ? ns : "") + "|" + path;
    }

    /** Category label, with the mod name for modded items (so Create gets its own chests). */
    public static String groupName(ItemStack s) {
        int cat = category(s);
        if (cat != 6) return CATEGORY_NAMES[cat];
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(s.getItem());
        String ns = id == null ? "modded" : id.getNamespace();
        return Character.toUpperCase(ns.charAt(0)) + ns.substring(1);
    }

    private Storage() {}

    /** How many of this item are in all your approved chests and storage areas (loaded ones). */
    public static int countInStorage(BotBrain b, net.minecraft.world.item.Item item) {
        int n = 0;
        for (net.minecraft.core.BlockPos c : containers(b)) {
            net.minecraftforge.items.IItemHandler h = WorldScan.handler(b.level(), c, null);
            if (h == null) continue;
            for (int s = 0; s < h.getSlots(); s++) {
                net.minecraft.world.item.ItemStack st = h.getStackInSlot(s);
                if (st.is(item)) n += st.getCount();
            }
        }
        return n;
    }
}
