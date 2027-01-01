package com.incursionclash;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

/** Batched building, repair and undo. The original terrain is written to disk before anything changes. */
final class MapManager {
    private static final int PER_TICK = 5000;
    private final IncursionClash plugin;
    private BlockData[] design;
    boolean busy, dirty;

    MapManager(IncursionClash plugin) {
        this.plugin = plugin;
        dirty = plugin.getConfig().getBoolean("map.dirty", false);
    }

    boolean exists() {
        return plugin.getConfig().contains("map.world") && world() != null;
    }

    World world() {
        String name = plugin.getConfig().getString("map.world");
        return name == null ? null : Bukkit.getWorld(name);
    }

    /** Arena-relative coordinates to a world location. */
    Location at(double x, double y, double z) {
        return new Location(world(), plugin.getConfig().getInt("map.x") + x,
                plugin.getConfig().getInt("map.y") + y, plugin.getConfig().getInt("map.z") + z);
    }

    /** World location to arena-relative coordinates, or null if in another world. */
    double[] relative(Location l) {
        if (!exists() || !l.getWorld().equals(world())) return null;
        Location o = at(0, 0, 0);
        return new double[]{l.getX() - o.getX(), l.getY() - o.getY(), l.getZ() - o.getZ()};
    }

    boolean contains(Location l) {
        double[] p = relative(l);
        return p != null && p[0] >= 0 && p[0] < MapGenerator.W && p[2] >= 0 && p[2] < MapGenerator.D
                && p[1] >= -10 && p[1] < MapGenerator.H + 30;
    }

    Block block(int x, int y, int z) {
        return at(x, y, z).getBlock();
    }

    void setDirty(boolean value) {
        if (dirty == value) return;
        dirty = value;
        plugin.getConfig().set("map.dirty", value);
        plugin.saveConfig();
    }

    private File backupFile() {
        return new File(plugin.getDataFolder(), "undo.dat.gz");
    }

    void build(Player p) {
        if (busy || plugin.game.state != GameManager.State.IDLE) {
            Util.msg(p, "&cTidak boleh membina sekarang.");
            return;
        }
        if (backupFile().exists()) {
            Util.msg(p, "&cPeta sudah wujud. Gunakan /incursion undomap dahulu.");
            return;
        }
        World w = p.getWorld();
        int x = p.getLocation().getBlockX() + 2, y = p.getLocation().getBlockY() - MapGenerator.G - 1,
                z = p.getLocation().getBlockZ() - MapGenerator.D / 2;
        if (y < w.getMinHeight() || y + MapGenerator.H >= w.getMaxHeight()) {
            Util.msg(p, "&cKetinggian tidak sesuai. Cuba di sekitar Y=100.");
            return;
        }
        plugin.getConfig().set("map.world", w.getName());
        plugin.getConfig().set("map.x", x);
        plugin.getConfig().set("map.y", y);
        plugin.getConfig().set("map.z", z);
        plugin.getConfig().set("map.seed", System.nanoTime());
        plugin.saveConfig();
        try {
            saveBackup();
        } catch (IOException e) {
            backupFile().delete();
            plugin.getLogger().severe("Gagal menyimpan sandaran: " + e.getMessage());
            Util.msg(p, "&cSandaran gagal, pembinaan dibatalkan.");
            return;
        }
        design = null;
        Util.msg(p, "&dRealiti sedang dibentuk... &7(sekitar 10-20 saat)");
        apply(design(), () -> {
            setDirty(false);
            Util.msg(p, "&aKota Runtuh Earth-616 vs Earth-838 siap dibina!");
        });
    }

    private BlockData[] design() {
        if (design == null) design = new MapGenerator(plugin.getConfig().getLong("map.seed")).generate();
        return design;
    }

    /** Puts decayed or damaged blocks back before a new match. */
    void repair(Runnable done) {
        apply(design(), () -> {
            setDirty(false);
            done.run();
        });
    }

    private void apply(BlockData[] blocks, Runnable done) {
        busy = true;
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                int changed = 0, scanned = 0;
                while (i < blocks.length && changed < PER_TICK && scanned < PER_TICK * 8) {
                    int x = i % MapGenerator.W, z = (i / MapGenerator.W) % MapGenerator.D,
                            y = i / (MapGenerator.W * MapGenerator.D);
                    Block b = block(x, y, z);
                    if (!b.getBlockData().matches(blocks[i])) {
                        b.setBlockData(blocks[i], false);
                        changed++;
                    }
                    scanned++;
                    i++;
                }
                if (i >= blocks.length) {
                    cancel();
                    busy = false;
                    done.run();
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    private void saveBackup() throws IOException {
        plugin.getDataFolder().mkdirs();
        Map<String, Integer> palette = new HashMap<>();
        List<String> names = new ArrayList<>();
        int[] ids = new int[MapGenerator.W * MapGenerator.H * MapGenerator.D];
        for (int y = 0; y < MapGenerator.H; y++)
            for (int z = 0; z < MapGenerator.D; z++)
                for (int x = 0; x < MapGenerator.W; x++) {
                    String s = block(x, y, z).getBlockData().getAsString();
                    ids[MapGenerator.index(x, y, z)] = palette.computeIfAbsent(s, k -> {
                        names.add(k);
                        return names.size() - 1;
                    });
                }
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(new FileOutputStream(backupFile()))))) {
            out.writeInt(names.size());
            for (String n : names) out.writeUTF(n);
            for (int id : ids) out.writeInt(id);
        }
    }

    void undo(Player p) {
        if (busy || plugin.game.state != GameManager.State.IDLE) {
            Util.msg(p, "&cTamatkan perlawanan dahulu.");
            return;
        }
        if (!backupFile().exists() || !exists()) {
            Util.msg(p, "&cTiada sandaran peta.");
            return;
        }
        BlockData[] old = new BlockData[MapGenerator.W * MapGenerator.H * MapGenerator.D];
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(backupFile()))))) {
            BlockData[] palette = new BlockData[in.readInt()];
            for (int i = 0; i < palette.length; i++) palette[i] = Bukkit.createBlockData(in.readUTF());
            for (int i = 0; i < old.length; i++) old[i] = palette[in.readInt()];
        } catch (IOException | IllegalArgumentException e) {
            Util.msg(p, "&cSandaran rosak: " + e.getMessage());
            return;
        }
        Util.msg(p, "&eMemulihkan rupa bumi asal...");
        apply(old, () -> {
            backupFile().delete();
            plugin.getConfig().set("map", null);
            plugin.saveConfig();
            design = null;
            dirty = false;
            Util.msg(p, "&aRupa bumi asal telah dipulihkan.");
        });
    }
}
