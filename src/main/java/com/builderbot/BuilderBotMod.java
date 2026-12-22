package com.builderbot;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import java.util.ArrayList;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(BuilderBotMod.MODID)
public class BuilderBotMod {
    public static final String MODID = "builderbot";
    public static final Logger LOG = LoggerFactory.getLogger("BuilderBot");

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MODID);

    /** The bot's gravestone: holds its inventory after it gets knocked out. */
    public static final RegistryObject<Block> GRAVE = BLOCKS.register("bot_grave",
            () -> new GraveBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(-1.0F, 3600000.0F).noLootTable().sound(SoundType.STONE).noOcclusion()));
    public static final RegistryObject<BlockEntityType<GraveBlockEntity>> GRAVE_BE = BLOCK_ENTITIES.register("bot_grave",
            () -> BlockEntityType.Builder.of(GraveBlockEntity::new, GRAVE.get()).build(null));

    /** Where bots recharge (Forge Energy from cables, or fuel by hand). */
    public static final RegistryObject<Block> DOCK = BLOCKS.register("charging_dock",
            () -> new ChargingDockBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).lightLevel(st -> 7)));
    public static final RegistryObject<BlockEntityType<ChargingDockBlockEntity>> DOCK_BE = BLOCK_ENTITIES.register("charging_dock",
            () -> BlockEntityType.Builder.of(ChargingDockBlockEntity::new, DOCK.get()).build(null));
    public static final RegistryObject<Item> DOCK_ITEM = ITEMS.register("charging_dock",
            () -> new net.minecraft.world.item.BlockItem(DOCK.get(), new Item.Properties()));

    public static final RegistryObject<EntityType<BuilderBotEntity>> BOT = ENTITIES.register("builder_bot",
            () -> EntityType.Builder.<BuilderBotEntity>of(BuilderBotEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.8F)
                    .fireImmune() // it mines next to lava in the Nether
                    .clientTrackingRange(10)
                    .build("builder_bot"));

    /** Works like a spawn egg: right-click the ground to place your bot. */
    public static final RegistryObject<Item> BOT_ITEM = ITEMS.register("builder_bot",
            () -> new ForgeSpawnEggItem(BOT, 0x9AA3AD, 0xF2A33A, new Item.Properties()));

    /** The bot's phone. You get one linked to your bot when you place it. */
    public static final RegistryObject<Item> REMOTE = ITEMS.register("bot_remote",
            () -> new BotRemoteItem(new Item.Properties()));

    /** Role bots for skits ("Judge Bot", "Guard Bot"...), by role key. */
    public static final java.util.Map<String, RegistryObject<Item>> ROLE_EGGS = new java.util.LinkedHashMap<>();
    static {
        for (com.builderbot.brain.Roles.Role r : com.builderbot.brain.Roles.Role.values())
            ROLE_EGGS.put(r.key(), ITEMS.register(r.key() + "_bot", () -> new RoleEggItem(r, RoleEggItem.colors(r)[0], RoleEggItem.colors(r)[1], new Item.Properties())));
    }

    /** Upgrade cards, by type ("magnet", "smelter"...). */
    public static final java.util.Map<String, RegistryObject<Item>> CARDS = new java.util.LinkedHashMap<>();
    static {
        for (String t : UpgradeCardItem.TYPES) CARDS.put(t, ITEMS.register("card_" + t, () -> new UpgradeCardItem(t, new Item.Properties())));
    }

    public BuilderBotMod() {
        BotNetwork.register();
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener(this::onAttributes);
        modBus.addListener(this::onCreativeTab);
        modBus.addListener(this::onSetup);

        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, BotConfig.SPEC);
        MinecraftForge.EVENT_BUS.addListener(BotCommands::register);
    }

    private void onAttributes(EntityAttributeCreationEvent event) {
        event.put(BOT.get(), BuilderBotEntity.createAttributes().build());
    }

    /** Jobs don't survive a reload, so drop any chunk tickets left over from last session. */
    private void onSetup(FMLCommonSetupEvent event) {
        // keep bots loaded across restarts (keepBotLoaded), so they wake up and carry on anywhere in the world
        event.enqueueWork(() -> ForgeChunkManager.setForcedChunkLoadingCallback(MODID, (level, helper) -> {
            if (!BotConfig.KEEP_BOT_LOADED.get()) new ArrayList<>(helper.getEntityTickets().keySet()).forEach(helper::removeAllTickets);
        }));
    }

    private void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(BOT_ITEM);
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(REMOTE);
            event.accept(DOCK_ITEM);
            for (RegistryObject<Item> egg : ROLE_EGGS.values()) event.accept(egg);
            CARDS.values().forEach(c -> event.accept(c.get()));
        }
    }
}
