package com.builderbot.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.vosk.Model;
import org.vosk.Recognizer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.TargetDataLine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A "phone call" with the bot: listens to the microphone, turns speech into text with Vosk
 * (runs offline on your PC), turns the text into a bot command, and sends it. Replies are read
 * out by Minecraft's narrator voice while the call is on.
 */
public final class VoiceCall {
    private static final Pattern TEXT = Pattern.compile("\"text\"\\s*:\\s*\"([^\"]*)\"");
    private static volatile boolean active;
    private static volatile UUID target;
    private static volatile String lastHeard = "";
    private static volatile long lastHeardAt;
    private static long lastAddressed;
    private static Model model;

    public static boolean isActive() { return active; }
    public static String lastHeard() { return System.currentTimeMillis() - lastHeardAt < 4000 ? lastHeard : ""; }

    public static Path modelDir() {
        return FMLPaths.CONFIGDIR.get().resolve("builderbot").resolve("vosk-model");
    }

    /** The bigger, more accurate model (about 130 MB). Used when it's there; downloaded in the background otherwise. */
    public static Path bigModelDir() {
        return FMLPaths.CONFIGDIR.get().resolve("builderbot").resolve("vosk-model-big");
    }

    private static final String BIG_MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-en-us-0.22-lgraph.zip";
    private static volatile boolean bigDownloading;
    private static Path loadedFrom;

    private static void downloadBigInBackground() {
        if (bigDownloading || hasModel(bigModelDir())) return;
        bigDownloading = true;
        Thread t = new Thread(() -> {
            try {
                Path tmpDir = bigModelDir().resolveSibling("vosk-model-big-part");
                deleteTree(tmpDir);
                downloadModel(tmpDir, BIG_MODEL_URL);
                if (hasModel(tmpDir)) Files.move(tmpDir, bigModelDir());
                post("Downloaded the better voice model. Your next call will understand you a lot better.");
            } catch (Exception e) {
                // fine: the small model keeps working
            } finally {
                bigDownloading = false;
            }
        }, "BuilderBot-VoiceDownload");
        t.setDaemon(true);
        t.start();
    }

    private static void deleteTree(Path p) throws java.io.IOException {
        if (!Files.exists(p)) return;
        try (java.util.stream.Stream<Path> s = Files.walk(p)) {
            for (Path q : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(q);
        }
    }

    /**
     * The words the recognizer listens for: command words, everyday words, numbers, every item's name in
     * this modpack, your bot's name and the players online. Limiting it like this makes it far more accurate.
     */
    private static String grammar() {
        java.util.Set<String> words = new java.util.TreeSet<>();
        for (String w : VOCAB.split("\\s+")) if (!w.isBlank()) words.add(w);
        try {
            for (net.minecraft.world.item.Item it : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
                String n = new net.minecraft.world.item.ItemStack(it).getHoverName().getString().toLowerCase();
                for (String w : n.split("[^a-z]+")) if (w.length() >= 2 && w.length() <= 20) words.add(w);
            }
            ClientBots.Linked lk = ClientBots.linked();
            if (lk != null && lk.name() != null) for (String w : lk.name().toLowerCase().split("[^a-z]+")) if (!w.isEmpty()) words.add(w);
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                for (var info : mc.getConnection().getOnlinePlayers()) {
                    for (String w : info.getProfile().getName().toLowerCase().split("[^a-z]+")) if (w.length() >= 2) words.add(w);
                }
            }
        } catch (Exception ignored) {
        }
        StringBuilder sb = new StringBuilder("[");
        for (String w : words) sb.append('"').append(w).append("\",");
        sb.append("\"[unk]\"]");
        return sb.toString();
    }

    private static final String VOCAB = String.join(" ",
            "hey hi hello okay ok yes no yeah nope please thanks thank you can could would will should go and the a an to of for",
            "me my mine us our your you it its this that these those them there here over back up down in on at with from into out",
            "some all any more less much many lot lots stack stacks half full chest chests barrel box boxes shulker storage",
            "get give bring fetch grab take put place drop find look check see show tell what where why how who when which",
            "come follow stay stop wait cancel hang call name named called yourself listen trust untrust obey work",
            "mine dig gather collect chop cut farm farms harvest plant crop crops breed tend feed food eat hungry",
            "craft make build copy rebuild fix repair restore improve upgrade optimize better faster smoother undo revert",
            "learn remember study forget machine machines contraption factory schematic schematics blueprint",
            "maintain maintenance running broken working sort organize tidy clean move fill same area areas zone",
            "home sethome house base status doing busy job protect unprotect guard security intruder",
            "suit armor armour gear weapon sword pick pickaxe axe shovel hoe bow shield helmet chestplate leggings boots",
            "nether end overworld trip expedition cave diamonds diamond iron gold copper coal redstone lapis emerald",
            "netherite debris ancient pearl pearls ender quartz glowstone wood log logs plank planks stone cobble cobblestone",
            "sand gravel dirt glass wool zinc brass andesite cow cows sheep pig pigs chicken chickens rabbit goat animal animals",
            "wheat carrot carrots potato potatoes beetroot ranch pen field patch garden friend player autopilot autocare",
            "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen",
            "seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred couple few dozen",
            "first second third next last again also too just now later then is are was be do does did have has am i im",
            "need want like help think know going gonna wanna let lets about around near nearby far every each other",
            "left right north south east west top bottom inside outside new old big small enough not dont");

    private static final String MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip";

    private static boolean hasModel(Path dir) {
        return Files.isDirectory(dir.resolve("am")) || Files.isDirectory(dir.resolve("conf"));
    }

    /** Download the small English Vosk model and unpack it into the model folder. */
    private static void downloadModel(Path dir) throws Exception {
        downloadModel(dir, MODEL_URL);
    }

    private static void downloadModel(Path dir, String url) throws Exception {
        Path tmp = Files.createTempFile("builderbot-vosk", ".zip");
        try {
            java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
                    .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                    .connectTimeout(java.time.Duration.ofSeconds(20)).build();
            java.net.http.HttpResponse<Path> res = http.send(
                    java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).timeout(java.time.Duration.ofMinutes(30)).GET().build(),
                    java.net.http.HttpResponse.BodyHandlers.ofFile(tmp));
            if (res.statusCode() != 200) throw new java.io.IOException("server said " + res.statusCode());
            Files.createDirectories(dir);
            Path root = dir.toAbsolutePath().normalize();
            try (java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(Files.newInputStream(tmp))) {
                java.util.zip.ZipEntry e;
                while ((e = zin.getNextEntry()) != null) {
                    String name = e.getName().replace('\\', '/');
                    int slash = name.indexOf('/');
                    if (slash < 0) continue;          // files are inside one top folder: strip it
                    String rel = name.substring(slash + 1);
                    if (rel.isEmpty()) continue;
                    Path out = root.resolve(rel).normalize();
                    if (!out.startsWith(root)) continue; // never write outside the model folder
                    if (e.isDirectory()) { Files.createDirectories(out); continue; }
                    Files.createDirectories(out.getParent());
                    Files.copy(zin, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public static void start(@Nullable UUID linkedBot) {
        if (active) return;
        active = true;
        target = linkedBot;
        Thread t = new Thread(VoiceCall::run, "BuilderBot-Voice");
        t.setDaemon(true);
        t.start();
    }

    public static void stop() {
        active = false;
    }

    private static void run() {
        Path dir = modelDir();
        try {
            if (!hasModel(dir)) {
                post("First call: downloading the offline voice model (about 40 MB, one time only)...");
                try {
                    downloadModel(dir);
                } catch (Exception e) {
                    post("Couldn't download the voice model (" + e.getMessage() + "). You can get 'vosk-model-small-en-us-0.15' "
                            + "from alphacephei.com/vosk/models, unzip it and rename the folder to " + dir);
                    active = false;
                    return;
                }
                if (!hasModel(dir)) {
                    post("The voice model download didn't look right. Delete " + dir + " and press B to try again.");
                    active = false;
                    return;
                }
                post("Voice model ready.");
            }
            Path use = hasModel(bigModelDir()) ? bigModelDir() : dir;
            if (model == null || !use.equals(loadedFrom)) {
                post("Connecting the call (loading the voice model, a few seconds)...");
                if (model != null) model.close();
                model = new Model(use.toString());
                loadedFrom = use;
            }
            if (!use.equals(bigModelDir())) downloadBigInBackground();
            AudioFormat fmt = new AudioFormat(16000f, 16, 1, true, false);
            TargetDataLine line = AudioSystem.getTargetDataLine(fmt);
            line.open(fmt);
            line.start();
            Recognizer made;
            try {
                made = new Recognizer(model, 16000f, grammar()); // listen for words that make sense here
            } catch (Throwable g) {
                made = new Recognizer(model, 16000f);              // model can't do word lists: listen to everything
            }
            try (Recognizer rec = made) {
                post("\u260E Call connected. Talk to your bot! (say \"hang up\" or press B to end)");
                speak("Hey! I'm listening.");
                byte[] buf = new byte[4096];
                while (active) {
                    int n = line.read(buf, 0, buf.length);
                    if (n > 0 && rec.acceptWaveForm(buf, n)) heard(rec.getResult());
                }
            } finally {
                line.stop();
                line.close();
            }
            post("Call ended.");
        } catch (Throwable t) {
            post("Voice call failed: " + t.getMessage() + " (is a microphone plugged in and allowed?)");
        } finally {
            active = false;
        }
    }

    private static void heard(String json) {
        Matcher m = TEXT.matcher(json);
        if (!m.find()) return;
        String text = m.group(1).replace("[unk]", " ").replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) return;
        lastHeard = text;
        lastHeardAt = System.currentTimeMillis();
        Minecraft.getInstance().execute(() -> {
            ClientBots.Linked lk = ClientBots.linked();
            String named = lk != null && lk.named() ? lk.name() : null;
            UUID to = target != null ? target : (lk == null ? null : lk.id());
            VoiceParser.Result r = named == null ? VoiceParser.parse(text) : VoiceParser.parse(text, named);
            long now = System.currentTimeMillis();
            if (r.hangUp()) {
                speak("Bye!");
                stop();
                return;
            }
            // with a name, it only listens when you say it (and for 15 seconds after)
            if (named != null) {
                if (r.addressed()) lastAddressed = now;
                else if (now - lastAddressed > 15000) return;
            }
            showHeard(text, r.command());
            if (r.command() != null) {
                RemoteScreen.log("You: \"" + text + "\" -> " + r.command());
                ClientAccess.send("hear " + r.command() + " || " + text, to);
            } else if (named != null) {
                if (r.addressed() && text.trim().split("\\s+").length <= 2) { // just its name
                    speak("Yes?");
                    return;
                }
                RemoteScreen.log("You: \"" + text + "\"");
                ClientAccess.send("hear  || " + text, to); // the AI brain answers anything else
            } else if (r.error() != null) { // the simple rules didn't get it: let the AI brain work it out
                RemoteScreen.log("You: \"" + text + "\"");
                ClientAccess.send("hear  || " + text, to);
            }
            // with no name set, other talk is ignored (so normal chatter isn't sent anywhere)
        });
    }

    /** Grey line in chat: what the phone heard, and the command it became. */
    private static void showHeard(String text, @Nullable String command) {
        if (Minecraft.getInstance().player == null) return;
        String line = "\uD83C\uDFA4 \"" + text + "\"" + (command != null ? "  \u2192 " + command : "");
        Minecraft.getInstance().player.displayClientMessage(net.minecraft.network.chat.Component.literal(line)
                .withStyle(net.minecraft.ChatFormatting.GRAY, net.minecraft.ChatFormatting.ITALIC), false);
    }

    private static void post(String msg) {
        Minecraft.getInstance().execute(() -> {
            RemoteScreen.log(msg);
            if (Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(net.minecraft.network.chat.Component.literal("[Phone] " + msg), false);
            }
        });
    }

    /** Read a line out loud with Minecraft's narrator voice. */
    // Windows: the built-in speech engine (clearer than the narrator), kept running so replies start instantly
    private static Process tts;
    private static java.io.BufferedWriter ttsIn;
    private static boolean useSapi = System.getProperty("os.name", "").toLowerCase().contains("win");

    public static void speak(String text) {
        String line = text.replace('\n', ' ').replace('\r', ' ').trim();
        if (line.isEmpty()) return;
        if (useSapi) {
            try {
                synchronized (VoiceCall.class) {
                    ensureTts();
                    ttsIn.write(line);
                    ttsIn.newLine();
                    ttsIn.flush();
                }
                return;
            } catch (Exception e) {
                useSapi = false; // fall back to the narrator
            }
        }
        Minecraft.getInstance().execute(() ->
                Minecraft.getInstance().getNarrator().sayNow(net.minecraft.network.chat.Component.literal(line)));
    }

    private static void ensureTts() throws java.io.IOException {
        if (tts != null && tts.isAlive()) return;
        String script = "Add-Type -AssemblyName System.Speech; $s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                + "$v = $s.GetInstalledVoices() | ForEach-Object { $_.VoiceInfo.Name } | Where-Object { $_ -match 'David|Mark|Guy|George' } | Select-Object -First 1; "
                + "if ($v) { $s.SelectVoice($v) }; $s.Rate = 1; $s.Volume = 100; "
                + "while (($l = [Console]::In.ReadLine()) -ne $null) { $s.Speak($l) }";
        tts = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script).redirectErrorStream(true).start();
        ttsIn = new java.io.BufferedWriter(new java.io.OutputStreamWriter(tts.getOutputStream(), java.nio.charset.StandardCharsets.UTF_8));
        Process p = tts;
        Thread drain = new Thread(() -> {
            try (java.io.InputStream in = p.getInputStream()) { in.transferTo(java.io.OutputStream.nullOutputStream()); } catch (Exception ignored) { }
        }, "BuilderBot-TTS");
        drain.setDaemon(true);
        drain.start();
    }

    private VoiceCall() {}
}
