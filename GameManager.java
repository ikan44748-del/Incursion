package com.incursionclash;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.util.Vector;

final class GameManager implements Listener {
    enum State { IDLE, INTRO, RUNNING, ENDING }

    enum Team {
        BIRU("&9", "Earth-616"), MERAH("&c", "Earth-838");

        final String color, earth;

        Team(String color, String earth) {
            this.color = color;
            this.earth = earth;
        }

        Team enemy() {
            return this == BIRU ? MERAH : BIRU;
        }

        int coreX() {
            return this == BIRU ? MapGenerator.BLUE_CORE_X : MapGenerator.RED_CORE_X;
        }
    }

    static final double MAX_CORE = 1500;

    private final IncursionClash plugin;
    State state = State.IDLE;
    boolean testMode;
    int minutes = 15;

    final Map<UUID, Team> teams = new HashMap<>();
    final Set<UUID> queue = new LinkedHashSet<>();
    private final Map<Team, Double> coreHp = new HashMap<>();
    private final Map<Team, Long> lastAlarm = new HashMap<>();
    private final Map<UUID, Long> coreSwing = new HashMap<>();
    private final Map<UUID, Long> portalCooldown = new HashMap<>();
    private final Map<UUID, Long> invulnerable = new HashMap<>();
    private final Map<String, Long> portalLock = new HashMap<>();   // "TEAM:lane" -> unlock time
    private final Map<UUID, Integer> guardians = new HashMap<>();   // entity -> lane * 2 + side
    private final Map<Integer, Integer> guardianRespawn = new HashMap<>();
    private final Deque<int[]> decayQueue = new ArrayDeque<>();
    private Team bridgeOwner, capturing;
    private int captureProgress, elapsed, decayDepth, ticks;
    private boolean decaying;
    private BukkitRunnable loop;

    GameManager(IncursionClash plugin) {
        this.plugin = plugin;
    }

    // ---------- queries ----------
    Team team(Entity e) {
        return teams.get(e.getUniqueId());
    }

    boolean fighting(Player p) {
        return state == State.RUNNING && teams.containsKey(p.getUniqueId()) && p.getGameMode() == GameMode.SURVIVAL;
    }

    /** True if the caster may hurt the target. */
    boolean hostile(Player caster, Entity target) {
        if (!(target instanceof LivingEntity) || target.equals(caster)) return false;
        if (target instanceof Player other) return fighting(other) && team(other) != team(caster) && !isInvulnerable(other);
        if (guardians.containsKey(target.getUniqueId())) return true;
        return target.getScoreboardTags().contains("ic_bot_" + team(caster).enemy().name());
    }

    boolean isInvulnerable(Player p) {
        return invulnerable.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    List<Player> players() {
        List<Player> out = new ArrayList<>();
        for (UUID id : teams.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) out.add(p);
        }
        return out;
    }

    Location spawn(Team t) {
        Location l = plugin.map.at(t.coreX() + 0.5, MapGenerator.G + 1, MapGenerator.SPAWN_Z + 0.5);
        l.setYaw(t == Team.BIRU ? -90 : 90);
        return l;
    }

    void setLobby(Player p) {
        plugin.getConfig().set("lobby", p.getLocation());
        plugin.saveConfig();
        Util.msg(p, "&aLobi utama disimpan.");
    }

    // ---------- lobby ----------
    void join(Player p) {
        UUID id = p.getUniqueId();
        if (teams.containsKey(id) || queue.contains(id)) {
            Util.msg(p, "&eAnda sudah menyertai.");
            return;
        }
        if (state == State.RUNNING) {
            joinLate(p);
            return;
        }
        if (state != State.IDLE) {
            Util.msg(p, "&cTunggu sebentar, kemudian taip /incursion join semula.");
            return;
        }
        plugin.cinematic.skip(p);
        queue.add(id);
        Location lobby = plugin.getConfig().getLocation("lobby");
        if (lobby != null) p.teleport(lobby);
        Util.broadcast("&a" + p.getName() + " &emenyertai barisan wira! &7(" + queue.size() + "/20)");
    }

    private void joinLate(Player p) {
        long blue = teams.values().stream().filter(t -> t == Team.BIRU).count();
        long red = teams.size() - blue;
        Team side = blue <= red ? Team.BIRU : Team.MERAH;
        if (Math.min(blue, red) >= 10) {
            Util.msg(p, "&cKedua-dua pasukan penuh.");
            return;
        }
        Set<UUID> mates = new LinkedHashSet<>();
        teams.forEach((id, t) -> {
            if (t == side) mates.add(id);
        });
        teams.put(p.getUniqueId(), side);
        plugin.heroes.addLate(p, mates);
        saveSnapshot(p);
        deploy(p);
        Util.broadcast(side.color + p.getName() + " &emenyertai " + side.earth + "!");
    }

    void leave(Player p) {
        if (queue.remove(p.getUniqueId())) {
            Util.msg(p, "&eAnda keluar dari barisan.");
        } else if (teams.containsKey(p.getUniqueId())) {
            remove(p);
            Util.msg(p, "&eAnda keluar dari perlawanan.");
        } else {
            Util.msg(p, "&cAnda tidak menyertai.");
        }
    }

    private void remove(Player p) {
        plugin.cinematic.skip(p);
        if (!teams.containsKey(p.getUniqueId())) return;
        restore(p);
        teams.remove(p.getUniqueId());
        if (teams.isEmpty() && state != State.IDLE) reset();
    }

    // ---------- match lifecycle ----------
    void start(Player by) {
        if (state != State.IDLE || plugin.map.busy || !plugin.map.exists()) {
            Util.msg(by, "&cTidak boleh mula. Pastikan peta sudah dibina dan tiada perlawanan aktif.");
            return;
        }
        List<Player> list = new ArrayList<>();
        for (UUID id : queue) {
            Player q = Bukkit.getPlayer(id);
            if (q != null) list.add(q);
        }
        if (testMode && !list.contains(by)) list.add(by);
        if (!testMode && list.size() < 20) {
            Util.msg(by, "&cPerlukan 20 pemain yang /incursion join (" + list.size() + "/20). Hidupkan Mod Ujian untuk kurang daripada 20.");
            return;
        }
        state = State.INTRO;
        cinematicCancelPreviews();
        Collections.shuffle(list);
        if (testMode) { // the admin who starts is always on the blue side
            list.remove(by);
            list.add(0, by);
        }
        teams.clear();
        for (int i = 0; i < Math.min(20, list.size()); i++)
            teams.put(list.get(i).getUniqueId(), i % 2 == 0 ? Team.BIRU : Team.MERAH);
        queue.removeAll(teams.keySet());

        Runnable intro = () -> {
            if (state != State.INTRO) return;
            plugin.heroes.assign(teams);
            int[] waiting = {players().size()};
            for (Player p : players()) {
                saveSnapshot(p);
                plugin.cinematic.play(p, team(p), () -> {
                    if (state != State.INTRO) return;
                    deploy(p);
                    if (--waiting[0] <= 0) begin();
                });
            }
        };
        if (plugin.map.dirty) {
            Util.broadcast("&7Memulihkan realiti sebelum perlawanan...");
            plugin.map.repair(intro);
        } else {
            intro.run();
        }
    }

    private void cinematicCancelPreviews() {
        plugin.cinematic.cancelAll();
    }

    private void deploy(Player p) {
        p.teleport(spawn(team(p)));
        p.setGameMode(GameMode.SURVIVAL);
        p.setFoodLevel(20);
        p.getWorld().strikeLightningEffect(p.getLocation());
        plugin.heroes.equip(p);
        invulnerable.put(p.getUniqueId(), System.currentTimeMillis() + 3000);
    }

    private void begin() {
        if (teams.isEmpty()) {
            reset();
            return;
        }
        state = State.RUNNING;
        coreHp.put(Team.BIRU, MAX_CORE);
        coreHp.put(Team.MERAH, MAX_CORE);
        elapsed = ticks = decayDepth = captureProgress = 0;
        decaying = false;
        bridgeOwner = capturing = null;
        plugin.map.setDirty(true);
        for (int x = 0; x < MapGenerator.W; x += 16)
            for (int z = 0; z < MapGenerator.D; z += 16) plugin.map.at(x, 0, z).getChunk().addPluginChunkTicket(plugin);
        for (int g = 0; g < 4; g++) spawnGuardian(g);
        Util.broadcast("&6&lPERANG MULTIVERSE BERMULA! &eHancurkan Teras Alam musuh!");
        loop = new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        };
        loop.runTaskTimer(plugin, 1, 1);
    }

    private void tick() {
        ticks++;
        checkPlayers();
        if (ticks % 4 == 0) portalParticles();
        plugin.heroes.tick(ticks);
        drainDecay();
        if (decaying && ticks % 100 == 0) decayStep();
        if (ticks % 20 != 0) return;
        elapsed++;
        if (!decaying && elapsed >= 240) startDecay();
        captureBridge();
        for (Map.Entry<Integer, Integer> e : new ArrayList<>(guardianRespawn.entrySet())) {
            if (elapsed >= e.getValue()) {
                guardianRespawn.remove(e.getKey());
                spawnGuardian(e.getKey());
            }
        }
        for (Player p : players()) sidebar(p);
        if (elapsed >= minutes * 60) {
            double b = coreHp.get(Team.BIRU), r = coreHp.get(Team.MERAH);
            end(b == r ? null : (b > r ? Team.BIRU : Team.MERAH));
        }
    }

    private void checkPlayers() {
        long now = System.currentTimeMillis();
        for (Player p : players()) {
            if (!fighting(p)) continue;
            double[] r = plugin.map.relative(p.getLocation());
            if (r == null) continue;
            if (r[0] > 95 && r[0] < 124 && r[1] < 1) { // fell into the rift
                p.setHealth(0);
                continue;
            }
            if (ticks % 20 == 0 && (r[0] < decayDepth || r[0] >= MapGenerator.W - decayDepth
                    || r[2] < decayDepth || r[2] >= MapGenerator.D - decayDepth)) {
                p.damage(3);
                Util.title(p, "", "&5Realiti runtuh! Lari ke tengah!", 20);
            }
            if (portalCooldown.getOrDefault(p.getUniqueId(), 0L) > now) continue;
            for (int lane = 0; lane < 3; lane++) {
                if (Math.abs(r[2] - (MapGenerator.GATE_Z[lane] + 0.5)) > 2.5
                        || r[1] < MapGenerator.G + 0.5 || r[1] > MapGenerator.G + 6) continue;
                boolean blueGate = (int) Math.floor(r[0]) == MapGenerator.BLUE_GATE_X;
                boolean redGate = (int) Math.floor(r[0]) == MapGenerator.RED_GATE_X;
                if (blueGate || redGate) travel(p, lane, blueGate);
            }
        }
    }

    private void travel(Player p, int lane, boolean fromBlueSide) {
        long now = System.currentTimeMillis();
        if (portalLock.getOrDefault(team(p) + ":" + lane, 0L) > now) {
            Util.title(p, "", "&cPortal dikunci!", 20);
            portalCooldown.put(p.getUniqueId(), now + 1000);
            return;
        }
        Location to = plugin.map.at(fromBlueSide ? 137.5 : 82.5, MapGenerator.G + 1, MapGenerator.GATE_Z[lane] + 0.5);
        to.setYaw(fromBlueSide ? -90 : 90);
        p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 80, 0.5, 1, 0.5, 0.1);
        p.teleport(to);
        p.getWorld().spawnParticle(Particle.END_ROD, to.clone().add(0, 1, 0), 60, 0.4, 1, 0.4, 0.15);
        Util.sound(to, "block.portal.travel", 0.4f, 1.6f);
        portalCooldown.put(p.getUniqueId(), now + 3000);
        invulnerable.put(p.getUniqueId(), now + 2000);
    }

    private void portalParticles() {
        long now = System.currentTimeMillis();
        for (int lane = 0; lane < 3; lane++) {
            boolean locked = portalLock.getOrDefault("BIRU:" + lane, 0L) > now
                    || portalLock.getOrDefault("MERAH:" + lane, 0L) > now;
            for (int x : new int[]{MapGenerator.BLUE_GATE_X, MapGenerator.RED_GATE_X}) {
                Location c = plugin.map.at(x + 0.5, MapGenerator.G + 3.5, MapGenerator.GATE_Z[lane] + 0.5);
                c.getWorld().spawnParticle(locked ? Particle.SMOKE : Particle.PORTAL, c, 25, 0.1, 1.5, 1.2, 0.2);
                if (!locked) c.getWorld().spawnParticle(Particle.REVERSE_PORTAL, c, 8, 0.1, 1.5, 1.2, 0.02);
            }
        }
    }

    // ---------- rift guardians ----------
    private void spawnGuardian(int id) {
        int lane = id / 2 == 0 ? 0 : 2;
        double x = id % 2 == 0 ? 85.5 : 134.5;
        Location at = plugin.map.at(x, MapGenerator.G + 1, MapGenerator.GATE_Z[lane] + 4.5);
        LivingEntity mob = (LivingEntity) at.getWorld().spawnEntity(at, EntityType.WITHER_SKELETON);
        Util.setAttr(mob, "max_health", 120);
        mob.setHealth(120);
        mob.customName(Util.c("&5&lPenjaga Retakan"));
        mob.setCustomNameVisible(true);
        mob.setRemoveWhenFarAway(false);
        guardians.put(mob.getUniqueId(), id);
    }

    @EventHandler
    public void onGuardianDeath(EntityDeathEvent e) {
        Integer id = guardians.remove(e.getEntity().getUniqueId());
        if (id == null) return;
        e.getDrops().clear();
        guardianRespawn.put(id, elapsed + 60);
        Player killer = e.getEntity().getKiller();
        if (killer == null || team(killer) == null) return;
        int lane = id / 2 == 0 ? 0 : 2;
        portalLock.put(team(killer).enemy() + ":" + lane, System.currentTimeMillis() + 20000);
        Util.broadcast(team(killer).color + killer.getName() + " &emenewaskan Penjaga Retakan! Portal "
                + (lane == 0 ? "Utara" : "Selatan") + " musuh dikunci 20 saat!");
    }

    // ---------- core ----------
    private void captureBridge() {
        int blue = 0, red = 0;
        for (Player p : players()) {
            double[] r = plugin.map.relative(p.getLocation());
            if (r == null || !fighting(p) || r[0] < 100 || r[0] > 120 || r[2] < 54 || r[2] > 67) continue;
            if (team(p) == Team.BIRU) blue++;
            else red++;
        }
        Team alone = blue > 0 && red == 0 ? Team.BIRU : (red > 0 && blue == 0 ? Team.MERAH : null);
        if (alone == null || alone == bridgeOwner) {
            captureProgress = 0;
            return;
        }
        if (alone != capturing) captureProgress = 0;
        capturing = alone;
        if (++captureProgress >= 10) {
            bridgeOwner = alone;
            captureProgress = 0;
            Util.broadcast(alone.color + alone.earth + " &emenguasai Jambatan Retakan! Perisai Teras musuh terdedah!");
        }
    }

    /** Damage the enemy core if the point is on or beside it. Returns true if it counted. */
    boolean hitCore(Player attacker, Location point, double amount) {
        if (!fighting(attacker)) return false;
        Team target = team(attacker).enemy();
        double[] r = plugin.map.relative(point);
        if (r == null || Math.abs(r[0] - (target.coreX() + 0.5)) > 3.2 || Math.abs(r[1] - (MapGenerator.G + 2.5)) > 3
                || Math.abs(r[2] - (MapGenerator.CORE_Z + 0.5)) > 3.2) return false;
        boolean exposed = elapsed >= 300 || bridgeOwner == team(attacker);
        double dealt = exposed ? amount : amount * 0.25;
        double hp = Math.max(0, coreHp.get(target) - dealt);
        coreHp.put(target, hp);
        plugin.heroes.charge(attacker, dealt * 0.15);
        attacker.sendActionBar(Util.c(target.color + "Teras " + target.earth + ": &f" + (int) Math.ceil(hp)
                + (exposed ? " &aTERDEDAH" : " &7PERISAI")));
        point.getWorld().spawnParticle(Particle.END_ROD, point, 10, 0.4, 0.4, 0.4, 0.1);
        long now = System.currentTimeMillis();
        if (now - lastAlarm.getOrDefault(target, 0L) > 5000) {
            lastAlarm.put(target, now);
            for (Player p : players()) {
                if (team(p) != target) continue;
                Util.title(p, "&c&lAMARAN!", "&fTeras Alam Anda Sedang Diserang!", 40);
                Util.sound(p, "block.bell.use", 1f);
            }
        }
        if (hp <= 0) end(target.enemy());
        return true;
    }

    // ---------- reality decay ----------
    void startDecay() {
        if (state != State.RUNNING || decaying) return;
        decaying = true;
        Util.broadcast("&5&lFASA KERUNTUHAN PETA! &dRealiti dimakan dari luar ke dalam!");
        for (Player p : players()) Util.sound(p, "entity.wither.spawn", 0.5f);
    }

    private void decayStep() {
        if (decayDepth >= 24) return;
        int d = decayDepth++;
        for (int x = d; x < MapGenerator.W - d; x++) {
            decayQueue.add(new int[]{x, d});
            decayQueue.add(new int[]{x, MapGenerator.D - 1 - d});
        }
        for (int z = d + 1; z < MapGenerator.D - d - 1; z++) {
            decayQueue.add(new int[]{d, z});
            decayQueue.add(new int[]{MapGenerator.W - 1 - d, z});
        }
    }

    private void drainDecay() {
        for (int i = 0; i < 25 && !decayQueue.isEmpty(); i++) {
            int[] c = decayQueue.poll();
            for (int y = 0; y < MapGenerator.H; y++) {
                Block b = plugin.map.block(c[0], y, c[1]);
                if (b.getType().isAir()) continue;
                int roll = (int) (Math.random() * 10);
                b.setType(roll < 5 ? Material.BLACK_CONCRETE : roll < 8 ? Material.OBSIDIAN : Material.CRYING_OBSIDIAN, false);
            }
        }
    }

    // ---------- finale ----------
    void forceEnd(Player by) {
        if (state == State.INTRO) {
            reset();
            Util.broadcast("&cPerlawanan dibatalkan.");
        } else if (state == State.RUNNING) {
            double b = coreHp.get(Team.BIRU), r = coreHp.get(Team.MERAH);
            end(b > r ? Team.BIRU : r > b ? Team.MERAH : (Math.random() < 0.5 ? Team.BIRU : Team.MERAH));
        } else {
            Util.msg(by, "&cTiada perlawanan aktif.");
        }
    }

    private void end(Team winner) {
        if (state != State.RUNNING) return;
        state = State.ENDING;
        if (loop != null) loop.cancel();
        for (Player p : players()) {
            invulnerable.put(p.getUniqueId(), System.currentTimeMillis() + 60000);
            if (winner == null) Util.title(p, "&e&lSERI!", "&fKedua-dua alam masih bertahan.", 80);
            else if (team(p) == winner) Util.title(p, "&6&lPENYELAMAT MULTIVERSE!", winner.color + winner.earth + " terselamat!", 100);
            else Util.title(p, "&4&lDUNIA ANDA MUSNAH", "&7Realiti anda telah runtuh...", 100);
        }
        if (winner == null) {
            Bukkit.getScheduler().runTaskLater(plugin, this::reset, 100);
            return;
        }
        Util.broadcast("&6&l" + winner.earth + " MENANG! &ePenyelamat Multiverse!");
        destroy(winner.enemy());
    }

    /** The losing Earth is torn apart outward from its core while everyone watches from the air. */
    private void destroy(Team loser) {
        for (Player p : players()) {
            if (p.isDead()) p.spigot().respawn();
            plugin.cinematic.playDestruction(p, loser);
        }
        int from = loser == Team.BIRU ? 0 : 124, to = loser == Team.BIRU ? 96 : MapGenerator.W;
        List<int[]> columns = new ArrayList<>();
        for (int x = from; x < to; x++)
            for (int z = 0; z < MapGenerator.D; z++) columns.add(new int[]{x, z});
        columns.sort(java.util.Comparator.comparingDouble(
                c -> Math.hypot(c[0] - loser.coreX(), c[1] - MapGenerator.CORE_Z)));
        Location centre = plugin.map.at(loser.coreX() + 0.5, MapGenerator.G + 3, MapGenerator.CORE_Z + 0.5);
        int perTick = columns.size() / 220 + 1;
        new BukkitRunnable() {
            int t = 0, next = 0;

            @Override
            public void run() {
                if (state != State.ENDING || t >= CinematicManager.DESTRUCTION_LENGTH + 20) {
                    cancel();
                    if (state == State.ENDING) reset();
                    return;
                }
                int debris = 0;
                // the first second is a warning, then the collapse spreads
                for (int i = 0; t > 20 && i < perTick && next < columns.size(); i++, next++) {
                    int[] c = columns.get(next);
                    for (int y = MapGenerator.H - 1; y >= 1; y--) {
                        Block b = plugin.map.block(c[0], y, c[1]);
                        if (b.getType().isAir()) continue;
                        if (debris < 4 && b.getType().isOccluding() && Math.random() < 0.02) {
                            FallingBlock f = b.getWorld().spawnFallingBlock(b.getLocation().add(0.5, 0, 0.5), b.getBlockData());
                            f.setDropItem(false);
                            f.addScoreboardTag("ic_debris");
                            f.setVelocity(new Vector(Math.random() - 0.5, 0.6 + Math.random(), Math.random() - 0.5));
                            debris++;
                        }
                        b.setType(Material.AIR, false);
                    }
                    double roll = Math.random();
                    plugin.map.block(c[0], 0, c[1]).setType(roll < 0.08 ? Material.MAGMA_BLOCK
                            : roll < 0.3 ? Material.CRYING_OBSIDIAN : Material.BLACK_CONCRETE, false);
                }
                if (t % 5 == 0 && next > 0) {
                    int[] edge = columns.get(Math.max(0, next - 1 - (int) (Math.random() * perTick * 5)));
                    Location l = plugin.map.at(edge[0], MapGenerator.G + 3, edge[1]);
                    l.getWorld().strikeLightningEffect(l);
                    l.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, l, 1);
                    Util.sound(l, "entity.generic.explode", 6f, 0.6f);
                }
                if (t % 2 == 0) {
                    double radius = t * 0.4;
                    for (int a = 0; a < 90; a++) {
                        double ang = a * Math.PI / 45;
                        Location l = centre.clone().add(Math.cos(ang) * radius, 0, Math.sin(ang) * radius);
                        l.getWorld().spawnParticle(a % 2 == 0 ? Particle.REVERSE_PORTAL : Particle.LARGE_SMOKE, l, 2, 0, 1, 0, 0.02);
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }

    private void reset() {
        state = State.IDLE;
        if (loop != null) loop.cancel();
        loop = null;
        plugin.cinematic.cancelAll();
        plugin.heroes.clear();
        for (Player p : players()) restore(p);
        for (UUID id : guardians.keySet()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        if (plugin.map.exists()) plugin.map.world().removePluginChunkTickets(plugin);
        guardians.clear();
        guardianRespawn.clear();
        decayQueue.clear();
        portalLock.clear();
        invulnerable.clear();
        portalCooldown.clear();
        decayDepth = 0;
        decaying = false;
        teams.clear();
    }

    void shutdown() {
        reset();
    }

    // ---------- player snapshots (survive crashes) ----------
    private File snapshotFile(UUID id) {
        return new File(plugin.getDataFolder(), "players/" + id + ".yml");
    }

    private void saveSnapshot(Player p) {
        File f = snapshotFile(p.getUniqueId());
        if (f.exists()) return; // never overwrite a real inventory with a hero kit
        YamlConfiguration y = new YamlConfiguration();
        y.set("inventory", java.util.Arrays.asList(p.getInventory().getContents()));
        y.set("location", p.getLocation());
        y.set("gamemode", p.getGameMode().name());
        y.set("level", p.getLevel());
        y.set("exp", (double) p.getExp());
        try {
            y.save(f);
        } catch (IOException e) {
            plugin.getLogger().severe("Gagal menyimpan data " + p.getName() + ": " + e.getMessage());
        }
    }

    private void restore(Player p) {
        File f = snapshotFile(p.getUniqueId());
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        plugin.heroes.strip(p);
        List<?> items = y.getList("inventory", List.of());
        ItemStack[] contents = new ItemStack[p.getInventory().getSize()];
        for (int i = 0; i < Math.min(contents.length, items.size()); i++) contents[i] = (ItemStack) items.get(i);
        p.getInventory().setContents(contents);
        p.setLevel(y.getInt("level"));
        p.setExp((float) y.getDouble("exp"));
        Location lobby = plugin.getConfig().getLocation("lobby");
        p.teleport(lobby != null ? lobby : y.getLocation("location", p.getWorld().getSpawnLocation()));
        p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL")));
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        f.delete();
    }

    // ---------- sidebar ----------
    private void sidebar(Player p) {
        Scoreboard board = p.getScoreboard();
        Objective o = board.getObjective("incursion");
        if (o == null) {
            board = Bukkit.getScoreboardManager().getNewScoreboard();
            o = board.registerNewObjective("incursion", Criteria.DUMMY, Util.c("&5&lINCURSION"));
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.numberFormat(NumberFormat.blank());
            p.setScoreboard(board);
        }
        int left = Math.max(0, minutes * 60 - elapsed);
        HeroManager.Data d = plugin.heroes.data(p);
        String[] lines = {
                "&7Masa Tinggal: &f" + String.format("%02d:%02d", left / 60, left % 60),
                " ",
                "&9Earth-616: &f" + (int) Math.ceil(coreHp.get(Team.BIRU)) + " HP",
                "&cEarth-838: &f" + (int) Math.ceil(coreHp.get(Team.MERAH)) + " HP",
                "  ",
                "&7Pasukan: " + team(p).color + team(p).earth,
                "&7Kuasa: &e" + (d == null ? "-" : d.hero.title),
                "&7Ultimate: &b" + (d == null ? 0 : (int) d.ult) + "%",
                "   ",
                "&7Realiti: " + (decaying ? "&5RUNTUH (" + decayDepth + ")" : "&aStabil"),
                "&7Jambatan: " + (bridgeOwner == null ? "&fBebas" : bridgeOwner.color + bridgeOwner.earth)
        };
        for (int i = 0; i < lines.length; i++) {
            String entry = "\u00a7" + Integer.toHexString(i);
            org.bukkit.scoreboard.Team row = board.getTeam("row" + i);
            if (row == null) {
                row = board.registerNewTeam("row" + i);
                row.addEntry(entry);
                o.getScore(entry).setScore(lines.length - i);
            }
            row.prefix(Util.c(lines[i]));
        }
    }

    // ---------- events ----------
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (e.isSneaking()) plugin.cinematic.skip(e.getPlayer());
    }

    @EventHandler
    public void onCoreClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.LEFT_CLICK_BLOCK || e.getClickedBlock() == null || !fighting(e.getPlayer())) return;
        long now = System.currentTimeMillis();
        if (now - coreSwing.getOrDefault(e.getPlayer().getUniqueId(), 0L) < 500) return;
        if (hitCore(e.getPlayer(), e.getClickedBlock().getLocation().add(0.5, 0.5, 0.5), 10)) {
            coreSwing.put(e.getPlayer().getUniqueId(), now);
            e.setCancelled(true);
        }
    }

    private boolean guarded(Location l) {
        return state != State.IDLE && plugin.map.contains(l);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (guarded(e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (guarded(e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        if (guarded(e.getLocation())) e.blockList().clear();
    }

    @EventHandler
    public void onDebrisLand(EntityChangeBlockEvent e) {
        if (e.getEntity().getScoreboardTags().contains("ic_debris")) {
            e.setCancelled(true);
            e.getEntity().remove();
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (!teams.containsKey(e.getEntity().getUniqueId())) return;
        e.setKeepInventory(true);
        e.setKeepLevel(true);
        e.getDrops().clear();
        e.setDroppedExp(0);
        Player killer = e.getEntity().getKiller();
        if (killer != null && teams.containsKey(killer.getUniqueId())) plugin.heroes.charge(killer, 20);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!teams.containsKey(p.getUniqueId())) return;
        e.setRespawnLocation(spawn(team(p)));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || !teams.containsKey(p.getUniqueId())) return;
            plugin.heroes.equip(p);
            invulnerable.put(p.getUniqueId(), System.currentTimeMillis() + 3000);
        }, 1);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        queue.remove(e.getPlayer().getUniqueId());
        remove(e.getPlayer());
        plugin.cinematic.skip(e.getPlayer()); // previews by non-players
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!teams.containsKey(e.getPlayer().getUniqueId())) restore(e.getPlayer());
    }
}
