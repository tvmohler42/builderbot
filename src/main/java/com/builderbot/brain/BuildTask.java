package com.builderbot.brain;

import com.builderbot.BotConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Build a schematic: clear what's in the way, collect materials for the next chunk of
 * blocks (from chests, mining, crafting, machines), place them bottom-up, repeat.
 */
public class BuildTask extends Task {
    /** One block to place; {@code nbt} restores its settings (belt links, filters...). */
    public record Placement(BlockPos pos, BlockState state, @org.jetbrains.annotations.Nullable net.minecraft.nbt.CompoundTag nbt) {
        public Placement(BlockPos pos, BlockState state) { this(pos, state, null); }
    }

    /** How many inventory stacks of materials to collect before placing (leaves room for tools). */
    private static final int STACK_BUDGET = 20;
    /** Piece by piece: only get what the next few blocks need, place them, then get the next. */
    private static final int WINDOW = 24;
    private boolean retriedSkipped, announcedOnce, verified;
    private String verifyNote = "";

    private final String name;
    private final List<Placement> order;

    /** Who's working on which block, shared by every bot on this build so they never do the same block. */
    private record Claim(java.util.UUID who, long time) {}
    private final Map<BlockPos, Claim> claims;
    private final boolean helper;

    /** Another bot joining this build: same blocks, same claims, so they split the work. */
    public BuildTask helperCopy() { return new BuildTask(this); }

    private BuildTask(BuildTask lead) {
        this.name = lead.name;
        this.order = lead.order;
        this.claims = lead.claims;
        this.helper = true;
        this.source = null;
    }

    public String name() { return name; }

    /** How to rebuild this job after a restart (which schematic/machine, where, which way). */
    private net.minecraft.nbt.CompoundTag source;
    public BuildTask withSource(net.minecraft.nbt.CompoundTag src) { this.source = src; return this; }
    /** Decorations (item frames, paintings, armor stands) to put up once every block is in place. */
    private java.util.List<com.builderbot.Schematics.EntitySpawn> decor = java.util.List.of();
    private net.minecraft.world.level.block.Rotation decorRot = net.minecraft.world.level.block.Rotation.NONE;
    private net.minecraft.world.level.block.Mirror decorMir = net.minecraft.world.level.block.Mirror.NONE;
    public BuildTask withDecor(java.util.List<com.builderbot.Schematics.EntitySpawn> d, net.minecraft.world.level.block.Rotation r, net.minecraft.world.level.block.Mirror m) {
        this.decor = d; this.decorRot = r; this.decorMir = m; return this;
    }
    private String placeDecor(BotBrain b) {
        if (decor.isEmpty()) return "";
        int n = com.builderbot.Schematics.spawnEntities(b.level(), decor, decorRot, decorMir);
        decor = java.util.List.of();
        return n > 0 ? " Put up " + n + " item frames, paintings and armor stands." : "";
    }
    @org.jetbrains.annotations.Nullable public net.minecraft.nbt.CompoundTag source() { return source; }

    public int placedCount() { return placed; }

    public float progress() { return order.isEmpty() ? 1F : Math.min(1F, idx / (float) order.size()); }

    /** Before starting: what the whole build needs, what's already on hand, and anything it can't make yet. */
    public String materialReport(BotBrain b) {
        Map<Item, Integer> need = new LinkedHashMap<>();
        for (Placement p : order) {
            if (p.state().isAir() || isFreeHalf(p.state()) || isDone(b, p)) continue;
            Item it = itemFor(b, p);
            if (it != Items.AIR) need.merge(it, 1, Integer::sum);
        }
        if (need.isEmpty()) return "Everything's already in place.";
        int total = 0, have = 0;
        List<String> cant = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : need.entrySet()) {
            total += e.getValue();
            int h = Math.min(e.getValue(), b.count(e.getKey()) + Storage.countInStorage(b, e.getKey()));
            have += h;
            if (h < e.getValue() && !b.bot.isCreativeMode() && cant.size() < 3 && Planner.rank(b, e.getKey()).isEmpty()) {
                cant.add(BotBrain.name(e.getKey()) + " (" + Planner.whyNot(b, e.getKey()) + ")");
            }
        }
        String top = need.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(6)
                .map(e -> e.getValue() + " " + BotBrain.name(e.getKey())).collect(Collectors.joining(", "));
        return "It needs " + total + " blocks: " + top + (need.size() > 6 ? ", and " + (need.size() - 6) + " more kinds" : "")
                + ". You already have " + (total == 0 ? 100 : have * 100 / total) + "% of it."
                + (cant.isEmpty() ? "" : " I can't make these yet (I'll ask my AI brain when I get there): " + String.join("; ", cant) + ".");
    }

    private boolean claimedByOther(BotBrain b, Placement p) {
        Claim c = claims.get(p.pos());
        if (c == null || c.who().equals(b.bot.getUUID())) return false;
        if (b.level().getGameTime() - c.time() >= 400) return false;          // claimed 20 s ago and still not done: take it over
        var other = b.level().getEntity(c.who());                              // that bot is gone (knocked out, removed, unloaded)
        if (!(other instanceof com.builderbot.BuilderBotEntity ob) || !ob.isAlive()) { claims.remove(p.pos()); return false; }
        return true;
    }
    private final Set<Item> skipped = new HashSet<>();
    private final Set<String> badWoods = new HashSet<>();
    private final Set<Item> swapTried = new HashSet<>();

    /**
     * Can't get this material here? Use an equivalent it can get (another wood, another color...) for every block of
     * it in the build, instead of leaving holes. Returns true if it swapped.
     */
    /** Items the rest of this build still needs (so a mid-job storage trip doesn't put them away). */
    public Set<Item> neededItems(BotBrain b) {
        Set<Item> out = new HashSet<>();
        for (int i = idx; i < order.size(); i++) {
            Placement p = order.get(i);
            if (!p.state().isAir()) out.add(itemFor(b, p));
        }
        return out;
    }

    private boolean trySwap(BotBrain b, Item it) {
        if (!(it instanceof net.minecraft.world.item.BlockItem bi) || !swapTried.add(it)) return false;
        net.minecraft.world.level.block.Block from = bi.getBlock();
        net.minecraft.world.level.block.Block to = Substitutes.find(b, from, badWoods);
        if (to == null) return false;
        String fromWood = Substitutes.woodOf(from), toWood = Substitutes.woodOf(to);
        int n = 0;
        for (int i = 0; i < order.size(); i++) {
            Placement p = order.get(i);
            net.minecraft.world.level.block.Block pb = p.state().getBlock();
            net.minecraft.world.level.block.Block nb = null;
            if (pb == from) nb = to;
            else if (fromWood != null && toWood != null && fromWood.equals(Substitutes.woodOf(pb))) nb = Substitutes.inWood(pb, toWood); // keep it all one wood
            if (nb == null) continue;
            order.set(i, new Placement(p.pos(), Substitutes.copyState(p.state(), nb), p.nbt()));
            n++;
        }
        if (n == 0) return false;
        b.say(fromWood != null && toWood != null
                ? "No " + fromWood.replace('_', ' ') + " wood around here, so I'm using " + toWood.replace('_', ' ') + " for the wooden parts."
                : "I can't get " + BotBrain.name(it) + " here, so I'm using " + to.getName().getString() + " instead.");
        return true;
    }

    private int phase = 0; // 0 = materials, 1 = place
    private int idx = 0;
    private int timer = 0;
    private int placed = 0;
    private int unreachable = 0;
    private int verifyRounds = 0;
    private int playerWait = 0;
    /** Blocks that were already built and only needed their settings applied. */
    private final Set<BlockPos> settled = new HashSet<>();
    private final Set<BlockPos> deferred = new HashSet<>();

    private static boolean exposed(BotBrain b, BlockPos q) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            BlockState n = b.level().getBlockState(q.relative(d));
            if (n.isAir() || n.canBeReplaced()) return true;
        }
        return false;
    }
    private Item obtaining;
    private boolean announced;

    private BlockPos breaking;
    private int breakProgress, breakNeed;

    public BuildTask(String name, List<Placement> placements, BotBrain b) {
        this.name = name;
        List<Placement> clears = new ArrayList<>();
        List<Placement> places = new ArrayList<>();
        for (Placement p : placements) (p.state().isAir() ? clears : places).add(p);
        // clear top-down; build bottom-up, solid blocks before things that hang on them (torches, rails...)
        clears.sort(Comparator.comparingInt((Placement p) -> -p.pos().getY()));
        places.sort(Comparator.comparingInt((Placement p) -> p.pos().getY())
                .thenComparingInt(p -> p.state().isCollisionShapeFullBlock(b.level(), p.pos()) ? 0 : 1)
                .thenComparingInt(p -> p.pos().getX())
                .thenComparingInt(p -> (p.pos().getX() & 1) == 0 ? p.pos().getZ() : -p.pos().getZ()));
        this.order = new ArrayList<>(clears);
        this.order.addAll(places);
        this.claims = new java.util.concurrent.ConcurrentHashMap<>();
        this.helper = false;
    }

    @Override
    public boolean announcesOwnResult() { return true; }

    @Override
    public Status tick(BotBrain b) {
        return phase == 0 ? materials(b) : place(b);
    }

    // ------------------------------------------------------------------ materials

    private Status materials(BotBrain b) {
        Boolean ok = takeChildResult();
        if (ok != null && !ok && obtaining != null) {
            if (!trySwap(b, obtaining)) {
                skipped.add(obtaining);
                b.say("Skipping " + BotBrain.name(obtaining) + " blocks: " + b.lastFailure);
            }
        }
        obtaining = null;

        Map<Item, Integer> bill = nextBill(b);
        for (Map.Entry<Item, Integer> e : bill.entrySet()) {
            if (b.count(e.getKey()) < e.getValue()) {
                if (!announced && !announcedOnce) {
                    announced = true;
                    announcedOnce = true;
                    b.say("Building it piece by piece: getting " + bill.entrySet().stream().limit(4)
                            .map(x -> x.getValue() + " " + BotBrain.name(x.getKey())).collect(Collectors.joining(", "))
                            + (bill.size() > 4 ? ", ..." : "") + " for the first part, then I'll fetch the rest as I go.");
                }
                // no way to get it here at all? swap in something equivalent first (no waiting on the AI)
                if (!b.bot.isCreativeMode() && Planner.costOf(b, e.getKey()) >= Planner.INF && trySwap(b, e.getKey())) return Status.RUNNING;
                obtaining = e.getKey();
                if (!b.push(new ObtainTask(e.getKey(), e.getValue()))) { skipped.add(e.getKey()); obtaining = null; }
                return Status.RUNNING;
            }
        }
        announced = false;
        phase = 1;
        return Status.RUNNING;
    }

    /** Materials for the next stretch of blocks, capped so it fits in the bot's inventory. */
    private Map<Item, Integer> nextBill(BotBrain b) {
        Map<Item, Integer> bill = new LinkedHashMap<>();
        int stacks = 0, looked = 0;
        for (int i = idx; i < order.size(); i++) {
            Placement p = order.get(i);
            if (p.state().isAir() || isFreeHalf(p.state())) continue;
            Item it = itemFor(b, p);
            if (it == Items.AIR || skipped.contains(it) || isDone(b, p) || claimedByOther(b, p)) continue;
            if (++looked > WINDOW && !b.bot.isCreativeMode()) break; // just the next few blocks
            int prev = bill.getOrDefault(it, 0);
            int max = new ItemStack(it).getMaxStackSize();
            int newStacks = stacks - ceilDiv(prev, max) + ceilDiv(prev + 1, max);
            if (newStacks > STACK_BUDGET) break;
            stacks = newStacks;
            bill.put(it, prev + 1);
        }
        return bill;
    }

    private static int ceilDiv(int a, int b) { return (a + b - 1) / b; }

    // ------------------------------------------------------------------ placing

    private Status place(BotBrain b) {
        // skip everything that's already right
        int guard = 0;
        while (idx < order.size() && guard++ < 1024) {
            Placement p = order.get(idx);
            if (isDone(b, p) && p.nbt() != null && settled.add(p.pos())) Blueprints.apply(b.level(), p.pos(), p.state(), p.nbt()); // already there: just set it up
            if (isDone(b, p) || shouldSkip(b, p) || claimedByOther(b, p)) { idx++; continue; }
            break;
        }
        if (idx >= order.size() && helper) {
            b.say("Done helping build " + name + " (" + placed + " blocks placed by me).");
            return Status.DONE;
        }
        if (idx >= order.size() && !skipped.isEmpty() && !retriedSkipped) {
            retriedSkipped = true; // one more go at anything skipped (things may have changed, or the AI can help now)
            b.say("Going back for the parts I skipped: " + skipped.stream().map(BotBrain::name).collect(Collectors.joining(", ")) + ".");
            skipped.clear();
            idx = 0;
            phase = 0;
            return Status.RUNNING;
        }
        if (idx >= order.size() && !verified && !helper) { // check the finished build against the plan
            verified = true;
            int wrongBlock = 0, wrongTurn = 0, refilled = 0;
            java.util.List<String> eg = new ArrayList<>();
            for (Placement p : order) {
                if (p.state().isAir()) { // should be empty: sand/gravel/water may have fallen or flowed back in
                    BlockState cur = b.level().getBlockState(p.pos());
                    if (!cur.isAir() && !cur.canBeReplaced() && cur.getDestroySpeed(b.level(), p.pos()) >= 0) refilled++;
                    continue;
                }
                if (isFreeHalf(p.state()) || skipped.contains(itemFor(b, p))) continue;
                BlockState cur = b.level().getBlockState(p.pos());
                if (cur.getBlock() != p.state().getBlock()) {
                    wrongBlock++;
                    if (eg.size() < 3) eg.add(BotBrain.name(itemFor(b, p)) + " at " + p.pos().toShortString());
                } else if (!cur.equals(p.state())) {
                    b.level().setBlock(p.pos(), p.state(), 3); // turned the wrong way (or a setting differs): fix it
                    Blueprints.apply(b.level(), p.pos(), p.state(), p.nbt());
                    wrongTurn++;
                }
            }
            verifyNote = wrongBlock == 0 ? " Checked it against the plan: every block is right" + (wrongTurn > 0 ? " (I turned " + wrongTurn + " the right way)." : ".")
                    : " Checked it against the plan: " + wrongBlock + " block(s) still missing or wrong, e.g. " + String.join(", ", eg) + ".";
            if (refilled > 0 && verifyRounds++ < 4) { // things fell back in: clear them again, then check again
                verified = false; idx = 0; phase = 0; return Status.RUNNING;
            }
            if (wrongBlock > 0 && !retriedSkipped) { retriedSkipped = true; idx = 0; phase = 0; return Status.RUNNING; }
        }
        if (idx >= order.size()) {
            String extra = skipped.isEmpty() ? "" : " Skipped: " + skipped.stream().map(BotBrain::name).collect(Collectors.joining(", ")) + ".";
            if (unreachable > 0) extra += " " + unreachable + " spots were out of reach.";
            b.say("Finished building " + name + " (" + placed + " blocks placed)." + extra + verifyNote + placeDecor(b));
            return Status.DONE;
        }
        if (guard >= 1024) return Status.RUNNING;

        Placement p = order.get(idx);
        BlockState cur = b.level().getBlockState(p.pos());
        // a block to remove that's sealed in on every side (buried in rock): do it last, the rest may open it up
        if (!helper && p.state().isAir() && !cur.isAir() && !exposed(b, p.pos()) && deferred.add(p.pos()) && idx < order.size() - 1) {
            order.add(order.remove(idx));
            return Status.RUNNING;
        }
        claims.put(p.pos(), new Claim(b.bot.getUUID(), b.level().getGameTime())); // mine: other bots take the next ones

        int a = b.approach(p.pos(), 5.0);
        if (a == BotBrain.MOVING) return Status.RUNNING;
        if (a == BotBrain.FAILED) { unreachable++; idx++; return Status.RUNNING; }

        // something in the way? break it first
        if (!cur.isAir() && !cur.canBeReplaced()) {
            if (!p.pos().equals(breaking)) {
                breaking = p.pos();
                breakProgress = 0;
                breakNeed = b.mineTicks(cur, p.pos(), b.bestTool(cur));
                if (breakNeed < 0) { idx++; breaking = null; return Status.RUNNING; }
                breakNeed = Math.max(2, breakNeed / 3); // clearing is quicker than careful mining
            }
            ItemStack tool = b.bestTool(cur);
            if (!tool.isEmpty()) b.showInHand(tool);
            if (breakProgress % 4 == 0) b.bot.swing(InteractionHand.MAIN_HAND);
            b.level().destroyBlockProgress(b.bot.getId(), p.pos(), Math.min(9, breakProgress * 10 / breakNeed));
            if (++breakProgress >= breakNeed) {
                b.breakBlock(p.pos(), tool);
                breaking = null;
                if (p.state().isAir()) idx++;
            }
            return Status.RUNNING;
        }

        if (p.state().isAir()) { idx++; return Status.RUNNING; }

        int delay = BotConfig.PLACE_DELAY.get();
        if (b.bot.hasCard("builder")) delay = Math.max(1, delay / 2); // Builder Card: twice as fast
        if (++timer < delay) return Status.RUNNING;
        timer = 0;

        boolean free = isFreeHalf(p.state());
        Item item = itemFor(b, p);
        if (!free && b.count(item) < 1) { phase = 0; return Status.RUNNING; } // ran out - restock

        // never build a block into someone: other bots get nudged out (else they dig out and waste it), players are waited for
        net.minecraft.world.phys.AABB spot = new net.minecraft.world.phys.AABB(p.pos());
        for (com.builderbot.BuilderBotEntity o : b.level().getEntitiesOfClass(com.builderbot.BuilderBotEntity.class, spot))
            if (o != b.bot) o.botBrain().moveOutOf(p.pos());
        if (!p.state().getCollisionShape(b.level(), p.pos()).isEmpty()
                && !b.level().getEntitiesOfClass(net.minecraft.world.entity.player.Player.class, spot, pl -> !pl.isSpectator()).isEmpty()) {
            if (++playerWait < 60) return Status.RUNNING;
            playerWait = 0; idx++; return Status.RUNNING; // come back to it on the final check
        }
        playerWait = 0;
        b.moveOutOf(p.pos());
        b.level().setBlock(p.pos(), p.state(), 3);
        b.bot.useEnergy(com.builderbot.BotConfig.ENERGY_ACTION.get());
        Blueprints.apply(b.level(), p.pos(), p.state(), p.nbt());
        if (!free) {
            b.remove(item, 1);
            b.showInHand(new ItemStack(item));
        }
        SoundType st = p.state().getSoundType();
        b.level().playSound(null, p.pos(), st.getPlaceSound(), SoundSource.BLOCKS, (st.getVolume() + 1.0F) / 2.0F, st.getPitch() * 0.8F);
        b.bot.swing(InteractionHand.MAIN_HAND);
        placed++;
        b.bot.stat("blocks_placed", 1);
        idx++;
        return Status.RUNNING;
    }

    private boolean isDone(BotBrain b, Placement p) {
        BlockState cur = b.level().getBlockState(p.pos());
        if (p.state().isAir()) return cur.isAir() || cur.canBeReplaced() || !BotConfig.CLEAR_BUILD_AREA.get();
        return cur.getBlock() == p.state().getBlock();
    }

    private boolean shouldSkip(BotBrain b, Placement p) {
        BlockState target = p.state();
        BlockState cur = b.level().getBlockState(p.pos());
        if (!com.builderbot.Protection.botMayEdit(b.level(), p.pos(), b.bot)) return true; // someone else's protected area
        // never smash chests/machines that are in the way
        if (!cur.isAir() && !cur.canBeReplaced() && cur.hasBlockEntity()) return true;
        if (!cur.isAir() && !cur.canBeReplaced() && !BotConfig.CLEAR_BUILD_AREA.get()) return true;
        if (target.isAir()) return false;
        if (isFreeHalf(target)) return false;
        Item it = itemFor(b, p);
        return it == Items.AIR || skipped.contains(it); // fluids, technical blocks, unobtainable stuff
    }

    /** The item a block is placed from (falls back to its pick-block item, e.g. belts use a Belt Connector). */
    private static Item itemFor(BotBrain b, Placement p) {
        Item it = p.state().getBlock().asItem();
        if (it != Items.AIR) return it;
        try {
            return p.state().getBlock().getCloneItemStack(b.level(), p.pos(), p.state()).getItem();
        } catch (Exception e) {
            return Items.AIR;
        }
    }

    /**
     * Placed without using an item: top halves of doors and tall plants, bed heads, water sources and bubble columns (water elevators)
     * (water is renewable), and belt pieces after the first (one Belt Connector makes a whole belt).
     */
    private static boolean isFreeHalf(BlockState st) {
        if (st.is(net.minecraft.world.level.block.Blocks.WATER) || st.is(net.minecraft.world.level.block.Blocks.LAVA)
                || st.is(net.minecraft.world.level.block.Blocks.BUBBLE_COLUMN)
                || st.is(net.minecraft.world.level.block.Blocks.FIRE) || st.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)) return true;
        net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(st.getBlock());
        if (id != null && id.toString().equals("create:belt")) {
            for (net.minecraft.world.level.block.state.properties.Property<?> prop : st.getProperties()) {
                if (prop.getName().equals("part")) return !String.valueOf(st.getValue(prop)).equalsIgnoreCase("start");
            }
        }
        if (st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return true;
        return st.hasProperty(BlockStateProperties.BED_PART) && st.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD;
    }

    @Override
    public void onRemoved(BotBrain b) {
        if (breaking != null) b.level().destroyBlockProgress(b.bot.getId(), breaking, -1);
    }

    @Override
    public String describe() {
        return "Build " + name + " (" + Math.min(idx, order.size()) + "/" + order.size() + ")";
    }
}
