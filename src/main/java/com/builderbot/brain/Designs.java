package com.builderbot.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Simple designs the bot knows by heart (no schematic needed): a small house, a storage room, a super
 * smelter and a tree farm. Built in front of you, facing the way you look.
 */
public final class Designs {
    public static final Map<String, String> NAMES = Map.of(
            "house", "a small 7x7 house with a door, windows, a roof and lights",
            "storage room", "a wall of 24 chests with a floor and lights",
            "super smelter", "6 furnaces fed by hoppers from chests above, output into chests below",
            "tree farm", "a 5x5 grid of saplings with room to grow and torches");

    /** Which design a request means ("build me a house", "super smelter", "smelter"...), or null. */
    @Nullable
    public static String match(String request) {
        String q = request.toLowerCase();
        if (q.contains("house") || q.contains("hut") || q.contains("shelter")) return "house";
        if (q.contains("storage") || q.contains("chest room") || q.contains("chest wall")) return "storage room";
        if (q.contains("smelter") || q.contains("furnace")) return "super smelter";
        if (q.contains("tree farm") || q.contains("tree") && q.contains("farm") || q.contains("sapling")) return "tree farm";
        return null;
    }

    /** The blocks of a design, built from {@code origin} (front-left corner) going forward the way {@code facing} points. */
    public static List<BuildTask.Placement> build(String design, BlockPos origin, Direction facing) {
        Grid g = new Grid(origin, facing);
        switch (design) {
            case "house" -> house(g);
            case "storage room" -> storage(g);
            case "super smelter" -> smelter(g);
            case "tree farm" -> trees(g);
            default -> { }
        }
        return g.out;
    }

    private static void house(Grid g) {
        BlockState floor = Blocks.SPRUCE_PLANKS.defaultBlockState(), wall = Blocks.OAK_PLANKS.defaultBlockState(),
                post = Blocks.OAK_LOG.defaultBlockState(), glass = Blocks.GLASS_PANE.defaultBlockState();
        for (int f = 0; f < 7; f++) for (int r = 0; r < 7; r++) {
            g.set(f, r, 0, floor);
            for (int u = 1; u <= 4; u++) g.set(f, r, u, Blocks.AIR.defaultBlockState()); // clear the inside first
        }
        for (int f = 0; f < 7; f++) for (int r = 0; r < 7; r++) for (int u = 1; u <= 3; u++) {
            boolean edge = f == 0 || f == 6 || r == 0 || r == 6;
            if (!edge) continue;
            boolean corner = (f == 0 || f == 6) && (r == 0 || r == 6);
            boolean window = u == 2 && !corner && (f == 3 || r == 3) && !(f == 0 && r == 3);
            g.set(f, r, u, corner ? post : window ? glass : wall);
        }
        // door in the middle of the front wall
        g.set(0, 3, 1, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, g.facing.getOpposite()).setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        g.set(0, 3, 2, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, g.facing.getOpposite()).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        for (int f = 0; f < 7; f++) for (int r = 0; r < 7; r++)
            g.set(f, r, 4, Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
        g.set(5, 3, 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        g.set(5, 1, 1, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, g.facing.getOpposite()));
        g.set(5, 5, 1, Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, g.facing.getOpposite()));
        g.set(3, 1, 3, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, g.right()));
        g.set(3, 5, 3, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, g.right().getOpposite()));
    }

    private static void storage(Grid g) {
        for (int f = 0; f < 4; f++) for (int r = 0; r < 8; r++) {
            g.set(f, r, 0, Blocks.STONE_BRICKS.defaultBlockState());
            for (int u = 1; u <= 3; u++) g.set(f, r, u, Blocks.AIR.defaultBlockState());
        }
        for (int r = 0; r < 8; r++) for (int u = 1; u <= 3; u++)
            g.set(3, r, u, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, g.facing.getOpposite()));
        g.set(1, 0, 1, Blocks.LANTERN.defaultBlockState());
        g.set(1, 7, 1, Blocks.LANTERN.defaultBlockState());
    }

    private static void smelter(Grid g) {
        for (int r = 0; r < 6; r++) {
            g.set(1, r, 0, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, g.facing.getOpposite()));       // output
            g.set(1, r, 1, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));            // into output
            g.set(1, r, 2, Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, g.facing.getOpposite()));
            g.set(1, r, 3, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));            // items in from the top
            g.set(1, r, 4, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, g.facing.getOpposite()));       // input
            g.set(2, r, 2, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, g.facing.getOpposite()));    // fuel from behind
            g.set(2, r, 3, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, g.facing.getOpposite()));       // fuel chest
        }
    }

    private static void trees(Grid g) {
        for (int i = 0; i < 5; i++) for (int j = 0; j < 5; j++) {
            int f = 1 + i * 4, r = j * 4;
            g.set(f, r, 0, Blocks.DIRT.defaultBlockState());
            g.set(f, r, 1, Blocks.OAK_SAPLING.defaultBlockState());
            if (i < 4 && j < 4) {
                g.set(f + 2, r + 2, 0, Blocks.COBBLESTONE.defaultBlockState());
                g.set(f + 2, r + 2, 1, Blocks.TORCH.defaultBlockState());
            }
        }
    }

    /** Positions in "forward / right / up" from the origin, turned the way the player faces. */
    private static final class Grid {
        final BlockPos origin;
        final Direction facing;
        final List<BuildTask.Placement> out = new ArrayList<>();

        Grid(BlockPos origin, Direction facing) {
            this.origin = origin;
            this.facing = facing.getAxis().isHorizontal() ? facing : Direction.NORTH;
        }

        Direction right() { return facing.getClockWise(); }

        void set(int forward, int r, int up, BlockState st) {
            BlockPos p = origin.relative(facing, forward).relative(right(), r).above(up);
            out.removeIf(x -> x.pos().equals(p));
            out.add(new BuildTask.Placement(p, st));
        }
    }

    private Designs() {}
}
