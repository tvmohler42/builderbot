# Builder Bot (Minecraft 1.20.1 Forge), v6

A robot helper you can talk to. Create is optional: without it, everything except the Create machine features still works.

**Building and making things**
- **Builds schematics.** It builds Create schematics block by block.
- **Crafts anything.** It knows every installed mod's recipes and works out whole crafting chains, using Create machines when needed.
- **Learns your machines.** It keeps them running, rebuilds them perfectly, builds working copies, and improves them (with undo).

**Getting things for you**
- **Mining expeditions.** It brings back an exact amount of any ore: diamonds, iron, Create zinc.
- **The Nether and the End.** Nether trips for netherite, End trips for ender pearls.
- **Delivery.** Exact amounts of anything, your best food when you're hungry, a full suit of armor, or a specific weapon or piece of armor, delivered to you **or to another player**.

**Running your base**
- **Animal farms.** It builds pens, breeds animals, harvests meat and shears sheep.
- **Crop farms.** It builds fields, harvests ripe crops and replants.
- **Storage.** It sorts your chests and empties farm collectors into storage.
- **Named storage areas.** It moves items between areas, and fills chests with more of what they already hold.
- **Safety.** It only uses chests you approve, and only you (and people you trust) can give it orders.

**Talking to it**
- **Phone (Bot Remote).** Buttons and a type-anything box.
- **Voice calls.** Talk through your microphone.
- **A name.** Call it Sparky and talk to it in chat.

**Gravestone.** If it gets knocked out, it leaves a grave with all its stuff and goes back for it.

## Download

**Get the latest jar from the [Releases page](https://github.com/tvmohler42/builderbot/releases)**: `builderbot-1.20.1-7.1.0.jar`, not the "-slim" one. Put it in your `mods` folder (in CurseForge: your profile → ⋮ → Open Folder → mods).

In game, you get a **Builder Bot Guide** book when you place your bot. Type `/bot help` any time for a quick list of what to say, or `/bot guide` for a new copy of the book.

## Building the .jar yourself

You need **Java 17**. Then run, in the project folder:

```
gradlew.bat build        (Windows)
./gradlew build          (Mac/Linux)
```

Install **`build/libs/builderbot-1.20.1-7.1.0.jar`**, the one without "-slim" (that one has no voice).

**No Java?** Push the folder to GitHub. The included workflow builds it on the **Actions** tab.

Put the jar in your CurseForge profile's `mods` folder: ⋮ → Open Folder → mods.

## Getting started

1. **Craft the bot:** glass on top, iron block / redstone block / iron block, then iron block / crafting table / iron block. Place it. You get its **phone (Bot Remote)** and a **guide book**.
2. **Give it chests to use.** It won't touch any chest until you do. Two ways:
   - **Storage area:** hold the remote and **sneak + right-click two opposite corners** of your storage room. An orange outline shows the area. Every chest and barrel inside is the bot's to use, including chests you add later.
   - **Single chests:** look at a chest and say "use this chest" (`/bot chest add`).
3. **Name it:** "your name is Sparky" (`/bot name Sparky`).
4. **Talk to it** whichever way you like:
   - the **phone** (right-click with the remote)
   - **chat:** `Sparky, get me 10 diamonds`
   - **voice:** press **B**
   - `/bot` commands

**Voice setup (one time):**
1. Download **vosk-model-small-en-us-0.15** from https://alphacephei.com/vosk/models.
2. Unzip it into `.minecraft/config/builderbot/` (in CurseForge, that's the profile folder's `config`).
3. Rename the folder to `vosk-model`.

On a call, say its name first ("Sparky, sort my chests"). After that it listens for 15 seconds, so you can follow up without repeating the name. It answers out loud. Say "hang up" or press B to end the call.

## Things you can say

| Say | It does |
|---|---|
| "get me ten diamonds", "bring a stack of iron" | Gets them (chests, crafting, mining, expeditions, trips) and hands them to you |
| "get Steve ten diamonds", "bring 5 torches to Alex" | Same, but delivers to that player |
| "mine twenty redstone" | Mining expedition |
| "make 32 andesite alloy" | Crafts it |
| "I'm hungry", "bring me food" / "give Steve some food" | Brings the best food from storage (cooks if needed) |
| "suit me up" / "suit up Alex" | Best full suit of armor from your armory, put on |
| "bring me my diamond sword and shield", "hand me my pickaxe" | That exact gear (best copy), in your hands or worn |
| "make a cow farm", "make a sheep pen" | Builds a pen and brings animals |
| "make a wheat farm", "plant a potato field" | Builds or takes over a crop field |
| "tend the farms", "harvest", "breed" | Breeds, harvests meat, shears, harvests crops, replants, stores produce |
| "sort my chests" | Sorts storage by category |
| "collect my iron farm" | Empties farm collectors into storage |
| "learn this machine as alloy" (look at it) | Learns it |
| "maintain", "check my machines" | Upkeep / quick check |
| "rebuild alloy", "copy alloy", "improve alloy", "undo alloy" | Perfect rebuild / working copy / upgrades / revert |
| "build my house" | Builds that schematic |
| "use this chest", "use the chests around me", "don't use this chest" | Approve or remove chests |
| "call this area ores" (stand in it) | Names a storage area |
| "move everything from mine to vault", "take the iron from mine and put it in storage" | Carries items between areas |
| "fill this chest" (look at it), "fill the ores area", "restock the vault" | Fills chests with more of what's already in them |
| "listen to Steve too", "stop listening to Steve" | Shares control of the bot |
| "protect my base", "protect 40 blocks", "guard my base", "stop guarding" | Security for your area |
| "autopilot on" | Looks after everything by itself |
| Anything else ("why isn't iron working?", "what should I build next?") | The AI brain answers and acts (needs an API key) |
| "come here", "go home", "set home", "status", "stop" | What it sounds like |

## Commands

Commands go to your linked bot (via the remote), or the nearest bot you're allowed to control.

| Command | What it does |
|---|---|
| `/bot get <item> [count]` | Gets that many and brings them to you |
| `/bot give <player> <item> [count]` | Gets that many and delivers them to another player |
| `/bot mine <item> [count]` | Mining expedition (or Nether trip) for an ore |
| `/bot craft <item> [count]` | Makes items and keeps them in the bot |
| `/bot food [count]`, `/bot feed <player> [count]` | Brings food to you or someone else |
| `/bot autofood on\|off` | Brings food automatically when you're hungry (on by default) |
| `/bot suit`, `/bot equip <player> suit` | Best armor set, worn |
| `/bot gear <what>`, `/bot equip <player> <what>` | Specific gear: `diamond_sword`, `bow`, `shield`, `boots`, `pickaxe, shield`... |
| `/bot armory add` / `clear` | Marks the chest you're looking at as your armor chest |
| `/bot ranch <animal> [keep]` | Builds a pen where you're looking (cow, sheep, pig, chicken, rabbit, goat) |
| `/bot cropfarm <crop>` | Crop field where you're looking (wheat, carrot, potato, beetroot) |
| `/bot tend`, `/bot autofarm <min>`, `/bot fields` | Farm chores now / on a timer / list farms |
| `/bot chest add` / `remove` / `area [r]` / `list` / `clear` | Approved chests |
| `/bot area name <name>` / `list` / `remove` / `clear` | Storage areas (draw new ones with the remote) |
| `/bot move <from> <to> [item]` | Moves everything (or one item) between areas. Places: an area name, `here`, `chest` (the one you're looking at), `storage` |
| `/bot fill [where]` | Fills the chest you're looking at (or an area) with more of the same items |
| `/bot trust <player>`, `/bot untrust <name>`, `/bot trusted` | Who else it listens to (owner only) |
| `/bot sort`, `/bot farm add <name>`, `/bot collect [farm]`, `/bot autocollect <min>` | Storage and farm collectors |
| `/bot learn <name> [radius]`, `/bot machines`, `/bot forget <name>` | Learned machines |
| `/bot maintain [name]`, `/bot autocare <min>`, `/bot check` | Machine upkeep |
| `/bot rebuild <name>`, `/bot copy <name> [rot]`, `/bot improve <name>`, `/bot undo <name>` | Rebuild / copy / improve / revert |
| `/bot build <schematic> [rot]`, `/bot build <schematic> at <x y z>`, `/bot schematics` | Schematics |
| `/bot name <name>`, `/bot sethome`, `/bot home`, `/bot come`, `/bot status`, `/bot stop` | Basics |

## Farms

**Animal farms.** Look at a flat spot and say "make a cow farm" (`/bot ranch cow 8`).
- It crafts fences, builds a 9×9 pen with a gate, and leads cows it finds nearby into it.
- It won't take animals that look like they belong to someone: named, leashed, tamed or penned.
- On each round of chores it:
  - **Breeds** pairs with the right food until there are as many as you asked for.
  - **Harvests** extra adults for meat. It never touches babies.
  - **Shears** sheep, if it has shears.
  - **Picks up** eggs.

**Crop farms.** Look at some dirt and say "make a wheat farm" (`/bot cropfarm wheat`).
- It digs a water hole, tills a 9×9 plot and plants it. If you're looking at existing farmland, it takes that over instead.
- On each round it harvests ripe crops and replants right away. Modded crops work too.

**Chores.** "Tend the farms" (`/bot tend`), or `/bot autofarm 15` for every 15 minutes. All the meat, wool, eggs and crops go to storage. It keeps a few seeds and some animal feed for next time.

## Storage areas: naming, moving, filling

- **Naming.** New areas start as `area1`, `area2` and so on. Stand inside one (or look at it) and say "call this area ores" (`/bot area name ores`).
- **Moving.** "Move everything from mine to vault", or "take the iron from mine and put it in storage".
  - The bot carries it over, as many trips as it takes, putting things next to matching items.
  - Places can be an area name, "here" (the area you're standing in), "this chest" (the one you're looking at) or "storage" (all approved chests).
- **Filling.** "Fill this chest" (look at it), "fill the ores area" or "restock the vault".
  - It tops up partial stacks and shares the empty slots between the items already in each chest.
  - It takes from your other approved chests first, then crafts or mines what's missing. It never takes from the chests it's filling.
  - **Limit:** it crafts or mines at most 256 of each item per run, so a chest of diamonds doesn't send it on a giant dig. Say "fill" again for more.
  - Tools and enchanted gear aren't copied.

## Food and armor

- **Food.** "Bring me food" brings 16 of the most filling food in your storage. It skips rotten flesh, raw chicken and golden apples. If you only have raw meat or potatoes, it cooks some.
  - When your hunger drops low and the bot is free and nearby, it brings food on its own. Turn that off with `/bot autofood off`.
- **Suit.** "Suit me up" takes the best helmet, chestplate, leggings and boots, judging by material, enchantments and wear.
  - It looks in your armory first (`/bot armory add` on your armor chests), then your approved storage.
  - Pieces go straight onto you if that slot is empty. Otherwise they go in your inventory.
- **Specific gear.** "Bring me my netherite helmet and my bow" gets exactly those, the best copy of each.
  - Asking by type ("my sword", "my boots") gets the best one of that kind.
  - Weapons and tools go in your hand if it's empty, and a shield goes in your off-hand.
  - If you don't have one, it says so instead of crafting one. Say "make a diamond sword" for that.

## For other players

- **Deliveries:** add a name and it goes to that player: "get Steve 10 diamonds", "give Alex some food", "suit up Steve", "bring my bow to Alex". You both get a message when it's delivered.
- **Sharing control:** "listen to Steve too" (`/bot trust Steve`) lets Steve give it orders, link his own remote, call it and ask for things. Only you can add or remove people.

## AI brain (optional, recommended)

Give the bot a real AI brain (Claude) and it can understand anything you say, hold a conversation, and reason through problems:
- "Why isn't my iron machine working?" It inspects the machine block by block (speeds, stress, facing, full or empty chests, missing parts), finds the cause, fixes what it can, and tells you exactly what to do.
- "Build me a wheat farm by the house, then sort my chests." It plans the steps and runs its own commands.
- Follow-up questions work, because it remembers the conversation.
- When maintenance finds a problem it can't fix, the AI investigates and explains it (at most once every 30 minutes per machine).

**Setup:**
1. Make an API key at **https://console.anthropic.com** (pay-as-you-go; a question usually costs a fraction of a cent).
2. Open `config/builderbot-common.toml`. On a server, open the **server's** copy.
3. Under `[ai]`, set `aiApiKey = "your-key"`, then restart.
4. Optional: `aiModel` can be `claude-sonnet-5-5` (default, smart), `claude-haiku-5-5` (cheaper) or `claude-opus-5-5` (smartest).

**Or run the brain on your own PC, free, with Ollama:**
1. Install Ollama from **https://ollama.com** and run `ollama pull qwen2.5:7b` in a terminal. For a 12 GB+ graphics card, use `qwen2.5:14b`, which is smarter.
2. In `config/builderbot-common.toml`, under `[ai]`, set `aiProvider = "local"` and `aiModel = "qwen2.5:7b"`. No key needed.
3. **If the Minecraft server runs on a different computer** than Ollama:
   - set `aiUrl = "http://YOUR-PC-IP:11434/v1/chat/completions"`
   - start Ollama with the environment variable `OLLAMA_HOST=0.0.0.0` so the server can reach it.
4. Restart the server.

A local model is free and private, but not as smart as Claude, especially at diagnosing machines. Your PC has to be on with Ollama running.

You can also use an OpenAI key: set `aiProvider = "openai"`, `aiApiKey = "sk-..."`, `aiUrl = "https://api.openai.com/v1/chat/completions"` and `aiModel = "gpt-4o-mini"`.

**How it gets used:**
- Anything the built-in rules don't understand goes to the AI. That includes the phone's text box, "Sparky, ..." in chat, `/bot ask <anything>`, and voice (when you say its name).
- Simple commands like "sort my chests" still run instantly and free, without the AI.

**Keep the key secret.** Anyone who has it can spend money on your Anthropic account, so don't share your config folder. What you say to the bot, plus what it can see of your machines and storage, is sent to Anthropic to answer you.











### Upgrades: make it tougher and stronger

It starts as a sturdy helper (60 health, 6 damage) and gets stronger with upgrades. Sneak + right-click it holding the
material for the next level, or say "upgrade armor" / "upgrade strength" and it fetches or makes the material itself
(from your approved chests, crafting or mining). `/bot upgrades` shows its levels and what's next.

| Level | Armor (health, defense) | Strength (damage) |
|---|---|---|
| 1 | 4 iron blocks | 4 redstone blocks |
| 2 | 4 gold blocks | 6 iron blocks |
| 3 | 8 diamonds (also: immune to fire and lava) | 8 diamonds |
| 4 | 3 diamond blocks | 2 diamond blocks |
| 5 | 4 netherite ingots | 2 netherite ingots |

Maxed out: 300 health, full armor, no knockback, explosions do a third of their damage, fast self-repair, and 25 damage
a punch (an iron golem has 100 health and hits for about 15). At every level it hits back at anything that attacks
it and protects you from monsters nearby. It never hurts players (it shoves them away), pets, villagers or golems,
and leaves endermen and piglins alone unless they start it. You and trusted players can't hurt it by accident.

### Learn any machine and build it anywhere

Look at a machine and say "learn this coal machine" (or `/bot learn coal`). The bot follows every connected part,
records each block, its direction and its settings (filters, deployer modes, chain/belt setup), watches it run,
and saves it as a schematic (`coal.nbt`) even if there never was one. Then look where you want another and say
"build coal": it gathers and crafts everything and builds an exact copy with the same settings.
`/bot build coal 90` rotates it.
`/bot build <schematic> at <x y z>` puts the schematic's corner exactly on that block, unrotated. Use it for builds that come in several pieces stacked on the same corner.

### It knows where things are

`/bot where <item>` (or "where are my diamonds") lists what the bot carries, which of your chests hold it (anywhere
loaded) and the nearest place to dig it up. Fetching, gathering and building teleport straight to anything more than
24 blocks away (`teleportDistance` in the config), and gathering searches the whole loaded world, not just nearby.




























### Minecraft knowledge and decisions

Four layers: **knowledge** (Facts from the game's registries, tags, tiers, rarity, food and fuel values and mob
attributes, so modded things work; the handbook; every recipe via the Planner), **decisions** (survival needs,
progression, danger, inventory, valuables), **planning** (the Planner) and **doing** (the jobs). Routine decisions are
local; the AI brain gets a `minecraft_knowledge` tool and the current progress for harder requests.

- **What is it?** "what is a blaze rod", "is netherite valuable", "what's a hoglin" (`/bot whatis`): tier, food,
  fuel, valuable or renewable, how it's obtained, recipes it's used in; or a mob's temper, health, damage and danger.
- **Progression:** "what stage are we" (`/bot stage`): from what you, the bot and your chests hold (and machines
  placed nearby). After iron it plans shield, bucket, diamonds, enchanting, a Nether portal, blaze rods, brewing,
  netherite and the End, and the Create path: andesite alloy, power, press, mixer and blaze burner, brass, automation,
  a factory. "what should I do next" and the survival plan use it.
- **Danger:** it sizes up any mob (modded too) against its own strength and won't pick fights it can't win (it always
  still defends you). In lava it gets straight out (flying if it can); on fire it heads for water.
- **Full inventory:** mid-job it drops loose things in storage (keeping tools, food, torches and what the job still
  needs) and carries on.
- **Saving valuables:** when a recipe accepts several items it never spends diamonds, netherite, enchanted or rare
  things if something cheaper works, and material swaps never use them.
- **Death recovery** now works in every mode: when you respawn it brings back what you dropped.
- **Resource trips:** when something it needs doesn't exist anywhere nearby (no trees, no sheep, no sand, clay,
  cactus, bamboo...), it finds the nearest biome that has it, teleports there, gathers it, and teleports back, then
  carries on with the job. Teleporting is always allowed now (survival mode no longer turns it off).
- **Rescue teleport:** even in survival mode (where it normally walks or flies), the moment you're in danger it
  teleports right next to you, between you and the threat. `rescueTeleport` in the survival config.

### The bot's handbook, recipes and built-in crafting table

- **Handbook** (written in its own words, covering what the official guide books cover, plus Create): the basics
  ("how do I play": hearts and hunger, first tools step by step, furnace, surviving the night, getting stronger, a
  first base, dying, the golden rules), survival, ore
  heights, farming, redstone, combat and every mob, enchanting, brewing, the Nether, the End, oceans, building.
  "teach me enchanting", "how do I fight a blaze", "tips for the nether", `/bot teach <anything>`,
  `/bot handbook <chapter>` for a written book. It drops a tip when it fits (first Nether trip, a creeper close by,
  your first diamond...) once each; "tips off" stops them.
- **It uses the handbook itself:** it backs off from creepers about to blow, knocks ghast fireballs back, never fights
  a Warden (it runs and warns you), leaves endermen and piglins alone unless they attack, and pulls back when badly
  hurt. When it asks the AI brain something, it adds the matching handbook pages so the AI answers from real knowledge.
- **Recipes:** it reads every recipe in the modpack. "how do I make a piston" (`/bot recipe <item>`) shows the recipe,
  the 3x3 layout, the machine needed (furnace, Create mixer...), and whether it can make it right now.
- **Built-in crafting table:** it crafts anywhere without a table. `/bot crafting` opens its crafting table for you.

### Smarter building materials

If a build or design calls for something it can't get where you are (oak in a jungle, spruce in a desert, a wool color
with no dye), it swaps in the nearest equivalent it *can* get instead of leaving holes: the same blocks in another wood
(keeping the whole build one wood), or another block of the same family (wool, terracotta, glass, stone bricks...),
with the same shapes and facings. It tells you what it swapped.

**Pick by number:** after "what should I do next", type `1`, `2` or `3` in chat (or `/bot pick 2`) to do that one.

### Mech suit: ride inside it

Stand next to it and type **`/bot suit mode`** (or say "let me in"). You're inside: WASD to walk, look up and hold forward to fly
with its jetpack, sneak to get out (`/bot exit`). While you're in, the bot takes the hits for you like armor (no
drowning, burning, falling or suffocating either). **`/bot auto`** and it drives and does its
jobs (or the survival plan) while you ride along and look around; **`/bot manual`** gives you control back, and **`/bot suit mode off`** gets you out with the bot back to normal.
Others see the bot, not you. In first person the suit isn't drawn so it doesn't block your view.

### Flying

The bot has a little jetpack. When something is far away, when walking gets stuck, when it's catching up with you or
heading to a fight, it flies there (cruising a few blocks above the ground, climbing over walls) and lands, instead of
teleporting. `allowFlight` and `flightSpeed` in the config; survival mode has its own `allowFlight` switch.

**Getting around:** it plans paths that swim across water (at a proper swimming speed, climbing out at the bank),
searches harder for a way around obstacles, hops when it's stuck on a lip or in a hole, and if it ever ends up stuck
in deep water it heads for the nearest dry land.

## Survival Companion Mode

Start a new world with nothing but the bot: say **"help me survive"** (`/bot survival on`). It's a behaviour profile on
top of everything else, so building, machines and automation all still work. It checks your situation with simple
local rules (no AI calls): your tools, armor, food, hunger, health, bed, base, the time of day, whether you're out in
the open, and what's in storage. Then it does the most useful thing next, using its normal gathering, crafting,
building, hunting, mining and combat.

- **Get me started:** its own stone pickaxe, then stone pickaxe, axe and sword for you (only what you're missing) and a
  crafting table if you have no base. `/bot starter`.
- **Food:** when your hunger drops (`feedAtHunger`) and you're low on food, it hands you food it has, brings it from
  storage, cooks something, or hunts (never the last two animals of a kind, never babies or penned animals). "I'm hungry" / `/bot feedme`.
- **Shelter:** at dusk, if you're out in the open, it offers to lead you home, or to build a quick hut around you.
  `/bot shelter`. **Beds:** it offers to make one (hunting sheep for wool if needed). `/bot bed`.
- **Bodyguard:** "follow me", "guard me" (stays close and clears hostiles near you), "hold position" (guards the spot),
  "stop following". It walks; teleporting is off in survival mode unless the config allows it.
- **Starter base:** finds a flat, dry spot nearby and shows the house there (door, chest, crafting table, furnace,
  torches). It always asks first; "base here" puts it where you're looking. Confirming sets home and the home storage area.
- **Iron rush:** finds a safe cave away from your base, mines iron and coal, smelts and makes you an iron pickaxe and
  sword, then iron armor. `/bot ironrush`, `/bot ironarmor`.
- **Lighting:** finds the open ground around the base where mobs can spawn and covers it with as few torches as
  possible. `/bot light [radius]`.
- **Death recovery:** when you respawn, it walks to where you died. If a grave mod made a grave, it never opens it: it
  waits there keeping mobs off and shows you the way. Otherwise it picks up your dropped items and hands back exactly those.
- **"What should I do next?"** (`/bot next`): the top three things to do, with why, and what it can do for you.
- **Asking first:** anything big (trips, builds, a base spot, spending resources) comes as "Want me to ...? (yes / no)".
  "No" means it won't ask about that again for a while.

Server config (`[survival]` in builderbot-common.toml): `allowSurvivalMode`, `autonomy` (ask / balanced / full),
`combat` (passive / defend / aggressive), `allowTeleport`, `allowGathering`, `allowBuilding`, `deathRecovery`,
`followDistance`, `feedAtHunger`, `lightRadius`, `maxTorches`.

### "Take me to..." and area jobs

- **Guiding:** "take me to diamonds / a village / the nearest desert / some cows / my iron farm / home". It finds it
  (your chests first, then where to dig or chop it, structures, biomes, animals, your areas and machines), walks a few
  blocks ahead of you, shows a glowing trail from where you stand and a light column on the spot, and calls out the
  direction now and then. "point me to ..." gives just the trail. `/bot takeme <what>`, `/bot pointme <what>`.
- **Area jobs in plain words:** "clear out a 40 by 40 area and fill it with stone", "flatten 30 by 30", "dig a 10 by 10
  hole 5 deep", "fill a 5x5x3 with dirt", "cobblestone wall around a 20 by 20", "... in front of me". It shows the
  outline and what it will do; say "yes" (or `/bot confirm`) to start, "no" to cancel. Chests, machines and protected
  blocks are left alone. `/bot job <words>`.
- **Houses:** "build me a house" builds the built-in 7x7 house where you're looking.

### Hand it several schematics

Place a Create schematic where you want it and right-click the bot with it. While it's still building, place and hand it more:
each one goes on its to-do list (with its exact spot and rotation) and it starts the next as soon as one is finished.
"queue" shows the list, "queue clear" cancels the rest. The list survives restarts.

### Progress has its own spot

Job progress no longer sits on your screen the whole time. It shows in a **Progress** panel beside the remote's screen, and in a
small corner box only while you hold the remote. `/bot progress phone` (remote screen only), `/bot progress bar` (the old bar
at the top of the screen), `/bot progress off`, `/bot progress remote` (default). It's saved per player.

### One remote for all your bots

- Right-click more bots with the same remote to add them. Sneak + right-click a bot to unlink it.
- On the remote's screen, the mode button switches between **All bots** (every order goes to every linked bot) and
  **Only <name>** (one at a time). **Next bot** steps through them.
- Commands: `/bot remote` (list), `/bot remote all`, `/bot remote one [name]`, `/bot remote next`, `/bot remote unlink <name>`.
  Voice: "all bots", "just you", "next bot".
- In "All bots" mode, `/bot ...` typed in chat goes to every linked bot too (the remote just has to be in your inventory).

### It protects you, even mid-job

If a mob attacks you, targets you, or a creeper sneaks up on you anywhere in the same dimension, the bot drops what it's doing
(building, mining, anything), teleports over, deals with it, then goes back to where it was working and carries on.
Turn it off with `defendOwner = false`.

### Broken blocks get put back, anywhere in the world

- If anyone breaks a block that's part of one of its learned machines (or an explosion does), the bot tells you what broke and
  where, and puts it back 10 seconds later, pausing whatever it's doing and carrying on afterwards. Broke it on purpose?
  Say "leave it" (`/bot leaveit`) and it updates the machine's plan instead.
- `keepBotLoaded = true` (the default) keeps the 3x3 chunks around each bot loaded all the time, and across restarts, so it
  keeps working, fixing and doing its rounds wherever you are, even in another dimension.

### Upgrade cards

Craft a card (paper on both sides, a gold nugget on top, redstone below, the card's item in the middle) and sneak +
right-click the bot with it. Slots: 1 to start, +1 per armor level (6 max). `/bot cards` lists them,
`/bot cards remove <card>` gives one back.

| Card | Middle item | What it does |
|---|---|---|
| Magnet | iron ingot | pulls in dropped items within 8 blocks |
| Auto-Deposit | hopper | empties loot into your chests when its pockets get full |
| Smelter | furnace | smelts ores and cooks raw food in its inventory, burning its own coal or wood |
| Compactor | piston | packs nuggets, ingots, gems, redstone, wheat and more into blocks |
| Void | ender pearl | deletes junk (cobblestone, dirt, gravel, netherrack...) beyond 2 stacks when it's nearly full |
| Feeder | bread | feeds you from its food when you're hungry |
| Sorter | comparator | keeps its inventory merged and sorted |
| Composter | composter | turns seeds, saplings, leaves and plants into bone meal |
| Restock | chest | refills your hotbar stacks when they run low |
| Speed | sugar | moves 30% faster |
| Builder | bricks | places blocks twice as fast |

Cards never touch items on your keep-stocked list or safety rules.

### Hand it things

Right-click the bot holding any item to give it the whole stack. It tells you what it can make from it and what comes
after, e.g. hand it ancient debris: "I can make Netherite Scrap (then Netherite Ingot)... say craft netherite ingot", and it
smelts the debris, gets the gold and crafts the ingot. Empty hand opens its inventory; sneak + right-click with an item
also opens the inventory (or upgrades it, if you're holding the next upgrade's material).

### Crews, bot shop, schematic downloads, self-test

- **Crews:** "everyone, build iron farm" / `/bot crew <command>`: the bot you're talking to does the job and all your other
  bots help it. "Everyone, come here" / "crew stop" / "crew recall" go to all of them.
- **Bot shop:** `/bot sell minecraft:iron_ingot 16 for 1 minecraft:diamond` (owner only; sells from the bot's own inventory).
  Others: `/bot shop <bot>` to see it, `/bot buy <bot> <item> [times]`: their bot gets the price, walks over and swaps
  (both halves at once, so nothing is lost or doubled). `/bot sell stop` closes the shop.
- **Schematics from the internet:** `/bot search iron farm` gives a clickable createmod.com search; copy a schematic's
  direct download link and `/bot download <link> [name]`. Only real .nbt schematics (under 8 MB, https) are saved.
- **Self-test:** "check yourself" (`/bot selftest`): home, chests, recipe planner, schematics, machines, AI brain, upgrades
  and mode, with what to fix.
- **Mining trips** now dig through other mods' natural stone (Create's limestone, scoria, crimsite...), and if it gets boxed
  in it tries up to 3 other caves before giving up.

### Scouting, raids, villager trading, custom skins

- **Scouting:** "scout" (`/bot scout [blocks]`) finds the nearest village, temples, outpost, mansion, monument, stronghold,
  ancient city... (or fortress and bastion in the Nether, end city in the End) and remembers them (`/bot places`).
- **Raids:** "raid the fortress" (`/bot raid <place>`): it finds the nearest one, teleports in, clears out the monsters,
  empties the loot chests, comes home and puts the loot in your chests. It retreats if it gets badly hurt (upgrade its armor
  first for the tough ones). Nether/End places: be in that dimension with it first.
- **Trading:** "trade for mending" / "buy 3 bread from the villagers" (`/bot trade [count] <item or enchantment>`). It finds a
  villager selling it, gets the emeralds (and anything else the trade costs) and trades. `/bot trade` lists the trades nearby.
- **Custom skins:** "look like Notch" / "look like me" (`/bot skin player <name>`) wears any player's skin; or put a 64x64
  skin PNG in `config/builderbot/skins/` and use `/bot skin file <name>` (friends need the file too to see that one).

### Looks, hologram preview, voice

- **Robot model:** a robot body with an antenna and a glowing tip. **Skins:** classic, copper, iron (armor level 1),
  gold (2), diamond (3) and netherite (5). `/bot skin` lists them, `/bot skin gold` puts one on. New ones are announced as you upgrade.
- **Hologram preview:** "preview iron farm" (`/bot preview <schematic, machine or design> [rotation]`) shows a glowing box and
  green dots where every block will go, for 2 minutes. Say "rotate" to turn it 90 degrees, "confirm" to build it, or
  "cancel the preview".
- **Voice:** on Windows, voice-call replies use the Windows speech engine (a clear male voice if one is installed), with
  Minecraft's narrator as a fallback.

### Built-in designs, faster machines, factory advice, build check

- **Designs it knows by heart** (no schematic needed): "build a house", "build a storage room", "build a super smelter",
  "build a tree farm". It builds them where you're looking, facing the way you face.
- **Faster machines:** "make my iron farm faster" (`/bot faster <machine>`, or `slower`) doubles its Rotation Speed
  Controllers / Creative Motors (up to 256 RPM), then checks it isn't overstressed.
- **Factory advisor:** `/bot advise <machine>` ("what's slowing my iron farm"): finds the bottleneck and says what to add.
- **Build check:** when a build is finished it compares every block against the plan, turns anything facing the wrong way
  around, goes back for missing blocks once, and tells you the result.

### Notes, safety rules, to-do list, history, stats, recall

- **Notes:** "remember that my iron goes in area2" (`/bot remember <text>`, `/bot notes`, `/bot unremember <n>`). The AI brain uses them.
- **Safety rules:** "never use my last 32 diamonds" (`/bot reserve minecraft:diamond 32`), "never touch netherite" (`-1`), `0` removes the rule.
  It won't take those from your chests for any job.
- **To-do list:** "then sort my chests" / "after that fill area1 with the same" (`/bot then <command>`, `/bot queue`, `/bot queue clear`).
  It works through the list in order. The AI brain splits long orders into a list by itself.
- **History:** "what did you do today?" (`/bot history`): finished and failed jobs with times. It's saved with the world.
- **Stats:** `/bot stats`: blocks placed and mined, builds, monsters beaten, knockouts, biggest build.
- **Personality:** occasional comments on finished builds, damage and fights. `/bot personality chatty|normal|quiet`.
- **Emergency recall:** "recall" (`/bot recall`) drops everything and teleports home (even from another dimension), fully repaired.
- **Explosion repair:** anything a creeper or TNT blows up near its home (or in your protected areas) gets rebuilt
  automatically, with the same blocks.

### Progress bar, saved jobs, morning rounds, keep-stocked

- **Progress bar:** while it works, its owner sees a bar at the top of the screen ("Stan: Build iron_farm (34/66) > Get 3 Shaft").
  Turn off with `showProgressBar = false`.
- **Saved jobs:** builds and machine copies in progress (or paused) are saved with the world. After a restart it says
  "I still have an unfinished job" and "continue" finishes it.
- **Material check:** before a build it lists everything needed, how much you already have, and anything it can't make yet.
- **Keep-stocked:** "keep 2 stacks of iron in storage" (`/bot keep minecraft:iron_ingot 128`, 0 to stop, `/bot keep` to list).
  Every 2 minutes when it's free it tops up whatever is short.
- **Morning rounds:** `/bot routine on` (or "daily routine on"): every Minecraft morning it checks and fixes all learned machines
  (refuelling burners, refilling inputs), tops up the keep-stocked list, puts its stuff away and goes home.
  `/bot routine now` does it right away.

### Teamwork

Say "help Stan" or "help Hegadergin's bot" (`/bot help <bot or owner name>`) and your bot joins that bot's job:
on a build both bots place blocks at once, splitting the work so they never do the same block; when it's gathering,
mining or crafting, the helper gets half of what it still needs and hands it over. It keeps helping until the other bot
is done. Have several bots? Tell each of them "help Stan" and they all pile on.

### Stop, then continue

Interrupt it any time ("stop", "come here", "bring me food", another job) and it remembers what it was doing; it keeps
up to 6 unfinished jobs. "Continue" (`/bot continue`) goes back to the newest *big* job (a build, machine copy, mining
trip, maintenance, sorting), not an errand like fetching food. "Continue the iron farm" (`/bot continue iron farm`)
picks a specific one; `/bot jobs` lists them.

### Giant inventory

The bot carries as much as 12 chests: 324 slots, shown 54 at a time. Right-click it to open page 1, right-click again
within 10 seconds for the next page, or use `/bot inventory <1-6>`.

Don't need something it's carrying? Say "put the cobblestone away" (`/bot store minecraft:cobblestone [count]`),
"put your stuff away" (`/bot store`: everything except its tools, weapons, armor, torches and food) or
"put everything away" (`/bot store all`). It puts it in your approved chests and takes it back out by itself
whenever a job needs it.

### Hand it a schematic to build

Right-click the ground with a Create schematic, move and rotate it where you want it, then right-click the bot with it:
it builds there, piece by piece, fetching or crafting materials for the next few blocks as it goes (not all up front).
Anything it can't get yet is skipped and retried at the end. Sneak + right-click the bot with a schematic to learn an
existing machine instead.

### Creative or survival

`/bot mode creative` (or say "creative mode"): the bot takes anything it needs straight from the creative menu, so
builds, fetches and repairs never need mining or crafting. `/bot mode survival` (the default): it mines, crafts and
collects everything itself. Only the bot's owner can switch, and server admins can forbid creative mode with
`allowCreativeMode = false`.

### AI for everything

With a cloud AI key (Claude, OpenRouter, OpenAI), every request goes to the AI brain first: it works out what you
mean, looks around, checks recipes and machines, and runs the commands itself, several in a row for bigger jobs.
"Stop", "come", "teleport to me", "status" and "show me" stay instant. It also explains every machine it learns and
reviews maintenance problems every 5 minutes. Turn it off with `aiForEverything = false`. With the free local
Ollama brain the quick built-in rules go first (local models are slower).

### When it doesn't know, it asks its AI brain

If the recipe planner can't find a way to get something (for a build, a fetch, a craft, anything), the bot asks the
AI brain, which looks up the modpack's recipes and items and comes back with a shopping list: what to mine, craft or
collect first. The bot gathers that, then makes the item and carries on. Sentences the simple voice/chat rules don't
understand go to the AI brain too. With the AI turned off (`aiProvider = "off"`), it tells you what's missing instead.

### It can make anything in the pack

The bot reads every recipe in the modpack (vanilla, Create and every other mod) and works out the whole chain itself.
- **Liquids:** recipes that need water, lava or any mod's liquid use buckets. It fills them from a source nearby
  (never from near your base, except water pools that refill themselves) and empties them into the recipe.
- **No machine nearby?** It crafts its own (press, mixer + basin, millstone, crushing wheels, saw, encased fan,
  blaze burner, mechanical crafters) and processes with them from its inventory: its portable workshop.
  Heated recipes burn coal; superheated ones use a blaze cake every 8 batches.
- **Stone:** it digs for andesite, diorite, granite, tuff, calcite and deepslate when it needs them.
- Every approved chest counts, however far away (as long as it's loaded).

### It knows what a machine is for

The machine's name says what it should make: a schematic called `iron_farm` (or "learn this as iron") means
iron nuggets, ingots, raw or crushed iron; `cobble_gen` means cobblestone; `wool_farm` means wool. When it
learns or maintains the machine it checks that thing is actually coming out, and if not it says why:
parts missing compared to the schematic, blaze burners out of fuel or without a blaze, parts not spinning,
overstressed, full output chests, deployers that lost their item, missing water/lava for fans, levers that need
flipping, clutches getting redstone power, blaze burners that aren't hot enough, empty deployers (a wool farm
needs shears). Every problem gets a column of red sparks in the world for two minutes; say "show me" (or
`/bot show`) and the bot walks to each one, looks at it and tells you what's wrong.

### Blaze burners and supplies

- `maintain` now feeds blaze burners that are running low: lava buckets first (they last longest), then coal blocks, coal, charcoal or logs from your approved storage. Empty buckets come back to storage.
- `/bot supply [machine]` (or say "supply the iron machine", "feed the blaze burners", "add materials") tops up every burner and refills the machine's input containers and deployers right away.
- Ask about the modpack: `/bot mods`. The AI brain can list mods, search any mod's items and look up how things are made.

### Teleporting and smart mining trips

- `/bot tp` (or say "teleport to me") brings the bot to you instantly, even from another dimension. `come` teleports automatically when you're more than 48 blocks away.
- Mining trips look for a real cave first: dry, open, underground, well away from your base, near the best depth for that ore and with ore showing in the walls. The bot teleports there, mines, and teleports back. If there's no cave nearby it walks away from your base and digs down instead.
- Turn teleporting off with `allowTeleport = false` in the config.

### Storage areas with the remote

- Sneak + right-click a block for the first corner, then look at the opposite corner (up to 160 blocks away) and sneak + right-click again. Areas can be up to 512 x 512.
- Flat selections automatically get 4 blocks of height. While holding the remote, **sneak + scroll** raises or lowers the top; **sneak + Ctrl + scroll** moves the floor. Or: `/bot area height <name> 8`.
- `/bot sethome` also approves every chest within 24 blocks and makes a storage area called `home` around them.

### Learn a machine from a schematic

Sneak + right-click the bot with a Create schematic of a machine (or `/bot learnschematic <file> [name]`).
It reads the schematic, searches up to 48 blocks around for that machine in any rotation, and learns it
with the schematic as the perfect version: `maintain`, `rebuild` and `check` then follow the schematic.
If it can't find it, stand next to the machine and say `/bot find <name>`. If you placed the schematic
right over the machine first, it uses exactly that spot.

### Your base is safe from mining

The bot only digs natural ground (stone, dirt, sand, ores, trees with real leaves). It never digs:
- inside any protected area, including your own (`/bot protect`)
- within `baseSafeRadius` (32 blocks) of its home, set with `/bot sethome`
- near your approved chests or named areas
- anything touching a block a player placed (planks, glass, doors, crops, chests...)

Before a mining trip it walks out past that distance to open ground and starts its staircase there.

### Shared brain for your friends

Want your friends' bots to use your AI without their own key? Run the small free brain server in
[`brain-server/`](brain-server/README.md). It keeps your OpenRouter key secret, only answers servers
with your password, and has a daily spending limit.

## Autopilot

"Autopilot on" (`/bot autopilot on`) has the bot look after everything on its own:
- checks your machines every 10 minutes
- tends your farms every 15 minutes
- empties farm collectors every 20 minutes
- brings you food when you're hungry
- guards your protected areas
- puts loose items away and heads home when idle

`/bot autopilot off` stops it.

The bot also opens doors and gates and steps up blocks without jumping.

## Security: protect your base

- **"Protect my base"** (`/bot protect [radius]`) protects everything within 24 blocks of you (or the radius you give), from bedrock to sky. If you're standing in a named storage area, it protects that area instead.
  - Inside it, only you, the players you trust and server ops can break or place blocks, open chests and doors, use buckets, or hurt animals, item frames and the bot.
  - Outsiders can't attack you or your trusted friends there.
  - Creepers and TNT can't break blocks there.
  - Other players' bots can't build or dig there.
- **Alerts:** when someone you don't trust walks in, you get a message saying who and where. They see that the area is protected.
- **"Guard my base"** (`/bot guard on`) turns on guard mode. Whenever the bot is free, it walks up to intruders and shoves them back out, without hurting them, and fights monsters inside. If you haven't protected anything yet, it protects the area around you first.
- `/bot unprotect` (stand inside the area), `/bot protections` lists them, `/bot guard off`.
- Protected areas show as a red outline while you hold the remote.
- Protection is saved with the world, and it keeps working even when the bot is far away or unloaded.

## Safety: whose stuff it touches

- **Chests:** only your approved chests and storage areas, plus containers you pointed it at yourself (farm collectors, your armory, machine chests you approved). It never takes from or sorts anyone else's chests.
- **Orders:** only you, the players you trust, and server ops can give it orders, link a remote to it, or open its inventory.
- **Mining:** only natural terrain (stone, dirt, sand, gravel, ores) and logs that are part of an actual tree. Never logs in a build. It never breaks chests or machines.
- **Create machines:** for crafting, it only uses machines near its home or inside machines you taught it. The quick "check" only reports on other machines; it doesn't touch them.
- **Animals:** it doesn't hunt or take animals that look owned.

## Machines: learn, maintain, rebuild, copy, improve

- **Learn.** Look at any part of a machine and say "learn this machine as alloy".
  - It follows every connected part, so big or spread-out machines are learned whole.
  - Then it **watches the machine run for 30 seconds** to see what it makes and how fast, like "about 48 iron nuggets a minute". From then on, "running fine" means it's still making that.
  - It also records:
  - every block, how it's turned, and its settings (belt links, filters, arm targets)
  - water sources
  - which approved chests feed it and which collect from it

  It doesn't record items inside machines. It also saves `schematics/builderbot_<name>.nbt`.
- **Maintain** (or `/bot autocare <min>`): it watches the machine for 20 seconds to check it's still producing. If it isn't, it tells you why: a full output chest, an empty input, a deployer that lost its item, missing water, fire or lava in front of a fan, something not spinning, or not enough power. It also:
  - rebuilds missing parts exactly and turns rotated parts back
  - empties full outputs and unclogs machines
  - refills inputs and gives deployers back their items
  - puts back water, lava and fire that fans need
  - reports stalls, overstressed networks and cold blaze burners
- **Rebuild** puts it back perfectly where it was. **Copy** builds a working duplicate where you look (`/bot copy alloy 90` turns it).
- **Improve** makes safe upgrades: output hoppers, lighting, fueling. It also suggests design changes, with real stress numbers. **Undo** reverts it.

## Expeditions, trips, gravestone

- **Diamonds** and other ores: it gets the right pickaxe first, digs a staircase down to the best height, branch-mines, plugs lava and water, places torches, then walks back.
- **Netherite:** needs a lit Nether portal near the bot. It mines ancient debris at Y 15, returns, then smelts and crafts.
- **Ender pearls:** it hunts nearby endermen. If there are none, it goes through an open End portal near the bot.
- **While it works,** it keeps its area loaded.
- **If a mob, lava or the void gets it,** it's knocked out instead of killed:
  - It leaves a **Bot Grave** holding its stuff, which can't be broken.
  - It wakes up at home and goes back for the grave.
  - You can right-click the grave to take the items yourself.
- **Only you (or `/kill`) can really kill it.**

## Settings

`config/builderbot-common.toml`:
- scan radius
- build, smelt and dig speeds
- expedition tunnel length
- machine timeout
- `allowTeleport`
- `clearBuildArea`
- `keepChunksLoaded`

## Known limits

- **Not done:** recipes needing fluids, sequenced assembly, and netherite tools (smithing). Keep those items in storage and it will use them.
- **Copies of very complex contraptions** (trains, gantries, glued contraptions) may need a touch-up.
- **Jobs in progress aren't saved.** A reload or knockout forgets the current job. Settings, farms, machines, chests, trust list and name are saved.
- **Far-away bots:** your linked bot only responds while its area is loaded.
- **Voice** needs a microphone Java can use (on macOS, allow microphone access).

## Crews, batteries and long-range remote (9.9)

**Named crews (per player).** `/bot crew create Builders`, then `/bot crew Builders add Sparky` (or `add all`) and `/bot crew Builders leader Sparky`. Send the crew a job with `/bot crew Builders build <schematic> [rotation]`: the leader builds and the rest help, splitting the blocks with no block placed twice. `/bot crew Builders status` shows one line per bot (job, what it's on right now, health, battery). `stop`, `come`, `recall`, `continue` go to every member; `remove`, `disband` and `/bot crew list` manage crews. If a member is knocked out or leaves, the others take over its blocks within 20 seconds. Crews are saved in `data/builderbot_crews.dat`, so `/bot crew Builders continue` works after a restart. `/bot crew <command>` without a crew name still means all your bots, as before.

**Batteries (on by default).** Working uses power (idle bots use none). At 20% a bot pauses its job, goes to the nearest **Charging Dock** (within 512 blocks), fills up and goes back to the job. Craft the dock from copper ingot, redstone, copper ingot / iron ingot, furnace, iron ingot / 3 cobblestone. Power it with any Forge Energy cable or generator, or right-click it with coal, charcoal, redstone, blaze rods or lava. With no dock, hand the bot coal or redstone, and it also burns coal it's carrying. Bots from before 9.9 load fully charged. Server owners can tune or turn it off in the `energy` section of the config (`enabled = false` means unlimited power).

**Remote from any distance.** Keep the remote anywhere in your inventory: `/bot come` (and any other command) reaches your bot at any distance, in any dimension, even if its chunks aren't loaded. The bot remembers where it is, so the mod loads its area for a moment, wakes it and runs the command. `come` always teleports over when you're more than 48 blocks away.

## Skits: roles, lines and a jail (9.10)

**Roles.** `/bot role judge`, `/bot role plaintiff against Mace Industries`, `/bot role list`, `/bot role off`. Courtroom: judge, bailiff, clerk, reporter, prosecutor, defense, plaintiff, defendant, witness, juror, audience. Jail: warden, guard, patrol, desk officer, prisoner, cook, nurse, visitor. Law office: lawyer, receptionist, paralegal, client. A role gives the bot a prop to hold, keeps it at its post (desk roles sit on the nearest Create seat), and has it say an in-character line now and then (`/bot role quiet` turns that off). `/bot line <text>` makes the bot say anything to everyone within 32 blocks; `/bot sit` and `/bot stand`; `/bot name Tylor Jr` names it.

**Jail.** `/bot jail pos1` and `/bot jail pos2` at opposite corners (or `/bot jail here 10`), `/bot jail cell` in each cell, `/bot jail prisoner <player or bot>`, `/bot jail release <name>`, `/bot jail info`. Guards (`guard`, `warden`) run down prisoners who leave the jail and put them back in their cell. Perimeter guards (`patrol`) walk laps around the outside and fight mobs. The `cook` brings food to hungry prisoner players (from its pockets, or fetched from your chests). A jailed player can type `/bot jail release me` to leave the skit, unless an op has turned on strict jail.

**Role bots (spawn eggs).** Every role has its own spawn egg: Judge Bot, Lawyer Bot, Guard Bot, Perimeter Guard Bot, Cook Bot, Prisoner Bot, Plaintiff Bot and the rest (all in the creative tab). Each hatches a bot already in character, named for its role and staying where it was placed. Rename the egg in an anvil to name the bot (for example "Tylor Jr"). Survival recipe: a Builder Bot plus the role's prop, shapeless. Judge: wooden axe. Bailiff: shield. Clerk: book and quill. Reporter: feather. Prosecutor: book. Defense: name tag. Lawyer: paper. Plaintiff: coal. Defendant: chain. Witness: spyglass. Juror: clock. Audience: pumpkin pie. Warden: tripwire hook. Guard: iron sword. Patrol: crossbow. Desk officer: map. Prisoner: iron bars. Cook: bowl. Nurse: golden apple. Visitor: cake. Receptionist: bell. Paralegal: bookshelf. Client: emerald.

**Decorations in schematics.** Item frames, glow item frames, paintings and armor stands saved in a schematic go up when the build finishes, turned the same way as the build. They always arrive empty: no items in frames, no armor on stands.

**No way out (ops only).** `/bot jail force <name> [time]` locks someone up like `/bot jail prisoner`, but they can't let themselves out with `/bot jail release me`. `/bot jail strict on` does that for every prisoner on the server (`/bot jail strict off` to undo, `/bot jail strict` to check). Either way they get out when their sentence ends or when the player who jailed them uses `/bot jail release <name>`; nobody else can release them. Prisoners are kept in survival the whole time and can't use any jail commands, so they can't lock anyone else up. Ops can still use vanilla commands like `/gamemode` and `/tp`, so jail can't hold an op who really wants out.

**Prisoners' inventories.** When a player is locked up (`/bot jail prisoner <name>`), their whole inventory, armor and offhand included, goes into the jail's evidence locker. Cell guards, wardens and desk officers search prisoners in the jail every 30 seconds and take anything they've picked up since, except food (so the cook's meals stay). Everything is handed back on release, including `/bot jail release me`; if they're offline, it waits in the locker.

**Removing bots.** `/bot dismiss` removes the bot you're controlling; `/bot dismiss Judge Bot` (or several: `Sparky, Judge Bot`), `/bot dismiss role guard`, `/bot dismiss crew Builders`, `/bot dismiss all confirm`. Only your own bots. Each dismissed bot drops what it was carrying and you get its spawn egg back (its role egg, named like the bot).

**Sentences and release (9.12).** `/bot jail prisoner Steve 10m` (also `30s`, `1h`, `1h30m`; leave it off for "until released"). The prisoner sees a countdown on screen. When time's up, or you type `/bot jail release Steve`, the nearest guard walks to their cell, opens the cell door (doors, trapdoors and fence gates; it shuts them again 15 seconds later) and tells them they're free. With no guard around, or no door to open, they're released straight away and walked to the exit if you've set one (`/bot jail exit`). While locked up a prisoner is in survival; release puts their game mode back and returns their things. Op status is never changed. Offline prisoners are let out when they next log in. `/bot jail info` shows the time left for each prisoner.

**Flying guards.** Guards chasing an escapee fly with their jetpacks, straight over walls, fences and water, faster than a sprinting player. When they reach the escapee, they put them back in their cell.

**Jail areas, the prison day and solitary (9.13).** Mark areas inside the jail the same way as the jail: `/bot jail zone yard pos1` / `pos2`, `/bot jail zone cafeteria ...`, `/bot jail zone solitary ...` (any other name works too); `/bot jail zones` lists them, `/bot jail zone <name> remove` deletes one. Set what prisoners should be doing with `/bot jail mode lockdown|yard|dinner|free`, or `/bot jail schedule on` to follow the Minecraft clock (yard in the morning, lunch at noon, yard in the afternoon, dinner at dusk, lockdown at night). On every change a guard announces it, a bell rings, and cell doors open (yard, dinner, free) or shut (lockdown). Prisoners get one minute to get where they should be. After that, guards bring anyone in the wrong place to the right one: their cell at lockdown, the cafeteria at dinner, the yard at yard time. Being in your own cell is always fine, and in free mode anywhere inside the walls is fine. Leaving the jail is always escaping. `/bot jail solitary Steve 5m` keeps a prisoner in the solitary area, even at meal times, until the time is up (`/bot jail solitary release Steve` ends it early). Their screen shows the current mode, solitary time and sentence time.
