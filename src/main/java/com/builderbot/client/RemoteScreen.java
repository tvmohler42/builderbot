package com.builderbot.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.UUID;

/** The Bot Remote "phone": quick buttons, an item box, a type-anything box, a Call button, and the bot's messages. */
public class RemoteScreen extends Screen {
    private static final int W = 220, H = 292, LOG_H = 70;
    private static final LinkedList<String> LOG = new LinkedList<>();

    private final UUID target;
    private int left, top;
    private EditBox itemBox, countBox, sayBox;
    private Button callButton, modeButton;

    public RemoteScreen(@Nullable UUID target) {
        super(Component.literal("Builder Bot"));
        this.target = target;
    }

    /** Bot messages are shown on the phone's screen (fed from chat). */
    public static void log(String line) {
        for (String part : line.split("\n")) {
            LOG.add(part);
            while (LOG.size() > 40) LOG.removeFirst();
        }
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        int y = top + 16 + LOG_H + 6;
        int bw = (W - 8) / 3;

        row(y, bw, "Status", "status", "Come here", "come", "Stop", "stop");
        y += 22;
        row(y, bw, "Sort chests", "sort", "Collect farms", "collect", "Check machines", "check");
        y += 22;
        row(y, bw, "Maintain", "maintain", "Tend farms", "tend", "Help", "help");
        y += 26;

        itemBox = new EditBox(font, left, y, W - 44, 18, Component.literal("Item"));
        itemBox.setHint(Component.literal("item, e.g. diamond"));
        itemBox.setMaxLength(64);
        addRenderableWidget(itemBox);
        countBox = new EditBox(font, left + W - 40, y, 40, 18, Component.literal("Count"));
        countBox.setValue("1");
        countBox.setMaxLength(4);
        addRenderableWidget(countBox);
        y += 22;
        addRenderableWidget(Button.builder(Component.literal("Get"), b -> itemCommand("get")).bounds(left, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Mine"), b -> itemCommand("mine")).bounds(left + bw + 4, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Craft"), b -> itemCommand("craft")).bounds(left + 2 * (bw + 4), y, bw, 20).build());
        y += 26;

        sayBox = new EditBox(font, left, y, W - 54, 18, Component.literal("Say"));
        sayBox.setHint(Component.literal("say anything: learn alloy"));
        sayBox.setMaxLength(120);
        addRenderableWidget(sayBox);
        addRenderableWidget(Button.builder(Component.literal("Send"), b -> sendSay()).bounds(left + W - 50, y - 1, 50, 20).build());
        y += 24;

        callButton = addRenderableWidget(Button.builder(callLabel(), b -> toggleCall()).bounds(left, y, W, 20).build());
        y += 24;
        // group remotes: all linked bots at once, or one at a time
        modeButton = addRenderableWidget(Button.builder(modeLabel(), b -> send("remote toggle")).bounds(left, y, W - 64, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Next bot"), b -> send("remote next")).bounds(left + W - 60, y, 60, 20).build());
    }

    private void row(int y, int bw, String l1, String c1, String l2, String c2, String l3, String c3) {
        addRenderableWidget(Button.builder(Component.literal(l1), b -> send(c1)).bounds(left, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal(l2), b -> send(c2)).bounds(left + bw + 4, y, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal(l3), b -> send(c3)).bounds(left + 2 * (bw + 4), y, bw, 20).build());
    }

    private void send(String cmd) {
        log("> " + cmd);
        ClientAccess.send(cmd, target);
    }

    private void itemCommand(String verb) {
        String id = VoiceParser.resolveItem(itemBox.getValue());
        if (id == null) { log("I don't know an item called \"" + itemBox.getValue() + "\""); return; }
        int n;
        try { n = Math.max(1, Integer.parseInt(countBox.getValue().trim())); } catch (NumberFormatException e) { n = 1; }
        send(verb + " " + id + " " + n);
    }

    private void sendSay() {
        String text = sayBox.getValue().trim();
        if (text.isEmpty()) return;
        VoiceParser.Result r = VoiceParser.parse(text);
        if (r.hangUp()) VoiceCall.stop();
        else if (looksLikeCommand(text)) send(text); // a raw /bot command
        else send("hear " + (r.command() == null ? "" : r.command()) + " || " + text); // the AI brain (or the quick rules) take it
        sayBox.setValue("");
    }

    private static boolean looksLikeCommand(String text) {
        String first = text.trim().split(" ")[0].toLowerCase();
        return java.util.Set.of("farm", "autocollect", "autocare", "autofarm", "autopilot", "learn", "forget", "maintain", "machines",
                "collect", "sort", "build", "get", "mine", "craft", "come", "stop", "status", "sethome", "home", "check", "name",
                "copy", "rebuild", "improve", "undo", "ranch", "cropfarm", "tend", "fields", "food", "autofood", "suit", "armory",
                "gear", "chest", "area", "give", "feed", "equip", "trust", "untrust", "trusted", "move", "fill", "help", "guide",
                "protect", "unprotect", "protections", "guard", "schematics", "remote").contains(first);
    }

    private void toggleCall() {
        if (VoiceCall.isActive()) VoiceCall.stop();
        else VoiceCall.start(target);
        callButton.setMessage(callLabel());
        if (modeButton != null) modeButton.setMessage(modeLabel());
    }

    private static Component modeLabel() {
        net.minecraft.world.entity.player.Player p = net.minecraft.client.Minecraft.getInstance().player;
        net.minecraft.world.item.ItemStack r = p == null ? net.minecraft.world.item.ItemStack.EMPTY : com.builderbot.BotRemoteItem.findRemote(p, null);
        if (r.isEmpty()) return Component.literal("Bots: -");
        int n = com.builderbot.BotRemoteItem.bots(r).size();
        return Component.literal(n < 2 ? "Bot: " + com.builderbot.BotRemoteItem.modeText(r) + " (link more)" : "Control: " + com.builderbot.BotRemoteItem.modeText(r));
    }

    private static Component callLabel() {
        return Component.literal(VoiceCall.isActive() ? "End call" : "\u260E Call your bot (voice)");
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 257 || key == 335) { // Enter
            if (sayBox.isFocused()) { sendSay(); return true; }
            if (itemBox.isFocused() || countBox.isFocused()) { itemCommand("get"); return true; }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void tick() {
        itemBox.tick();
        countBox.tick();
        sayBox.tick();
        callButton.setMessage(callLabel());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        g.fill(left - 8, top - 8, left + W + 8, top + H + 8, 0xFF15181D);   // phone body
        g.fill(left - 6, top - 6, left + W + 6, top + H + 6, 0xFF2A2F37);
        g.drawCenteredString(font, VoiceCall.isActive() ? "\u260E Builder Bot (on call)" : "Builder Bot", width / 2, top, 0xFFF2A33A);

        // progress panel beside the phone
        List<ClientProgress.Entry> jobs = ClientProgress.current();
        int pw = 150, px = left + W + 16;
        if (px + pw + 4 > width) px = left - pw - 16;
        if (px >= 4) {
            g.drawString(font, "Progress", px, top, 0xFFF2A33A);
            if (jobs.isEmpty()) {
                g.fill(px - 3, top + 11, px + pw + 3, top + 28, 0xFF15181D);
                g.drawString(font, "No jobs running", px, top + 15, 0xFF6A7380);
            } else ClientProgress.draw(g, font, jobs, px, top + 14, pw, 0xFF15181D);
        }

        int sy = top + 14;
        g.fill(left, sy, left + W, sy + LOG_H, 0xFF0B0E12);                  // message screen
        List<FormattedCharSequence> lines = new ArrayList<>();
        for (String s : LOG) lines.addAll(font.split(Component.literal(s), W - 8));
        int maxLines = (LOG_H - 4) / 9;
        int from = Math.max(0, lines.size() - maxLines);
        int ly = sy + 3;
        for (int i = from; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), left + 4, ly, 0xFFCFE8FF);
            ly += 9;
        }
        if (lines.isEmpty()) g.drawString(font, "Messages from your bot show up here.", left + 4, ly, 0xFF6A7380);
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
