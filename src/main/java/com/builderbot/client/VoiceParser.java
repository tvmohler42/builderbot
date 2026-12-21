package com.builderbot.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns everyday sentences ("hey Sparky, get me ten diamonds") into bot commands
 * ("get minecraft:diamond 10"). Used for voice calls, the phone's text box and chat.
 */
public final class VoiceParser {

    /** {@code command} to send, or {@code error} to tell the player, or neither (just talk). */
    public record Result(@Nullable String command, @Nullable String error, boolean hangUp, boolean addressed) {
        static Result cmd(String c) { return new Result(c, null, false, false); }
        static Result err(String e) { return new Result(null, e, false, false); }
        static final Result NONE = new Result(null, null, false, false);
        static final Result HANG_UP = new Result(null, null, true, false);
        Result withAddressed(boolean a) { return new Result(command, error, hangUp, a); }
    }

    private static final Map<String, Integer> NUMBERS = new HashMap<>();
    static {
        String[] ones = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
                "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < ones.length; i++) NUMBERS.put(ones[i], i);
        String[] tens = {"twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        for (int i = 0; i < tens.length; i++) NUMBERS.put(tens[i], (i + 2) * 10);
        NUMBERS.put("a", 1);
        NUMBERS.put("an", 1);
        NUMBERS.put("couple", 2);
        NUMBERS.put("few", 3);
        NUMBERS.put("dozen", 12);
    }

    private static final Map<String, String> ALIASES = new HashMap<>();
    static {
        ALIASES.put("pearl", "minecraft:ender_pearl");
        ALIASES.put("ender pearl", "minecraft:ender_pearl");
        ALIASES.put("netherite", "minecraft:netherite_ingot");
        ALIASES.put("iron", "minecraft:iron_ingot");
        ALIASES.put("gold", "minecraft:gold_ingot");
        ALIASES.put("copper", "minecraft:copper_ingot");
        ALIASES.put("wool", "minecraft:white_wool");
        ALIASES.put("wood", "minecraft:oak_log");
        ALIASES.put("log", "minecraft:oak_log");
        ALIASES.put("plank", "minecraft:oak_planks");
        ALIASES.put("stone", "minecraft:cobblestone");
        ALIASES.put("debris", "minecraft:ancient_debris");
        ALIASES.put("ancient debris", "minecraft:ancient_debris");
        ALIASES.put("zinc", "create:zinc_ingot");
        ALIASES.put("brass", "create:brass_ingot");
        ALIASES.put("redstone", "minecraft:redstone");
        ALIASES.put("lapis", "minecraft:lapis_lazuli");
        ALIASES.put("emerald", "minecraft:emerald");
        ALIASES.put("food", "minecraft:bread");
    }

    private static final String[] FILLER = {"hey", "hi", "okay", "ok", "please", "can you", "could you", "would you", "will you",
            "go and", "go", "for me", "i want you to", "i need you to", "i want", "i need", "some", "me", "us", "just", "now", "and"};

    private static final Pattern LEARN = Pattern.compile("\\b(?:learn|remember|study)\\b(?: (?:this|that|the|my))?(?: machine| contraption| factory)?(?: (?:as|called|named))? ([a-z0-9]+)");
    private static final Pattern FORGET = Pattern.compile("\\bforget(?: (?:the|my|about))? ([a-z0-9]+)");
    private static final Pattern NAME = Pattern.compile("\\b(?:your name is|i will call you|i'll call you|call yourself|you are called|be called) ([a-z0-9]+)");
    private static final Pattern FARM = Pattern.compile("\\b([a-z0-9]+) farm");
    private static final Pattern COPY = Pattern.compile("\\b(?:copy|duplicate|clone)(?: (?:of|my|the))*(?: machine)? ([a-z0-9]+)");
    private static final Pattern REBUILD = Pattern.compile("\\b(?:rebuild|restore|fix up)(?: my| the)? ([a-z0-9]+)");
    private static final Pattern IMPROVE = Pattern.compile("\\b(?:improve|optimi[sz]e|upgrade|tune up)(?: my| the)? ([a-z0-9]+)|\\bmake(?: my| the)? ([a-z0-9]+)(?: machine)? (?:better|faster|run better|run smoother|smoother|more efficient)");
    private static final Pattern UNDO = Pattern.compile("\\b(?:undo|put back|revert)(?: the changes to| changes to| my| the)? ([a-z0-9]+)");
    private static final Pattern NEW_FARM = Pattern.compile("\\b(?:make|build|set up|start|create|plant)(?: me| us)?(?: an?| the| some| my)? ([a-z]+) (?:farm|pen|ranch|field|patch|garden)");
    private static final Set<String> ANIMALS = Set.of("cow", "cows", "sheep", "pig", "pigs", "chicken", "chickens", "rabbit", "rabbits", "goat", "goats", "animal");
    private static final Set<String> CROPS = Set.of("wheat", "carrot", "carrots", "potato", "potatoes", "beetroot", "beetroots", "crop", "crops", "veggie", "vegetable");
    private static final Pattern BUILD = Pattern.compile("\\bbuild(?: (?:a|an|the|my))? (.+)");

    // ------------------------------------------------------------------ sentences

    /** Parse a sentence. If the bot has a name, {@code addressed} says whether it was said. */
    public static Result parse(String raw, @Nullable String botName) {
        String t = " " + raw.toLowerCase().replaceAll("[^a-z0-9' ]", " ").replaceAll("\\s+", " ").trim() + " ";
        boolean addressed = false;
        if (botName != null && !botName.isBlank()) {
            String n = botName.toLowerCase().replaceAll("[^a-z0-9 ]", "").trim();
            String found = findName(t, n);
            if (found != null) {
                addressed = true;
                t = t.replace(" " + found + " ", " ");
            }
        }
        if (t.isBlank()) return Result.NONE.withAddressed(addressed);
        return parse(t).withAddressed(addressed);
    }

    /** If the sentence names another online player ("for Steve", "to Steve", "get Steve..."), deliver to them. */
    public static Result parse(String raw) {
        String lower = " " + raw.toLowerCase().replaceAll("[^a-z0-9_' ]", " ").replaceAll("\\s+", " ").trim() + " ";
        String friend = findPlayer(lower);
        if (friend == null || TRUST.matcher(lower).find() || UNTRUST.matcher(lower).find()) return parseInner(raw);
        String f = Pattern.quote(friend.toLowerCase());
        String cleaned = lower.replaceAll(" (for|to|with) " + f + " ", " ").replaceAll(" " + f + "('s)? ", " me ");
        Result r = parseInner(cleaned);
        if (r.command() == null) return r;
        String c = r.command();
        if (c.startsWith("get ")) return Result.cmd("give " + friend + " " + c.substring(4));
        if (c.startsWith("mine ")) return Result.cmd("give " + friend + " " + c.substring(5));
        if (c.equals("food")) return Result.cmd("feed " + friend);
        if (c.equals("suit")) return Result.cmd("equip " + friend + " suit");
        if (c.startsWith("gear ")) return Result.cmd("equip " + friend + " " + c.substring(5));
        return r;
    }

    /**
     * Who's online and who "me" is. The server sets these while parsing a typed /bot sentence; on the client they
     * come from the client's player list. (Keeps this class safe to use on a dedicated server.)
     */
    public static final ThreadLocal<List<String>> SERVER_PLAYERS = new ThreadLocal<>();
    public static final ThreadLocal<String> SERVER_ME = new ThreadLocal<>();

    private static List<String> onlineNames() {
        List<String> s = SERVER_PLAYERS.get();
        return s != null ? s : ClientNames.online();
    }

    @Nullable
    private static String myName() {
        return SERVER_PLAYERS.get() != null ? SERVER_ME.get() : ClientNames.me();
    }

    /** An online player's name in the sentence (allowing a small speech-recognition slip), not your own. */
    @Nullable
    private static String findPlayer(String t) {
        String meName = myName();
        if (meName == null) return null;
        String me = meName.toLowerCase();
        for (String name : onlineNames()) {
            String n = name.toLowerCase();
            if (n.equals(me)) continue;
            if (t.contains(" " + n + " ") || t.contains(" " + n + "'s ")) return name;
            if (n.length() >= 4) for (String w : t.trim().split(" ")) if (distance(w, n) <= 1) return name;
        }
        return null;
    }

    private static final Pattern TRUST = Pattern.compile("\\b(?:listen to|take orders from|trust|work for|obey) ([a-z0-9_]+)");
    private static final Pattern UNTRUST = Pattern.compile("\\b(?:stop listening to|don't listen to|dont listen to|stop taking orders from|stop trusting|don't trust|untrust) ([a-z0-9_]+)");

    /** "here", "this area" and "these chests" all mean the area you're in. */
    private static String place(String w) {
        return Set.of("here", "this", "these", "there").contains(w) ? "here" : w;
    }

    /** Match a spoken name to an online player's exact username (so "steve" -> "Steve_123" if that's close). */
    private static String realName(String spoken) {
        for (String n : onlineNames())
            if (n.equalsIgnoreCase(spoken) || distance(n.toLowerCase(), spoken) <= 1 || n.toLowerCase().startsWith(spoken)) return n;
        return spoken;
    }

    private static final Pattern AREA_NAME = Pattern.compile("\\b(?:call|name|label) (?:this|the|that) (?:area|zone|room|place|storage)(?: as| to)? ([a-z0-9]+)");
    private static final Pattern MOVE = Pattern.compile("\\b(?:move|take|carry|transfer|bring|put)(?: all)?(?: of)?(?: the| my)? (.*?) ?from (?:the |my )?([a-z0-9]+)(?: area| chests?| room)? (?:to|into|in|over to|and put (?:it|them) in(?:to)?) (?:the |my )?([a-z0-9]+)");
    private static final Pattern FILL = Pattern.compile("\\b(?:fill|refill|restock|top up|stock)(?: up)?(?: (?:this|that|these|my|the))? ?(chest|chests|barrel|area|room|it|([a-z0-9]+)(?: area| chests| room)?)?");

    private static final Pattern TAKE_ME = Pattern.compile("\\b(?:take me to|guide me to|lead me to|bring me to|show me the way to|show me where|point me to|help me find|where can i find|where do i find|where can i get|how do i get to|find me|i need to find|i'm looking for|im looking for)\\s+(.+)");

    private static Result parseInner(String raw) {
        String low = " " + raw.toLowerCase().replaceAll("[^a-z0-9_' ]", " ").replaceAll("\\s+", " ").trim() + " ";
        // short yes / no answers to "the outline is showing, say yes to start"
        String bare = low.trim();
        if (bare.matches("(yes|yeah|yep|sure|ok|okay|do it|go ahead|start|start it|yes do it|yes please|go for it)")) return Result.cmd("confirm");
        if (bare.matches("(no|nope|no thanks|cancel|cancel that|never mind|nevermind|don't|dont|not now)")) return Result.cmd("no");
        // survival companion mode
        // picking a numbered suggestion: "1", "number two", "option 3", "the first one"
        java.util.Map<String, String> nums = java.util.Map.of("1", "1", "one", "1", "first", "1", "2", "2", "two", "2", "second", "2", "3", "3", "three", "3", "third", "3");
        String pickWord = bare.replaceAll("^(number|option|pick|do|the|choose) ", "").replaceAll(" one$", "").trim();
        if (nums.containsKey(pickWord) && bare.split(" ").length <= 3) return Result.cmd("pick " + nums.get(pickWord));
        // mech suit
        if (has(low, "suit mode off", "suit off", "exit suit mode", "leave suit mode", "out of the suit", "stop suit mode")) return Result.cmd("suit mode off");
        if (bare.equals("auto")) return Result.cmd("auto");
        if (bare.equals("manual")) return Result.cmd("manual");
        if (has(low, "let me in", "get in", "let me inside", "i want to get in", "mech mode", "suit mode", "pilot mode", "i'll get in", "ill get in", "open up")) return Result.cmd("enter");
        if (has(low, "let me out", "get out", "i want out", "exit the bot")) return Result.cmd("exit");
        if (!has(low, "off", "stop", "disable") && has(low, "you drive", "take the wheel", "drive yourself", "autopilot", "auto pilot")) return Result.cmd("pilot auto");
        if (has(low, "let me drive", "i'll drive", "ill drive", "manual control", "i drive", "give me control")) return Result.cmd("pilot me");
        if (has(low, "stop survival", "survival mode off", "survival off", "end survival", "turn off survival")) return Result.cmd("survival off");
        if (has(low, "help me survive", "survival mode", "start survival", "survival on", "keep me alive", "be my survival", "survival companion")) return Result.cmd("survival on");
        if (has(low, "what should i do next", "what do i do next", "what next", "what now", "what should i do", "next step", "what's next", "whats next")) return Result.cmd("next");
        if (has(low, "stop following", "don't follow", "dont follow", "quit following")) return Result.cmd("unfollow");
        if (has(low, "follow me", "come with me", "stay with me", "stick with me", "tag along")) return Result.cmd("follow");
        if (has(low, "guard me", "protect me", "bodyguard", "watch my back", "keep me safe", "defend me")) return Result.cmd("bodyguard");
        if (has(low, "hold position", "stay here", "wait here", "stay put", "hold here", "stand here", "don't move", "dont move")) return Result.cmd("hold");
        if (has(low, "get me started", "starter tools", "make me tools", "make me some tools", "stone tools")) return Result.cmd("starter");
        if (has(low, "i'm hungry", "im hungry", "feed me", "i need food", "get me food", "bring me food", "i'm starving", "im starving")) return Result.cmd("feedme");
        if (has(low, "build a shelter", "make a shelter", "emergency shelter", "shelter for the night", "hide for the night")) return Result.cmd("shelter");
        if (has(low, "base here", "home here", "build the base here", "put the base here", "build my base here")) return Result.cmd("basehere");
        if (has(low, "starter base", "find a base", "make a base", "build a base", "build me a base", "set up a base", "where should i live")) return Result.cmd("startbase");
        if (has(low, "iron run", "iron rush", "get me iron tools", "go get iron")) return Result.cmd("ironrush");
        if (has(low, "iron armor", "iron armour", "make me armor", "make me armour")) return Result.cmd("ironarmor");
        if (has(low, "make me a bed", "i need a bed", "get me a bed")) return Result.cmd("bed");
        if (has(low, "light up", "place torches", "put torches", "torch the area", "light the base", "light it up", "too dark")) return Result.cmd("light");
        // area jobs: "clear out a 40 by 40 area and fill it with stone"
        if (com.builderbot.brain.AreaJobs.looksLikeJob(low)) return Result.cmd("job " + bare);
        // guiding: "take me to diamonds", "where can i find a village", "help me find cows"
        Matcher tm = TAKE_ME.matcher(low);
        if (tm.find()) {
            String what = tm.group(1).trim();
            return Result.cmd((low.contains("point me") ? "pointme " : "takeme ") + what);
        }
        if (has(low, "what stage", "where are we at", "how far along", "our progress", "my progress", "what age", "what tier are we")) return Result.cmd("stage");
        // facts: "what is a blaze rod", "is netherite valuable", "what's a hoglin"
        Matcher wi = Pattern.compile("\\b(?:what is|what's|whats|what are|tell me what) (?:an? |the )?(.+?)(?: for| used for)?$").matcher(low.trim());
        if (wi.find() && !wi.group(1).matches("(next|the plan|up|happening|going on|your name|wrong|my stage|our stage)") && !wi.group(1).startsWith("recipe")
                && !wi.group(1).startsWith("the recipe") && !wi.group(1).startsWith("the best")) return Result.cmd("whatis " + wi.group(1).trim());
        Matcher iv = Pattern.compile("\\bis (?:an? |the )?(.+?) (?:valuable|worth (?:saving|keeping)|renewable|rare|dangerous|hostile|safe)").matcher(low);
        if (iv.find()) return Result.cmd("whatis " + iv.group(1).trim());
        // recipes and the handbook
        Matcher rc = Pattern.compile("\\b(?:how do (?:i|you) (?:make|craft)|how (?:to|can i) (?:make|craft)|recipe (?:for|of)|what's the recipe for|whats the recipe for|what is the recipe for) (?:an? |some |the )?(.+)").matcher(low);
        if (rc.find()) return Result.cmd("recipe " + rc.group(1).trim());
        if (has(low, "crafting table", "open crafting", "let me craft", "open your crafting")) return Result.cmd("crafting");
        if (has(low, "tips off", "no more tips", "stop the tips", "stop tips")) return Result.cmd("tips off");
        if (has(low, "tips on")) return Result.cmd("tips on");
        Matcher tc = Pattern.compile("\\b(?:teach me(?: about| how to)?|tell me about|how do i|how do you|how to|how can i|tips (?:for|on|about)|what do you know about|explain) (.+)").matcher(low);
        if (tc.find()) return Result.cmd("teach " + tc.group(0).trim()); // whole question: "how do i play" finds the Basics
        if (bare.matches("(help|help me|i need help|what can you do|what do you do|commands|how do i use you|how does this work|what can i say)")) return Result.cmd("help");
        if (low.matches(".*\\b(stop guarding|don't guard|dont guard|guard off|stop protecting)\\b.*")) return Result.cmd("guard off");
        if (low.matches(".*\\b(unprotect|remove (the )?protection)\\b.*")) return Result.cmd("unprotect");
        if (low.matches(".*\\b(guard|defend|patrol|keep (people|players|them) out)\\b.*")) return Result.cmd("guard on");
        if (low.matches(".*\\b(protect|secure|lock down|claim)\\b.*")) {
            java.util.regex.Matcher r = Pattern.compile("(\\d+) blocks?").matcher(low);
            return Result.cmd(r.find() ? "protect " + r.group(1) : "protect");
        }
        if (low.matches(".*\\b(protections|protected areas)\\b.*")) return Result.cmd("protections");
        Matcher an = AREA_NAME.matcher(low);
        if (an.find()) return Result.cmd("area name " + an.group(1));
        Matcher mv = MOVE.matcher(low);
        if (mv.find()) {
            String what = mv.group(1).trim().replaceAll("\\b(stuff|things|everything|items|all|it|them)\\b", "").trim();
            String from = place(mv.group(2)), to = place(mv.group(3));
            if (what.isEmpty()) return Result.cmd("move " + from + " " + to);
            String id = resolveItem(what);
            return id != null ? Result.cmd("move " + from + " " + to + " " + id) : Result.err("I don't know what \"" + what + "\" is");
        }
        Matcher fl = FILL.matcher(low);
        if (fl.find()) {
            String named = fl.group(2);
            if (named == null || Set.of("chest", "chests", "barrel", "it", "up", "area", "room").contains(named)) {
                return Result.cmd(fl.group(1) != null && fl.group(1).matches("area|room") ? "fill here" : "fill");
            }
            return Result.cmd("fill " + named);
        }
        Matcher un = UNTRUST.matcher(low);
        if (un.find()) return Result.cmd("untrust " + un.group(1));
        Matcher tr = TRUST.matcher(low);
        if (tr.find() && !Set.of("me", "him", "her", "them", "it", "you", "us", "everyone").contains(tr.group(1))) return Result.cmd("trust " + realName(tr.group(1)));
        String t = " " + raw.toLowerCase().replaceAll("[^a-z0-9' ]", " ").replaceAll("\\s+", " ").trim() + " ";
        if (has(t, "hang up", "end call", "end the call", "goodbye", "bye bye")) return Result.HANG_UP;

        Matcher nm = NAME.matcher(t);
        if (nm.find()) return Result.cmd("name " + capitalize(nm.group(1)));
        if (t.trim().matches("(help|help me|helps)") || has(t, "what can you do", "how does this work", "instructions", "what do i say")) {
            return Result.cmd("help");
        }
        if (has(t, "stop", "cancel", "never mind", "nevermind", "quit it")) return Result.cmd("stop");
        Matcher sk = Pattern.compile("\\b(?:look like|wear|use|put on) ([a-z0-9_]{3,16})(?:'s|s)? skin\\b").matcher(t);
        if (sk.find()) {
            String w = sk.group(1);
            if (java.util.Arrays.asList("classic", "copper", "iron", "gold", "diamond", "netherite").contains(w)) return Result.cmd("skin " + w);
            if (!Set.of("my", "the", "a", "your").contains(w)) return Result.cmd("skin player " + w);
        }
        if (has(t, "look like me", "wear my skin", "use my skin") && myName() != null) {
            return Result.cmd("skin player " + myName());
        }
        Matcher sk2 = Pattern.compile("\\blook like ([a-z0-9_]{3,16})$").matcher(t.trim());
        if (sk2.find() && !Set.of("me", "you", "a robot").contains(sk2.group(1))) return Result.cmd("skin player " + sk2.group(1));
        Matcher cw = Pattern.compile("^ ?(?:all of you|everyone|all bots|crew|team|all you bots)[, ]+(.{3,})$").matcher(t.trim());
        if (cw.find()) {
            Result inner = parse(cw.group(1));
            if (inner.command() != null) return Result.cmd("crew " + inner.command());
        }
        if (has(t, "your cards", "upgrade cards", "what cards")) return Result.cmd("cards");
        if (has(t, "hide progress", "progress off", "no progress")) return Result.cmd("progress off");
        if (has(t, "progress bar", "progress on screen", "progress at the top")) return Result.cmd("progress bar");
        if (has(t, "progress on remote", "progress on the remote", "progress on my phone")) return Result.cmd("progress remote");
        if (has(t, "all bots", "all of you", "everyone listen", "control all", "link all")) return Result.cmd("remote all");
        if (has(t, "just you", "only you", "one at a time", "one bot")) return Result.cmd("remote one");
        if (has(t, "next bot", "switch bot", "other bot")) return Result.cmd("remote next");
        if (has(t, "leave it", "on purpose", "don't put it back", "dont put it back", "don't fix that", "dont fix that")) return Result.cmd("leaveit");
        if (has(t, "self test", "selftest", "check yourself", "run a test", "diagnose yourself")) return Result.cmd("selftest");
        if (has(t, "scout", "look around for", "find structures", "explore the area")) return Result.cmd("scout");
        if (has(t, "places you know", "what have you found", "what did you find")) return Result.cmd("places");
        Matcher rd = Pattern.compile("\\b(?:raid|clear out|clear|loot|attack) (?:the |a |that |nearest )?([a-z ]+?)$").matcher(t.trim());
        if (rd.find() && rd.group(1).matches(".*(fortress|bastion|temple|outpost|mansion|monument|end city|pyramid|hut|igloo|shipwreck|ancient city|stronghold).*")) {
            return Result.cmd("raid " + rd.group(1).trim());
        }
        Matcher trd = Pattern.compile("\\b(?:trade|buy|get) (?:me )?(?:(\\d+) )?(?:a |an |some )?([a-z ]+?) (?:from|with) (?:a |the )?(?:villagers?|trader)\\b").matcher(t);
        if (trd.find()) return Result.cmd("trade " + (trd.group(1) == null ? "" : trd.group(1) + " ") + trd.group(2).trim());
        Matcher tr2 = Pattern.compile("\\btrade for (?:(\\d+) )?(?:a |an |some )?([a-z ]+)$").matcher(t.trim());
        if (tr2.find()) return Result.cmd("trade " + (tr2.group(1) == null ? "" : tr2.group(1) + " ") + tr2.group(2).trim());
        if (has(t, "what can i buy", "villager trades", "what are they selling")) return Result.cmd("trade");
        Matcher pv = Pattern.compile("\\b(?:preview|show me where|show me how) (?:the |a |my )?(.+?)(?: would go| will go| goes)?$").matcher(t.trim());
        if (pv.find() && !t.contains("problem")) return Result.cmd("preview \"" + pv.group(1).trim() + "\"");
        if (has(t, "confirm", "build it", "looks good build", "go ahead and build")) return Result.cmd("confirm");
        if (has(t, "rotate it", "turn it", "rotate the preview")) return Result.cmd("preview rotate");
        if (has(t, "cancel the preview", "clear the preview", "never mind the preview")) return Result.cmd("preview cancel");
        Matcher fs = Pattern.compile("\\bmake (?:my |the )?([a-z0-9_]+?)(?: farm| machine)? (faster|slower|go faster|go slower|run faster|twice as fast|quicker)\\b").matcher(t);
        if (fs.find()) return Result.cmd((fs.group(2).contains("slow") ? "slower " : "faster ") + fs.group(1));
        Matcher adv = Pattern.compile("\\b(?:advise|advice|how can i improve|what's slowing|whats slowing|bottleneck)(?: on| for| in| down)?(?: my| the)? ([a-z0-9_]+)").matcher(t);
        if (adv.find()) return Result.cmd("advise " + adv.group(1));
        Matcher rem = Pattern.compile("^ ?(?:remember|don't forget|dont forget|note) (?:that )?(.{4,})$").matcher(t.trim());
        if (rem.find()) return Result.cmd("remember " + rem.group(1).trim());
        if (has(t, "what do you remember", "your notes")) return Result.cmd("notes");
        Matcher nv = Pattern.compile("\\bnever (?:use|touch|take)(?: (?:my|the|any))?(?: last (\\d+))? ([a-z ]+)$").matcher(t.trim());
        if (nv.find()) {
            String id = resolveItem(nv.group(2).trim());
            if (id != null) return Result.cmd("reserve " + id + " " + (nv.group(1) == null ? "-1" : nv.group(1)));
        }
        Matcher tn = Pattern.compile("^ ?(?:and then|then|after that|when you're done|when youre done|next)[, ]+(.{3,})$").matcher(t.trim());
        if (tn.find()) {
            Result inner = parse(tn.group(1));
            if (inner.command() != null) return Result.cmd("then " + inner.command());
        }
        if (has(t, "what's on your list", "whats on your list", "your to do list", "your list")) return Result.cmd("queue");
        if (has(t, "what did you do", "your history", "what have you done")) return Result.cmd("history");
        if (has(t, "your stats", "how many blocks", "biggest build", "biggest thing you")) return Result.cmd("stats");
        if (has(t, "emergency recall", "recall", "come home now", "get home now")) return Result.cmd("recall");
        if (has(t, "be quiet", "talk less", "stop joking")) return Result.cmd("personality quiet");
        if (has(t, "be chatty", "talk more", "be funny")) return Result.cmd("personality chatty");
        Matcher km = Pattern.compile("\\bkeep (\\d+|a stack|one stack|two stacks|three stacks|a couple stacks)(?: of)? ([a-z ]+?)(?: in (?:storage|the chests?|my chests?|stock))?$").matcher(t.trim());
        if (km.find()) {
            String q = km.group(1);
            int n = q.matches("\\d+") ? Integer.parseInt(q) : q.contains("two") || q.contains("couple") ? 128 : q.contains("three") ? 192 : 64;
            String id = resolveItem(km.group(2).trim());
            if (id != null) return Result.cmd("keep " + id + " " + n);
        }
        if (has(t, "daily routine on", "do your morning rounds every", "start a daily routine", "morning routine on")) return Result.cmd("routine on");
        if (has(t, "daily routine off", "stop the daily routine", "morning routine off", "no more morning rounds")) return Result.cmd("routine off");
        if (has(t, "do your rounds", "morning rounds", "do your routine")) return Result.cmd("routine now");
        Matcher hm = Pattern.compile("\\b(?:go )?(?:help|assist|work with|team up with)(?: out)? ([a-z0-9_]+)(?:'?s)?(?: bot| robot)?\\b").matcher(t);
        if (hm.find() && !Set.of("me", "us", "out", "with", "please", "him", "her", "them", "my", "the").contains(hm.group(1))) {
            return Result.cmd("assist " + hm.group(1));
        }
        Matcher cont = Pattern.compile("\\b(?:continue|resume|finish|get back to|go back to|carry on)(?: with| on| working on| building| making)?(?: the| my| that)? ([a-z0-9 ]+)").matcher(t.trim());
        if (cont.find()) {
            String what = cont.group(1).replaceAll("\\b(please|now|for me|going|it)\\b", "").trim();
            if (!what.isEmpty() && !Set.of("work", "building", "where you left off").contains(what)) return Result.cmd("continue " + what);
        }
        if (has(t, "continue", "keep going", "resume", "carry on", "get back to work", "back to work", "go back to building",
                "keep building", "finish building", "finish the build", "pick up where", "where you left off")) return Result.cmd("continue");
        if (has(t, "unfinished jobs", "what were you doing", "your jobs")) return Result.cmd("jobs");
        if (has(t, "put everything away", "empty your inventory", "dump everything", "store everything", "put it all away")) return Result.cmd("store all");
        Matcher pa = Pattern.compile("\\b(?:put|store|stash|dump)(?: (?:the|your|my|all|all the|all your))? ([a-z ]+?) (?:away|in a chest|in the chests?|in storage)\\b").matcher(t);
        if (pa.find()) {
            String what = pa.group(1).trim();
            if (Set.of("stuff", "things", "items", "junk", "it", "that").contains(what)) return Result.cmd("store");
            String id = resolveItem(what);
            if (id != null) return Result.cmd("store " + id);
        }
        if (has(t, "put your stuff away", "put stuff away", "put things away", "put your things away", "tidy your inventory", "clean out your inventory")) return Result.cmd("store");
        if (has(t, "creative mode", "go creative", "use creative", "switch to creative")) return Result.cmd("mode creative");
        if (has(t, "survival mode", "go survival", "switch to survival", "no more creative")) return Result.cmd("mode survival");
        if (has(t, "upgrade your armor", "upgrade armor", "armor upgrade", "make yourself tougher", "get tougher")) return Result.cmd("upgrade armor");
        if (has(t, "upgrade your strength", "upgrade strength", "upgrade your attack", "strength upgrade", "make yourself stronger", "get stronger")) return Result.cmd("upgrade strength");
        if (has(t, "upgrades", "how strong are you", "your level", "your stats")) return Result.cmd("upgrades");
        if (has(t, "supply", "refuel", "fuel the", "feed the burner", "feed the blaze", "blaze burner", "add material", "add materials",
                "fill the machine", "fill up the machine", "feed my machine", "feed the machine")) {
            Matcher sm = Pattern.compile("\\b(?:supply|refuel|fuel|fill up|fill)(?: up)?(?: my| the)? ([a-z0-9]+)(?: machine)?\\b").matcher(t);
            if (sm.find() && !Set.of("the", "my", "blaze", "burner", "burners", "machine", "machines", "up", "it").contains(sm.group(1))) return Result.cmd("supply " + sm.group(1));
            return Result.cmd("supply");
        }
        Matcher wh = Pattern.compile("\\bwhere(?: is| are|'s|s| can i find| do i find| can you find| to find)(?: my| the| some| any)? ([a-z ]+?)(?: at)?$").matcher(t.trim());
        if (wh.find() && !wh.group(1).contains("problem") && !Set.of("you", "home", "it", "that", "this").contains(wh.group(1).trim())) {
            String id = resolveItem(wh.group(1).trim());
            if (id != null) return Result.cmd("where " + id);
        }
        if (has(t, "show me", "where is the problem", "where's the problem", "wheres the problem", "point it out", "point to", "what's wrong",
                "whats wrong", "next problem")) return Result.cmd("show");
        if (has(t, "teleport", "tp to me", "tp here", "warp to me", "beam me", "zap to me")) return Result.cmd("tp");
        if (has(t, "come here", "come to me", "come back", "over here", "follow me")) return Result.cmd("come");
        if (has(t, "go home", "go back home", "return home")) return Result.cmd("home");
        if (has(t, "set home", "this is your home", "your home is here", "live here")) return Result.cmd("sethome");
        if (has(t, "status", "what are you doing", "what you doing", "how's it going", "how is it going", "progress")) return Result.cmd("status");
        if (has(t, "sort", "organize", "organise", "tidy")) return Result.cmd("sort");

        if (has(t, "hungry", "starving", "bring me food", "bring food", "something to eat", "feed me", "need food", "get me food", "some food")) {
            return Result.cmd("food");
        }
        if (has(t, "suit", "suit up", "armor", "armour", "gear up", "my gear")) return Result.cmd("suit");
        if (has(t, "area", "zone") && has(t, "remove", "delete", "forget", "get rid of")) return Result.cmd("area remove");
        if (has(t, "chest", "chests", "barrel", "barrels") && has(t, "use", "using", "approve", "allowed", "can take", "trust")) {
            if (has(t, "don't", "dont", "do not", "stop", "not", "never")) return Result.cmd("chest remove");
            if (has(t, "around me", "all these", "these chests", "this room", "all the chests", "nearby", "here")) return Result.cmd("chest area");
            return Result.cmd("chest add");
        }
        Matcher nf = NEW_FARM.matcher(t);
        if (nf.find()) {
            String w = nf.group(1);
            if (ANIMALS.contains(w)) {
                String a = w.replaceAll("s$", "");
                if (a.equals("shee")) a = "sheep";
                return Result.cmd("ranch " + (a.equals("animal") ? "cow" : a));
            }
            if (CROPS.contains(w)) {
                String c = w.replaceAll("(es|s)$", "");
                if (Set.of("crop", "veggie", "vegetable").contains(c)) c = "wheat";
                return Result.cmd("cropfarm " + c);
            }
            // anything else ("build me an iron farm"): build it from a schematic
            if (!Set.of("my", "the", "your", "this", "that").contains(w) && !has(t, "better", "faster", "smoother", "run ", "work")) {
                return Result.cmd("build \"" + w + " farm\"");
            }
        }
        if (has(t, "tend", "breed", "harvest the crops", "harvest my crops", "harvest", "replant", "feed the animals", "chores")) {
            return Result.cmd("tend");
        }

        Matcher lm = LEARN.matcher(t);
        if (lm.find() && !Set.of("this", "that", "machine", "it").contains(lm.group(1))) return Result.cmd("learn " + lm.group(1));
        if (has(t, "learn this", "learn that", "learn my machine", "learn the machine")) return Result.err("What should I call it? Say \"learn it as\" and a name");
        Matcher um = UNDO.matcher(t);
        if (um.find()) return Result.cmd("undo " + um.group(1));
        Matcher im = IMPROVE.matcher(t);
        if (im.find()) return Result.cmd("improve " + (im.group(1) != null ? im.group(1) : im.group(2)));
        Matcher rm = REBUILD.matcher(t);
        if (rm.find() && !Set.of("it", "this", "that").contains(rm.group(1))) return Result.cmd("rebuild " + rm.group(1));
        Matcher cm = COPY.matcher(t);
        if (cm.find()) {
            String n = cm.group(1);
            if (n != null && !Set.of("it", "this", "that", "one").contains(n)) return Result.cmd("copy " + n);
        }
        Matcher fm = FORGET.matcher(t);
        if (fm.find()) return Result.cmd("forget " + fm.group(1));
        if (has(t, "maintain", "keep my machines", "keep the machines", "take care of", "look after", "fix my machines", "fix the machines")) return Result.cmd("maintain");
        if (has(t, "check") && has(t, "machine", "create", "factory", "stress", "power")) return Result.cmd("check");
        if (has(t, "what machines", "list machines", "which machines")) return Result.cmd("machines");

        if (has(t, "collect", "empty", "harvest") && has(t, "farm")) {
            Matcher m = FARM.matcher(t);
            String name = null;
            while (m.find()) {
                String w = m.group(1);
                if (!Set.of("my", "the", "all", "every", "a", "each", "from", "out").contains(w)) name = w;
            }
            return Result.cmd(name == null ? "collect" : "collect " + name);
        }

        Matcher bm = BUILD.matcher(t);
        if (bm.find()) {
            String what = bm.group(1).replaceAll("^(me|us) (an? |the |some )?", "").replaceAll("\\b(here|now|please|for me)\\b", "").trim();
            if (!what.isEmpty()) return Result.cmd("build \"" + what.replace("\"", "") + "\"");
        }

        String verb = null;
        String rest = null;
        String[][] verbs = {
                {"mine", "mine for", "dig for", "dig up", "dig", "go mining for"},
                {"get", "go get", "bring", "fetch", "find", "gather", "grab", "collect", "hunt", "i need", "i want", "give", "hand"},
                {"craft", "make", "create"}};
        String[] cmd = {"mine", "get", "craft"};
        int best = Integer.MAX_VALUE;
        for (int v = 0; v < verbs.length; v++) {
            for (String w : verbs[v]) {
                int i = t.indexOf(" " + w + " ");
                if (i >= 0 && i < best) {
                    best = i;
                    verb = cmd[v];
                    rest = t.substring(i + w.length() + 2);
                }
            }
        }
        if (verb == null) return Result.NONE;

        List<String> words = new ArrayList<>(Arrays.asList(rest.trim().split(" ")));
        int count = takeNumber(words);
        String phrase = String.join(" ", stripFiller(words)).trim();
        if (phrase.isEmpty()) return Result.err("Get what?");

        // armor, weapons and tools come from your armory: "bring me my diamond sword and shield"
        if (verb.equals("get")) {
            String gear = gearSpec(rest);
            if (gear != null) return Result.cmd("gear " + gear);
        }
        String id = resolveItem(phrase);
        if (id == null) return Result.err("I don't know what \"" + phrase + "\" is");
        return Result.cmd(verb + " " + id + " " + Math.max(1, count));
    }

    private static final Set<String> GEAR_WORDS = Set.of("sword", "swords", "weapon", "bow", "crossbow", "trident", "shield",
            "elytra", "pickaxe", "pick", "axe", "shovel", "hoe", "helmet", "hat", "chestplate", "leggings", "pants", "boots");

    /** "my diamond sword and shield" -> "minecraft:diamond_sword, shield"; null if it isn't all gear. */
    @Nullable
    private static String gearSpec(String rest) {
        String cleaned = (" " + rest + " ").replaceAll(" (my|the|a|an|some|me|please|back|over) ", " ").replaceAll("\\s+", " ").trim();
        cleaned = cleaned.replace("chest plate", "chestplate");
        List<String> out = new ArrayList<>();
        for (String part : cleaned.split(" and |, ")) {
            String w = part.trim();
            if (w.isEmpty()) continue;
            if (GEAR_WORDS.contains(w)) { out.add(w); continue; }
            String id = resolveItem(w);
            if (id == null) return null;
            Item it = BuiltInRegistries.ITEM.get(new ResourceLocation(id));
            if (!(it instanceof net.minecraft.world.item.ArmorItem || it instanceof net.minecraft.world.item.TieredItem
                    || it instanceof net.minecraft.world.item.ProjectileWeaponItem || it instanceof net.minecraft.world.item.ShieldItem
                    || it instanceof net.minecraft.world.item.TridentItem || it instanceof net.minecraft.world.item.ElytraItem)) return null;
            out.add(id);
        }
        return out.isEmpty() ? null : String.join(", ", out);
    }

    private static boolean has(String t, String... phrases) {
        for (String p : phrases) if (t.contains(" " + p + " ")) return true;
        return false;
    }

    @Nullable
    private static String findName(String t, String name) {
        if (t.contains(" " + name + " ")) return name;
        // speech recognition often gets names slightly wrong: allow a small spelling difference
        for (String w : t.trim().split(" ")) {
            if (w.length() >= 3 && Math.abs(w.length() - name.length()) <= 2 && distance(w, name) <= (name.length() > 5 ? 2 : 1)) return w;
        }
        return null;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[b.length()];
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Pulls a number out of the words ("ten", "25", "twenty five", "a stack", "two stacks") and removes it. */
    private static int takeNumber(List<String> words) {
        int total = 0;
        boolean found = false;
        List<String> keep = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            if (w.matches("\\d+")) { total += Integer.parseInt(w); found = true; continue; }
            if (w.equals("stack") || w.equals("stacks")) { total = (found ? Math.max(total, 1) : 1) * 64; found = true; continue; }
            if (w.equals("half") ) { total += 32; found = true; continue; }
            if (w.equals("hundred")) { total = Math.max(total, 1) * 100; found = true; continue; }
            if (w.equals("of") && found) continue;
            Integer n = NUMBERS.get(w);
            if (n != null && !(w.equals("a") && found)) { total += n; found = true; continue; }
            keep.add(w);
        }
        words.clear();
        words.addAll(keep);
        return found ? total : 1;
    }

    private static List<String> stripFiller(List<String> words) {
        String s = " " + String.join(" ", words) + " ";
        for (String f : FILLER) s = s.replace(" " + f + " ", " ");
        s = s.replaceAll("\\b(the|my|of|more|from|in|on|to|with)\\b", " ");
        return new ArrayList<>(Arrays.asList(s.trim().split("\\s+")));
    }

    // ------------------------------------------------------------------ item names

    private record Named(String id, String name, Set<String> words, boolean vanilla) {}
    private static List<Named> items;

    /** Turns "diamonds", "ender pearl", "andesite alloy" or "minecraft:diamond" into an item id. */
    @Nullable
    public static String resolveItem(String text) {
        return com.builderbot.brain.ItemNames.resolveItem(text);
    }


    private static void buildIndex() {
        List<Named> list = new ArrayList<>();
        for (Item it : BuiltInRegistries.ITEM) {
            if (it == Items.AIR) continue;
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(it);
            String name = new ItemStack(it).getHoverName().getString().toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
            if (name.isEmpty()) continue;
            Set<String> words = new HashSet<>();
            for (String w : name.split(" ")) words.add(singular(w));
            list.add(new Named(id.toString(), name, words, id.getNamespace().equals("minecraft")));
        }
        items = list;
    }

    private static String singular(String s) {
        String[] parts = s.split(" ");
        String last = parts[parts.length - 1];
        if (last.endsWith("ies") && last.length() > 4) last = last.substring(0, last.length() - 3) + "y";
        else if (last.endsWith("ches") || last.endsWith("shes") || last.endsWith("xes")) last = last.substring(0, last.length() - 2);
        else if (last.endsWith("s") && !last.endsWith("ss") && last.length() > 3) last = last.substring(0, last.length() - 1);
        parts[parts.length - 1] = last;
        return String.join(" ", parts);
    }

    private VoiceParser() {}
}
