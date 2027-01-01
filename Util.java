package com.incursionclash;

import java.time.Duration;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/** Helpers. Sounds and attributes are looked up by key so one jar works across 1.20.5+ and 1.21+. */
final class Util {
    private Util() {}

    static Component c(String s) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(s)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    static void msg(Player p, String s) {
        p.sendMessage(c("&5[&dIncursion&5] &r" + s));
    }

    static void broadcast(String s) {
        Bukkit.broadcast(c("&5[&dIncursion&5] &r" + s));
    }

    static void title(Player p, String main, String sub, int stayTicks) {
        p.showTitle(Title.title(c(main), c(sub), Title.Times.times(
                Duration.ofMillis(250), Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(400))));
    }

    static void sound(Player p, String key, float pitch) {
        p.playSound(p.getLocation(), key, 1f, pitch);
    }

    static void sound(Location at, String key, float volume, float pitch) {
        at.getWorld().playSound(at, key, volume, pitch);
    }

    private static AttributeInstance attr(LivingEntity e, String name) {
        // 1.21.3+ uses "max_health"; older versions use "generic.max_health"
        Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(name));
        if (a == null) a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("generic." + name));
        return a == null ? null : e.getAttribute(a);
    }

    static void setAttr(LivingEntity e, String name, double value) {
        AttributeInstance i = attr(e, name);
        if (i != null) i.setBaseValue(value);
    }

    static double maxHealth(LivingEntity e) {
        AttributeInstance i = attr(e, "max_health");
        return i == null ? 20 : i.getValue();
    }
}
