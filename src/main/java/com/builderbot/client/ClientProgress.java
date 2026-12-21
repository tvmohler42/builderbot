package com.builderbot.client;

import com.builderbot.BotRemoteItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What each of your bots is working on, shown on the remote (and in a small corner box while you hold it). */
public final class ClientProgress {
    public record Entry(String name, String text, float progress, long time) {}

    private static final Map<UUID, Entry> JOBS = new LinkedHashMap<>();
    private static boolean corner = true;

    public static void update(UUID bot, String name, String text, float progress, boolean done, boolean showCorner) {
        corner = showCorner;
        if (done) JOBS.remove(bot);
        else JOBS.put(bot, new Entry(name, text, progress, System.currentTimeMillis()));
    }

    public static List<Entry> current() {
        long now = System.currentTimeMillis();
        JOBS.values().removeIf(e -> now - e.time() > 6000); // stopped hearing about it
        return new ArrayList<>(JOBS.values());
    }

    /** Small box in the top-right, only while the remote is in your hand. */
    public static void renderCorner(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (!corner || mc.player == null || mc.screen != null) return;
        if (!(mc.player.getMainHandItem().getItem() instanceof BotRemoteItem) && !(mc.player.getOffhandItem().getItem() instanceof BotRemoteItem)) return;
        List<Entry> jobs = current();
        if (jobs.isEmpty()) return;
        int w = 150, x = mc.getWindow().getGuiScaledWidth() - w - 6;
        draw(g, mc.font, jobs, x, 6, w, 0x99000000);
    }

    /** Draws the list: name, job, and a bar. Returns the height used. */
    public static int draw(GuiGraphics g, Font font, List<Entry> jobs, int x, int y, int w, int bg) {
        int h = jobs.size() * 24 + 4;
        g.fill(x - 3, y - 3, x + w + 3, y + h, bg);
        for (Entry e : jobs) {
            String line = e.name() + ": " + e.text();
            g.drawString(font, font.plainSubstrByWidth(line, w), x, y, 0xFFE8EEF5);
            int by = y + 11;
            g.fill(x, by, x + w, by + 6, 0xFF333A44);
            g.fill(x, by, x + Math.round(w * Math.max(0F, Math.min(1F, e.progress()))), by + 6, 0xFF4FA3FF);
            g.drawString(font, Math.round(e.progress() * 100) + "%", x + w - 22, by - 1, 0xFFFFFFFF, true);
            y += 24;
        }
        return h;
    }

    private ClientProgress() {}
}
