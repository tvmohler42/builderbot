package com.builderbot;

import net.minecraftforge.common.ForgeConfigSpec;

/** Settings live in config/builderbot-common.toml after the first launch. */
public final class BotConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.IntValue SCAN_RADIUS;
    public static final ForgeConfigSpec.IntValue SCAN_HEIGHT;
    public static final ForgeConfigSpec.IntValue PLACE_DELAY;
    public static final ForgeConfigSpec.IntValue CRAFT_TICKS;
    public static final ForgeConfigSpec.IntValue SMELT_TICKS;
    public static final ForgeConfigSpec.IntValue MACHINE_TIMEOUT;
    public static final ForgeConfigSpec.BooleanValue ALLOW_TELEPORT;
    public static final ForgeConfigSpec.BooleanValue CLEAR_BUILD_AREA;
    public static final ForgeConfigSpec.IntValue EXPEDITION_TUNNEL;
    public static final ForgeConfigSpec.DoubleValue EXPEDITION_DIG_SPEED;
    public static final ForgeConfigSpec.BooleanValue KEEP_CHUNKS_LOADED;
    public static final ForgeConfigSpec.IntValue STORAGE_RADIUS;
    public static final ForgeConfigSpec.ConfigValue<String> AI_KEY;
    public static final ForgeConfigSpec.ConfigValue<String> AI_MODEL;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("bot");
        SCAN_RADIUS = b.comment("How far (horizontally) the bot looks for chests, Create machines and resources to mine.")
                .defineInRange("scanRadius", 32, 8, 96);
        SCAN_HEIGHT = b.comment("How far up and down the bot looks.")
                .defineInRange("scanHeight", 16, 4, 64);
        PLACE_DELAY = b.comment("Ticks between placing blocks (20 ticks = 1 second).")
                .defineInRange("placeDelayTicks", 3, 0, 40);
        CRAFT_TICKS = b.comment("Ticks per hand-crafting operation.")
                .defineInRange("craftTicks", 6, 1, 100);
        SMELT_TICKS = b.comment("Ticks to smelt one item in the bot's built-in furnace.")
                .defineInRange("smeltTicks", 20, 1, 200);
        MACHINE_TIMEOUT = b.comment("Ticks to wait for a Create machine to produce something before giving up.")
                .defineInRange("machineTimeoutTicks", 600, 100, 6000);
        ALLOW_TELEPORT = b.comment("If the bot gets stuck walking somewhere, let it hop there (and hover to build tall things).")
                .define("allowTeleport", true);
        CLEAR_BUILD_AREA = b.comment("Break blocks that are in the way of a schematic (the drops go into the bot).")
                .define("clearBuildArea", true);
        EXPEDITION_TUNNEL = b.comment("Length of the main tunnel on a mining expedition (side tunnels branch off every 4 blocks).")
                .defineInRange("expeditionTunnelLength", 160, 16, 1024);
        EXPEDITION_DIG_SPEED = b.comment("How much faster than normal the bot digs on expeditions (1.0 = same speed as a player).")
                .defineInRange("expeditionDigSpeed", 3.0, 0.5, 20.0);
        KEEP_CHUNKS_LOADED = b.comment("Keep the chunks around the bot loaded while it works, so it keeps going when you're far away or in another dimension.")
                .define("keepChunksLoaded", true);
        STORAGE_RADIUS = b.comment("Default radius for \"/bot chest area\" when no radius is given is 6; this setting is kept for old configs and is unused.")
                .defineInRange("storageRadius", 12, 3, 48);
        b.pop();
        b.push("ai");
        AI_KEY = b.comment("Anthropic API key (from console.anthropic.com) to give the bot an AI brain. Leave empty to turn it off.",
                        "On a server, put it in the SERVER's config. Keep it secret: anyone with it can use your Anthropic account.")
                .define("aiApiKey", "");
        AI_MODEL = b.comment("Which Claude model to use: claude-sonnet-5-5 (smart, recommended), claude-haiku-5-5 (cheaper, faster), claude-opus-5-5 (smartest, priciest).")
                .define("aiModel", "claude-sonnet-5-5");
        b.pop();
        SPEC = b.build();
    }

    private BotConfig() {}
}
