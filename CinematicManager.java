package com.incursionclash;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** 15 second camera tour: Catmull-Rom position spline with a separately interpolated look-at target. */
final class CinematicManager {
    static final int LENGTH = 300;
    static final int DESTRUCTION_LENGTH = 260;

    private record Key(int tick, Vector pos, Vector look) {}

    private static final class Session {
        int tick;
        BukkitRunnable task;
        Runnable done;
    }

    private final IncursionClash plugin;
    private final Map<UUID, Session> sessions = new HashMap<>();

    CinematicManager(IncursionClash plugin) {
        this.plugin = plugin;
    }

    boolean watching(Player p) {
        return sessions.containsKey(p.getUniqueId());
    }

    void preview(Player p) {
        if (!plugin.map.exists() || plugin.map.busy) {
            Util.msg(p, "&cPeta belum siap.");
            return;
        }
        if (watching(p) || plugin.game.state != GameManager.State.IDLE) {
            Util.msg(p, "&cPratonton tidak tersedia sekarang.");
            return;
        }
        Location back = p.getLocation();
        GameMode mode = p.getGameMode();
        boolean flying = p.isFlying();
        play(p, GameManager.Team.BIRU, () -> {
            p.teleport(back);
            p.setGameMode(mode);
            if (p.getAllowFlight()) p.setFlying(flying);
        });
    }

    void play(Player p, GameManager.Team team, Runnable done) {
        start(p, path(team), LENGTH, tick -> cue(p, team, tick), done);
    }

    /** Camera orbits the losing city, pulling up and away while it collapses. */
    void playDestruction(Player p, GameManager.Team loser) {
        skip(p);
        double cx = loser.coreX(), cz = MapGenerator.CORE_Z;
        List<Key> k = new ArrayList<>();
        for (int i = 0; i <= 5; i++) {
            double a = Math.toRadians(90 + i * 50);
            k.add(new Key(i * DESTRUCTION_LENGTH / 5,
                    v(cx + Math.cos(a) * (45 + i * 5), 30 + i * 6, cz + Math.sin(a) * (45 + i * 5)), v(cx, 5, cz)));
        }
        start(p, k, DESTRUCTION_LENGTH, tick -> {
            if (tick == 0) {
                Util.title(p, "&4&l" + loser.earth.toUpperCase() + " RUNTUH!", "&7Teras Alam telah musnah...", 70);
                Util.sound(p, "entity.ender_dragon.death", 0.7f);
            } else if (tick == 100) {
                Util.title(p, "&5&lREALITI TERKOYAK", "&dSebuah alam semesta lenyap selamanya", 60);
                Util.sound(p, "entity.wither.death", 0.6f);
            } else if (tick == 190) {
                Util.title(p, loser.enemy().color + "&l" + loser.enemy().earth + " MENANG!",
                        "&6Penyelamat Multiverse", 60);
                Util.sound(p, "ui.toast.challenge_complete", 1f);
            }
        }, () -> { });
    }

    private void start(Player p, List<Key> path, int length, IntConsumer cue, Runnable done) {
        Session s = new Session();
        s.done = done;
        sessions.put(p.getUniqueId(), s);
        p.setGameMode(GameMode.SPECTATOR);
        p.setSpectatorTarget(null);
        p.setFlySpeed(0f);
        Util.msg(p, "&7Tekan &fSHIFT &7atau taip &f/incursion skip &7untuk langkau.");
        s.task = new BukkitRunnable() {
            @Override
            public void run() {
                if (!p.isOnline()) {
                    finish(p);
                    return;
                }
                Location at = frame(path, s.tick);
                p.teleport(at);
                p.setFlying(true);
                cue.accept(s.tick);
                if (++s.tick > length) finish(p);
            }
        };
        s.task.runTaskTimer(plugin, 0, 1);
    }

    void skip(Player p) {
        if (watching(p)) finish(p);
    }

    private void finish(Player p) {
        Session s = sessions.remove(p.getUniqueId());
        if (s == null) return;
        s.task.cancel();
        p.setFlySpeed(0.1f);
        p.clearTitle();
        s.done.run();
    }

    void cancelAll() {
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) finish(p);
        }
        sessions.clear();
    }

    private static Vector v(double x, double y, double z) {
        return new Vector(x, y, z);
    }

    private List<Key> path(GameManager.Team team) {
        int sx = team == GameManager.Team.BIRU ? MapGenerator.BLUE_CORE_X : MapGenerator.RED_CORE_X;
        int dir = team == GameManager.Team.BIRU ? 1 : -1;
        Vector blueCore = v(30, 6, 60), redCore = v(189, 6, 60), rift = v(110, 8, 60);
        List<Key> k = new ArrayList<>();
        k.add(new Key(0, v(-8, 55, 5), v(45, 10, 45)));       // Earth-616 skyline
        k.add(new Key(40, v(25, 44, 22), v(45, 8, 60)));
        k.add(new Key(80, v(55, 30, 80), blueCore));
        k.add(new Key(115, v(82, 28, 95), rift));             // the rift
        k.add(new Key(160, v(112, 34, 15), rift));
        k.add(new Key(180, v(160, 32, 35), redCore));         // circle the red core
        k.add(new Key(200, v(205, 30, 45), redCore));
        k.add(new Key(220, v(205, 28, 82), redCore));
        k.add(new Key(240, v(170, 28, 88), redCore));
        k.add(new Key(LENGTH, v(sx - 9 * dir, 12, MapGenerator.SPAWN_Z), v(sx + 10 * dir, 5, MapGenerator.SPAWN_Z)));
        return k;
    }

    private Location frame(List<Key> k, int tick) {
        int i = 0;
        while (i < k.size() - 2 && tick >= k.get(i + 1).tick) i++;
        Key a = k.get(i), b = k.get(i + 1);
        double t = Math.min(1.0, (tick - a.tick) / (double) (b.tick - a.tick));
        Vector p0 = k.get(Math.max(0, i - 1)).pos, p3 = k.get(Math.min(k.size() - 1, i + 2)).pos;
        Vector pos = spline(p0, a.pos, b.pos, p3, t);
        double ease = t * t * (3 - 2 * t);
        Vector look = a.look.clone().multiply(1 - ease).add(b.look.clone().multiply(ease));
        Location loc = plugin.map.at(pos.getX(), pos.getY(), pos.getZ());
        loc.setDirection(look.subtract(pos));
        return loc;
    }

    private static Vector spline(Vector p0, Vector p1, Vector p2, Vector p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return p1.clone().multiply(2)
                .add(p2.clone().subtract(p0).multiply(t))
                .add(p0.clone().multiply(2).subtract(p1.clone().multiply(5)).add(p2.clone().multiply(4))
                        .subtract(p3).multiply(t2))
                .add(p1.clone().multiply(3).subtract(p0).subtract(p2.clone().multiply(3)).add(p3).multiply(t3))
                .multiply(0.5);
    }

    private void cue(Player p, GameManager.Team team, int tick) {
        switch (tick) {
            case 0 -> {
                Util.title(p, "&c&lAMARAN INCURSION", "&fDUA ALAM SEMESTA SEDANG BERLANGGAR!", 60);
                Util.sound(p, "entity.wither.spawn", 0.7f);
            }
            case 80 -> {
                Util.title(p, "&5&lRETAKAN MULTIVERSE", "&dRentasi Portal Dimensi & Hancurkan Teras Alam Musuh!", 60);
                Util.sound(p, "block.portal.travel", 1.2f);
            }
            case 160 -> {
                Util.title(p, "&4&lEARTH-838", "&cIstana maharaja sedang runtuh...", 60);
                Util.sound(p, "entity.lightning_bolt.thunder", 0.8f);
            }
            case 240 -> {
                Util.title(p, team.color + "&lBANGKITLAH, WIRA!", "&eKuasa anda sedang dikurniakan...", 50);
                Util.sound(p, "entity.lightning_bolt.thunder", 1.2f);
                int x = team == GameManager.Team.BIRU ? MapGenerator.BLUE_CORE_X : MapGenerator.RED_CORE_X;
                p.getWorld().strikeLightningEffect(plugin.map.at(x, MapGenerator.G + 1, MapGenerator.SPAWN_Z));
            }
            default -> {
                // crackling sky lightning over the rift during the second act
                if (tick > 85 && tick < 160 && tick % 14 == 0) {
                    p.getWorld().strikeLightningEffect(plugin.map.at(98 + Math.random() * 24, 24, 20 + Math.random() * 80));
                }
            }
        }
    }
}
