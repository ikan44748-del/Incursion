package com.incursionclash;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

final class HeroManager implements Listener {
    static final class Data {
        Hero hero;
        double ult;
        long primaryReady, secondaryReady, passiveReady, noFallUntil;
        boolean armed, alternate;

        Data(Hero hero) {
            this.hero = hero;
        }
    }

    private final IncursionClash plugin;
    private final Map<UUID, Data> data = new HashMap<>();
    private final Map<Block, BlockData> tempBlocks = new LinkedHashMap<>();
    private final Set<Entity> bots = new HashSet<>();
    private final Set<BukkitRunnable> tasks = new HashSet<>();
    private boolean abilityDamage;

    HeroManager(IncursionClash plugin) {
        this.plugin = plugin;
    }

    Data data(Player p) {
        return data.get(p.getUniqueId());
    }

    // ---------- assignment and kits ----------
    void assign(Map<UUID, GameManager.Team> teams) {
        data.clear();
        for (GameManager.Team t : GameManager.Team.values()) {
            List<Hero> pool = new ArrayList<>(Arrays.asList(Hero.values()));
            Collections.shuffle(pool); // removing from the pool guarantees no duplicates in a team
            teams.forEach((id, team) -> {
                if (team == t) data.put(id, new Data(pool.remove(0)));
            });
        }
    }

    /** A late joiner gets a hero nobody else on their team is using. */
    void addLate(Player p, Set<UUID> mates) {
        List<Hero> pool = new ArrayList<>(Arrays.asList(Hero.values()));
        for (UUID id : mates)
            if (data.containsKey(id)) pool.remove(data.get(id).hero);
        Collections.shuffle(pool);
        data.put(p.getUniqueId(), new Data(pool.get(0)));
    }

    void choose(Player p, Hero hero) {
        data.put(p.getUniqueId(), new Data(hero));
        equip(p);
    }

    void fillUltimate(Player p) {
        Data d = data(p);
        if (d == null) return;
        d.ult = 100;
        d.primaryReady = d.secondaryReady = d.passiveReady = 0;
    }

    void charge(Player p, double amount) {
        Data d = data(p);
        if (d == null) return;
        boolean wasFull = d.ult >= 100;
        d.ult = Math.min(100, d.ult + amount);
        if (!wasFull && d.ult >= 100) {
            Util.title(p, "", "&b&lULTIMATE SEDIA! &7(Q atau Shift + klik kanan)", 30);
            Util.sound(p, "entity.player.levelup", 1.4f);
        }
    }

    private ItemStack item(Material m, String name, String... lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        meta.displayName(Util.c(name));
        meta.lore(Arrays.stream(lore).map(Util::c).toList());
        meta.setUnbreakable(true);
        i.setItemMeta(meta);
        return i;
    }

    private ItemStack armor(Material m, Hero h, String piece) {
        ItemStack i = item(m, "&e" + piece + " " + h.title, "&7" + h.epithet);
        if (i.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(h.color);
            i.setItemMeta(meta);
        }
        return i;
    }

    void equip(Player p) {
        Data d = data(p);
        if (d == null) return;
        Hero h = d.hero;
        strip(p);
        p.getInventory().clear();
        List<String> lore = new ArrayList<>(List.of("&7" + h.epithet, "&aPasif: &f" + h.passive,
                "&eKlik kanan: &f" + h.primary));
        if (h.secondary != null) lore.add("&bTekan F: &f" + h.secondary);
        lore.add("&dUltimate (Q / Shift+klik): &f" + h.ultimate);
        ItemStack weapon = item(h.weapon, "&6&l" + h.title, lore.toArray(String[]::new));
        if (h == Hero.HAWKEYE) weapon.addUnsafeEnchantment(Enchantment.POWER, 3);
        if (h == Hero.WINTER) weapon.addUnsafeEnchantment(Enchantment.SHARPNESS, 2);
        p.getInventory().setItem(0, weapon);
        if (h != Hero.HAWKEYE && !h.weapon.name().endsWith("SWORD") && !h.weapon.name().endsWith("AXE"))
            weapon.addUnsafeEnchantment(Enchantment.SHARPNESS, 5); // item weapons still hit properly
        p.getInventory().setItem(0, weapon);

        boolean doom = h == Hero.DOOM;
        p.getInventory().setHelmet(armor(doom ? Material.IRON_HELMET : Material.LEATHER_HELMET, h, "Topeng"));
        p.getInventory().setChestplate(armor(h == Hero.IRON ? Material.ELYTRA
                : doom ? Material.IRON_CHESTPLATE : Material.LEATHER_CHESTPLATE, h, "Zirah"));
        p.getInventory().setLeggings(armor(doom ? Material.IRON_LEGGINGS : Material.LEATHER_LEGGINGS, h, "Seluar"));
        p.getInventory().setBoots(armor(doom ? Material.IRON_BOOTS : Material.LEATHER_BOOTS, h, "But"));
        if (h == Hero.SOLDIER) p.getInventory().setItemInOffHand(item(Material.SHIELD, "&9Perisai Vibranium"));
        if (h == Hero.HAWKEYE) p.getInventory().setItem(9, new ItemStack(Material.ARROW, 64));
        if (h == Hero.WINTER) {
            p.getInventory().setItem(1, item(Material.CROSSBOW, "&7Crossbow Musim Sejuk"));
            p.getInventory().setItem(9, new ItemStack(Material.ARROW, 32));
        }
        p.getInventory().setItem(8, new ItemStack(Material.COOKED_BEEF, 16));

        switch (h) {
            case SOLDIER -> perm(p, PotionEffectType.RESISTANCE, 0);
            case TITAN -> {
                Util.setAttr(p, "max_health", 36);
                perm(p, PotionEffectType.STRENGTH, 0);
            }
            case WEB -> perm(p, PotionEffectType.JUMP_BOOST, 1);
            case WIDOW -> perm(p, PotionEffectType.SPEED, 1);
            case PANTHER -> {
                perm(p, PotionEffectType.SPEED, 0);
                perm(p, PotionEffectType.NIGHT_VISION, 0);
            }
            case SPEED -> perm(p, PotionEffectType.SPEED, 2);
            case FLAME -> perm(p, PotionEffectType.FIRE_RESISTANCE, 0);
            case MYSTIC -> perm(p, PotionEffectType.SLOW_FALLING, 0);
            case CAPTAIN -> perm(p, PotionEffectType.ABSORPTION, 1);
            default -> { }
        }
        p.setHealth(Util.maxHealth(p));
        Util.title(p, "&6&l" + h.title, "&f" + h.epithet, 50);
        Util.msg(p, "&eKuasa anda: &6" + h.title + " &7| Kanan: " + h.primary
                + (h.secondary != null ? " | F: " + h.secondary : "") + " | Q: " + h.ultimate);
    }

    void strip(Player p) {
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        Util.setAttr(p, "max_health", 20);
        Util.setAttr(p, "scale", 1);
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.setGliding(false);
    }

    private static void perm(LivingEntity e, PotionEffectType type, int amp) {
        e.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, amp, false, false));
    }

    private static void effect(LivingEntity e, PotionEffectType type, double seconds, int amp) {
        e.addPotionEffect(new PotionEffect(type, (int) (seconds * 20), amp, false, true));
    }

    void tick(int ticks) {
        if (ticks % 10 != 0) return;
        for (Player p : plugin.game.players()) {
            Data d = data(p);
            if (d == null || !plugin.game.fighting(p)) continue;
            if (ticks % 20 == 0) charge(p, 1);
            if (d.hero == Hero.DOOM) commandBots(p);
            if (d.hero == Hero.FROST) {
                for (Player e : enemies(p, p.getLocation(), 4)) effect(e, PotionEffectType.SLOWNESS, 1.5, 0);
                Block under = p.getLocation().subtract(0, 1, 0).getBlock();
                if (under.getType().isSolid()) temp(under, Material.PACKED_ICE, 60);
            }
        }
    }

    void clear() {
        new ArrayList<>(tasks).forEach(BukkitRunnable::cancel);
        tasks.clear();
        tempBlocks.forEach((b, original) -> b.setBlockData(original, false));
        tempBlocks.clear();
        bots.forEach(Entity::remove);
        bots.clear();
        for (Player hidden : plugin.game.players()) reveal(hidden);
        data.clear();
    }

    // ---------- building blocks for abilities ----------
    private List<Player> enemies(Player caster, Location at, double radius) {
        List<Player> out = new ArrayList<>();
        for (Player p : at.getWorld().getPlayers())
            if (plugin.game.hostile(caster, p) && p.getLocation().distanceSquared(at) <= radius * radius) out.add(p);
        return out;
    }

    private void hurt(Player caster, Entity target, double amount) {
        if (!plugin.game.hostile(caster, target)) return;
        abilityDamage = true;
        try {
            ((LivingEntity) target).damage(amount, caster);
        } finally {
            abilityDamage = false;
        }
        charge(caster, amount * 1.2);
    }

    /** Area damage that also counts against the enemy core. */
    private void blast(Player caster, Location at, double radius, double damage, double coreDamage,
                       Consumer<LivingEntity> extra) {
        for (Entity e : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (!plugin.game.hostile(caster, e)) continue;
            hurt(caster, e, damage);
            if (extra != null) extra.accept((LivingEntity) e);
        }
        plugin.game.hitCore(caster, at, coreDamage);
    }

    /** A travelling particle projectile that stops at walls, and at the first enemy unless piercing. */
    private void bolt(Player caster, Vector direction, Particle particle, int range, double speed,
                      double damage, boolean pierce, Consumer<Location> onImpact) {
        Location pos = caster.getEyeLocation();
        Vector step = direction.clone().normalize().multiply(0.5);
        Set<Entity> hit = new HashSet<>();
        run(new BukkitRunnable() {
            double travelled;
            boolean coreDone;

            @Override
            public void run() {
                for (int i = 0; i < speed * 2; i++) {
                    pos.add(step);
                    travelled += 0.5;
                    pos.getWorld().spawnParticle(particle, pos, 1, 0, 0, 0, 0);
                    boolean struck = false;
                    for (Entity e : pos.getWorld().getNearbyEntities(pos, 0.8, 0.9, 0.8)) {
                        if (plugin.game.hostile(caster, e) && hit.add(e)) {
                            hurt(caster, e, damage);
                            struck = true;
                        }
                    }
                    if (!coreDone) coreDone = plugin.game.hitCore(caster, pos, damage * 2);
                    boolean core = coreDone && !pierce;
                    if (core || (struck && !pierce) || pos.getBlock().getType().isSolid() || travelled >= range) {
                        if (onImpact != null) onImpact.accept(pos);
                        finish(this);
                        return;
                    }
                }
            }
        }, 0, 1);
    }

    private void run(BukkitRunnable task, long delay, long period) {
        tasks.add(task);
        task.runTaskTimer(plugin, delay, period);
    }

    private void finish(BukkitRunnable task) {
        task.cancel();
        tasks.remove(task);
    }

    private void later(long delay, Runnable action) {
        run(new BukkitRunnable() {
            @Override
            public void run() {
                finish(this);
                action.run();
            }
        }, delay, 1);
    }

    private void temp(Block b, Material m, int durationTicks) {
        if (tempBlocks.containsKey(b) || b.getType() == Material.BEACON) return;
        tempBlocks.put(b, b.getBlockData());
        b.setType(m, false);
        later(durationTicks, () -> {
            BlockData original = tempBlocks.remove(b);
            if (original != null) b.setBlockData(original, false);
        });
    }

    private void ring(Location c, Particle particle, double radius) {
        for (int i = 0; i < 48; i++) {
            double a = i * Math.PI / 24;
            c.getWorld().spawnParticle(particle, c.clone().add(Math.cos(a) * radius, 0.3, Math.sin(a) * radius),
                    2, 0, 0.2, 0, 0.01);
        }
    }

    private Location aim(Player p, double range) {
        RayTraceResult hit = p.rayTraceBlocks(range);
        return hit != null ? hit.getHitPosition().toLocation(p.getWorld())
                : p.getEyeLocation().add(p.getLocation().getDirection().multiply(range));
    }

    private Player lookedAt(Player p, double range) {
        RayTraceResult hit = p.getWorld().rayTraceEntities(p.getEyeLocation(), p.getLocation().getDirection(),
                range, 0.6, e -> plugin.game.hostile(p, e) && e instanceof Player);
        return hit == null ? null : (Player) hit.getHitEntity();
    }

    private void lightning(Player caster, Location at, double damage) {
        at.getWorld().strikeLightningEffect(at);
        blast(caster, at, 3, damage, damage * 2, null);
    }

    private static void push(Entity e, Location from, double strength, double lift) {
        Vector v = e.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (v.lengthSquared() < 0.01) v = new Vector(1, 0, 0);
        e.setVelocity(v.normalize().multiply(strength).setY(lift));
    }

    private void leap(Player p, Data d, double forward, double up) {
        p.setVelocity(p.getLocation().getDirection().multiply(forward).setY(up));
        d.noFallUntil = System.currentTimeMillis() + 5000;
    }

    /** Runs the action once the player lands (or after three seconds). */
    private void onLanding(Player p, Runnable action) {
        run(new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!plugin.game.fighting(p)) finish(this);
                else if (++t > 60 || (t > 8 && p.getVelocity().getY() > -0.1
                        && p.getLocation().subtract(0, 0.3, 0).getBlock().getType().isSolid())) {
                    finish(this);
                    action.run();
                }
            }
        }, 1, 1);
    }

    // ---------- activation ----------
    private void usePrimary(Player p) {
        Data d = data(p);
        if (d == null || d.hero == Hero.HAWKEYE || !ready(p, d.primaryReady)) return;
        d.primaryReady = System.currentTimeMillis() + d.hero.cooldown * 1000L;
        Location at = p.getLocation();
        Vector look = at.getDirection();
        switch (d.hero) {
            case IRON -> bolt(p, look, Particle.END_ROD, 30, 3, 6, false, null);
            case THUNDER -> bolt(p, look, Particle.CRIT, 22, 1.5, 8, false, l -> lightning(p, l, 3));
            case SOLDIER -> {
                p.setVelocity(look.clone().multiply(0.8).setY(0.2));
                blast(p, at.clone().add(look.clone().multiply(2)), 2.5, 5, 10, e -> push(e, at, 1.6, 0.4));
            }
            case TITAN -> {
                leap(p, d, 1.2, 0.9);
                onLanding(p, () -> {
                    ring(p.getLocation(), Particle.EXPLOSION, 3);
                    blast(p, p.getLocation(), 4, 7, 15, e -> e.setVelocity(new Vector(0, 0.9, 0)));
                });
            }
            case WEB -> {
                RayTraceResult hit = p.rayTraceBlocks(35);
                if (hit == null) {
                    d.primaryReady = 0;
                    return;
                }
                Vector pull = hit.getHitPosition().subtract(at.toVector());
                p.setVelocity(pull.normalize().multiply(1.8).add(new Vector(0, 0.4, 0)));
                d.noFallUntil = System.currentTimeMillis() + 5000;
                Util.sound(at, "entity.fishing_bobber.throw", 1, 0.6f);
            }
            case MYSTIC -> {
                effect(p, PotionEffectType.RESISTANCE, 4, 2);
                ring(at.clone().add(0, 1, 0), Particle.FLAME, 1.4);
            }
            case CHAOS -> bolt(p, look, Particle.WITCH, 28, 2, 5, false,
                    l -> blast(p, l, 2, 1, 5, e -> effect(e, PotionEffectType.WITHER, 3, 0)));
            case WIDOW -> {
                Player t = lookedAt(p, 6);
                if (t == null) d.primaryReady = 0;
                else {
                    hurt(p, t, 5);
                    effect(t, PotionEffectType.SLOWNESS, 2, 5);
                    effect(t, PotionEffectType.WEAKNESS, 2, 1);
                    t.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, t.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.1);
                }
            }
            case PANTHER -> {
                Location front = at.clone().add(look.clone().multiply(2)).add(0, 1, 0);
                front.getWorld().spawnParticle(Particle.SWEEP_ATTACK, front, 6, 1, 0.3, 1, 0);
                blast(p, front, 2.8, 8, 16, null);
            }
            case SPEED -> {
                p.setVelocity(look.clone().multiply(2.2).setY(0.25));
                d.noFallUntil = System.currentTimeMillis() + 3000;
                Set<Entity> done = new HashSet<>();
                for (int i = 1; i <= 6; i++)
                    later(i, () -> {
                        for (Player e : enemies(p, p.getLocation(), 2))
                            if (done.add(e)) hurt(p, e, 6);
                    });
            }
            case ANT -> resize(p, 0.5);
            case STARLORD -> {
                d.alternate = !d.alternate;
                boolean fire = d.alternate;
                bolt(p, look, fire ? Particle.FLAME : Particle.SNOWFLAKE, 25, 2.5, 3, false, l -> {
                    for (Player e : enemies(p, l, 1.5)) {
                        if (fire) e.setFireTicks(60);
                        else effect(e, PotionEffectType.SLOWNESS, 2, 1);
                    }
                });
            }
            case SOLAR -> bolt(p, look, Particle.WAX_ON, 32, 4, 7, true, null);
            case WINTER -> {
                Player t = lookedAt(p, 4.5);
                if (t == null) d.primaryReady = 0;
                else {
                    hurt(p, t, 6);
                    push(t, at, 1.8, 0.5);
                }
            }
            case TERRA -> bolt(p, look, Particle.CAMPFIRE_COSY_SMOKE, 24, 1.5, 7, false,
                    l -> blast(p, l, 2.5, 2, 6, e -> push(e, l, 0.6, 0.5)));
            case FROST -> bolt(p, look, Particle.SNOWFLAKE, 28, 2, 6, false,
                    l -> blast(p, l, 2, 1, 5, e -> effect(e, PotionEffectType.SLOWNESS, 3, 2)));
            case FLAME -> bolt(p, look, Particle.FLAME, 25, 1.5, 5, false,
                    l -> blast(p, l, 2.5, 2, 6, e -> e.setFireTicks(80)));
            case DOOM -> bolt(p, look, Particle.SOUL_FIRE_FLAME, 30, 2, 7, false, null);
            case CAPTAIN -> bolt(p, look, Particle.FIREWORK, 30, 3, 6, false, l -> blast(p, l, 2, 2, 6, null));
            default -> { }
        }
        Util.sound(p.getLocation(), "entity.blaze.shoot", 0.5f, 1.4f);
    }

    private void useSecondary(Player p) {
        Data d = data(p);
        if (d == null || d.hero.secondary == null || !ready(p, d.secondaryReady)) return;
        d.secondaryReady = System.currentTimeMillis() + 8000;
        Location at = p.getLocation();
        Vector look = at.getDirection();
        switch (d.hero) {
            case IRON -> {
                leap(p, d, 1.5, 1.1);
                later(8, () -> {
                    p.setGliding(true);
                    p.setVelocity(p.getLocation().getDirection().multiply(1.6));
                });
            }
            case MYSTIC -> effect(p, PotionEffectType.LEVITATION, 2.5, 1);
            case CHAOS -> {
                for (Player e : enemies(p, at, 8))
                    if (look.angle(e.getLocation().toVector().subtract(at.toVector())) < 0.9) {
                        push(e, at, 1.7, 0.6);
                        hurt(p, e, 3);
                    }
            }
            case HAWKEYE -> {
                d.armed = true;
                Util.msg(p, "&cAnak panah letupan dipasang!");
            }
            case ANT -> resize(p, 1.6);
            case STARLORD -> leap(p, d, 0.9, 1.0);
            case SOLAR -> {
                effect(p, PotionEffectType.SPEED, 3, 2);
                effect(p, PotionEffectType.INVISIBILITY, 3, 0);
            }
            case TERRA -> {
                Vector forward = look.clone().setY(0).normalize();
                Vector side = new Vector(-forward.getZ(), 0, forward.getX());
                for (int w = -2; w <= 2; w++)
                    for (int h = 0; h < 3; h++) {
                        Block b = at.clone().add(forward.clone().multiply(3)).add(side.clone().multiply(w)).add(0, h, 0).getBlock();
                        if (b.getType().isAir()) temp(b, Material.COBBLESTONE, 120);
                    }
            }
            case FLAME -> {
                p.setVelocity(look.clone().multiply(1.8).setY(0.35));
                d.noFallUntil = System.currentTimeMillis() + 4000;
                ring(at, Particle.FLAME, 1.5);
            }
            case DOOM -> {
                effect(p, PotionEffectType.ABSORPTION, 5, 2);
                effect(p, PotionEffectType.RESISTANCE, 5, 1);
                ring(at.clone().add(0, 1, 0), Particle.HAPPY_VILLAGER, 1.5);
            }
            default -> { }
        }
    }

    private void useUltimate(Player p) {
        Data d = data(p);
        if (d == null || !plugin.game.fighting(p)) return;
        if (d.ult < 100) {
            p.sendActionBar(Util.c("&7Ultimate: &b" + (int) d.ult + "%"));
            return;
        }
        d.ult = 0;
        Location at = p.getLocation();
        Vector look = at.getDirection();
        for (Player o : plugin.game.players()) Util.msg(o, "&d" + p.getName() + " melepaskan &l" + d.hero.ultimate + "&d!");
        Util.sound(at, "entity.ender_dragon.growl", 1.5f, 1.3f);
        switch (d.hero) {
            case IRON -> {
                for (int i = 0; i < 8; i++)
                    later(i * 2L, () -> bolt(p, p.getLocation().getDirection(), Particle.END_ROD, 40, 8, 4, true, null));
            }
            case THUNDER -> {
                Location target = aim(p, 30);
                for (int i = 0; i < 5; i++)
                    later(i * 6L, () -> lightning(p, target.clone().add(Math.random() * 6 - 3, 0, Math.random() * 6 - 3), 7));
            }
            case SOLDIER -> ricochet(p);
            case TITAN -> {
                effect(p, PotionEffectType.ABSORPTION, 10, 3);
                ring(at, Particle.EXPLOSION, 4);
                ring(at, Particle.EXPLOSION, 7);
                blast(p, at, 8, 12, 40, e -> push(e, at, 1.5, 0.9));
            }
            case WEB -> {
                Location c = aim(p, 25);
                for (int x = -2; x <= 2; x++)
                    for (int z = -2; z <= 2; z++)
                        for (int y = 0; y < 2; y++) {
                            Block b = c.clone().add(x, y, z).getBlock();
                            if (b.getType().isAir()) temp(b, Material.COBWEB, 100);
                        }
                blast(p, c, 4, 5, 10, null);
            }
            case MYSTIC -> {
                Location pad = at.clone();
                for (int x = -1; x <= 1; x++)
                    for (int z = -1; z <= 1; z++)
                        temp(pad.clone().add(x, -1, z).getBlock(), Material.PURPLE_STAINED_GLASS, 160);
                for (Player e : enemies(p, at, 10)) effect(e, PotionEffectType.SLOWNESS, 6, 3);
                ring(at, Particle.REVERSE_PORTAL, 10);
                Util.msg(p, "&dPad cermin dibuka. Anda akan ditarik kembali dalam 6 saat.");
                later(120, () -> {
                    if (plugin.game.fighting(p)) p.teleport(pad);
                });
            }
            case CHAOS -> {
                for (int r = 2; r <= 10; r += 2) ring(at, Particle.WITCH, r);
                blast(p, at, 10, 12, 30, e -> effect(e, PotionEffectType.BLINDNESS, 4, 0));
            }
            case WIDOW -> {
                // hide the player and armour from enemies; a hit from stealth is critical
                for (Player e : enemies(p, at, 200)) e.hidePlayer(plugin, p);
                effect(p, PotionEffectType.INVISIBILITY, 8, 0);
                d.armed = true;
                later(160, () -> {
                    d.armed = false;
                    reveal(p);
                });
            }
            case HAWKEYE -> {
                for (int i = 0; i < 12; i++) {
                    Vector v = look.clone().add(new Vector(Math.random() - 0.5, Math.random() - 0.5, Math.random() - 0.5)
                            .multiply(0.35)).normalize().multiply(2.5);
                    Arrow a = p.launchProjectile(Arrow.class, v);
                    a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                }
            }
            case PANTHER -> {
                ring(at, Particle.WITCH, 3);
                ring(at, Particle.WITCH, 6);
                blast(p, at, 7, 13, 30, e -> push(e, at, 1.4, 0.6));
            }
            case SPEED -> {
                List<Player> near = enemies(p, at, 12);
                for (int i = 0; i < Math.min(3, near.size()); i++) {
                    Player e = near.get(i);
                    later(i * 8L, () -> {
                        if (!plugin.game.hostile(p, e)) return;
                        p.teleport(e.getLocation().subtract(e.getLocation().getDirection().setY(0)));
                        hurt(p, e, 9);
                    });
                }
                if (near.isEmpty()) d.ult = 100;
            }
            case ANT -> {
                resize(p, 3.0);
                later(30, () -> {
                    ring(p.getLocation(), Particle.EXPLOSION, 5);
                    blast(p, p.getLocation(), 6, 12, 35, e -> push(e, p.getLocation(), 1.2, 0.8));
                });
            }
            case STARLORD -> {
                Location c = aim(p, 20);
                for (int i = 0; i < 12; i++)
                    later(i * 4L, () -> {
                        ring(c, Particle.REVERSE_PORTAL, 4);
                        for (Player e : enemies(p, c, 9))
                            e.setVelocity(c.toVector().subtract(e.getLocation().toVector()).multiply(0.18));
                    });
                later(50, () -> {
                    c.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, c, 1);
                    blast(p, c, 5, 11, 25, null);
                });
            }
            case SOLAR -> {
                d.armed = true;
                Util.msg(p, "&eSerangan jarak dekat seterusnya akan menembusi zirah.");
            }
            case WINTER -> {
                effect(p, PotionEffectType.STRENGTH, 10, 0);
                effect(p, PotionEffectType.REGENERATION, 10, 1);
            }
            case TERRA -> {
                for (int r = 2; r <= 10; r += 2) ring(at, Particle.CAMPFIRE_COSY_SMOKE, r);
                blast(p, at, 10, 9, 30, e -> e.setVelocity(new Vector(0, 1.2, 0)));
            }
            case FROST -> {
                ring(at, Particle.SNOWFLAKE, 8);
                for (Player e : enemies(p, at, 8)) {
                    e.setFreezeTicks(200);
                    effect(e, PotionEffectType.SLOWNESS, 3, 10);
                    effect(e, PotionEffectType.MINING_FATIGUE, 3, 5);
                    hurt(p, e, 6);
                }
                plugin.game.hitCore(p, at, 25);
            }
            case FLAME -> {
                for (int r = 2; r <= 9; r++) ring(at, Particle.FLAME, r);
                at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 2);
                blast(p, at, 9, 11, 35, e -> e.setFireTicks(120));
            }
            case DOOM -> {
                for (int i = -1; i <= 1; i += 2) {
                    LivingEntity bot = (LivingEntity) p.getWorld().spawnEntity(at.clone().add(i * 2, 0, 0), EntityType.IRON_GOLEM);
                    bot.customName(Util.c(plugin.game.team(p).color + "Doombot"));
                    bot.addScoreboardTag("ic_bot_" + plugin.game.team(p).name());
                    bots.add(bot);
                    later(400, () -> {
                        bot.remove();
                        bots.remove(bot);
                    });
                }
                commandBots(p);
                for (Player e : enemies(p, at, 14)) lightning(p, e.getLocation(), 7);
            }
            case CAPTAIN -> {
                leap(p, d, 0.4, 1.4);
                later(15, () -> {
                    p.setVelocity(p.getLocation().getDirection().multiply(2.4));
                    d.noFallUntil = System.currentTimeMillis() + 5000;
                    p.getWorld().spawnParticle(Particle.FIREWORK, p.getLocation(), 60, 0.5, 0.5, 0.5, 0.2);
                    onLanding(p, () -> {
                        p.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, p.getLocation(), 3, 2, 1, 2, 0);
                        blast(p, p.getLocation(), 6, 13, 90, e -> push(e, p.getLocation(), 1.3, 0.7));
                    });
                });
            }
        }
    }

    private boolean ready(Player p, long readyAt) {
        if (!plugin.game.fighting(p)) return false;
        long left = readyAt - System.currentTimeMillis();
        if (left <= 0) return true;
        p.sendActionBar(Util.c("&cTunggu " + (left / 1000 + 1) + " saat"));
        return false;
    }

    private void resize(Player p, double scale) {
        Util.setAttr(p, "scale", scale);
        p.removePotionEffect(PotionEffectType.SPEED);
        p.removePotionEffect(PotionEffectType.STRENGTH);
        p.removePotionEffect(PotionEffectType.RESISTANCE);
        if (scale < 1) effect(p, PotionEffectType.SPEED, 6, 1);
        else {
            effect(p, PotionEffectType.STRENGTH, 6, 1);
            effect(p, PotionEffectType.RESISTANCE, 6, 1);
        }
        Data d = data(p);
        long until = System.currentTimeMillis() + 6000;
        d.passiveReady = until;
        later(120, () -> {
            if (d.passiveReady == until) Util.setAttr(p, "scale", 1);
        });
    }

    private void ricochet(Player p) {
        Set<Player> hit = new HashSet<>();
        Location from = p.getLocation();
        for (int i = 0; i < 4; i++) {
            Location origin = from;
            Player next = enemies(p, origin, 14).stream().filter(e -> !hit.contains(e))
                    .min((a, b) -> Double.compare(a.getLocation().distanceSquared(origin), b.getLocation().distanceSquared(origin)))
                    .orElse(null);
            if (next == null) break;
            hit.add(next);
            Location to = next.getLocation();
            later(i * 5L, () -> {
                Vector line = to.toVector().subtract(origin.toVector());
                for (double t = 0; t <= 1; t += 0.05)
                    to.getWorld().spawnParticle(Particle.CRIT, origin.clone().add(line.clone().multiply(t)).add(0, 1, 0), 2, 0, 0, 0, 0);
                hurt(p, next, 9);
                Util.sound(to, "item.shield.block", 1, 1.2f);
            });
            from = to;
        }
        if (hit.isEmpty()) data(p).ult = 100;
    }

    private void commandBots(Player owner) {
        for (Entity e : bots) {
            if (!(e instanceof org.bukkit.entity.Mob mob) || !e.isValid()) continue;
            if (!e.getScoreboardTags().contains("ic_bot_" + plugin.game.team(owner).name())) continue;
            List<Player> targets = enemies(owner, e.getLocation(), 30);
            if (!targets.isEmpty()) mob.setTarget(targets.get(0));
        }
    }

    private void reveal(Player p) {
        for (Player o : Bukkit.getOnlinePlayers()) o.showPlayer(plugin, p);
    }

    // ---------- events ----------
    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND
                || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        Player p = e.getPlayer();
        if (!plugin.game.fighting(p) || p.getInventory().getHeldItemSlot() != 0) return;
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            Data d = data(p);
            if (d != null && d.hero == Hero.HAWKEYE) e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
            else e.setCancelled(true);
        }
        activate(p);
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() == EquipmentSlot.HAND && plugin.game.fighting(p) && p.getInventory().getHeldItemSlot() == 0)
            activate(p);
    }

    private void activate(Player p) {
        if (p.isSneaking()) useUltimate(p);
        else usePrimary(p);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (!plugin.game.fighting(e.getPlayer())) return;
        e.setCancelled(true);
        useUltimate(e.getPlayer());
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (!plugin.game.fighting(e.getPlayer())) return;
        e.setCancelled(true);
        useSecondary(e.getPlayer());
    }

    @EventHandler
    public void onInventory(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && plugin.game.fighting(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent e) {
        Player attacker = null;
        if (e.getDamager() instanceof Player p) attacker = p;
        else if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p) attacker = p;
        if (attacker == null || !plugin.game.fighting(attacker)) return;
        // match players may only hurt enemies, guardians and enemy Doombots
        if (!plugin.game.hostile(attacker, e.getEntity())) {
            e.setCancelled(true);
            return;
        }
        if (abilityDamage) return;
        Data d = data(attacker);
        if (d == null) return;
        LivingEntity target = (LivingEntity) e.getEntity();
        if (e.getDamager() instanceof Player) {
            if (d.hero == Hero.THUNDER && d.passiveReady < System.currentTimeMillis()) {
                d.passiveReady = System.currentTimeMillis() + 4000;
                target.getWorld().strikeLightningEffect(target.getLocation());
                e.setDamage(e.getDamage() + 4);
            } else if (d.hero == Hero.WIDOW && d.armed) {
                d.armed = false;
                boolean behind = target.getLocation().getDirection().dot(attacker.getLocation().getDirection()) > 0.3;
                e.setDamage(e.getDamage() * (behind ? 3 : 2));
                attacker.removePotionEffect(PotionEffectType.INVISIBILITY);
                reveal(attacker);
            } else if (d.hero == Hero.SOLAR && d.armed) {
                d.armed = false;
                target.setHealth(Math.max(0.5, target.getHealth() - 10)); // ignores armour
            } else if (d.hero == Hero.CHAOS) {
                effect(target, PotionEffectType.WEAKNESS, 2, 0);
            }
        }
        charge(attacker, e.getFinalDamage() * 1.2);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !plugin.game.teams.containsKey(p.getUniqueId())) return;
        Data d = data(p);
        if (plugin.game.isInvulnerable(p)) e.setCancelled(true);
        else if (e.getCause() == EntityDamageEvent.DamageCause.FALL && d != null
                && (d.hero == Hero.WEB || d.noFallUntil > System.currentTimeMillis())) e.setCancelled(true);
    }

    @EventHandler
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !plugin.game.fighting(p)) return;
        Data d = data(p);
        if (d != null && d.hero == Hero.HAWKEYE && d.armed) {
            d.armed = false;
            e.getProjectile().addScoreboardTag("ic_explosive");
        }
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player p) || !plugin.game.fighting(p)) return;
        Location at = e.getEntity().getLocation();
        if (e.getEntity().getScoreboardTags().contains("ic_explosive")) {
            at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
            Util.sound(at, "entity.generic.explode", 1.5f, 1.2f);
            blast(p, at, 3.5, 9, 20, null);
        } else if (e.getHitBlock() != null) {
            plugin.game.hitCore(p, at, 6);
        }
    }
}
