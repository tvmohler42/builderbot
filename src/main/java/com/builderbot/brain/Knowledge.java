package com.builderbot.brain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The bot's own handbook: survival, farming, redstone, combat and every mob, enchanting, brewing, the Nether, the End,
 * oceans, building, and Create. Written in its own words. It answers questions from it ("how do I fight a blaze"),
 * teaches whole chapters, hands out chapters as books, drops tips when they fit, and gives the AI brain the right pages.
 */
public final class Knowledge {
    public record Entry(String chapter, String title, List<String> keys, String text) {}

    // Format: "## Chapter: Title | key, key phrase, ..." then the text (blank lines = paragraph breaks).
    private static final String DATA = """
## Basics: How to play | how to play, how do i play, basics, beginner, new to minecraft, the goal, what is the goal, how does survival work
There's no single goal: stay alive, gather resources, build a home, and get stronger. The "ending" is beating the Ender Dragon, but most people just build and explore.
Every day is about 10 minutes: the day is safe, the night is when monsters come out.
## Basics: Hearts and hunger | hearts, health, hunger bar, drumsticks, heal, healing, health bar
Hearts are your health: at zero you die, drop your items and respawn at your bed (or the world spawn). The drumsticks are hunger: they drop as you move.
Keep hunger above 9 bars and you heal by yourself. Below 3 you can't sprint. At zero you slowly starve. Eat by holding food and holding right-click.
## Basics: First tools step by step | first tools, crafting basics, how to craft, crafting table, planks, sticks, wooden pickaxe, how to make tools
Punch a tree (hold left click) for about 5 logs. In your inventory's 2x2 grid, 1 log makes 4 planks; 4 planks make a crafting table; 2 planks stacked make sticks.
At the crafting table: pickaxe = 3 across the top + 2 sticks down the middle. Axe = 3 in an L + 2 sticks. Sword = 2 stacked + 1 stick. Shovel = 1 + 2 sticks. Make a wooden pickaxe, mine about 20 stone (cobblestone), then make the stone versions.
## Basics: Furnace and cooking | furnace, cooking, cook, smelt, smelting, charcoal, torch, torches
A furnace is 8 cobblestone in a ring. Put the thing to cook on top and fuel (coal, charcoal, logs, planks) on the bottom. Cooked meat is much better than raw.
Smelting logs makes charcoal. A torch is a stick with coal or charcoal on top: torches stop monsters spawning near them.
## Basics: Surviving the night | survive the night, night time, monsters at night, where to hide, zombies, what comes out at night
At night monsters spawn in the dark: zombies walk at you, skeletons shoot arrows, creepers sneak up and explode, spiders climb walls.
Hide: dig 3 blocks into a hill and put a block behind you, or build a small hut out of anything and put a torch inside. Craft and smelt while you wait. A bed (3 wool + 3 planks) skips the night and sets where you respawn: get one early.
## Basics: Getting stronger | getting stronger, progression, tiers, what next, upgrade tools, stone to iron
Tools go wood, stone, iron, diamond, netherite. Each mines the next: stone mines iron, iron mines diamonds, diamond mines obsidian.
Iron is the big early goal: iron ore is tan stone with orange specks. Smelt it into ingots for an iron pickaxe, sword, armor, a shield (iron + planks) and a bucket (3 iron in a V). Water from a bucket placed as you land cancels fall damage.
## Basics: Building your first base | first base, base, home, build a house, where to live, chest, storage
Build a house with a door so mobs can't walk in, and light it inside and out. Chests (8 planks in a ring) hold your stuff. Keep a crafting table, a furnace, chests and your bed inside. Write down your coordinates (F3) so you can find it again.
## Basics: Dying | dying, i died, lost my stuff, death, items disappear
When you die you drop everything where you died, and it disappears after 5 minutes: hurry back. With keepInventory on (a game rule) you keep everything.
## Basics: Golden rules | golden rules, rules, tips, survival tips, most important
1. Get a bed early. 2. Never go anywhere without food. 3. Light everything up. 4. Never dig straight down (or straight up). 5. Run from creepers, or hit them and back up. 6. Iron armor and a shield change everything.
## Survival: Your first day | first day, day one, start, beginning, new world, just spawned, what do i do first
Punch a tree for 4-5 logs, turn them into planks and make a crafting table and some sticks. Make a wooden pickaxe, mine about 10 stone, then make stone tools: pickaxe, axe, sword and shovel.
Before dark: collect food (kill a couple of animals, grab apples), make a furnace from 8 cobblestone, and find or dig a shelter. Torches are a stick plus coal or charcoal.
## Survival: Your first night | first night, night, dark, sunset, hide, mobs at night
Monsters spawn in darkness. Easiest safe spot: dig 3 blocks into a hill and wall yourself in, or build a small hut and light it inside. Use the night to smelt, craft and plan.
Sleeping in a bed skips the night and sets your respawn point. A bed is 3 wool and 3 planks; sheep give wool (shears give more than killing).
## Survival: Food | food, hunger, eat, starving, hungry, best food
Cooked meat (steak, porkchop) restores the most. Bread from wheat is the easy farm food. Golden carrots are the best for saturation. Don't eat rotten flesh unless desperate (it can poison you), and avoid spider eyes and poisonous potatoes.
Keep your hunger above 6 bars so you can sprint, and above 9 so you heal by yourself.
## Survival: Mining safely | mining, mine safely, caves, strip mine, branch mine, digging
Never dig straight down or straight up. Carry a water bucket for lava and falls, torches for light, and food. Strip-mine in 2-high tunnels with branches every 3 blocks.
Listen for mobs, place blocks behind you in big caves, and mark the way home with torches on one side.
## Survival: Ore heights | where to find, y level, ore levels, diamonds level, iron level, which level, diamonds, diamond, find diamonds, what level, ore, ores, find iron, find gold, find redstone, find coal
Diamonds: deep down, best around Y -59. Redstone: also near the bottom. Gold: around Y -16 (and anywhere in badlands). Lapis: around Y 0. Iron: plenty around Y 16 and high in mountains. Copper: around Y 48. Coal: everywhere above Y 0, lots around Y 96. Emeralds: only in mountains, high up.
Deepslate ores take longer to mine but drop the same.
## Survival: Tools and their tiers | tool tiers, pickaxe tier, which pickaxe, what can mine
Wood mines stone and coal. Stone mines iron, copper and lapis. Iron mines gold, diamonds, redstone and emeralds. Diamond mines obsidian and ancient debris. Netherite is the best and doesn't burn in lava.
Unbreaking and mending make tools last; an anvil repairs them.
## Survival: Lava and water | lava, water bucket, falling, fall damage, mlg
A water bucket placed under you as you land cancels fall damage. Water poured on lava turns still lava into obsidian and flowing lava into cobblestone. If you fall in lava, drink fire resistance or get out and jump into water.
## Survival: Respawning and dying | death, die, respawn, spawn point, lost items
Your items drop where you die and vanish after 5 minutes (unless a grave mod keeps them). A bed or respawn anchor sets where you come back. Write down coordinates (F3) of your base and where you died.
## Survival: Armor | armor, which armor, best armor, protection
Leather, then iron, then diamond, then netherite. A full iron set already makes most mobs easy. Protection IV on every piece is the usual best enchant; add Feather Falling on boots.
A shield blocks almost everything from the front, including creeper blasts and arrows.
## Farming: Crop farms | crops, wheat, carrots, potatoes, beetroot, farm, farmland, hoe
Use a hoe on dirt near water: one water block keeps farmland wet up to 4 blocks away. Plant seeds, carrots or potatoes; they need light to grow, so add torches. Bone meal speeds growth.
Harvest when fully grown and replant. Villager farmers can run a farm for you.
## Farming: Sugar cane, pumpkins and melons | sugar cane, paper, pumpkin, melon
Sugar cane grows on sand or dirt right next to water, up to 3 tall: break the second block so the bottom regrows. Pumpkin and melon stems need an empty dirt or grass block beside them for the fruit.
## Farming: Animals | animals, breed, breeding, cows, sheep, pigs, chickens, animal farm
Wheat breeds cows, sheep and goats. Carrots, potatoes or beetroot breed pigs. Seeds breed chickens. Dandelions or carrots breed rabbits. Babies grow up in about 20 minutes.
Keep at least two of each so you can always breed more. Fences keep them in; a lead moves them.
## Farming: Bees | bees, honey, honeycomb, beehive
Put a campfire under a hive or nest so the bees stay calm, then use shears for honeycomb or a glass bottle for honey. Bees need flowers nearby and pollinate crops as they go.
## Farming: Villagers and trading | villager, villagers, trading, trade, librarian, breed villagers
Villagers take jobs from job blocks: lectern = librarian (enchanted books), composter = farmer, blast furnace = armorer. Trade emeralds; trading levels them up and unlocks better trades.
To breed them they need beds and food (bread, carrots or potatoes). Cure zombie villagers (weakness potion, then golden apple) for big discounts.
## Farming: Iron farms | iron farm, iron golem, golems
Iron golems spawn near villagers that have beds and feel scared. A simple iron farm keeps three villagers with beds, shows them a zombie they can't reach, and drops the golems into lava or onto a killing floor so the iron is collected by a hopper.
## Farming: Cobblestone and stone | cobblestone generator, cobble gen, infinite stone
Lava flowing into water makes cobblestone over and over. With a pickaxe you can mine it forever. Smelt cobblestone into stone, and stone into smooth stone.
## Farming: Tree farms | tree farm, wood farm, saplings
Plant saplings with room above them (spruce and dark oak can grow 2x2 into giant trees). Bone meal makes them grow instantly. Replant from the saplings the leaves drop.
## Farming: Mob farms | mob farm, xp farm, experience, grinder
Mobs spawn in darkness on solid blocks. A dark room high above the ground, with water flowing mobs into a 22-block drop, gives drops and easy XP. Spawner rooms from dungeons make great XP farms.
## Redstone: Basics | redstone basics, redstone dust, power, signal
Redstone dust carries a signal up to 15 blocks; it gets weaker by 1 each block. A repeater boosts it back to full and adds a delay (1-4 ticks). A redstone torch is always on and turns off when the block it's on gets power.
Levers and buttons switch things; pressure plates detect walking; tripwire detects passing.
## Redstone: Comparators and observers | comparator, observer, detector
A comparator compares or subtracts signals, and reads how full a chest, hopper or furnace is. An observer gives a pulse when the block it faces changes: perfect for crop and sugar cane farms.
## Redstone: Pistons | piston, sticky piston, doors, hidden door
A piston pushes up to 12 blocks. A sticky piston (piston + slime ball) pulls the block back too. Obsidian and things like chests can't be moved. Two sticky pistons make a 2-high flush door.
## Redstone: Moving items | hopper, dropper, dispenser, item sorter, sorting system
Hoppers move items down or sideways into containers, and stop when powered. Droppers spit items out; dispensers use them (shoot arrows, place water, equip armor).
An item sorter uses hoppers with comparators that let only one kind of item through.
## Redstone: Simple circuits | clock, circuit, flip flop, daylight sensor, automatic
A clock is a loop that keeps pulsing (an observer facing another observer is the smallest). A daylight sensor turns things on at day or night. A T flip-flop turns one button into on/off.
## Combat: Fighting basics | fight, fighting, combat, how to fight, pvp
Wait for the attack bar to refill between swings for full damage. Sprint-hit to knock enemies back. Swords sweep crowds; axes hit hard and disable shields. Keep a shield in your off hand.
Fight in daylight, on your terms, and never with an inventory you can't afford to lose.
## Combat: Creepers | creeper, creepers, explode
Creepers hiss and blow up when close. Hit them, then step back, and repeat. Shields block the blast. Cats and ocelots scare them away. If lightning charges one, its blast drops mob heads.
## Combat: Skeletons | skeleton, skeletons, stray, arrows
Skeletons shoot from range: close the distance fast or block with a shield, and use corners. Strays (snowy biomes) give slowness arrows. They drop bones (bone meal) and arrows.
## Combat: Zombies and drowned | zombie, zombies, husk, drowned, trident
Zombies are slow and easy one at a time. Husks don't burn in the sun. Drowned live in water and can throw tridents: the only way to get a trident is from a drowned.
## Combat: Spiders | spider, spiders, cave spider, string
Spiders climb walls and are calm in daylight. Cave spiders (mineshafts) poison you: break the spawner or block it with torches around it. String makes bows, wool and fishing rods.
## Combat: Endermen | enderman, endermen, ender pearl, pearls
Don't look at their eyes: wearing a carved pumpkin lets you look safely. Fight them under a 2-block-high roof so they can't reach you, or stand in water (water hurts them). They drop ender pearls.
## Combat: Witches | witch, witches
Witches throw poison and slowness and heal themselves: rush them. They drop glowstone, redstone, sugar and bottles.
## Combat: Slimes and phantoms | slime, slimes, phantom, phantoms, membrane
Slimes split when killed; small ones drop slime balls. They spawn in swamps and slime chunks. Phantoms come at night after 3 nights without sleep: sleep to stop them. Their membranes repair elytra and brew slow falling.
## Combat: Raids and illagers | raid, pillager, pillagers, illager, evoker, vindicator, ravager, bad omen
Killing a raid captain gives Bad Omen; walking into a village then starts a raid. Ring the bell to make raiders glow. Evokers summon fangs and vexes: kill them first; they drop totems of undying. Vindicators hit hard; ravagers are big tanks.
## Combat: Warden | warden, deep dark, sculk, ancient city
The Warden is far stronger than you. In the deep dark, sneak, avoid sculk shriekers, and use wool to muffle vibrations. If it appears, leave: throw snowballs or arrows away from you to distract it.
## Combat: Guardians | guardian, guardians, elder guardian, mining fatigue
Guardians in ocean monuments shoot lasers. Three elder guardians give mining fatigue: drink milk to clear it after you kill them. Sponges inside dry out water.
## Combat: Nether mobs | blaze, blazes, ghast, ghasts, piglin, piglins, hoglin, wither skeleton, magma cube
Blazes shoot fireballs: fire resistance helps, snowballs hurt them, and they drop blaze rods. Ghast fireballs can be hit back at them. Piglins leave you alone if you wear any gold armor, and they barter for gold ingots. Hoglins are scared of warped fungus. Wither skeletons cause withering and drop their skulls.
## Combat: The Wither | wither, nether star, beacon boss
Build it from 4 soul sand in a T with 3 wither skeleton skulls on top, ideally underground. It explodes when spawned and at half health. Smite and a good bow help. It drops a nether star for a beacon.
## Enchanting: Enchanting table | enchanting, enchant, enchanting table, bookshelves, level 30
An enchanting table needs a book, 2 diamonds and 4 obsidian. Put 15 bookshelves around it, one block away, for level 30 enchantments. Each enchant costs lapis lazuli and levels.
## Enchanting: Anvils and books | anvil, enchanted book, combine, too expensive, grindstone
An anvil (3 iron blocks + 4 iron ingots) combines enchanted books with gear and renames items. Costs rise each time an item is worked on: apply big enchants first. A grindstone removes enchantments and gives some XP back.
## Enchanting: Best enchantments | best enchantments, mending, unbreaking, fortune, silk touch, sharpness, efficiency
Pickaxe: Efficiency V, Unbreaking III, Fortune III (more ore) or Silk Touch, Mending. Sword: Sharpness V, Looting III, Sweeping Edge, Mending. Armor: Protection IV, Unbreaking III, Mending. Bow: Power V, Infinity or Mending.
Mending comes from librarian trades, fishing and loot chests; it repairs gear with the XP you pick up.
## Enchanting: Experience | xp, experience, levels, get xp
Mining coal, lapis, redstone, diamonds and quartz, smelting, breeding, fishing, trading and killing mobs all give XP. Mob farms and furnace chains are the easy way to level up.
## Brewing: Brewing basics | brewing, potions, potion, brewing stand, awkward potion
A brewing stand is a blaze rod and 3 cobblestone; blaze powder fuels it. Water bottles plus nether wart make awkward potions, the base for almost everything.
Redstone makes a potion last longer, glowstone makes it stronger, gunpowder makes it a throwable splash potion, and dragon's breath makes a lingering one.
## Brewing: Potion recipes | potion recipes, fire resistance, healing, strength, swiftness, night vision, invisibility, water breathing, slow falling, regeneration
Add to an awkward potion: magma cream = fire resistance, glistering melon = healing, blaze powder = strength, sugar = swiftness, golden carrot = night vision, pufferfish = water breathing, phantom membrane = slow falling, ghast tear = regeneration, rabbit foot = leaping.
A fermented spider eye flips a potion: night vision becomes invisibility, swiftness becomes slowness, healing becomes harming.
## Nether: Getting there | nether portal, nether, portal, obsidian, how to get to the nether
A portal is a frame of obsidian at least 4 wide and 5 tall (corners optional), lit with flint and steel. Each block in the Nether is 8 in the Overworld, so it's great for fast travel.
Bring fire resistance, food, blocks, and wear one piece of gold armor so piglins stay calm. Beds explode there.
## Nether: Fortresses and bastions | fortress, nether fortress, bastion, nether wart, blaze rods
Fortresses (dark nether brick) have blazes, wither skeletons and nether wart. Bastions (blackstone) are full of piglins and treasure, including netherite upgrade templates and gold.
## Nether: Netherite | netherite, ancient debris, netherite ingot, smithing template, upgrade
Ancient debris is rare, around Y 15 in the Nether; beds or TNT blast big areas to find it. Smelt it into scrap. 4 scrap + 4 gold = 1 netherite ingot. At a smithing table, a netherite upgrade template + diamond gear + an ingot upgrades it. Copy a template with 7 diamonds and netherrack.
## Nether: Bartering | barter, bartering, piglin trade, gold for piglins
Throw gold ingots to adult piglins: they give random items like ender pearls, fire resistance potions, obsidian, string and soul sand. A great early source of pearls.
## End: Finding the stronghold | stronghold, eye of ender, ender eye, end portal, find the end
An eye of ender is an ender pearl plus blaze powder. Throw one and follow where it flies; when it goes down, dig. The end portal needs 12 eyes in the frame (some may already be filled). Bring about 12-16 eyes.
## End: The Ender Dragon | ender dragon, dragon, beat the dragon, end crystals
Bring a bow, lots of arrows, blocks, food, a water bucket and slow falling. Destroy the end crystals on the pillars first (some are caged: climb up or shoot through gaps). When the dragon perches on the portal, hit it. Don't look at endermen: wear a pumpkin.
## End: End cities and elytra | end city, elytra, shulker, shulker box, gateway
After the dragon, throw an ender pearl into a gateway to reach the outer islands. End cities have shulkers (levitation, shulker shells for shulker boxes) and ships with an elytra. Firework rockets boost elytra flight.
## Ocean: Breathing and swimming | underwater, swim, breathing, respiration, aqua affinity, depth strider, conduit, turtle helmet
Respiration lets you breathe longer, Aqua Affinity mines fast underwater, Depth Strider swims fast. A turtle helmet (5 scutes from baby turtles growing up) gives extra air. A conduit (heart of the sea + 8 nautilus shells, framed with prismarine) gives water breathing nearby.
## Ocean: Treasure | shipwreck, buried treasure, treasure map, heart of the sea, ocean monument
Shipwrecks hold treasure maps; the X marks buried treasure with a heart of the sea. Ocean monuments hold gold blocks, sponges and prismarine.
## Building: Better builds | build, building, house ideas, how to build better, design
Use 2-3 block types that go together, add depth (beams, pillars, window frames sticking out), give roofs an overhang, and avoid flat single-block walls. Light inside and outside so mobs can't spawn. Paths and fences make a base feel finished.
## Building: Lighting | light, lighting, torches, mob spawning, mobs spawning in base
Hostile mobs spawn where block light is 0. A torch lights about 12 blocks around it; lanterns, glowstone and sea lanterns are brighter-looking. Light every dark patch around your base.
## Create: Getting started | create, create mod, start create, andesite alloy, where to start create
Make andesite alloy first (andesite + iron nuggets, or zinc nuggets). It builds shafts, cogwheels, gearboxes and casings. Hold W over a Create item to watch its Ponder tutorial.
## Create: Power and stress | stress, su, rpm, overstressed, water wheel, windmill, power create
Machines need rotation. Water wheels and windmills make it; each source gives stress capacity (SU), each machine uses some. Too many machines = overstressed (everything stops). Goggles show stress and speed. Bigger wheels, more sails or a steam engine fix it.
## Create: Steam engine | steam engine, boiler, blaze burner, fluid tank
A steam engine sits on a fluid tank fed with water and heated by blaze burners below. More burners and a bigger tank = more power. Feed burners coal or lava; blaze cakes superheat them.
## Create: Processing | mechanical press, mixer, basin, brass, crushing wheels, millstone
A mechanical press flattens ingots into sheets and compacts in a basin. A mechanical mixer over a basin mixes; heated by a blaze burner it makes brass (copper + zinc). Millstones and crushing wheels grind ores into crushed ore for more ingots.
## Create: Moving things | belt, belts, deployer, funnel, chute, contraption, mechanical drill
Belts carry items (belt connectors are made from dried kelp). Funnels and chutes move items in and out. Deployers act like a player. Drills, saws and harvesters on moving contraptions mine, cut and farm automatically.
## Create: Trains | train, trains, track, station, bogey, glue
Lay track, place a station, put bogeys on the track (use train casing), build the train, glue it all with super glue, add controls and a seat, then press assemble at the station.
""";

    /** Broad words: they help, but a specific word (a mob, an item) should win. */
    private static final java.util.Set<String> GENERIC = java.util.Set.of("fight", "fighting", "combat", "how to fight", "build", "building",
            "farm", "food", "night", "mining", "armor", "light", "potion", "potions", "create", "ore", "ores", "diamond", "diamonds");

    public static final List<Entry> ENTRIES = new ArrayList<>();
    static {
        Entry cur = null;
        StringBuilder text = new StringBuilder();
        for (String line : DATA.split("\n")) {
            if (line.startsWith("## ")) {
                if (cur != null) ENTRIES.add(new Entry(cur.chapter(), cur.title(), cur.keys(), text.toString().trim()));
                String head = line.substring(3);
                String[] hk = head.split("\\|", 2);
                String[] ct = hk[0].split(":", 2);
                List<String> keys = new ArrayList<>();
                for (String k : hk.length > 1 ? hk[1].split(",") : new String[0]) if (!k.isBlank()) keys.add(k.trim().toLowerCase(Locale.ROOT));
                cur = new Entry(ct[0].trim(), ct.length > 1 ? ct[1].trim() : ct[0].trim(), keys, "");
                text = new StringBuilder();
            } else if (cur != null) {
                text.append(line).append("\n");
            }
        }
        if (cur != null) ENTRIES.add(new Entry(cur.chapter(), cur.title(), cur.keys(), text.toString().trim()));
    }

    public static List<String> chapters() {
        List<String> out = new ArrayList<>();
        for (Entry e : ENTRIES) if (!out.contains(e.chapter())) out.add(e.chapter());
        return out;
    }

    /** The chapter a word names ("enchanting", "redstone"...), or null. */
    public static String chapterFor(String q) {
        String t = q.toLowerCase(Locale.ROOT).trim();
        for (String c : chapters()) {
            String lc = c.toLowerCase(Locale.ROOT);
            if (t.equals(lc) || t.equals(lc + "s") || t.replaceAll("^(the|about) ", "").equals(lc)) return c;
        }
        if (t.matches("(enchant|enchantments?)")) return "Enchanting";
        if (t.matches("(potions?|brew)")) return "Brewing";
        if (t.matches("(fighting|mobs?|monsters?)")) return "Combat";
        if (t.matches("(the basics|basic|how to play|playing|minecraft|survival basics|beginner)")) return "Basics";
        if (t.matches("(farms?)")) return "Farming";
        if (t.matches("(the end|ender dragon fight)")) return "End";
        return null;
    }

    /** Best matching pages for a question, best first (empty if nothing fits). */
    public static List<Entry> search(String question, int max) {
        String q = " " + question.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim() + " ";
        Map<Entry, Integer> scores = new LinkedHashMap<>();
        for (Entry e : ENTRIES) {
            int s = 0;
            for (String k : e.keys())
                if (q.contains(" " + k + " ") || k.length() > 6 && q.contains(k)) s += GENERIC.contains(k) ? 4 : 6 + k.length(); // "blaze" beats "fight"
            for (String w : e.title().toLowerCase(Locale.ROOT).split("[^a-z]+")) if (w.length() > 3 && q.contains(" " + w)) s += 3;
            if (q.contains(" " + e.chapter().toLowerCase(Locale.ROOT))) s += 2;
            if (s >= 4) scores.put(e, s);
        }
        List<Entry> out = new ArrayList<>(scores.keySet());
        out.sort((a, b) -> scores.get(b) - scores.get(a));
        return out.size() > max ? out.subList(0, max) : out;
    }

    public static List<Entry> chapter(String c) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : ENTRIES) if (e.chapter().equalsIgnoreCase(c)) out.add(e);
        return out;
    }

    /** A few pages as plain text, for the AI brain's background reading. */
    public static String forAi(String question) {
        List<Entry> l = search(question, 2);
        if (l.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\nHandbook pages that may help:\n");
        for (Entry e : l) sb.append("- ").append(e.title()).append(": ").append(e.text().replace("\n", " ")).append("\n");
        return sb.toString();
    }

    private Knowledge() {}
}
