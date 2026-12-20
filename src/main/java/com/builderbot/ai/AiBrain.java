package com.builderbot.ai;

import com.builderbot.BotConfig;
import com.builderbot.BuilderBotEntity;
import com.builderbot.BuilderBotMod;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The bot's AI brain: sends what you said (plus what the bot can see) to Claude, lets Claude look
 * around and use the bot's commands through tools, then says Claude's answer. Runs off the server
 * thread; every look or action happens back on the server thread.
 */
public final class AiBrain {
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private static final String URL = "https://api.anthropic.com/v1/messages";
    private static final int MAX_STEPS = 10;

    /** Recent conversation per bot (plain text turns), so follow-up questions make sense. */
    private static final Map<UUID, Deque<JsonObject>> HISTORY = new ConcurrentHashMap<>();
    private static final Set<UUID> BUSY = ConcurrentHashMap.newKeySet();

    public static boolean enabled() {
        return !BotConfig.AI_KEY.get().isBlank();
    }

    /** Someone said something the built-in rules didn't understand (or asked a question). */
    public static void ask(BuilderBotEntity bot, ServerPlayer player, String text) {
        if (!enabled()) {
            bot.botBrain().setBoss(player.getUUID());
            bot.botBrain().say("I didn't understand that. Try /bot help. (To make me much smarter, give me an AI brain: put an Anthropic API key in config/builderbot-common.toml as aiApiKey.)");
            return;
        }
        run(bot, player, text, false);
    }

    /** Maintenance found problems it couldn't fix: let the AI investigate and advise. */
    public static void adviseMachine(BuilderBotEntity bot, ServerPlayer player, String machine, List<String> problems) {
        if (!enabled()) return;
        String prompt = "[Automatic maintenance report] My machine '" + machine + "' has problems I couldn't fix: "
                + String.join("; ", problems) + ". Investigate it with inspect_machine and inspect_area, work out the most "
                + "likely cause, fix what you can with your commands, and tell the owner in 2-3 short sentences what's wrong and "
                + "exactly what to do (which block, where).";
        run(bot, player, prompt, true);
    }

    private static void run(BuilderBotEntity bot, ServerPlayer player, String text, boolean automatic) {
        UUID botId = bot.getUUID();
        if (!BUSY.add(botId)) {
            if (!automatic) say(player.getServer(), botId, player.getUUID(), "Hang on, I'm still thinking about the last thing...");
            return;
        }
        MinecraftServer server = player.getServer();
        UUID playerId = player.getUUID();
        String system = AiTools.systemPrompt(bot, player); // built on the server thread (reads the world)
        if (!automatic) bot.botBrain().setBoss(playerId);
        CompletableFuture.runAsync(() -> {
            try {
                conversation(server, botId, playerId, system, text, automatic);
            } catch (Exception e) {
                BuilderBotMod.LOG.warn("Builder Bot AI request failed", e);
                say(server, botId, playerId, "My AI brain couldn't answer (" + friendly(e) + ").");
            } finally {
                BUSY.remove(botId);
            }
        });
    }

    private static void conversation(MinecraftServer server, UUID botId, UUID playerId, String system, String text, boolean automatic) throws Exception {
        Deque<JsonObject> hist = HISTORY.computeIfAbsent(botId, k -> new ArrayDeque<>());
        JsonArray messages = new JsonArray();
        synchronized (hist) {
            for (JsonObject m : hist) messages.add(m.deepCopy());
        }
        messages.add(textMessage("user", text));

        StringBuilder finalText = new StringBuilder();
        for (int step = 0; step < MAX_STEPS; step++) {
            JsonObject resp = call(system, messages);
            JsonArray content = resp.getAsJsonArray("content");
            JsonObject assistant = new JsonObject();
            assistant.addProperty("role", "assistant");
            assistant.add("content", content);
            messages.add(assistant);

            List<JsonObject> toolUses = new ArrayList<>();
            finalText.setLength(0);
            for (JsonElement el : content) {
                JsonObject block = el.getAsJsonObject();
                String type = block.get("type").getAsString();
                if (type.equals("text")) finalText.append(block.get("text").getAsString());
                else if (type.equals("tool_use")) toolUses.add(block);
            }
            if (toolUses.isEmpty()) break;
            if (finalText.length() > 0 && step < MAX_STEPS - 1) say(server, botId, playerId, finalText.toString().trim()); // thinking out loud

            JsonArray results = new JsonArray();
            for (JsonObject use : toolUses) {
                String name = use.get("name").getAsString();
                JsonObject input = use.has("input") ? use.getAsJsonObject("input") : new JsonObject();
                String result;
                try {
                    result = server.submit(() -> AiTools.run(server, botId, playerId, name, input)).get(30, TimeUnit.SECONDS);
                } catch (Exception e) {
                    result = "Error: " + friendly(e);
                }
                JsonObject r = new JsonObject();
                r.addProperty("type", "tool_result");
                r.addProperty("tool_use_id", use.get("id").getAsString());
                r.addProperty("content", result.length() > 12000 ? result.substring(0, 12000) + "\n...(cut)" : result);
                results.add(r);
            }
            JsonObject user = new JsonObject();
            user.addProperty("role", "user");
            user.add("content", results);
            messages.add(user);
            finalText.setLength(0);
        }

        String answer = finalText.toString().trim();
        if (!answer.isEmpty()) say(server, botId, playerId, answer);
        synchronized (hist) {
            hist.add(textMessage("user", text));
            hist.add(textMessage("assistant", answer.isEmpty() ? "(done)" : answer));
            while (hist.size() > 16) hist.removeFirst();
        }
    }

    private static JsonObject call(String system, JsonArray messages) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("model", BotConfig.AI_MODEL.get());
        body.addProperty("max_tokens", 1500);
        body.addProperty("system", system);
        body.add("tools", AiTools.toolDefinitions());
        body.add("messages", messages);
        HttpRequest req = HttpRequest.newBuilder(URI.create(URL))
                .timeout(Duration.ofSeconds(90))
                .header("content-type", "application/json")
                .header("x-api-key", BotConfig.AI_KEY.get().trim())
                .header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)))
                .build();
        HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            String msg = res.body();
            try {
                msg = GSON.fromJson(res.body(), JsonObject.class).getAsJsonObject("error").get("message").getAsString();
            } catch (Exception ignored) {
            }
            if (res.statusCode() == 401) msg = "the API key was rejected. Check aiApiKey in the config";
            throw new RuntimeException("HTTP " + res.statusCode() + ": " + msg);
        }
        return GSON.fromJson(res.body(), JsonObject.class);
    }

    private static JsonObject textMessage(String role, String text) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", text);
        return m;
    }

    /** Say something as the bot (from any thread), split into chat-sized pieces. */
    static void say(MinecraftServer server, UUID botId, UUID playerId, String text) {
        server.execute(() -> {
            BuilderBotEntity bot = findBot(server, botId);
            if (bot == null) return;
            bot.botBrain().setBoss(playerId);
            for (String part : split(text.replace("\n\n", "\n"), 240)) bot.botBrain().sayAlways(part);
        });
    }

    private static List<String> split(String text, int max) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String rest = line.trim();
            while (rest.length() > max) {
                int cut = rest.lastIndexOf(". ", max);
                if (cut < max / 2) cut = rest.lastIndexOf(' ', max);
                if (cut < 1) cut = max;
                out.add(rest.substring(0, cut + 1).trim());
                rest = rest.substring(cut + 1).trim();
            }
            if (!rest.isEmpty()) out.add(rest);
        }
        return out;
    }

    @Nullable
    static BuilderBotEntity findBot(MinecraftServer server, UUID id) {
        for (ServerLevel l : server.getAllLevels()) {
            if (l.getEntity(id) instanceof BuilderBotEntity b && b.isAlive()) return b;
        }
        return null;
    }

    private static String friendly(Throwable e) {
        Throwable c = e;
        while (c.getCause() != null && c.getMessage() == null) c = c.getCause();
        String m = c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage();
        if (m.contains("UnknownHost") || c instanceof java.net.ConnectException) return "no internet connection to Anthropic";
        return m.length() > 160 ? m.substring(0, 160) + "..." : m;
    }

    private AiBrain() {}
}
