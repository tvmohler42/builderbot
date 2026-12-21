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
    private static final int MAX_STEPS = 16;

    /** Recent conversation per bot (plain text turns), so follow-up questions make sense. */
    private static final Map<UUID, Deque<JsonObject>> HISTORY = new ConcurrentHashMap<>();
    private static final Set<UUID> BUSY = ConcurrentHashMap.newKeySet();
    /** Bots whose AI is working out a plan (it may look things up, but not run commands, and stays quiet). */
    static final Set<UUID> PLAN_MODE = ConcurrentHashMap.newKeySet();

    /**
     * Which brain to use. "auto" (the default): with no key, the free Ollama brain on this PC; with an
     * Anthropic key (sk-ant-...), Claude; with any other key, an OpenAI-style server at aiUrl.
     */
    private static String provider() {
        String p = BotConfig.AI_PROVIDER.get().trim().toLowerCase();
        String key = BotConfig.AI_KEY.get().trim();
        if (p.isEmpty() || p.equals("auto")) {
            if (key.isEmpty()) return "local";
            return key.startsWith("sk-ant-") ? "anthropic" : "openai";
        }
        if (p.equals("anthropic") && key.isEmpty()) return "local"; // no key: use Ollama instead of nagging
        return p;
    }

    /** OpenAI-style chat (Ollama on your PC, LM Studio, OpenAI) instead of Anthropic's. */
    private static boolean openAiStyle() {
        String p = provider();
        return p.equals("local") || p.equals("ollama") || p.equals("openai");
    }

    /** Every request goes to the AI first (a cloud AI with aiForEverything on). */
    public static boolean everything() {
        String p = provider();
        return enabled() && BotConfig.AI_EVERYTHING.get() && !p.equals("local") && !p.equals("ollama");
    }

    /** Right after learning a machine: have the AI look it over and explain it. */
    public static void explainMachine(BuilderBotEntity bot, ServerPlayer player, String machine) {
        if (!everything()) return;
        run(bot, player, "[Automatic] I just learned the machine '" + machine + "'. Look at it with inspect_machine (and inspect_area if needed), "
                + "then tell the owner in 2-3 short sentences what it does, what it needs (inputs, fuel, power) and anything that looks wrong or "
                + "could be better, naming the block and where.", true);
    }

    public static boolean enabled() {
        String p = provider();
        if (p.equals("off") || p.isEmpty()) return false;
        if (p.equals("local") || p.equals("ollama")) return !BotConfig.AI_URL.get().isBlank();
        return !BotConfig.AI_KEY.get().isBlank();
    }

    /** Chat address: an OpenRouter key (sk-or-...) goes to OpenRouter unless you set aiUrl to something else. */
    private static String url() {
        String u = BotConfig.AI_URL.get().trim();
        String key = BotConfig.AI_KEY.get().trim();
        if (key.startsWith("sk-or-") && (u.isEmpty() || u.contains("localhost") || u.contains("127.0.0.1"))) {
            return "https://openrouter.ai/api/v1/chat/completions";
        }
        return u;
    }

    private static String model() {
        String m = BotConfig.AI_MODEL.get().trim();
        if ((provider().equals("local") || provider().equals("ollama")) && m.startsWith("claude")) return "qwen2.5:7b";
        if (provider().equals("openai") && m.startsWith("claude")) return "gpt-4o-mini";
        return m;
    }

    /** Someone said something the built-in rules didn't understand (or asked a question). */
    public static void ask(BuilderBotEntity bot, ServerPlayer player, String text) {
        if (!enabled()) {
            bot.botBrain().setBoss(player.getUUID());
            bot.botBrain().say("I didn't understand that. Try /bot help. (My AI brain is turned off: aiProvider = \"off\" in config/builderbot-common.toml.)");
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

    /**
     * Ask the AI to work something out (e.g. how to get an item the planner couldn't) and hand back its
     * answer instead of saying it. It can use the look-up tools but not run commands. Completes with null
     * if the AI is off or busy.
     */
    public static CompletableFuture<String> solve(BuilderBotEntity bot, ServerPlayer player, String prompt) {
        if (!enabled()) return CompletableFuture.completedFuture(null);
        UUID botId = bot.getUUID();
        if (!BUSY.add(botId)) return CompletableFuture.completedFuture(null);
        MinecraftServer server = player.getServer();
        UUID playerId = player.getUUID();
        String system = AiTools.systemPrompt(bot, player) + com.builderbot.brain.Knowledge.forAi(prompt);
        PLAN_MODE.add(botId);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return openAiStyle() ? conversationOpenAi(server, botId, playerId, system, prompt, true)
                        : conversation(server, botId, playerId, system, prompt, true, true);
            } catch (Exception e) {
                BuilderBotMod.LOG.warn("Builder Bot AI plan failed", e);
                return null;
            } finally {
                PLAN_MODE.remove(botId);
                BUSY.remove(botId);
            }
        });
    }

    private static void run(BuilderBotEntity bot, ServerPlayer player, String text, boolean automatic) {
        UUID botId = bot.getUUID();
        if (!BUSY.add(botId)) {
            if (!automatic) say(player.getServer(), botId, player.getUUID(), "Hang on, I'm still thinking about the last thing...");
            return;
        }
        MinecraftServer server = player.getServer();
        UUID playerId = player.getUUID();
        String system = AiTools.systemPrompt(bot, player) + com.builderbot.brain.Knowledge.forAi(text); // built on the server thread (reads the world)
        if (!automatic) bot.botBrain().setBoss(playerId);
        CompletableFuture.runAsync(() -> {
            try {
                conversation(server, botId, playerId, system, text, automatic, false);
            } catch (Exception e) {
                BuilderBotMod.LOG.warn("Builder Bot AI request failed", e);
                say(server, botId, playerId, "My AI brain couldn't answer (" + friendly(e) + ").");
            } finally {
                BUSY.remove(botId);
            }
        });
    }

    private static String conversation(MinecraftServer server, UUID botId, UUID playerId, String system, String text, boolean automatic, boolean quiet) throws Exception {
        if (openAiStyle()) {
            return conversationOpenAi(server, botId, playerId, system, text, quiet);
        }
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
            if (!quiet && finalText.length() > 0 && step < MAX_STEPS - 1) say(server, botId, playerId, finalText.toString().trim()); // thinking out loud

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
        if (quiet) return answer;
        if (!answer.isEmpty()) say(server, botId, playerId, answer);
        synchronized (hist) {
            hist.add(textMessage("user", text));
            hist.add(textMessage("assistant", answer.isEmpty() ? "(done)" : answer));
            while (hist.size() > 16) hist.removeFirst();
        }
        return answer;
    }

    // ------------------------------------------------------------------ OpenAI-style (Ollama / LM Studio / OpenAI)

    private static String conversationOpenAi(MinecraftServer server, UUID botId, UUID playerId, String system, String text, boolean quiet) throws Exception {
        Deque<JsonObject> hist = HISTORY.computeIfAbsent(botId, k -> new ArrayDeque<>());
        JsonArray messages = new JsonArray();
        messages.add(textMessage("system", system));
        synchronized (hist) {
            for (JsonObject m : hist) messages.add(m.deepCopy());
        }
        messages.add(textMessage("user", text));

        JsonArray tools = new JsonArray();
        for (JsonElement t : AiTools.toolDefinitions()) {
            JsonObject a = t.getAsJsonObject();
            JsonObject fn = new JsonObject();
            fn.addProperty("name", a.get("name").getAsString());
            fn.addProperty("description", a.get("description").getAsString());
            fn.add("parameters", a.get("input_schema"));
            JsonObject wrapped = new JsonObject();
            wrapped.addProperty("type", "function");
            wrapped.add("function", fn);
            tools.add(wrapped);
        }

        String answer = "";
        for (int step = 0; step < MAX_STEPS; step++) {
            JsonObject body = new JsonObject();
            body.addProperty("model", model());
            body.add("messages", messages);
            body.add("tools", tools);
            boolean local = provider().equals("local") || provider().equals("ollama");
            body.addProperty("max_tokens", local ? 1500 : 6000); // reasoning models need room to think
            if (local) body.addProperty("temperature", 0.2); // small local models make fewer things up when calm
            JsonObject resp = post(url(), body, false);
            JsonObject msg = resp.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message");
            messages.add(msg);
            String content = msg.has("content") && !msg.get("content").isJsonNull() ? msg.get("content").getAsString() : "";
            JsonArray calls = msg.has("tool_calls") && msg.get("tool_calls").isJsonArray() ? msg.getAsJsonArray("tool_calls") : new JsonArray();
            if (calls.isEmpty()) {
                answer = content;
                break;
            }
            if (!quiet && !content.isBlank()) say(server, botId, playerId, content.trim());
            for (JsonElement el : calls) {
                JsonObject call = el.getAsJsonObject();
                JsonObject fn = call.getAsJsonObject("function");
                String name = fn.get("name").getAsString();
                JsonObject input;
                try {
                    JsonElement args = fn.get("arguments");
                    input = args.isJsonObject() ? args.getAsJsonObject() : GSON.fromJson(args.getAsString(), JsonObject.class);
                    if (input == null) input = new JsonObject();
                } catch (Exception e) {
                    input = new JsonObject();
                }
                final JsonObject in = input;
                String result;
                try {
                    result = server.submit(() -> AiTools.run(server, botId, playerId, name, in)).get(30, TimeUnit.SECONDS);
                } catch (Exception e) {
                    result = "Error: " + friendly(e);
                }
                JsonObject tr = new JsonObject();
                tr.addProperty("role", "tool");
                tr.addProperty("tool_call_id", call.has("id") ? call.get("id").getAsString() : name);
                tr.addProperty("content", result.length() > 8000 ? result.substring(0, 8000) + "\n...(cut)" : result);
                messages.add(tr);
            }
        }
        answer = answer.trim();
        if (quiet) return answer;
        if (!answer.isEmpty()) say(server, botId, playerId, answer);
        synchronized (hist) {
            hist.add(textMessage("user", text));
            hist.add(textMessage("assistant", answer.isEmpty() ? "(done)" : answer));
            while (hist.size() > 16) hist.removeFirst();
        }
        return answer;
    }

    /** POST JSON and parse the reply. Anthropic uses x-api-key; OpenAI-style uses a Bearer token (optional for local). */
    private static JsonObject post(String url, JsonObject body, boolean anthropic) throws Exception {
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(anthropic ? 90 : 180)) // local models can be slow, especially the first time
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body)));
        String key = BotConfig.AI_KEY.get().trim();
        if (anthropic) {
            rb.header("x-api-key", key).header("anthropic-version", "2023-06-01");
        } else if (!key.isEmpty()) {
            rb.header("Authorization", "Bearer " + key);
        }
        HttpResponse<String> res = HTTP.send(rb.build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            String msg = res.body();
            try {
                JsonObject err = GSON.fromJson(res.body(), JsonObject.class);
                JsonElement e = err.get("error");
                msg = e.isJsonObject() ? e.getAsJsonObject().get("message").getAsString() : e.getAsString();
            } catch (Exception ignored) {
            }
            if (res.statusCode() == 401) msg = "the API key was rejected. Check aiApiKey in the config";
            if (res.statusCode() == 404 && !anthropic) msg = url().contains("localhost") || url().contains("11434")
                    ? "model '" + model() + "' not found. Run: ollama pull " + model()
                    : "model '" + model() + "' not found. Check aiModel in the config";
            if (res.statusCode() == 402) msg = "out of credits on the AI service";
            throw new RuntimeException("HTTP " + res.statusCode() + ": " + msg);
        }
        return GSON.fromJson(res.body(), JsonObject.class);
    }

    // ------------------------------------------------------------------ Anthropic

    private static JsonObject call(String system, JsonArray messages) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("model", model());
        body.addProperty("max_tokens", 1500);
        body.addProperty("system", system);
        body.add("tools", AiTools.toolDefinitions());
        body.add("messages", messages);
        return post(URL, body, true);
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
        if (c instanceof java.net.ConnectException || m.contains("Connection refused")) {
            return openAiStyle() ? "can't reach the AI at " + url() + (url().contains("localhost") ? ". Is Ollama running?" : ". Check the internet") : "can't reach Anthropic. Check the internet";
        }
        if (m.contains("UnknownHost")) return "no internet connection";
        if (c instanceof java.net.http.HttpTimeoutException) return "the AI took too long to answer";
        return m.length() > 160 ? m.substring(0, 160) + "..." : m;
    }

    private AiBrain() {}
}
