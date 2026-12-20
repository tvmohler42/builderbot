package com.builderbot.brain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The recipe planner is stuck on an item: ask the AI brain (which can look up every recipe and item in
 * the modpack) what to collect first, collect it, then try making the item again.
 */
public class AiSolveTask extends Task {
    private final Item item;
    private final int target;
    private final String why;
    private CompletableFuture<String> answer;
    private final List<Item> shop = new ArrayList<>();
    private final List<Integer> shopCount = new ArrayList<>();
    private int si;
    private boolean waiting, retried;

    public AiSolveTask(Item item, int target, String why) {
        this.item = item;
        this.target = target;
        this.why = why;
    }

    @Override
    public Status tick(BotBrain b) {
        if (b.count(item) >= target) return Status.DONE;
        if (answer == null) {
            ServerPlayer boss = b.boss();
            if (boss == null) return fail(b, "I'm stuck on " + BotBrain.name(item) + " and there's nobody to ask");
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            String prompt = "PLANNING REQUEST (not a chat message). I need " + target + " " + BotBrain.name(item) + " (" + id + ") for my current job. "
                    + "My recipe planner can't find a way: " + why + ". "
                    + "Use how_to_make, search_items and find_items to work out how to get it in THIS modpack (other recipes, other mods, "
                    + "alternative ingredients, things to mine or smelt first). Then reply with ONLY a JSON object and nothing else: "
                    + "{\"get\":[{\"item\":\"modid:item\",\"count\":N}],\"note\":\"one short sentence for the player\"}. "
                    + "'get' is what I should collect first (I can mine, craft, smelt, fill buckets and use Create machines); "
                    + "after that I'll try making it again. If it truly can't be done, return {\"get\":[],\"note\":\"why, and what the player could do\"}.";
            b.say("I'm stuck on " + BotBrain.name(item) + ", so I'm asking my AI brain to figure it out...");
            answer = com.builderbot.ai.AiBrain.solve(b.bot, boss, prompt);
            return Status.RUNNING;
        }
        if (!answer.isDone()) return Status.RUNNING;
        if (waiting) {
            Boolean ok = takeChildResult();
            if (ok == null) return Status.RUNNING;
            waiting = false;
        }
        if (shop.isEmpty() && si == 0 && !retried) {
            String text = answer.getNow(null);
            if (text == null) return fail(b, "my AI brain couldn't help with " + BotBrain.name(item) + " (is it running?)");
            JsonObject plan = parse(text);
            if (plan == null) return fail(b, "my AI brain didn't give me a plan for " + BotBrain.name(item));
            if (plan.has("note")) b.say(plan.get("note").getAsString());
            if (plan.has("get") && plan.get("get").isJsonArray()) {
                for (JsonElement e : (JsonArray) plan.get("get")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject g = e.getAsJsonObject();
                    ResourceLocation rid = ResourceLocation.tryParse(g.has("item") ? g.get("item").getAsString() : "");
                    Item it = rid == null ? Items.AIR : BuiltInRegistries.ITEM.get(rid);
                    if (it == Items.AIR || it == item) continue;
                    shop.add(it);
                    shopCount.add(Math.max(1, Math.min(256, g.has("count") ? g.get("count").getAsInt() : 1)));
                }
            }
            if (shop.isEmpty()) return fail(b, "even my AI brain doesn't see a way to get " + BotBrain.name(item) + " here");
        }
        if (si < shop.size()) { // collect the AI's shopping list
            Item it = shop.get(si);
            int n = shopCount.get(si);
            si++;
            if (b.count(it) < n) {
                if (b.push(new ObtainTask(it, n).noAi())) { waiting = true; return Status.RUNNING; }
            }
            return Status.RUNNING;
        }
        if (!retried) { // now try making it again
            retried = true;
            b.rescan();
            if (b.push(new ObtainTask(item, target).noAi())) { waiting = true; return Status.RUNNING; }
        }
        return b.count(item) >= target ? Status.DONE : fail(b, "I collected what my AI brain suggested but still couldn't make " + BotBrain.name(item));
    }

    private static JsonObject parse(String text) {
        int a = text.indexOf('{'), z = text.lastIndexOf('}');
        if (a < 0 || z <= a) return null;
        try {
            JsonElement e = JsonParser.parseString(text.substring(a, z + 1));
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (Exception ex) {
            return null;
        }
    }

    @Override
    public String describe() {
        return "Ask the AI how to get " + BotBrain.name(item);
    }
}
