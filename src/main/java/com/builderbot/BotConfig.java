package com.builderbot;

import net.minecraftforge.common.ForgeConfigSpec;

/** Settings live in config/builderbot-common.toml after the first launch. */
public final class BotConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.IntValue SCAN_RADIUS;
    public static final ForgeConfigSpec.IntValue SCAN_HEIGHT;
    public static final ForgeConfigSpec.IntValue PLACE_DELAY;
    public static ForgeConfigSpec.BooleanValue ENERGY_ON;
    public static ForgeConfigSpec.IntValue ENERGY_CAPACITY, ENERGY_WORK, ENERGY_ACTION, ENERGY_LOW, CHARGE_RATE, DOCK_RANGE;
    public static final ForgeConfigSpec.IntValue CRAFT_TICKS;
    public static final ForgeConfigSpec.IntValue SMELT_TICKS;
    public static final ForgeConfigSpec.IntValue MACHINE_TIMEOUT;
    public static final ForgeConfigSpec.BooleanValue ALLOW_TELEPORT;
    public static final ForgeConfigSpec.BooleanValue CLEAR_BUILD_AREA;
    public static final ForgeConfigSpec.IntValue EXPEDITION_TUNNEL;
    public static final ForgeConfigSpec.DoubleValue EXPEDITION_DIG_SPEED;
    public static final ForgeConfigSpec.BooleanValue KEEP_CHUNKS_LOADED;
    public static final ForgeConfigSpec.IntValue STORAGE_RADIUS;
    public static final ForgeConfigSpec.IntValue BASE_SAFE_RADIUS;
    public static final ForgeConfigSpec.IntValue TELEPORT_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue ALLOW_CREATIVE;
    public static final ForgeConfigSpec.BooleanValue SHOW_PROGRESS;
    public static final ForgeConfigSpec.BooleanValue KEEP_BOT_LOADED;
    public static final ForgeConfigSpec.BooleanValue DEFEND_OWNER, ALLOW_FLIGHT, SURVIVAL_FLIGHT;
    public static final ForgeConfigSpec.DoubleValue FLIGHT_SPEED;
    // survival companion mode
    public static final ForgeConfigSpec.BooleanValue SURVIVAL_RESCUE_TELEPORT;
    public static final ForgeConfigSpec.BooleanValue SURVIVAL_ALLOWED, SURVIVAL_TELEPORT, SURVIVAL_GATHER, SURVIVAL_BUILD, SURVIVAL_RECOVERY;
    public static final ForgeConfigSpec.ConfigValue<String> SURVIVAL_AUTONOMY, SURVIVAL_COMBAT;
    public static final ForgeConfigSpec.IntValue SURVIVAL_FOLLOW_DISTANCE, SURVIVAL_HUNGER, SURVIVAL_LIGHT_RADIUS, SURVIVAL_MAX_TORCHES;
    public static final ForgeConfigSpec.ConfigValue<String> AI_KEY;
    public static final ForgeConfigSpec.ConfigValue<String> AI_MODEL;
    public static final ForgeConfigSpec.ConfigValue<String> AI_PROVIDER;
    public static final ForgeConfigSpec.ConfigValue<String> AI_URL;
    public static final ForgeConfigSpec.BooleanValue AI_EVERYTHING;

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
        BASE_SAFE_RADIUS = b.comment("The bot never digs for stone, dirt or ores this close to its home (set with /bot sethome),",
                        "and always walks at least this far from your base before starting a mining trip.")
                .defineInRange("baseSafeRadius", 32, 8, 256);
        DEFEND_OWNER = b.comment("If a mob attacks its owner (or a creeper sneaks up) anywhere in the same dimension, the bot drops what",
                        "it's doing, teleports over, deals with it, then goes back to where it was and carries on.")
                .define("defendOwner", true);
        ALLOW_FLIGHT = b.comment("The bot can fly (a little jetpack) to get places it can't walk to quickly: far jobs, catching up",
                        "with you, reaching a fight, crossing water and cliffs. Used instead of teleporting when teleporting is off.")
                .define("allowFlight", true);
        FLIGHT_SPEED = b.comment("Flying speed in blocks per tick (0.6 = 12 blocks a second; sprinting is about 0.28).")
                .defineInRange("flightSpeed", 0.6, 0.1, 2.0);
        KEEP_BOT_LOADED = b.comment("Keep the 3x3 chunks around each bot loaded all the time (not just while it works), so it keeps running,",
                        "fixing machines and doing its rounds anywhere in the world, even when you're far away or in another dimension.")
                .define("keepBotLoaded", true);
        SHOW_PROGRESS = b.comment("Show job progress (default: on the remote, and a corner box while holding it; players can change it with /bot progress). False hides it by default.")
                .define("showProgressBar", true);
        ALLOW_CREATIVE = b.comment("Let owners switch their bot to creative mode (/bot mode creative), where it takes anything it needs",
                        "from the creative menu instead of mining and crafting. Turn off on survival servers to prevent that.")
                .define("allowCreativeMode", true);
        TELEPORT_DISTANCE = b.comment("With allowTeleport on, anything farther than this many blocks: the bot teleports right to it instead of walking.")
                .defineInRange("teleportDistance", 24, 4, 1000);
        KEEP_CHUNKS_LOADED = b.comment("Keep the chunks around the bot loaded while it works, so it keeps going when you're far away or in another dimension.")
                .define("keepChunksLoaded", true);
        STORAGE_RADIUS = b.comment("Default radius for \"/bot chest area\" when no radius is given is 6; this setting is kept for old configs and is unused.")
                .defineInRange("storageRadius", 12, 3, 48);
        b.pop();
        b.push("ai");
        AI_PROVIDER = b.comment("Where the AI brain runs:",
                        "  \"auto\"      = Ollama on this PC if there's no key, otherwise whatever service the key is for",
                        "  \"anthropic\" = Claude in the cloud (smartest; needs aiApiKey from console.anthropic.com)",
                        "  \"local\"     = a free AI on your own PC with Ollama (no key needed; see aiUrl and aiModel)",
                        "  \"openai\"    = OpenAI (needs an OpenAI key in aiApiKey), or any OpenAI-compatible server set in aiUrl",
                        "  \"off\"       = no AI brain")
                .define("aiProvider", "auto");
        AI_EVERYTHING = b.comment("With a cloud AI (an API key), send every request to the AI brain first, so it understands",
                        "anything you say and decides what to do. Instant commands (stop, come, teleport) stay instant.",
                        "Off, or with a local AI, the quick built-in rules go first and the AI only handles what they don't get.")
                .define("aiForEverything", true);
        AI_URL = b.comment("For \"local\"/\"openai\": the chat completions address. Ollama on this PC: http://localhost:11434/v1/chat/completions",
                        "If the Minecraft server runs on a different computer than Ollama, use that PC's address, e.g. http://192.168.1.50:11434/v1/chat/completions",
                        "(and start Ollama with OLLAMA_HOST=0.0.0.0 so other computers can reach it). OpenAI: https://api.openai.com/v1/chat/completions")
                .define("aiUrl", "http://localhost:11434/v1/chat/completions");
        AI_KEY = b.comment("Anthropic API key (from console.anthropic.com) to give the bot an AI brain. Leave empty to turn it off.",
                        "On a server, put it in the SERVER's config. Keep it secret: anyone with it can use your Anthropic account.")
                .define("aiApiKey", "");
        AI_MODEL = b.comment("Which model. Anthropic: claude-sonnet-5-5 (recommended), claude-haiku-5-5 (cheaper), claude-opus-5-5 (smartest).",
                        "Local (Ollama): a model that supports tools, e.g. qwen2.5:7b (8 GB graphics card), qwen2.5:14b (12-16 GB), llama3.1:8b.",
                        "Leave as claude-sonnet-5-5 with \"local\" and it automatically uses qwen2.5:7b. OpenAI: e.g. gpt-4o-mini.")
                .define("aiModel", "claude-sonnet-5-5");
        b.pop();
        b.push("survival");
        SURVIVAL_ALLOWED = b.comment("Allow Survival Companion Mode (\"help me survive\").").define("allowSurvivalMode", true);
        SURVIVAL_AUTONOMY = b.comment("How much the bot does on its own in survival mode:",
                        "ask = it suggests everything and waits for \"yes\" (except feeding you and fighting);",
                        "balanced = it gets food and basic tools on its own, asks before trips, builds and spending resources;",
                        "full = it also goes on iron runs, makes beds and lights the base on its own. A permanent base spot is always asked.")
                .define("autonomy", "balanced", v -> v instanceof String s && java.util.Set.of("ask", "balanced", "full").contains(s));
        SURVIVAL_COMBAT = b.comment("Fighting in survival mode: passive = only fights back when hit;",
                        "defend = also fights anything attacking or targeting you; aggressive = also clears hostile mobs within 12 blocks of you.")
                .define("combat", "defend", v -> v instanceof String s && java.util.Set.of("passive", "defend", "aggressive").contains(s));
        SURVIVAL_TELEPORT = b.comment("Let the bot teleport while survival mode is on (to you, into caves, to fights). Off keeps it a walking companion.")
                .define("allowTeleport", false);
        SURVIVAL_RESCUE_TELEPORT = b.comment("Even with teleporting off in survival mode, teleport to its owner the moment they're in danger.")
                .define("rescueTeleport", true);
        SURVIVAL_FLIGHT = b.comment("Let the bot fly in survival mode (if allowFlight is on).").define("allowFlight", true);
        SURVIVAL_GATHER = b.comment("Let it gather, hunt, mine and craft on its own in survival mode (tools, food, iron, beds).").define("allowGathering", true);
        SURVIVAL_BUILD = b.comment("Let it offer shelters, a starter base and torches in survival mode (it always asks first).").define("allowBuilding", true);
        SURVIVAL_RECOVERY = b.comment("When its owner dies (any mode, not just survival), go to the spot and bring back their dropped items",
                        "(a grave from a grave mod is never opened: it guards it and shows you the way).")
                .define("deathRecovery", true);
        SURVIVAL_FOLLOW_DISTANCE = b.comment("How close it stays when following you.").defineInRange("followDistance", 5, 2, 24);
        SURVIVAL_HUNGER = b.comment("Bring food when your hunger bar drops to this (20 = full, 6 = can't sprint).").defineInRange("feedAtHunger", 12, 1, 19);
        SURVIVAL_LIGHT_RADIUS = b.comment("How far around the base it looks for dark spots to light.").defineInRange("lightRadius", 24, 8, 64);
        SURVIVAL_MAX_TORCHES = b.comment("Most torches it places in one lighting round.").defineInRange("maxTorches", 48, 1, 256);
        b.pop();
        b.push("energy");
        ENERGY_ON = b.comment("Bots run on a battery and recharge at a Charging Dock (or with coal). false = unlimited power, like before 9.9.")
                .define("enabled", true);
        ENERGY_CAPACITY = b.comment("Battery size in FE.").defineInRange("capacity", 100_000, 1_000, 10_000_000);
        ENERGY_WORK = b.comment("FE used per tick while the bot has a job (idle bots use nothing).").defineInRange("perTickWorking", 3, 0, 10_000);
        ENERGY_ACTION = b.comment("Extra FE per block placed or broken.").defineInRange("perBlock", 8, 0, 10_000);
        ENERGY_LOW = b.comment("At this battery percent the bot goes to charge, then carries on with its job.").defineInRange("lowPercent", 20, 1, 90);
        CHARGE_RATE = b.comment("FE per tick a dock gives a bot.").defineInRange("chargeRate", 1_000, 1, 1_000_000);
        DOCK_RANGE = b.comment("How far (blocks) a bot will go to reach a dock.").defineInRange("dockRange", 512, 16, 100_000);
        b.pop();
        SPEC = b.build();
    }

    private BotConfig() {}
}
