package com.builderbot.brain;

import com.builderbot.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Area jobs in plain words: "clear out a 40 by 40 area and fill it with stone", "flatten 30x30",
 * "dig a 10 by 10 hole 5 deep", "fill a 5x5x3 with dirt", "put a cobblestone wall around a 20 by 20".
 * Turns them into block placements (air = remove) that the normal build job carries out, piece by piece.
 */
public final class AreaJobs {
    public record Job(String name, List<BuildTask.Placement> placements, String summary) {}

    private static final Pattern DIMS = Pattern.compile("(\\d{1,3})\\s*(?:by|x|\\*)\\s*(\\d{1,3})(?:\\s*(?:by|x|\\*)\\s*(\\d{1,3}))?");
    private static final Pattern HEIGHT = Pattern.compile("(\\d{1,3})\\s*(?:blocks?\\s*)?(high|tall|up|deep|down)");
    private static final Pattern WITH = Pattern.compile("\\b(with|of|using|out of)\\s+([a-z ]+?)(?:\\s+(?:and|then|please|around|blocks?)\\b|$)");
    private static final int MAX = 200_000;

    /** Is this sentence an area job? (has a size and a job word) */
    public static boolean looksLikeJob(String text) {
        String t = text.toLowerCase();
        return DIMS.matcher(t).find() && t.matches(".*\\b(clear|clean|empty|flatten|level|flat|dig|hole|pit|quarry|excavate|fill|floor|pave|cover|wall|walls|fence|platform)\\b.*");
    }

    /** Works out the job, or returns a reason it couldn't. */
    public static Object plan(String text, ServerPlayer p, BotBrain b) {
        String t = " " + text.toLowerCase().replaceAll("[^a-z0-9* ]", " ").replaceAll("\\s+", " ").trim() + " ";
        Matcher d = DIMS.matcher(t);
        if (!d.find()) return "Tell me the size, like \"40 by 40\".";
        int w = Integer.parseInt(d.group(1)), l = Integer.parseInt(d.group(2));
        Integer h = d.group(3) != null ? Integer.valueOf(d.group(3)) : null;
        Matcher hm = HEIGHT.matcher(t);
        if (hm.find()) h = Integer.parseInt(hm.group(1));
        if (w < 1 || l < 1 || w > 128 || l > 128) return "Areas can be up to 128 by 128.";
        if (h != null && (h < 1 || h > 64)) return "Heights and depths can be 1 to 64.";

        boolean clear = t.matches(".*\\b(clear|clean|empty|cut down|remove everything)\\b.*");
        boolean flatten = t.matches(".*\\b(flatten|level|flat)\\b.*");
        boolean dig = t.matches(".*\\b(dig|hole|pit|quarry|excavate|mine out)\\b.*");
        boolean wall = t.matches(".*\\b(wall|walls|fence)\\b.*");
        boolean fill = t.matches(".*\\b(fill|floor|pave|cover|platform|replace the (ground|floor))\\b.*");
        if (!(clear || flatten || dig || wall || fill)) return "I can clear, flatten, dig, fill, put a floor down or build a wall. Which one?";

        BlockState material = null;
        Matcher wm = WITH.matcher(t);
        String unknown = null;
        while (wm.find()) {
            String words = wm.group(2).replaceAll("\\b(a|an|the|some|it|them|area|land|blocks?|in front|front)\\b", " ").replaceAll("\\s+", " ").trim();
            if (words.isEmpty()) continue;
            BlockState s = blockFor(words);
            if (s != null) { material = s; break; }
            if (wm.group(1).equals("with") || wm.group(1).equals("using")) unknown = words;
        }
        if (material == null && unknown != null) return "I don't know a block called \"" + unknown + "\".";
        if (material == null && wall) material = Blocks.COBBLESTONE.defaultBlockState();

        ServerLevel lv = p.serverLevel();
        boolean ahead = t.contains(" in front ") || t.contains(" ahead ");
        BlockPos at = p.blockPosition();
        int x0, z0;
        if (ahead) {
            var f = p.getDirection();
            BlockPos start = at.relative(f, 1);
            // width across the way you face, length going forward
            if (f.getAxis() == net.minecraft.core.Direction.Axis.Z) {
                x0 = start.getX() - w / 2;
                z0 = f.getStepZ() > 0 ? start.getZ() : start.getZ() - l + 1;
            } else {
                int tmp = w; w = l; l = tmp; // keep "w by l" as width x length relative to you
                z0 = start.getZ() - l / 2;
                x0 = f.getStepX() > 0 ? start.getX() : start.getX() - w + 1;
            }
        } else {
            x0 = at.getX() - w / 2;
            z0 = at.getZ() - l / 2;
        }
        int x1 = x0 + w - 1, z1 = z0 + l - 1, y0 = at.getY();

        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        List<String> parts = new ArrayList<>();
        int skipped = 0;
        BlockState air = Blocks.AIR.defaultBlockState();

        if (clear || flatten) {
            boolean roofed = !lv.canSeeSky(at.above());               // in a cave / underground: don't dig up to the sky
            int cap = clear && h != null && !dig ? h : roofed ? 4 : 64, removed = 0;
            for (int y = y0 + cap - 1; y >= y0; y--)                      // top-down, snaking, so it walks in rows
                for (int x = x0; x <= x1; x++)
                    for (int zi = 0; zi < l; zi++) {
                        int z = (x - x0) % 2 == 0 ? z0 + zi : z1 - zi;
                        if (y >= lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z)) continue;
                        BlockPos q = new BlockPos(x, y, z);
                        BlockState s = lv.getBlockState(q);
                        if (s.isAir() || !lv.getFluidState(q).isEmpty() && s.canBeReplaced()) continue;
                        if (s.getDestroySpeed(lv, q) < 0 || s.hasBlockEntity() || !Protection.botMayEdit(lv, q, b.bot)) { skipped++; continue; }
                        out.put(q, air);
                        removed++;
                    }
            parts.add("clear " + removed + " blocks" + (clear && h != null && !dig ? " up to " + h + " high" : roofed ? " up to 4 high (you're under a roof)" : " down to where you stand"));
        }
        if (flatten) {
            BlockState ground = material != null && !fill ? material : Blocks.DIRT.defaultBlockState();
            int filled = 0;
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
                for (int y = y0 - 1; y >= y0 - 6; y--) {
                    BlockPos q = new BlockPos(x, y, z);
                    BlockState s = lv.getBlockState(q);
                    if (!s.canBeReplaced()) break;
                    out.put(q, ground);
                    filled++;
                }
            if (filled > 0) parts.add("fill " + filled + " holes with " + ground.getBlock().getName().getString().toLowerCase());
        }
        if (dig) {
            int depth = h != null ? h : 5, dug = 0;
            for (int y = y0 - 1; y >= y0 - depth; y--)
                for (int x = x0; x <= x1; x++)
                    for (int zi = 0; zi < l; zi++) {
                        int z = (x - x0) % 2 == 0 ? z0 + zi : z1 - zi;
                        BlockPos q = new BlockPos(x, y, z);
                        BlockState s = lv.getBlockState(q);
                        if (s.isAir()) continue;
                        if (s.getDestroySpeed(lv, q) < 0 || s.hasBlockEntity() || !Protection.botMayEdit(lv, q, b.bot)) { skipped++; continue; }
                        out.put(q, air);
                        dug++;
                    }
            parts.add("dig out " + dug + " blocks, " + depth + " deep");
        }
        if (fill && !wall) {
            BlockState m = material != null ? material : Blocks.STONE.defaultBlockState();
            String mn = m.getBlock().getName().getString().toLowerCase();
            boolean volume = h != null && !clear && !flatten && !dig;
            if (volume) {
                for (int y = y0; y < y0 + h; y++) for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) out.put(new BlockPos(x, y, z), m);
                parts.add("fill it " + h + " high with " + mn);
            } else {
                int fy = dig ? y0 - (h != null ? h : 5) - 1 : y0 - 1;   // floor of the hole, or the ground you stand on
                for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) out.put(new BlockPos(x, fy, z), m);
                parts.add("make the floor " + mn);
            }
        }
        if (wall) {
            int wh = h != null && !dig ? h : 3;
            for (int y = y0; y < y0 + wh; y++) {
                for (int x = x0; x <= x1; x++) { out.put(new BlockPos(x, y, z0), material); out.put(new BlockPos(x, y, z1), material); }
                for (int z = z0; z <= z1; z++) { out.put(new BlockPos(x0, y, z), material); out.put(new BlockPos(x1, y, z), material); }
            }
            parts.add("build a " + wh + "-high " + material.getBlock().getName().getString().toLowerCase() + " wall around it");
        }
        if (out.isEmpty()) return "There's nothing to do there: it's already like that.";
        if (out.size() > MAX) return "That's " + out.size() + " blocks, too many for one job (max " + MAX + "). Try a smaller area.";

        List<BuildTask.Placement> pl = new ArrayList<>(out.size());
        out.forEach((q, s) -> pl.add(new BuildTask.Placement(q, s, null)));
        String where = ahead ? "in front of you" : "around you";
        String summary = "A " + w + " by " + l + " area " + where + ": I'll " + String.join(", then ", parts) + "."
                + (skipped > 0 ? " (I'll leave " + skipped + " chests, machines and protected blocks alone.)" : "");
        return new Job(w + "x" + l + " area job", pl, summary);
    }

    /** "stone", "cobble", "oak planks", "glass" -> a block. */
    @Nullable
    public static BlockState blockFor(String words) {
        String w = words.trim();
        if (w.equals("cobble")) w = "cobblestone";
        if (w.equals("planks") || w.equals("wood")) w = "oak planks";
        String id = ItemNames.resolveItem(w);
        if (id == null) return null;
        Item it = BuiltInRegistries.ITEM.get(new ResourceLocation(id));
        return it instanceof BlockItem bi ? bi.getBlock().defaultBlockState() : null;
    }

    private AreaJobs() {}
}
