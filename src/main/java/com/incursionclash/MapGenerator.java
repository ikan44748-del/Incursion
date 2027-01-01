package com.incursionclash;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.Stairs;

/** Builds the whole 220 x 32 x 120 arena in memory. Deterministic: the same seed gives the same city. */
final class MapGenerator {
    static final int W = 220, H = 32, D = 120;
    static final int G = 3;                       // street level (relative Y)
    static final int CORE_Z = 60, BLUE_CORE_X = 30, RED_CORE_X = 189, SPAWN_Z = 80;
    static final int BLUE_GATE_X = 90, RED_GATE_X = 129;
    static final int[] GATE_Z = {28, 60, 92};

    private final BlockData[] buf = new BlockData[W * H * D];
    private final Map<Material, BlockData> cache = new HashMap<>();
    private final Random r;

    private record Theme(boolean red, Material wall, Material wall2, Material trim, Material glass,
                         Material glass2, Material floor, Material girder, Material carpet) {}

    private static final Theme BLUE = new Theme(false, Material.WHITE_CONCRETE, Material.QUARTZ_BLOCK,
            Material.STONE_BRICKS, Material.LIGHT_BLUE_STAINED_GLASS, Material.CYAN_STAINED_GLASS,
            Material.SMOOTH_STONE, Material.IRON_BLOCK, Material.LIGHT_BLUE_CARPET);
    private static final Theme RED = new Theme(true, Material.DEEPSLATE_TILES, Material.POLISHED_BLACKSTONE_BRICKS,
            Material.RED_NETHER_BRICKS, Material.RED_STAINED_GLASS, Material.ORANGE_STAINED_GLASS,
            Material.POLISHED_DEEPSLATE, Material.GOLD_BLOCK, Material.RED_CARPET);

    MapGenerator(long seed) {
        r = new Random(seed);
    }

    static int index(int x, int y, int z) {
        return (y * D + z) * W + x;
    }

    BlockData[] generate() {
        BlockData air = data(Material.AIR);
        java.util.Arrays.fill(buf, air);
        ground();
        city(BLUE, false);
        city(RED, true);
        rift();
        scatter();
        clearZones();
        citadel(BLUE, BLUE_CORE_X);
        citadel(RED, RED_CORE_X);
        spawnPlaza(BLUE, BLUE_CORE_X);
        spawnPlaza(RED, RED_CORE_X);
        for (int z : GATE_Z) {
            gate(BLUE_GATE_X, z);
            gate(RED_GATE_X, z);
        }
        connectBars();
        return buf;
    }

    // ---------- primitives ----------
    private BlockData data(Material m) {
        return cache.computeIfAbsent(m, Bukkit::createBlockData);
    }

    private static boolean inside(int x, int y, int z) {
        return x >= 0 && x < W && y >= 0 && y < H && z >= 0 && z < D;
    }

    private void set(int x, int y, int z, BlockData d) {
        if (inside(x, y, z)) buf[index(x, y, z)] = d;
    }

    private void set(int x, int y, int z, Material m) {
        set(x, y, z, data(m));
    }

    private Material get(int x, int y, int z) {
        return inside(x, y, z) ? buf[index(x, y, z)].getMaterial() : Material.AIR;
    }

    private void fill(int x0, int y0, int z0, int x1, int y1, int z1, Material m) {
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) set(x, y, z, m);
    }

    private Material pick(Material... m) {
        return m[r.nextInt(m.length)];
    }

    private static Material chain() {
        Material m = Material.matchMaterial("CHAIN");
        return m != null ? m : Material.matchMaterial("IRON_CHAIN"); // renamed in newer versions
    }

    private void stairs(int x, int y, int z, Material m, BlockFace facing) {
        Stairs s = (Stairs) Bukkit.createBlockData(m);
        s.setFacing(facing);
        s.setHalf(Bisected.Half.BOTTOM);
        set(x, y, z, s);
    }

    private void lantern(int x, int y, int z, boolean hanging) {
        Lantern l = (Lantern) Bukkit.createBlockData(Material.LANTERN);
        l.setHanging(hanging);
        set(x, y, z, l);
    }

    private void leaves(int x, int y, int z) {
        Leaves l = (Leaves) Bukkit.createBlockData(
                r.nextBoolean() ? Material.AZALEA_LEAVES : Material.FLOWERING_AZALEA_LEAVES);
        l.setPersistent(true);
        set(x, y, z, l);
    }

    private void vine(int x, int y, int z, BlockFace attach) {
        if (get(x, y, z) != Material.AIR) return;
        MultipleFacing v = (MultipleFacing) Bukkit.createBlockData(Material.VINE);
        v.setFace(attach, true);
        set(x, y, z, v);
    }

    // ---------- terrain and streets ----------
    private static int mirror(int x) {
        return W - 1 - x;
    }

    private static boolean road(int x, int z) {
        int hx = x > W / 2 ? mirror(x) : x;
        return (z >= 56 && z <= 64) || (z >= 26 && z <= 30) || (z >= 90 && z <= 94)
                || (hx >= 18 && hx <= 22) || (hx >= 52 && hx <= 56) || (hx >= 76 && hx <= 80);
    }

    private void ground() {
        for (int x = 0; x < W; x++) {
            if (x >= 96 && x <= 123) continue; // the void rift
            boolean red = x > W / 2;
            for (int z = 0; z < D; z++) {
                fill(x, 0, z, x, G - 1, z, red ? Material.DEEPSLATE : Material.STONE);
                Material top;
                if (road(x, z)) {
                    top = r.nextInt(12) == 0 ? pick(Material.COBBLESTONE, Material.GRAVEL, Material.CYAN_TERRACOTTA)
                            : Material.GRAY_CONCRETE;
                    if ((z == 60 && x % 6 < 3) || ((z == 28 || z == 92) && x % 6 < 3)) top = Material.YELLOW_CONCRETE;
                } else {
                    top = red ? pick(Material.BLACKSTONE, Material.BLACKSTONE, Material.DEEPSLATE_BRICKS,
                            Material.CRACKED_DEEPSLATE_BRICKS)
                            : pick(Material.STONE_BRICKS, Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS,
                            Material.ANDESITE, Material.MOSS_BLOCK);
                }
                set(x, G, z, top);
            }
        }
        // smoking craters
        for (int i = 0; i < 16; i++) {
            int cx = (i % 2 == 0 ? 8 + r.nextInt(80) : 132 + r.nextInt(80)), cz = 8 + r.nextInt(104);
            int rad = 3 + r.nextInt(3);
            for (int dx = -rad; dx <= rad; dx++)
                for (int dz = -rad; dz <= rad; dz++) {
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    if (dist > rad) continue;
                    set(cx + dx, G, cz + dz, dist < rad / 2.0 ? Material.AIR : Material.TUFF);
                    if (dist < rad / 2.0) set(cx + dx, G - 1, cz + dz, Material.MAGMA_BLOCK);
                }
            set(cx, G - 1, cz, Material.CAMPFIRE);
        }
    }

    // ---------- cities ----------
    private void city(Theme t, boolean east) {
        int[][] xs = {{2, 16}, {24, 50}, {58, 74}, {82, 93}};
        int[][] zs = {{2, 24}, {32, 54}, {66, 88}, {96, 117}};
        for (int[] xr : xs)
            for (int[] zr : zs) {
                int x0 = east ? mirror(xr[1]) : xr[0];
                int x1 = east ? mirror(xr[0]) : xr[1];
                // wide lots hold two towers so no block is left bare
                if (x1 - x0 > 20) {
                    building(t, x0, x0 + 11, zr[0], zr[1], 12 + r.nextInt(14));
                    building(t, x1 - 11, x1, zr[0], zr[1], 12 + r.nextInt(14));
                    rubble(t, (x0 + x1) / 2, (zr[0] + zr[1]) / 2, 3);
                } else {
                    building(t, x0, x1, zr[0], zr[1], 10 + r.nextInt(17));
                }
            }
        for (int i = 0; i < 45; i++) {
            int hx = 3 + r.nextInt(88);
            rubble(t, east ? mirror(hx) : hx, 3 + r.nextInt(114), 2 + r.nextInt(3));
        }
        int[] carZ = {57, 62, 27, 91};
        for (int i = 0; i < 20; i++) {
            int hx = 4 + r.nextInt(74);
            vehicle(east ? mirror(hx + 7) : hx, carZ[i % 4], i % 5 == 0);
        }
        for (int hx = 6; hx < 92; hx += 11) {
            int x = east ? mirror(hx) : hx;
            for (int z : new int[]{55, 65, 25, 95}) lamp(x, G + 1, z);
        }
        if (t.red) {
            skybridge(t, 170, 182, 12, 18);
            skybridge(t, 170, 182, 106, 16);
            skybridge(t, 145, 161, 40, 15);
        }
    }

    private void building(Theme t, int x0, int x1, int z0, int z1, int height) {
        int top = Math.min(H - 3, G + height);
        double slopeX = (r.nextDouble() - 0.5) * 1.1, slopeZ = (r.nextDouble() - 0.5) * 0.8;
        int mx = (x0 + x1) / 2, mz = (z0 + z1) / 2;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edgeX = x == x0 || x == x1, edgeZ = z == z0 || z == z1;
                int cut = (int) (top + slopeX * (x - mx) + slopeZ * (z - mz)) - r.nextInt(3);
                cut = Math.max(G + 5, Math.min(H - 3, cut));
                for (int y = G + 1; y <= cut; y++) {
                    int level = (y - G) % 5;
                    if (edgeX && edgeZ) set(x, y, z, t.girder);
                    else if (edgeX || edgeZ) {
                        int along = edgeX ? z - z0 : x - x0;
                        if (level == 0) set(x, y, z, t.trim);
                        else if (along % 4 == 0) set(x, y, z, r.nextInt(9) == 0 ? t.trim : t.wall2);
                        else if (level >= 2 && level <= 3) set(x, y, z, r.nextInt(5) == 0 ? Material.AIR
                                : (y > G + 10 ? t.glass2 : t.glass));
                        else set(x, y, z, t.wall);
                    } else if (level == 0) {
                        set(x, y, z, t.floor);
                    }
                }
                // exposed girders and hanging chains above the shear line
                if (edgeX && edgeZ) {
                    for (int y = cut + 1; y <= Math.min(H - 2, cut + 2 + r.nextInt(3)); y++)
                        set(x, y, z, Material.IRON_BARS);
                } else if ((edgeX || edgeZ) && r.nextInt(7) == 0) {
                    set(x, cut + 1, z, Material.IRON_BARS);
                }
            }
        }
        for (int fy = G; fy + 4 < top; fy += 5) furnish(t, x0 + 2, x1 - 2, fy + 1, z0 + 2, z1 - 2);
        // doorways on all four sides
        fill(mx - 1, G + 1, z0, mx + 1, G + 3, z0, Material.AIR);
        fill(mx - 1, G + 1, z1, mx + 1, G + 3, z1, Material.AIR);
        fill(x0, G + 1, mz - 1, x0, G + 3, mz + 1, Material.AIR);
        fill(x1, G + 1, mz - 1, x1, G + 3, mz + 1, Material.AIR);
        // ladder shaft against the north-west girder
        for (int y = G + 1; y < top - 2; y++) {
            set(x0 + 1, y, z0, t.trim);
            Directional ladder = (Directional) Bukkit.createBlockData(Material.LADDER);
            ladder.setFacing(BlockFace.SOUTH);
            set(x0 + 1, y, z0 + 1, ladder);
        }
        // blast holes
        for (int i = 0; i < 2; i++) {
            int hx = r.nextBoolean() ? x0 : x1, hy = G + 6 + r.nextInt(Math.max(1, height - 6));
            int hz = z0 + r.nextInt(z1 - z0 + 1);
            for (int x = hx - 3; x <= hx + 3; x++)
                for (int y = hy - 3; y <= hy + 3; y++)
                    for (int z = hz - 3; z <= hz + 3; z++)
                        if ((x - hx) * (x - hx) + (y - hy) * (y - hy) + (z - hz) * (z - hz) <= 7 + r.nextInt(4))
                            set(x, y, z, Material.AIR);
        }
        if (t.red) {
            // glowing reality cracks climbing the walls
            for (int i = 0; i < 2; i++) {
                int z = z0 + 1 + r.nextInt(z1 - z0 - 1), x = i == 0 ? x0 : x1;
                for (int y = G + 1; y < top; y++) {
                    if (get(x, y, z) != Material.AIR)
                        set(x, y, z, pick(Material.MAGMA_BLOCK, Material.MAGMA_BLOCK, Material.CRYING_OBSIDIAN,
                                Material.OBSIDIAN));
                    z = Math.max(z0 + 1, Math.min(z1 - 1, z + r.nextInt(3) - 1));
                }
            }
        } else {
            for (int x = x0 + 1; x < x1; x++) {
                if (r.nextInt(3) != 0) continue;
                for (int y = G + 4 + r.nextInt(8); y > G; y--)
                    if (get(x, y, z1) != Material.AIR) vine(x, y, z1 + 1, BlockFace.NORTH);
            }
            for (int i = 0; i < 10; i++) leaves(x0 + r.nextInt(x1 - x0 + 1), G + 1, r.nextBoolean() ? z0 - 1 : z1 + 1);
        }
    }

    private void furnish(Theme t, int x0, int x1, int y, int z0, int z1) {
        for (int x = x0; x <= x1; x += 4) {
            for (int z = z0; z <= z1; z += 4) {
                if (get(x, y - 1, z) == Material.AIR) continue;
                switch (r.nextInt(5)) {
                    case 0 -> { // desk and chair
                        set(x, y, z, t.red ? Material.DARK_OAK_FENCE : Material.BIRCH_FENCE);
                        set(x, y + 1, z, t.red ? Material.CRIMSON_PRESSURE_PLATE : Material.BIRCH_PRESSURE_PLATE);
                        stairs(x + 1, y, z, t.red ? Material.DARK_OAK_STAIRS : Material.BIRCH_STAIRS, BlockFace.EAST);
                    }
                    case 1 -> fill(x, y, z, x + 1, y + 1, z, Material.BOOKSHELF);
                    case 2 -> fill(x, y, z, x + 1, y, z + 1, t.carpet);
                    case 3 -> { // war table
                        set(x, y, z, Material.CARTOGRAPHY_TABLE);
                        set(x + 1, y, z, t.red ? Material.LECTERN : Material.CRAFTING_TABLE);
                    }
                    default -> lantern(x, y, z, false);
                }
                if (get(x + 2, y + 4, z + 2) != Material.AIR && get(x + 2, y + 3, z + 2) == Material.AIR)
                    lantern(x + 2, y + 3, z + 2, true);
            }
        }
    }

    private void rubble(Theme t, int cx, int cz, int rad) {
        for (int dx = -rad; dx <= rad; dx++)
            for (int dz = -rad; dz <= rad; dz++) {
                int h = rad - (int) Math.round(Math.sqrt(dx * dx + dz * dz)) + r.nextInt(2) - 1;
                for (int y = G + 1; y <= G + h; y++) {
                    if (get(cx + dx, y, cz + dz) != Material.AIR) continue;
                    set(cx + dx, y, cz + dz, t.red
                            ? pick(Material.BLACKSTONE, Material.COBBLED_DEEPSLATE, Material.NETHERRACK,
                            Material.RED_NETHER_BRICK_SLAB, Material.MAGMA_BLOCK)
                            : pick(Material.COBBLESTONE, Material.STONE_BRICKS, Material.ANDESITE,
                            Material.QUARTZ_SLAB, Material.MOSSY_COBBLESTONE));
                }
            }
    }

    private void vehicle(int x, int z, boolean bus) {
        int len = bus ? 7 : 4;
        Material body = bus ? Material.YELLOW_TERRACOTTA
                : pick(Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.LIGHT_GRAY_CONCRETE);
        fill(x, G + 1, z, x + len, G + 1, z + 2, body);
        for (int wx : new int[]{x + 1, x + len - 1}) {
            set(wx, G + 1, z, Material.BLACK_CONCRETE);
            set(wx, G + 1, z + 2, Material.BLACK_CONCRETE);
        }
        fill(x + 1, G + 2, z, x + len - 1, G + 2, z + 2, Material.GLASS);
        fill(x + 1, G + 3, z, x + len - 1, G + 3, z + 2, bus ? body : Material.SMOOTH_STONE_SLAB);
    }

    private void lamp(int x, int y, int z) {
        fill(x, y, z, x, y + 3, z, Material.IRON_BARS);
        set(x, y + 4, z, Material.SEA_LANTERN);
    }

    private void skybridge(Theme t, int x0, int x1, int z, int y) {
        for (int x = x0; x <= x1; x++) {
            if (Math.abs(x - (x0 + x1) / 2) < 2) continue; // collapsed middle
            fill(x, y, z - 1, x, y, z + 1, t.floor);
            set(x, y + 1, z - 2, t.glass);
            set(x, y + 1, z + 2, t.glass);
            if (x % 3 == 0) set(x, y - 1, z, chain());
        }
    }

    // ---------- the rift ----------
    private void rift() {
        for (int i = 0; i < 34; i++) {
            int cx = 99 + r.nextInt(22), cz = 4 + r.nextInt(112), cy = 2 + r.nextInt(22);
            if (cz > 46 && cz < 74) cy = 14 + r.nextInt(12); // keep the bridge clear
            int size = 1 + r.nextInt(3);
            double tilt = r.nextDouble() - 0.5;
            Theme t = r.nextBoolean() ? BLUE : RED;
            for (int dx = -size; dx <= size; dx++)
                for (int dz = -size; dz <= size; dz++) {
                    int y = cy + (int) Math.round(dx * tilt);
                    set(cx + dx, y, cz + dz, pick(t.floor, t.wall, t.trim));
                    if (r.nextInt(3) == 0) set(cx + dx, y - 1, cz + dz, Material.CRYING_OBSIDIAN);
                    if (Math.abs(dx) == size && r.nextInt(3) == 0) set(cx + dx, y + 1, cz + dz, t.glass);
                }
            if (i % 5 == 0) lamp(cx, cy + 2, cz);
        }
        for (int x = 96; x <= 123; x++) {
            for (int z = 54; z <= 66; z++) {
                boolean spine = z >= 58 && z <= 62; // always walkable
                if (!spine && r.nextInt(4) == 0) continue;
                set(x, G, z, x == 109 || x == 110 ? Material.AMETHYST_BLOCK
                        : pick(Material.POLISHED_BLACKSTONE, Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS));
                if ((z == 54 || z == 66) && r.nextInt(3) != 0) set(x, G + 1, z, Material.IRON_BARS);
            }
            if (x % 7 == 0) {
                set(x, G - 1, 60, chain());
                set(x, G + 1, 54, Material.END_ROD);
                set(x, G + 1, 66, Material.END_ROD);
            }
        }
    }

    /** Small debris on every bare patch so the streets never look empty. */
    private void scatter() {
        for (int x = 0; x < W; x++) {
            if (x >= 94 && x <= 125) continue;
            boolean red = x > W / 2;
            for (int z = 0; z < D; z++) {
                Material under = get(x, G, z);
                if (under == Material.AIR || get(x, G + 1, z) != Material.AIR || r.nextInt(9) != 0) continue;
                Material m = red
                        ? pick(Material.BLACKSTONE_SLAB, Material.DEEPSLATE_TILE_SLAB, Material.POLISHED_BLACKSTONE_BUTTON,
                        Material.RED_CARPET, Material.SOUL_LANTERN)
                        : pick(Material.STONE_BRICK_SLAB, Material.QUARTZ_SLAB, Material.STONE_BUTTON,
                        Material.LIGHT_GRAY_CARPET, Material.MOSS_CARPET);
                set(x, G + 1, z, m);
            }
        }
    }

    private void clearZones() {
        for (int z : GATE_Z) {
            fill(80, G + 1, z - 5, 95, G + 9, z + 5, Material.AIR);
            fill(124, G + 1, z - 5, 139, G + 9, z + 5, Material.AIR);
            fill(80, G, z - 5, 95, G, z + 5, Material.SMOOTH_QUARTZ);
            fill(124, G, z - 5, 139, G, z + 5, Material.POLISHED_BLACKSTONE);
        }
    }

    // ---------- landmarks ----------
    private void citadel(Theme t, int cx) {
        int cz = CORE_Z;
        fill(cx - 11, G + 1, cz - 11, cx + 11, H - 1, cz + 11, Material.AIR);
        fill(cx - 11, G, cz - 11, cx + 11, G, cz + 11, t.floor);
        for (int d = -11; d <= 11; d++) {
            for (int[] p : new int[][]{{cx + d, cz - 11}, {cx + d, cz + 11}, {cx - 11, cz + d}, {cx + 11, cz + d}}) {
                if (Math.abs(d) <= 3) continue; // four gates into the sanctum
                int h = 5 + (d % 2 == 0 ? 1 : 0);
                fill(p[0], G + 1, p[1], p[0], G + h, p[1], Math.abs(d) % 4 == 0 ? t.wall2 : t.trim);
            }
        }
        for (int dx : new int[]{-11, 11})
            for (int dz : new int[]{-11, 11}) {
                fill(cx + dx - 1, G + 1, cz + dz - 1, cx + dx + 1, G + 10, cz + dz + 1, t.wall);
                set(cx + dx, G + 11, cz + dz, t.girder);
                set(cx + dx, G + 12, cz + dz, Material.END_ROD);
            }
        fill(cx - 1, G + 1, cz - 1, cx + 1, G + 1, cz + 1, Material.IRON_BLOCK); // beacon base
        set(cx, G + 2, cz, Material.BEACON);
        Material glass = t.red ? Material.RED_STAINED_GLASS : Material.CYAN_STAINED_GLASS;
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 || Math.abs(dz) == 2) {
                    set(cx + dx, G + 1, cz + dz, t.girder);
                    set(cx + dx, G + 2, cz + dz, glass);
                }
            }
        set(cx, G + 3, cz, glass); // colours the beam
    }

    private void spawnPlaza(Theme t, int cx) {
        int cz = SPAWN_Z;
        fill(cx - 6, G + 1, cz - 6, cx + 6, H - 1, cz + 6, Material.AIR);
        fill(cx - 6, G, cz - 6, cx + 6, G, cz + 6, t.wall);
        fill(cx - 2, G, cz - 2, cx + 2, G, cz + 2, t.girder);
        for (int dx : new int[]{-6, 6})
            for (int dz : new int[]{-6, 6}) {
                fill(cx + dx, G + 1, cz + dz, cx + dx, G + 4, cz + dz, t.trim);
                set(cx + dx, G + 5, cz + dz, Material.SEA_LANTERN);
            }
    }

    private void gate(int x, int cz) {
        for (int y = G + 1; y <= G + 7; y++) {
            set(x, y, cz - 3, y % 3 == 0 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN);
            set(x, y, cz + 3, y % 3 == 0 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN);
        }
        for (int z = cz - 2; z <= cz + 2; z++) {
            set(x, G + 7, z, Material.CRYING_OBSIDIAN);
            set(x, G + 8, z, Material.AMETHYST_BLOCK);
        }
        set(x, G + 9, cz, Material.END_ROD);
        set(x, G + 8, cz - 3, Material.END_ROD);
        set(x, G + 8, cz + 3, Material.END_ROD);
    }

    /** Blocks are placed without physics, so bars must be joined up by hand. */
    private void connectBars() {
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
        for (int x = 0; x < W; x++)
            for (int y = 0; y < H; y++)
                for (int z = 0; z < D; z++) {
                    if (get(x, y, z) != Material.IRON_BARS) continue;
                    MultipleFacing bars = (MultipleFacing) Bukkit.createBlockData(Material.IRON_BARS);
                    for (BlockFace f : faces) {
                        Material n = get(x + f.getModX(), y, z + f.getModZ());
                        if (n == Material.IRON_BARS || n.isOccluding()) bars.setFace(f, true);
                    }
                    set(x, y, z, bars);
                }
    }
}
