package com.builderbot;

import com.builderbot.brain.BotBrain;
import com.builderbot.brain.LearnedMachine;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class BuilderBotEntity extends PathfinderMob {
    /** As big as 12 chests (324 slots), shown 54 at a time. */
    public static final int INVENTORY_SIZE = 324, PAGES = INVENTORY_SIZE / InventoryPage.SIZE;
    private final SimpleContainer inventory = new SimpleContainer(INVENTORY_SIZE);
    private int lastPage = -1;
    private long lastPageAt;

    /** Show one page (0-based) of the inventory to a player. */
    public void openInventory(Player player, int page) {
        int pg = Math.floorMod(page, PAGES);
        lastPage = pg;
        lastPageAt = level().getGameTime();
        int used = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) if (!inventory.getItem(i).isEmpty()) used++;
        Component title = Component.literal(getName().getString() + " - page " + (pg + 1) + "/" + PAGES + " (" + used + "/" + INVENTORY_SIZE + " slots used)");
        player.openMenu(new SimpleMenuProvider((id2, playerInv, p) -> ChestMenu.sixRows(id2, playerInv, new InventoryPage(inventory, pg)), title));
    }
    private BotBrain botBrain = new BotBrain(this);

    private UUID owner;
    private BlockPos home;
    private ResourceKey<Level> homeDim = Level.OVERWORLD;
    private BlockPos pendingGrave;
    // roleplay (skits): role key, who the case is against, quiet mode, and the spot it stays at
    private String role = "", roleTarget = "";
    private boolean roleQuiet = false;
    @Nullable private BlockPos rolePost;
    public String getRole() { return role; }
    public String getRoleTarget() { return roleTarget; }
    public void setRole(String r, String target) { role = r == null ? "" : r; roleTarget = target == null ? "" : target; }
    public boolean isRoleQuiet() { return roleQuiet; }
    public void setRoleQuiet(boolean q) { roleQuiet = q; }
    @Nullable public BlockPos getPost() { return rolePost; }
    public void setPost(@Nullable BlockPos p) { rolePost = p == null ? null : p.immutable(); }
    private int energy = -1; // -1 = never saved (a bot from before 9.9): starts fully charged          // set when knocked out; handled next tick
    private ResourceKey<Level> pendingGraveDim;
    private boolean pendingWakeUp;
    private final Map<String, List<BlockPos>> farms = new LinkedHashMap<>();
    private int autoCollectMinutes;
    public long lastAutoCollect;
    private final Map<String, LearnedMachine> machines = new LinkedHashMap<>();
    private final Map<String, LearnedMachine> previousMachines = new LinkedHashMap<>(); // backups for "undo"
    private int autoCareMinutes;
    public long lastAutoCare;
    private final Map<String, com.builderbot.brain.Fields.Ranch> ranches = new LinkedHashMap<>();
    private final Map<String, com.builderbot.brain.Fields.CropFarm> cropFarms = new LinkedHashMap<>();
    private final List<BlockPos> armory = new ArrayList<>();
    private final List<BlockPos> chests = new ArrayList<>(); // the only storage it may use
    private final Map<UUID, String> trusted = new LinkedHashMap<>(); // other players it also listens to
    private boolean guarding; // patrol protected areas: push out intruders, fight monsters
    private boolean autopilot; // look after everything on its own
    private final List<com.builderbot.brain.Storage.Zone> zones = new ArrayList<>(); // storage areas drawn with the remote
    private int autoFarmMinutes;
    public long lastAutoFarm;
    private boolean autoFood = true;
    public long lastAutoFood;

    public BuilderBotEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setDropChance(EquipmentSlot.MAINHAND, 0.0F); // the held item is only a display copy
        setMaxUpStep(1.0F); // walks up blocks without having to jump
        if (getNavigation() instanceof net.minecraft.world.entity.ai.navigation.GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            nav.setCanPassDoors(true);
            nav.setCanFloat(true); // plan paths that swim across water instead of getting stuck bobbing in it
            nav.setMaxVisitedNodesMultiplier(4.0F); // search harder for a way around things before giving up
        }
        // water is fine to cross (a little slower than land); still keeps away from lava, fire and cactus
        setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.WATER, 1.5F);
        setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.WATER_BORDER, 0.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HP)
                .add(Attributes.MOVEMENT_SPEED, 0.34D)
                .add(Attributes.FOLLOW_RANGE, 64.0D)
                .add(Attributes.ATTACK_DAMAGE, ATTACK)
                .add(Attributes.ATTACK_KNOCKBACK, 1.5D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.ARMOR, 20.0D)
                .add(Attributes.ARMOR_TOUGHNESS, 12.0D);
    }

    /** Starting stats; upgrades add to them. */
    public static final double MAX_HP = 60.0D, ATTACK = 6.0D;
    public static final int MAX_LEVEL = 5;

    private int armorLevel, strengthLevel;

    /** Every bot that's loaded right now, so world events (a block broken anywhere) can reach them. */
    public static final java.util.Set<BuilderBotEntity> LOADED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        if (!level().isClientSide) synchronized (LOADED) { LOADED.add(this); }
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        synchronized (LOADED) { LOADED.remove(this); }
    }

    // ---- upgrade cards: slots grow with armor level (1 to start, 6 at most)
    private final java.util.List<String> cards = new java.util.ArrayList<>();
    public java.util.List<String> getCards() { return cards; }
    public boolean hasCard(String type) { return cards.contains(type); }
    public int cardSlots() { return Math.min(6, 1 + armorLevel); }

    private boolean installCard(Player player, ItemStack held) {
        if (!(held.getItem() instanceof UpgradeCardItem card)) return false;
        String nm = held.getHoverName().getString();
        if (cards.contains(card.type)) { botBrain.say("I already have the " + nm + "."); return true; }
        if (cards.size() >= cardSlots()) {
            botBrain.say("All my card slots are full (" + cardSlots() + "; upgrading my armor gives me more). Take one out with \"/bot cards remove <card>\".");
            return true;
        }
        cards.add(card.type);
        if (!player.isCreative()) held.shrink(1);
        applyStats();
        level().playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_NETHERITE, net.minecraft.sounds.SoundSource.NEUTRAL, 1F, 1.3F);
        botBrain.say("Installed the " + nm + " (" + cards.size() + "/" + cardSlots() + " slots).");
        return true;
    }

    public boolean removeCard(String type, Player to) {
        if (!cards.remove(type)) return false;
        applyStats();
        var item = BuilderBotMod.CARDS.get(type);
        if (item != null) {
            ItemStack st = new ItemStack(item.get());
            if (!to.getInventory().add(st)) to.drop(st, false);
        }
        return true;
    }

    // ---- looks: which robot skin it wears (synced to players so they see it)
    private static final net.minecraft.network.syncher.EntityDataAccessor<String> SKIN =
            net.minecraft.network.syncher.SynchedEntityData.defineId(BuilderBotEntity.class, net.minecraft.network.syncher.EntityDataSerializers.STRING);
    /** Someone is inside driving it (mech suit). False with someone inside = autopilot: it drives, they ride along. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> PILOTED =
            net.minecraft.network.syncher.SynchedEntityData.defineId(BuilderBotEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);

    public boolean isPiloted() { return this.entityData.get(PILOTED) && getFirstPassenger() instanceof Player; }
    public void setPiloted(boolean on) { this.entityData.set(PILOTED, on); }

    /** The player inside, if any. */
    @Nullable
    public Player pilot() { return getFirstPassenger() instanceof Player p ? p : null; }

    // ---- mech suit: you sit inside its body, your eyes at its eyes
    @Override
    public double getPassengersRidingOffset() { return 0.35D; } // cancels the player's own -0.35: same height as the bot

    @Override
    protected boolean canAddPassenger(net.minecraft.world.entity.Entity e) { return getPassengers().isEmpty() && e instanceof Player; }

    @Override
    @Nullable
    public LivingEntity getControllingPassenger() {
        return this.entityData.get(PILOTED) && getFirstPassenger() instanceof Player p ? p : null;
    }

    @Override
    protected void tickRidden(Player p, net.minecraft.world.phys.Vec3 input) {
        super.tickRidden(p, input);
        setYRot(p.getYRot());
        yRotO = getYRot();
        setXRot(p.getXRot() * 0.5F);
        yBodyRot = yHeadRot = getYRot();
        // jetpack: look up and walk forward to take off; look down to come back down
        boolean forward = p.zza > 0;
        if (com.builderbot.BotConfig.ALLOW_FLIGHT.get() && forward && (p.getXRot() < -25F || isNoGravity() && !onGround())) {
            setNoGravity(true);
            fallDistance = 0;
            net.minecraft.world.phys.Vec3 look = p.getLookAngle();
            double sp = com.builderbot.BotConfig.FLIGHT_SPEED.get();
            setDeltaMovement(look.scale(sp));
            if (onGround() && p.getXRot() > 10F) setNoGravity(false); // landed
            if (level().isClientSide && tickCount % 2 == 0)
                level().addParticle(net.minecraft.core.particles.ParticleTypes.FLAME, getX(), getY(), getZ(), 0, -0.05, 0);
        } else if (isNoGravity()) {
            setNoGravity(false); // let go of forward: drop gently
            fallDistance = 0;
        }
    }

    @Override
    protected net.minecraft.world.phys.Vec3 getRiddenInput(Player p, net.minecraft.world.phys.Vec3 input) {
        float strafe = p.xxa * 0.6F, fwd = p.zza;
        if (fwd < 0) fwd *= 0.5F;
        return new net.minecraft.world.phys.Vec3(strafe, 0, fwd);
    }

    @Override
    protected float getRiddenSpeed(Player p) {
        return (float) getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
    }

    @Override
    protected void removePassenger(net.minecraft.world.entity.Entity e) {
        super.removePassenger(e);
        setPiloted(false);
        setNoGravity(false);
        fallDistance = 0;
    }

    @Override
    public net.minecraft.world.phys.Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        net.minecraft.core.Direction side = getDirection().getClockWise();
        for (net.minecraft.core.Direction d : new net.minecraft.core.Direction[]{side, side.getOpposite(), getDirection().getOpposite(), getDirection()}) {
            net.minecraft.world.phys.Vec3 v = net.minecraft.world.entity.vehicle.DismountHelper.findSafeDismountLocation(passenger.getType(), level(), blockPosition().relative(d), true);
            if (v != null) return v;
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    /** Skins and the armor level that unlocks each. */
    public static final String[] SKINS = {"classic", "copper", "iron", "gold", "diamond", "netherite"};
    public static final int[] SKIN_LEVEL = {0, 0, 1, 2, 3, 5};

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(SKIN, "classic");
        this.entityData.define(PILOTED, false);
    }

    public String getSkin() { return this.entityData.get(SKIN); }
    public void setSkin(String s) { this.entityData.set(SKIN, s); }

    public boolean skinUnlocked(String s) {
        for (int i = 0; i < SKINS.length; i++) if (SKINS[i].equals(s)) return armorLevel >= SKIN_LEVEL[i];
        return false;
    }
    public int getArmorLevel() { return armorLevel; }
    public int getStrengthLevel() { return strengthLevel; }

    /** What each upgrade level costs (armor: health, defense; strength: damage). Level 5 is stronger than an iron golem. */
    public static final net.minecraft.world.item.Item[] ARMOR_COST_ITEM = {Items.IRON_BLOCK, Items.GOLD_BLOCK, Items.DIAMOND, Items.DIAMOND_BLOCK, Items.NETHERITE_INGOT};
    public static final int[] ARMOR_COST_COUNT = {4, 4, 8, 3, 4};
    public static final net.minecraft.world.item.Item[] STRENGTH_COST_ITEM = {Items.REDSTONE_BLOCK, Items.IRON_BLOCK, Items.DIAMOND, Items.DIAMOND_BLOCK, Items.NETHERITE_INGOT};
    public static final int[] STRENGTH_COST_COUNT = {4, 6, 8, 2, 2};

    /** Set stats from the upgrade levels: armor 5 = 300 health, full armor, no knockback; strength 5 = 25 damage. */
    public void applyStats() {
        double hp = MAX_HP + armorLevel * 48.0D;
        setBase(Attributes.MAX_HEALTH, hp);
        setBase(Attributes.ARMOR, 10.0D + armorLevel * 2.0D);
        setBase(Attributes.ARMOR_TOUGHNESS, 4.0D + armorLevel * 1.6D);
        setBase(Attributes.KNOCKBACK_RESISTANCE, Math.min(1.0D, 0.3D + armorLevel * 0.14D));
        setBase(Attributes.ATTACK_DAMAGE, ATTACK + strengthLevel * 3.8D);
        setBase(Attributes.ATTACK_KNOCKBACK, 0.5D + strengthLevel * 0.2D);
        setBase(Attributes.MOVEMENT_SPEED, cards.contains("speed") ? 0.34D * 1.3D : 0.34D);
        if (getHealth() > getMaxHealth()) setHealth(getMaxHealth());
    }

    private void setBase(net.minecraft.world.entity.ai.attributes.Attribute a, double v) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance i = getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    /** Raise a track one level (armor or strength). Returns the new level, or -1 if it's maxed. */
    public int upgrade(boolean armor) {
        if (armor ? armorLevel >= MAX_LEVEL : strengthLevel >= MAX_LEVEL) return -1;
        if (armor) armorLevel++; else strengthLevel++;
        applyStats();
        if (armor) {
            setHealth(getMaxHealth());
            for (int i = 0; i < SKINS.length; i++) if (SKIN_LEVEL[i] == armorLevel && armorLevel > 0) {
                botBrain.say("New look unlocked: the " + SKINS[i] + " skin! Say \"skin " + SKINS[i] + "\" to wear it.");
            }
        }
        level().playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.ANVIL_USE, net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 1.2F);
        if (level() instanceof net.minecraft.server.level.ServerLevel sl) {
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 1, getZ(), 20, 0.4, 0.6, 0.4, 0.0);
        }
        return armor ? armorLevel : strengthLevel;
    }

    private boolean tryUpgradeFromHand(Player player, ItemStack held) {
        for (int t = 0; t < 2; t++) {
            boolean armor = t == 0;
            int lv = armor ? armorLevel : strengthLevel;
            if (lv >= MAX_LEVEL) continue;
            net.minecraft.world.item.Item it = (armor ? ARMOR_COST_ITEM : STRENGTH_COST_ITEM)[lv];
            int n = (armor ? ARMOR_COST_COUNT : STRENGTH_COST_COUNT)[lv];
            if (!held.is(it)) continue;
            if (held.getCount() < n && !player.isCreative()) {
                player.sendSystemMessage(Component.literal("[" + getName().getString() + "] I need " + n + " " + it.getDescription().getString()
                        + " for " + (armor ? "armor" : "strength") + " level " + (lv + 1) + ". You're holding " + held.getCount() + ".").withStyle(net.minecraft.ChatFormatting.YELLOW));
                return true;
            }
            if (!player.isCreative()) held.shrink(n);
            int now = upgrade(armor);
            player.sendSystemMessage(Component.literal("[" + getName().getString() + "] " + (armor ? "Armor" : "Strength") + " upgraded to level " + now
                    + "! " + upgradeSummary()).withStyle(net.minecraft.ChatFormatting.GREEN));
            return true;
        }
        return false;
    }

    public String upgradeSummary() {
        return "Armor level " + armorLevel + "/" + MAX_LEVEL + " (" + (int) getMaxHealth() + " health, " + (int) getArmorValue() + " armor)"
                + nextCost(true) + ". Strength level " + strengthLevel + "/" + MAX_LEVEL + " ("
                + (int) getAttributeValue(Attributes.ATTACK_DAMAGE) + " damage a hit)" + nextCost(false) + ".";
    }

    public String nextCost(boolean armor) {
        int lv = armor ? armorLevel : strengthLevel;
        if (lv >= MAX_LEVEL) return ", maxed";
        net.minecraft.world.item.Item it = (armor ? ARMOR_COST_ITEM : STRENGTH_COST_ITEM)[lv];
        int n = (armor ? ARMOR_COST_COUNT : STRENGTH_COST_COUNT)[lv];
        return ", next: " + n + " " + it.getDescription().getString();
    }

    @Override
    public boolean fireImmune() { return armorLevel >= 3; } // armor level 3+: lava and fire don't hurt it

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new net.minecraft.world.entity.ai.goal.OpenDoorGoal(this, true));
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(9, new RandomLookAroundGoal(this));
    }

    // ------------------------------------------------------------------ accessors

    public SimpleContainer getInventory() { return inventory; }
    public BotBrain botBrain() { return botBrain; }
    @Nullable public UUID getOwner() { return owner; }
    public void setOwner(UUID owner) { this.owner = owner; }
    public boolean hasHome() { return home != null; }
    public BlockPos getHome() { return home != null ? home : blockPosition(); }
    private final com.builderbot.brain.Survival survival = new com.builderbot.brain.Survival();
    public com.builderbot.brain.Survival survival() { return survival; }

    public void setHome(BlockPos home) { this.home = home.immutable(); this.homeDim = level().dimension(); }
    public ResourceKey<Level> getHomeDim() { return homeDim; }
    public Map<String, List<BlockPos>> getFarms() { return farms; }
    public int getAutoCollectMinutes() { return autoCollectMinutes; }
    public void setAutoCollectMinutes(int m) { autoCollectMinutes = Math.max(0, m); }
    public Map<String, LearnedMachine> getMachines() { return machines; }
    private final Map<String, String> schematicMachines = new LinkedHashMap<>(); // machine name -> schematic file
    public Map<String, String> getSchematicMachines() { return schematicMachines; }
    public Map<String, LearnedMachine> getPreviousMachines() { return previousMachines; }
    public Map<String, com.builderbot.brain.Fields.Ranch> getRanches() { return ranches; }
    public Map<String, com.builderbot.brain.Fields.CropFarm> getCropFarms() { return cropFarms; }
    public List<BlockPos> getArmory() { return armory; }
    public List<BlockPos> getChests() { return chests; }
    public List<com.builderbot.brain.Storage.Zone> getZones() { return zones; }

    public Map<UUID, String> getTrusted() { return trusted; }
    public boolean isGuarding() { return guarding; }

    /** Creative: takes what it needs from the creative menu. Survival (default): mines, crafts and collects everything. */
    private boolean creativeMode;
    // things you told it to remember, your safety rules, the job queue, history, stats, and explosion damage to fix
    /** Its shop: sells {@code count} of {@code item} for {@code priceCount} of {@code price}, from its own inventory. */
    public record Listing(net.minecraft.world.item.Item item, int count, net.minecraft.world.item.Item price, int priceCount) {}
    private final List<Listing> shop = new ArrayList<>();
    public List<Listing> getShop() { return shop; }

    private final Map<String, BlockPos> places = new LinkedHashMap<>(); // structures it scouted
    public Map<String, BlockPos> getPlaces() { return places; }
    private final List<String> notes = new ArrayList<>();
    public List<String> getNotes() { return notes; }
    private final Map<net.minecraft.world.item.Item, Integer> reserved = new LinkedHashMap<>(); // never go below this many (-1 = never use)
    public Map<net.minecraft.world.item.Item, Integer> getReserved() { return reserved; }
    private final List<String> queue = new ArrayList<>();
    public List<String> getQueue() { return queue; }
    private final List<String> history = new ArrayList<>();
    public List<String> getHistory() { return history; }
    private final Map<String, Long> stats = new LinkedHashMap<>();
    public Map<String, Long> getStats() { return stats; }
    public void stat(String key, long add) { stats.merge(key, add, Long::sum); }
    private String biggestBuild = "";
    public String getBiggestBuild() { return biggestBuild; }
    public void setBiggestBuild(String s) { biggestBuild = s; }
    private String personality = "normal";
    public String getPersonality() { return personality; }
    public void setPersonality(String p) { personality = p; }
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> repairs = new LinkedHashMap<>();
    public Map<BlockPos, net.minecraft.world.level.block.state.BlockState> getRepairs() { return repairs; }

    private final Map<net.minecraft.world.item.Item, Integer> keepStocked = new LinkedHashMap<>();
    public Map<net.minecraft.world.item.Item, Integer> getKeepStocked() { return keepStocked; }
    private boolean dailyRoutine;
    public boolean isDailyRoutine() { return dailyRoutine; }
    public void setDailyRoutine(boolean on) { dailyRoutine = on; }

    public boolean isCreativeMode() { return creativeMode && BotConfig.ALLOW_CREATIVE.get(); }
    public void setCreativeMode(boolean on) { creativeMode = on; }
    public boolean isAutopilot() { return autopilot; }
    public void setAutopilot(boolean on) { autopilot = on; }
    public void setGuarding(boolean on) { guarding = on; }

    /** The owner, players the owner trusts, and server ops can give orders. A bot with no owner yet belongs to whoever uses it first. */
    public boolean canControl(Player p) {
        return owner == null || owner.equals(p.getUUID()) || trusted.containsKey(p.getUUID()) || p.hasPermissions(2);
    }

    /** Only the owner (or an op) decides who else it listens to. */
    public boolean isOwner(Player p) {
        return owner == null || owner.equals(p.getUUID()) || p.hasPermissions(2);
    }
    public int getAutoFarmMinutes() { return autoFarmMinutes; }
    public void setAutoFarmMinutes(int m) { autoFarmMinutes = Math.max(0, m); }
    public boolean isAutoFood() { return autoFood; }
    public void setAutoFood(boolean on) { autoFood = on; }
    public int getAutoCareMinutes() { return autoCareMinutes; }
    public void setAutoCareMinutes(int m) { autoCareMinutes = Math.max(0, m); }

    // ------------------------------------------------------------------ behaviour

    /** Placed from the spawn item: remember home, and give the player a phone linked to this bot. */
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason,
                                        @Nullable SpawnGroupData data, @Nullable CompoundTag tag) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, reason, data, tag);
        applyStats();
        setHealth(getMaxHealth());
        home = blockPosition();
        homeDim = level().dimension();
        if (reason == MobSpawnType.SPAWN_EGG) {
            Player p = level().getNearestPlayer(this, 8.0D);
            if (p != null) {
                owner = p.getUUID();
                ItemStack remote = new ItemStack(BuilderBotMod.REMOTE.get());
                BotRemoteItem.link(remote, this);
                if (!p.getInventory().add(remote)) p.drop(remote, false);
                ItemStack guide = GuideBook.create();
                if (!p.getInventory().add(guide)) p.drop(guide, false);
                p.sendSystemMessage(Component.literal("[Builder Bot] Hi! Here's my remote and a guide book. Right-click with the remote to give me orders. Start by showing me which chests I can use!"));
            }
        }
        return result;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (tickCount % 20 == 0 && getHealth() < getMaxHealth()) heal((getLastHurtByMob() == null ? 1.0F : 0.5F) * (1 + armorLevel * 0.5F)); // self-repair
        if (tickCount % 10 == 0) showAreas();
        if (tickCount % 100 == 7) RemoteReach.note(this); // remember where it is, so remotes reach it from anywhere
        if (tickCount % 8 == 0) showProblems();
        if (pendingWakeUp) {
            wakeUpAtHome();
            return;
        }
        botBrain.tick();
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(held.getItem());
        boolean client = level().isClientSide;
        if (!client && !canControl(player)) {
            player.sendSystemMessage(Component.literal("[" + getName().getString() + "] Sorry, I only take orders from my owner and the people they trust."));
            return InteractionResult.FAIL;
        }

        // Fuel by hand: coal, charcoal, redstone, blaze rods or lava charge the battery
        if (energyOn() && !player.isShiftKeyDown() && ChargingDockBlockEntity.fuelValue(held) > 0 && getEnergy() < energyMax() * 0.95) {
            if (!client) {
                setEnergy(getEnergy() + ChargingDockBlockEntity.fuelValue(held) / 2); // half as good as a dock
                if (!player.getAbilities().instabuild) {
                    if (held.is(net.minecraft.world.item.Items.LAVA_BUCKET)) player.setItemInHand(hand, new ItemStack(net.minecraft.world.item.Items.BUCKET));
                    else held.shrink(1);
                }
                player.sendSystemMessage(Component.literal("[" + getName().getString() + "] Thanks! Battery at " + energyPercent() + "%."));
            }
            return InteractionResult.sidedSuccess(client);
        }

        // Remote: link it to this bot
        if (held.is(BuilderBotMod.REMOTE.get())) {
            if (!client) {
                String me = getName().getString();
                java.util.Map<UUID, String> already = BotRemoteItem.bots(held);
                if (player.isShiftKeyDown()) {
                    if (BotRemoteItem.unlink(held, getUUID()))
                        player.sendSystemMessage(Component.literal("[Remote] Unlinked " + me + ". " + (already.size() - 1) + " bot(s) left on this remote."));
                    else player.sendSystemMessage(Component.literal("[Remote] " + me + " isn't linked to this remote."));
                    return InteractionResult.SUCCESS;
                }
                if (owner == null) owner = player.getUUID();
                if (already.containsKey(getUUID())) {
                    BotRemoteItem.link(held, this);
                    BotRemoteItem.setAll(held, false);
                    player.sendSystemMessage(Component.literal("[Remote] Now controlling only " + me + "."
                            + (already.size() > 1 ? " Open the remote and press the mode button to control all " + already.size() + " again." : "")));
                } else {
                    BotRemoteItem.link(held, this);
                    int n = BotRemoteItem.bots(held).size();
                    player.sendSystemMessage(Component.literal(n == 1 ? "[Builder Bot] Remote linked to me."
                            : "[Remote] Linked " + me + " too. This remote has " + n + " bots: " + String.join(", ", BotRemoteItem.bots(held).values())
                            + ". Open it and press the mode button to switch between all of them and one at a time."));
                }
            }
            return InteractionResult.sidedSuccess(client);
        }

        // Upgrade materials: right-click it holding the next level's material (iron blocks, diamonds, netherite...)
        if (!client && player instanceof ServerPlayer && player.isShiftKeyDown() && installCard(player, held)) return InteractionResult.SUCCESS;
        if (!client && player instanceof ServerPlayer && player.isShiftKeyDown() && tryUpgradeFromHand(player, held)) return InteractionResult.SUCCESS;

        // Create schematic: sneak-click (or a schematic that isn't placed yet) = learn that machine and find it;
        // a placed (deployed) schematic = build it right where you positioned it.
        if (id != null && id.toString().equals("create:schematic") && held.hasTag()) {
            if (!client && player instanceof ServerPlayer sp) {
                if (player.isShiftKeyDown()) BotCommands.learnFromCreateSchematic(this, sp, held); // sneak: learn that machine
                else BotCommands.buildFromCreateSchematic(this, sp, held);                         // build it where you placed it
            }
            return InteractionResult.sidedSuccess(client);
        }

        // holding anything else: hand it over (sneak to open the inventory instead)
        if (!held.isEmpty() && !player.isShiftKeyDown()) {
            if (!client) {
                ItemStack given = held.copy();
                botBrain.add(given);
                if (!player.isCreative()) held.setCount(0);
                botBrain.setBoss(player.getUUID());
                botBrain.whatCanIMake(given.getItem(), given.getCount());
            }
            return InteractionResult.sidedSuccess(client);
        }

        if (!client) { // right-click again within 10 seconds for the next page
            boolean next = lastPage >= 0 && level().getGameTime() - lastPageAt < 200;
            openInventory(player, next ? lastPage + 1 : 0);
            if (!next) player.sendSystemMessage(Component.literal("[" + getName().getString() + "] Right-click me again for the next page, or /bot inventory <1-" + PAGES + ">.")
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        return InteractionResult.sidedSuccess(client);
    }

    private static final net.minecraft.core.particles.DustParticleOptions ORANGE =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1.0F, 0.64F, 0.23F), 1.0F);
    private static final net.minecraft.core.particles.DustParticleOptions RED =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(1.0F, 0.15F, 0.15F), 1.2F);
    private static final net.minecraft.core.particles.DustParticleOptions BLUE =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.3F, 0.8F, 1.0F), 1.0F);

    /** While the owner holds this bot's remote: draw the storage areas (and the one being dragged out). */
    /** Red spark columns on every problem the bot found, for its owner (and trusted players) to see. */
    private void showProblems() {
        if (!(level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        java.util.Map<BlockPos, String> spots = botBrain.problemSpots();
        if (spots.isEmpty()) return;
        for (net.minecraft.server.level.ServerPlayer p : sl.players()) {
            if (!canControl(p)) continue;
            for (BlockPos b : spots.keySet()) {
                if (p.blockPosition().distSqr(b) > 160 * 160) continue;
                for (int i = 0; i < 4; i++) {
                    sl.sendParticles(p, RED, true, b.getX() + 0.5, b.getY() + 0.6 + i * 0.6, b.getZ() + 0.5, 2, 0.15, 0.1, 0.15, 0.0);
                }
                sl.sendParticles(p, net.minecraft.core.particles.ParticleTypes.FLAME, true, b.getX() + 0.5, b.getY() + 1.1, b.getZ() + 0.5, 1, 0.2, 0.2, 0.2, 0.0);
            }
        }
    }

    private void showAreas() {
        if (owner == null || !(level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        ServerPlayer p = sl.getServer().getPlayerList().getPlayer(owner);
        if (p == null || p.level() != level()) return;
        ItemStack remote = BotRemoteItem.linked(p.getMainHandItem()) != null ? p.getMainHandItem() : p.getOffhandItem();
        if (!getUUID().equals(BotRemoteItem.linked(remote))) return;
        for (com.builderbot.brain.Storage.Zone z : zones) outline(sl, p, z.min(), z.max(), ORANGE);
        for (Protection.Area a : Protection.get(sl).areas()) { // protected areas in red, drawn around the player's height
            if (!a.owner().equals(owner)) continue;
            int y = p.blockPosition().getY();
            outline(sl, p, new BlockPos(a.min().getX(), y - 2, a.min().getZ()), new BlockPos(a.max().getX(), y + 4, a.max().getZ()), RED);
        }
        BlockPos c1 = BotRemoteItem.corner(remote);
        if (c1 != null) {
            net.minecraft.world.phys.HitResult hit = p.pick(BotRemoteItem.REACH, 0.0F, false);
            BlockPos to = hit instanceof net.minecraft.world.phys.BlockHitResult bhr && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                    ? bhr.getBlockPos() : c1;
            com.builderbot.brain.Storage.Zone z = com.builderbot.brain.Storage.Zone.of("", c1, to);
            outline(sl, p, z.min(), z.max(), BLUE);
        }
    }

    private static void outline(net.minecraft.server.level.ServerLevel l, ServerPlayer p, BlockPos min, BlockPos max, net.minecraft.core.particles.ParticleOptions dust) {
        double x0 = min.getX(), y0 = min.getY(), z0 = min.getZ(), x1 = max.getX() + 1, y1 = max.getY() + 1, z1 = max.getZ() + 1;
        double step = Math.max(0.5, Math.max(x1 - x0, Math.max(y1 - y0, z1 - z0)) / 48.0);
        double[][] ends = {{x0, y0, z0, x1, y0, z0}, {x0, y1, z0, x1, y1, z0}, {x0, y0, z1, x1, y0, z1}, {x0, y1, z1, x1, y1, z1},
                {x0, y0, z0, x0, y1, z0}, {x1, y0, z0, x1, y1, z0}, {x0, y0, z1, x0, y1, z1}, {x1, y0, z1, x1, y1, z1},
                {x0, y0, z0, x0, y0, z1}, {x1, y0, z0, x1, y0, z1}, {x0, y1, z0, x0, y1, z1}, {x1, y1, z0, x1, y1, z1}};
        for (double[] e : ends) {
            double len = Math.sqrt((e[3] - e[0]) * (e[3] - e[0]) + (e[4] - e[1]) * (e[4] - e[1]) + (e[5] - e[2]) * (e[5] - e[2]));
            for (double d = 0; d <= len; d += step) {
                double t = len == 0 ? 0 : d / len;
                l.sendParticles(p, dust, true, e[0] + (e[3] - e[0]) * t, e[1] + (e[4] - e[1]) * t, e[2] + (e[5] - e[2]) * t, 1, 0, 0, 0, 0);
            }
        }
    }

    /** Going through a portal makes a new copy of the entity: hand the brain (and its job) over to it. */
    @Override
    public void restoreFrom(Entity old) {
        super.restoreFrom(old);
        if (old instanceof BuilderBotEntity o) {
            this.botBrain = o.botBrain;
            this.botBrain.rebind(this);
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide) botBrain.clearBar();
        if (reason.shouldDestroy() && !level().isClientSide) botBrain.releaseChunks();
        super.remove(reason);
    }

    /**
     * Instead of dying to mobs, lava or the void, the bot gets "knocked out": it leaves its stuff in a
     * grave, wakes up at home, and goes back for it. Only a player (or /kill) can really kill it.
     */
    @Override
    public void die(DamageSource source) {
        boolean realDeath = source.getEntity() instanceof Player || source.is(DamageTypes.GENERIC_KILL);
        if (level().isClientSide || realDeath) {
            super.die(source);
            return;
        }
        setHealth(getMaxHealth());
        clearFire();
        removeAllEffects();
        setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        fallDistance = 0;
        if (pendingWakeUp) return; // already knocked out this tick (e.g. still in the void)
        if (botBrain.boss() == null && owner != null) botBrain.setBoss(owner);
        pendingGrave = placeGrave();
        pendingGraveDim = level().dimension();
        pendingWakeUp = true;
        botBrain.say("Ouch! I got knocked out (" + source.getLocalizedDeathMessage(this).getString().replace(getName().getString() + " ", "")
                + ")." + (pendingGrave != null ? " My stuff is in a grave at " + pendingGrave.toShortString() + ". I'll go back for it." : ""));
    }

    @Nullable
    private BlockPos placeGrave() {
        java.util.List<ItemStack> stacks = new java.util.ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.removeItemNoUpdate(i);
            if (!s.isEmpty()) stacks.add(s);
        }
        if (stacks.isEmpty()) return null;
        Level l = level();
        BlockPos p = blockPosition();
        int y = Math.max(l.getMinBuildHeight() + 1, Math.min(p.getY(), l.getMaxBuildHeight() - 2));
        p = new BlockPos(p.getX(), y, p.getZ());
        for (int i = 0; i < 24; i++) { // find a spot that isn't solid (lava and water are fine to replace)
            net.minecraft.world.level.block.state.BlockState st = l.getBlockState(p);
            if (st.isAir() || st.canBeReplaced() || !st.getFluidState().isEmpty()) break;
            p = p.above();
        }
        l.setBlock(p, BuilderBotMod.GRAVE.get().defaultBlockState(), 3);
        if (l.getBlockEntity(p) instanceof GraveBlockEntity g) g.store(stacks);
        return p;
    }

    private void wakeUpAtHome() {
        stat("knockouts", 1);
        pendingWakeUp = false;
        botBrain.stop();
        BlockPos h = getHome();
        net.minecraft.world.phys.Vec3 to = net.minecraft.world.phys.Vec3.atBottomCenterOf(h);
        BotBrain brain = botBrain;
        BlockPos grave = pendingGrave;
        ResourceKey<Level> graveDim = pendingGraveDim;
        if (level().dimension() != homeDim && getServer() != null && getServer().getLevel(homeDim) != null) {
            changeDimension(getServer().getLevel(homeDim), new com.builderbot.brain.HopTeleporter(to));
        } else {
            teleportTo(to.x, to.y, to.z);
        }
        if (grave != null) brain.start(new com.builderbot.brain.RecoverGraveTask(grave, graveDim), owner);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.DROWN)
                || (armorLevel >= 3 && source.is(DamageTypeTags.IS_FIRE))) {
            return false;
        }
        if (source.is(DamageTypeTags.IS_EXPLOSION)) amount *= 1.0F - 0.14F * armorLevel; // armor softens blasts
        if (!level().isClientSide && getHealth() - amount < getMaxHealth() * 0.3F) botBrain.quip("hurt");
        // its owner and trusted friends can't hurt it by accident
        if (source.getEntity() instanceof Player pl && canControl(pl) && !pl.isCreative()) return false;
        return super.hurt(source, amount);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {
        super.dropCustomDeathLoot(source, looting, recentlyHit);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.removeItemNoUpdate(i);
            if (!s.isEmpty()) spawnAtLocation(s);
        }
    }

    // ------------------------------------------------------------------ saving

    // ------------------------------------------------------------------ battery

    public static boolean energyOn() { return BotConfig.ENERGY_ON != null && BotConfig.ENERGY_ON.get(); }
    public int energyMax() { return BotConfig.ENERGY_CAPACITY.get(); }
    public int getEnergy() {
        if (energy < 0 || energy > energyMax()) energy = energyMax();
        return energy;
    }
    public void setEnergy(int e) { energy = Math.max(0, Math.min(energyMax(), e)); }
    public int energyPercent() { return (int) Math.round(getEnergy() * 100.0 / energyMax()); }
    /** Use power for work. Free when energy is off or in creative mode. */
    public void useEnergy(int fe) {
        if (!energyOn() || isCreativeMode() || fe <= 0) return;
        setEnergy(getEnergy() - fe);
    }
    public boolean outOfPower() { return energyOn() && !isCreativeMode() && getEnergy() <= 0; }
    /** ", 73% battery" for status lines, or "" when energy is off. */
    public String energyText() { return energyOn() && !isCreativeMode() ? ", " + energyPercent() + "% battery" : ""; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("BotInventory", inventory.createTag());
        tag.putInt("Energy", getEnergy());
        if (!role.isEmpty()) {
            tag.putString("Role", role);
            tag.putString("RoleTarget", roleTarget);
            tag.putBoolean("RoleQuiet", roleQuiet);
            if (rolePost != null) tag.putLong("RolePost", rolePost.asLong());
        }
        if (owner != null) tag.putUUID("Owner", owner);
        if (home != null) tag.putLong("Home", home.asLong());
        tag.putString("HomeDim", homeDim.location().toString());
        tag.putInt("AutoCollect", autoCollectMinutes);
        CompoundTag f = new CompoundTag();
        farms.forEach((name, list) -> f.putLongArray(name, list.stream().mapToLong(BlockPos::asLong).toArray()));
        tag.put("Farms", f);
        tag.putInt("AutoCare", autoCareMinutes);
        ListTag ml = new ListTag();
        machines.values().forEach(m -> ml.add(m.save()));
        tag.put("Machines", ml);
        tag.putInt("ArmorLevel", armorLevel);
        ListTag cardTag = new ListTag();
        for (String c : cards) cardTag.add(net.minecraft.nbt.StringTag.valueOf(c));
        tag.put("Cards", cardTag);
        tag.putBoolean("CreativeMode", creativeMode);
        tag.putBoolean("DailyRoutine", dailyRoutine);
        CompoundTag keep = new CompoundTag();
        keepStocked.forEach((it, n) -> {
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it);
            keep.putInt(id.toString(), n);
        });
        tag.put("KeepStocked", keep);
        tag.put("Jobs", botBrain.saveJobs());
        tag.put("Ticket", botBrain.saveTicket());
        tag.put("Survival", survival.save());
        ListTag nl = new ListTag();
        for (String n : notes) nl.add(net.minecraft.nbt.StringTag.valueOf(n));
        tag.put("Notes", nl);
        ListTag ql = new ListTag();
        for (String q : queue) ql.add(net.minecraft.nbt.StringTag.valueOf(q));
        tag.put("Queue", ql);
        ListTag hl = new ListTag();
        for (String h : history) hl.add(net.minecraft.nbt.StringTag.valueOf(h));
        tag.put("History", hl);
        CompoundTag res = new CompoundTag();
        reserved.forEach((it, n) -> res.putInt(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it).toString(), n));
        tag.put("Reserved", res);
        CompoundTag st = new CompoundTag();
        stats.forEach(st::putLong);
        tag.put("Stats", st);
        tag.putString("BiggestBuild", biggestBuild);
        tag.putString("Personality", personality);
        tag.putString("Skin", getSkin());
        ListTag shopTag = new ListTag();
        for (Listing li : shop) {
            CompoundTag t = new CompoundTag();
            t.putString("Item", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(li.item()).toString());
            t.putInt("Count", li.count());
            t.putString("Price", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(li.price()).toString());
            t.putInt("PriceCount", li.priceCount());
            shopTag.add(t);
        }
        tag.put("Shop", shopTag);
        CompoundTag placesTag = new CompoundTag();
        places.forEach((k, v) -> placesTag.putLong(k, v.asLong()));
        tag.put("Places", placesTag);
        ListTag repairList = new ListTag();
        repairs.forEach((rp, rs) -> {
            CompoundTag r = new CompoundTag();
            r.put("Pos", NbtUtils.writeBlockPos(rp));
            r.put("State", NbtUtils.writeBlockState(rs));
            repairList.add(r);
        });
        tag.put("Repairs", repairList);
        tag.putInt("StrengthLevel", strengthLevel);
        CompoundTag sm = new CompoundTag();
        schematicMachines.forEach(sm::putString);
        tag.put("SchematicMachines", sm);
        ListTag pl = new ListTag();
        previousMachines.values().forEach(m -> pl.add(m.save()));
        tag.put("PreviousMachines", pl);
        ListTag rl = new ListTag();
        ranches.values().forEach(r -> rl.add(r.save()));
        tag.put("Ranches", rl);
        ListTag cl = new ListTag();
        cropFarms.values().forEach(c -> cl.add(c.save()));
        tag.put("CropFarms", cl);
        tag.putLongArray("Armory", armory.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray("Chests", chests.stream().mapToLong(BlockPos::asLong).toArray());
        ListTag tl = new ListTag();
        trusted.forEach((id, name) -> { CompoundTag e = new CompoundTag(); e.putUUID("U", id); e.putString("N", name); tl.add(e); });
        tag.put("Trusted", tl);
        tag.putBoolean("Guarding", guarding);
        tag.putBoolean("Autopilot", autopilot);
        ListTag zt = new ListTag();
        for (com.builderbot.brain.Storage.Zone z : zones) {
            CompoundTag e = new CompoundTag();
            e.putString("N", z.name());
            e.putLong("Min", z.min().asLong());
            e.putLong("Max", z.max().asLong());
            zt.add(e);
        }
        tag.put("Areas", zt);
        tag.putInt("AutoFarm", autoFarmMinutes);
        tag.putBoolean("AutoFood", autoFood);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        armorLevel = Math.min(MAX_LEVEL, tag.getInt("ArmorLevel"));
        cards.clear();
        for (Tag t : tag.getList("Cards", Tag.TAG_STRING)) cards.add(t.getAsString());
        creativeMode = tag.getBoolean("CreativeMode");
        dailyRoutine = tag.getBoolean("DailyRoutine");
        keepStocked.clear();
        CompoundTag keep = tag.getCompound("KeepStocked");
        for (String k : keep.getAllKeys()) {
            var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.tryParse(k));
            if (it != Items.AIR) keepStocked.put(it, keep.getInt(k));
        }
        botBrain.loadJobs(tag.getList("Jobs", Tag.TAG_COMPOUND));
        energy = tag.contains("Energy") ? tag.getInt("Energy") : -1; // old saves: full battery
        role = tag.getString("Role");
        roleTarget = tag.getString("RoleTarget");
        roleQuiet = tag.getBoolean("RoleQuiet");
        rolePost = tag.contains("RolePost") ? BlockPos.of(tag.getLong("RolePost")) : null;
        botBrain.loadTicket(tag.getCompound("Ticket"));
        survival.load(tag.getCompound("Survival"));
        notes.clear();
        for (Tag t : tag.getList("Notes", Tag.TAG_STRING)) notes.add(t.getAsString());
        queue.clear();
        for (Tag t : tag.getList("Queue", Tag.TAG_STRING)) queue.add(t.getAsString());
        history.clear();
        for (Tag t : tag.getList("History", Tag.TAG_STRING)) history.add(t.getAsString());
        reserved.clear();
        CompoundTag res = tag.getCompound("Reserved");
        for (String k : res.getAllKeys()) {
            var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.tryParse(k));
            if (it != Items.AIR) reserved.put(it, res.getInt(k));
        }
        stats.clear();
        CompoundTag st = tag.getCompound("Stats");
        for (String k : st.getAllKeys()) stats.put(k, st.getLong(k));
        biggestBuild = tag.getString("BiggestBuild");
        if (tag.contains("Personality")) personality = tag.getString("Personality");
        if (tag.contains("Skin")) setSkin(tag.getString("Skin"));
        shop.clear();
        for (Tag t : tag.getList("Shop", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.tryParse(c.getString("Item")));
            var pr = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.tryParse(c.getString("Price")));
            if (it != Items.AIR && pr != Items.AIR) shop.add(new Listing(it, c.getInt("Count"), pr, c.getInt("PriceCount")));
        }
        places.clear();
        CompoundTag placesTag = tag.getCompound("Places");
        for (String k : placesTag.getAllKeys()) places.put(k, BlockPos.of(placesTag.getLong(k)));
        repairs.clear();
        for (Tag t : tag.getList("Repairs", Tag.TAG_COMPOUND)) {
            CompoundTag r = (CompoundTag) t;
            repairs.put(NbtUtils.readBlockPos(r.getCompound("Pos")),
                    NbtUtils.readBlockState(level().holderLookup(net.minecraft.core.registries.Registries.BLOCK), r.getCompound("State")));
        }
        strengthLevel = Math.min(MAX_LEVEL, tag.getInt("StrengthLevel"));
        applyStats();
        if (tag.contains("BotInventory", Tag.TAG_LIST)) {
            inventory.fromTag(tag.getList("BotInventory", Tag.TAG_COMPOUND));
        }
        if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner");
        if (tag.contains("Home")) home = BlockPos.of(tag.getLong("Home"));
        if (tag.contains("HomeDim")) homeDim = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(tag.getString("HomeDim")));
        autoCollectMinutes = tag.getInt("AutoCollect");
        farms.clear();
        CompoundTag f = tag.getCompound("Farms");
        for (String name : f.getAllKeys()) {
            List<BlockPos> list = new ArrayList<>();
            for (long l : f.getLongArray(name)) list.add(BlockPos.of(l));
            farms.put(name, list);
        }
        autoCareMinutes = tag.getInt("AutoCare");
        schematicMachines.clear();
        CompoundTag sm = tag.getCompound("SchematicMachines");
        for (String k : sm.getAllKeys()) schematicMachines.put(k, sm.getString(k));
        machines.clear();
        ListTag ml = tag.getList("Machines", Tag.TAG_COMPOUND);
        for (int i = 0; i < ml.size(); i++) {
            LearnedMachine m = LearnedMachine.load(ml.getCompound(i));
            machines.put(m.name().toLowerCase(), m);
        }
        previousMachines.clear();
        ListTag pl = tag.getList("PreviousMachines", Tag.TAG_COMPOUND);
        for (int i = 0; i < pl.size(); i++) {
            LearnedMachine m = LearnedMachine.load(pl.getCompound(i));
            previousMachines.put(m.name().toLowerCase(), m);
        }
        ranches.clear();
        ListTag rl = tag.getList("Ranches", Tag.TAG_COMPOUND);
        for (int i = 0; i < rl.size(); i++) {
            var r = com.builderbot.brain.Fields.Ranch.load(rl.getCompound(i));
            ranches.put(r.name().toLowerCase(), r);
        }
        cropFarms.clear();
        ListTag cl = tag.getList("CropFarms", Tag.TAG_COMPOUND);
        for (int i = 0; i < cl.size(); i++) {
            var c = com.builderbot.brain.Fields.CropFarm.load(cl.getCompound(i));
            cropFarms.put(c.name().toLowerCase(), c);
        }
        armory.clear();
        for (long l : tag.getLongArray("Armory")) armory.add(BlockPos.of(l));
        chests.clear();
        for (long l : tag.getLongArray("Chests")) chests.add(BlockPos.of(l));
        trusted.clear();
        ListTag tl = tag.getList("Trusted", Tag.TAG_COMPOUND);
        for (int i = 0; i < tl.size(); i++) trusted.put(tl.getCompound(i).getUUID("U"), tl.getCompound(i).getString("N"));
        guarding = tag.getBoolean("Guarding");
        autopilot = tag.getBoolean("Autopilot");
        zones.clear();
        ListTag zt = tag.getList("Areas", Tag.TAG_COMPOUND);
        for (int i = 0; i < zt.size(); i++) {
            CompoundTag e = zt.getCompound(i);
            zones.add(new com.builderbot.brain.Storage.Zone(e.getString("N"), BlockPos.of(e.getLong("Min")), BlockPos.of(e.getLong("Max"))));
        }
        long[] zl = tag.getLongArray("Zones"); // older saves
        for (int i = 0; i + 1 < zl.length; i += 2) {
            zones.add(new com.builderbot.brain.Storage.Zone("area" + (zones.size() + 1), BlockPos.of(zl[i]), BlockPos.of(zl[i + 1])));
        }
        autoFarmMinutes = tag.getInt("AutoFarm");
        autoFood = !tag.contains("AutoFood") || tag.getBoolean("AutoFood");
    }
}
