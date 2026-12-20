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
            if (!Files.isDirectory(dir.resolve("am")) && !Files.isDirectory(dir.resolve("conf"))) {
                post("Voice needs a one-time download: get 'vosk-model-small-en-us' from alphacephei.com/vosk/models, "
                        + "unzip it and rename the folder to " + dir);
                active = false;
                return;
            }
            if (model == null) {
                post("Connecting the call (loading the voice model, a few seconds)...");
                model = new Model(dir.toString());
            }
            AudioFormat fmt = new AudioFormat(16000f, 16, 1, true, false);
            TargetDataLine line = AudioSystem.getTargetDataLine(fmt);
            line.open(fmt);
            line.start();
            try (Recognizer rec = new Recognizer(model, 16000f)) {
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
        String text = m.group(1).trim();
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
            if (r.command() != null) {
                RemoteScreen.log("You: \"" + text + "\" -> " + r.command());
                ClientAccess.send(r.command(), to);
            } else if (named != null) {
                if (r.addressed() && text.trim().split("\\s+").length <= 2) { // just its name
                    speak("Yes?");
                    return;
                }
                RemoteScreen.log("You: \"" + text + "\"");
                ClientAccess.send("ask " + text, to); // the AI brain answers anything else
            } else if (r.error() != null) {
                RemoteScreen.log("You: \"" + text + "\" (" + r.error() + ")");
                speak(r.error());
            }
            // with no name set, other talk is ignored (so normal chatter isn't sent anywhere)
        });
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
    public static void speak(String text) {
        Minecraft.getInstance().execute(() ->
                Minecraft.getInstance().getNarrator().sayNow(net.minecraft.network.chat.Component.literal(text)));
    }

    private VoiceCall() {}
}
