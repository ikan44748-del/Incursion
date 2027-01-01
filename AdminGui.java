package com.incursionclash;

import java.util.Arrays;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class AdminGui implements Listener {
    private static final class Menu implements InventoryHolder {
        final boolean heroes;
        Inventory inventory;

        Menu(boolean heroes) {
            this.heroes = heroes;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final IncursionClash plugin;

    AdminGui(IncursionClash plugin) {
        this.plugin = plugin;
    }

    private static ItemStack icon(Material m, String name, String... lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        meta.displayName(Util.c(name));
        meta.lore(Arrays.stream(lore).map(Util::c).toList());
        i.setItemMeta(meta);
        return i;
    }

    void openMain(Player p) {
        Menu menu = new Menu(false);
        Inventory inv = Bukkit.createInventory(menu, 45, Util.c("&5&lPANEL KAWALAN INCURSION"));
        menu.inventory = inv;
        Material[] frame = {Material.BLUE_STAINED_GLASS_PANE, Material.PURPLE_STAINED_GLASS_PANE,
                Material.RED_STAINED_GLASS_PANE};
        for (int i = 0; i < 45; i++)
            if (i < 9 || i >= 36 || i % 9 == 0 || i % 9 == 8) inv.setItem(i, icon(frame[i % 3], " "));
        inv.setItem(10, icon(Material.EMERALD_BLOCK, "&a&lMula Perlawanan (+ Intro Sinematik)", "&7Intro 15 saat & 20 hero rawak", "&fPemain menunggu: " + plugin.game.queue.size() + "/20"));
        inv.setItem(11, icon(Material.REDSTONE_BLOCK, "&c&lTamat & Letupkan Dunia Kalah", "&7Teras paling lemah akan musnah"));
        inv.setItem(13, icon(Material.BEACON, "&d&lBina Peta Kota Hancur (220x120)", "&7Dibina di hadapan anda (arah timur)"));
        inv.setItem(14, icon(Material.BARRIER, "&4&lPadam Peta (Undo)", "&7Pulihkan rupa bumi asal"));
        inv.setItem(16, icon(Material.CLOCK, "&e&lUbah Masa Perlawanan", "&fSekarang: " + plugin.game.minutes + " minit"));
        inv.setItem(19, icon(Material.LEVER, "&e&lMod Ujian Admin (1v1 / Solo)",
                plugin.game.testMode ? "&aAKTIF" : "&cTIDAK AKTIF"));
        inv.setItem(21, icon(Material.NETHER_STAR, "&6&lPilih / Tukar Kuasa Hero (20 Kuasa)", "&7Hanya semasa perlawanan"));
        inv.setItem(23, icon(Material.BLAZE_POWDER, "&b&lCaj Penuh Ultimate (100%)", "&7Set semula semua cooldown"));
        inv.setItem(25, icon(Material.SPYGLASS, "&d&lPratonton Kamera Sinematik", "&7Jelajah 15 saat"));
        inv.setItem(28, icon(Material.OBSIDIAN, "&5&lAktifkan Fasa Keruntuhan Peta", "&7Untuk ujian"));
        inv.setItem(40, icon(Material.COMPASS, "&f&lSet Lobi Utama", "&7Simpan lokasi anda"));
        p.openInventory(inv);
    }

    private void openHeroes(Player p) {
        Menu menu = new Menu(true);
        Inventory inv = Bukkit.createInventory(menu, 27, Util.c("&6&lPILIH KUASA HERO"));
        menu.inventory = inv;
        for (Hero h : Hero.values())
            inv.setItem(h.ordinal(), icon(h.weapon, "&6&l" + h.title, "&7" + h.epithet, "&aPasif: &f" + h.passive,
                    "&eKanan: &f" + h.primary, "&bF: &f" + (h.secondary == null ? "-" : h.secondary),
                    "&dUltimate: &f" + h.ultimate));
        p.openInventory(inv);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("incursion.admin")
                || e.getClickedInventory() != menu.inventory) return;
        int slot = e.getSlot();
        // act next tick: closing or opening inventories inside a click event is unsafe
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (menu.heroes) {
                if (slot < Hero.values().length) pickHero(p, Hero.values()[slot]);
                return;
            }
            switch (slot) {
                case 10 -> { p.closeInventory(); plugin.game.start(p); }
                case 11 -> { p.closeInventory(); plugin.game.forceEnd(p); }
                case 13 -> { p.closeInventory(); plugin.map.build(p); }
                case 14 -> { p.closeInventory(); plugin.map.undo(p); }
                case 16 -> {
                    if (plugin.game.state == GameManager.State.IDLE)
                        plugin.game.minutes = plugin.game.minutes >= 20 ? 10 : plugin.game.minutes + 5;
                    openMain(p);
                }
                case 19 -> {
                    plugin.game.testMode = !plugin.game.testMode;
                    openMain(p);
                }
                case 21 -> openHeroes(p);
                case 23 -> {
                    plugin.heroes.fillUltimate(p);
                    Util.msg(p, "&bUltimate dicaj penuh.");
                }
                case 25 -> { p.closeInventory(); plugin.cinematic.preview(p); }
                case 28 -> { p.closeInventory(); plugin.game.startDecay(); }
                case 40 -> { p.closeInventory(); plugin.game.setLobby(p); }
                default -> { }
            }
        });
    }

    private void pickHero(Player p, Hero h) {
        p.closeInventory();
        if (!plugin.game.testMode || !plugin.game.fighting(p)) {
            Util.msg(p, "&cHidupkan Mod Ujian dan mulakan perlawanan dahulu.");
            return;
        }
        plugin.heroes.choose(p, h);
    }
}
