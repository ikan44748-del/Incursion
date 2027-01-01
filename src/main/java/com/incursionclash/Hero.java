package com.incursionclash;

import org.bukkit.Color;
import org.bukkit.Material;

/** The 20 heroes. secondary == null means the hero has no F-key skill. */
enum Hero {
    IRON("Iron Striker", "Perisai Teknologi", Material.BLAZE_ROD, Color.fromRGB(180, 30, 30),
            "Sayap elytra", "Sinar Repulsor", 3, "Pendorong Jet", "Unibeam"),
    THUNDER("Thunder God", "Tukul Ribut", Material.IRON_AXE, Color.fromRGB(40, 60, 140),
            "Kapak memanggil petir", "Baling Tukul", 5, null, "Guruh Bifrost"),
    SOLDIER("Super Soldier", "Perisai Vibranium", Material.IRON_SWORD, Color.fromRGB(30, 60, 160),
            "Resistance I", "Hentakan Perisai", 6, null, "Lantunan Perisai"),
    TITAN("Gamma Titan", "Gergasi Hijau", Material.SLIME_BALL, Color.fromRGB(60, 150, 40),
            "18 hati + Strength I", "Lompatan Hentam", 8, null, "Hentaman Gamma"),
    WEB("Web Slinger", "Akrobat Sesawang", Material.STRING, Color.fromRGB(200, 20, 40),
            "Jump II, tiada kecederaan jatuh", "Ayunan Sesawang", 3, null, "Perangkap Sesawang"),
    MYSTIC("Mystic Sorcerer", "Penjaga Masa", Material.AMETHYST_SHARD, Color.fromRGB(150, 40, 40),
            "Jatuh perlahan", "Perisai Eldritch", 10, "Apungan", "Dimensi Cermin"),
    CHAOS("Scarlet Chaos", "Ahli Sihir Kekacauan", Material.REDSTONE, Color.fromRGB(140, 0, 30),
            "Bolt sihir melemahkan", "Bolt Hex", 2, "Tolakan Telekinesis", "Gelombang Realiti"),
    WIDOW("Shadow Widow", "Perisik Bayang", Material.IRON_SWORD, Color.fromRGB(20, 20, 20),
            "Speed II", "Sengatan Widow", 7, null, "Serang Hendap"),
    HAWKEYE("Master Hawkeye", "Pemanah Agung", Material.BOW, Color.fromRGB(80, 30, 110),
            "Busur Power III", "Tiada (tarik busur)", 8, "Anak Panah Letupan", "Hujan Panah"),
    PANTHER("Panther King", "Sut Kinetik", Material.NETHERITE_SWORD, Color.fromRGB(25, 20, 45),
            "Speed I + penglihatan malam", "Tetakan Kinetik", 5, null, "Gelombang Kinetik"),
    SPEED("Speedster", "Kilat Perak", Material.FEATHER, Color.fromRGB(180, 190, 200),
            "Speed III kekal", "Pecutan Serang", 4, null, "Kabur Masa"),
    ANT("Ant-Hero", "Pengubah Saiz", Material.RABBIT_FOOT, Color.fromRGB(170, 20, 20),
            "Saiz boleh diubah", "Kecil", 8, "Gergasi", "Pijakan Raksasa"),
    STARLORD("Cosmic Star-Lord", "Pistol Unsur", Material.FLINT_AND_STEEL, Color.fromRGB(120, 60, 30),
            "Tembakan api dan ais bergilir", "Blaster Berkembar", 1, "But Jet", "Periuk Api Graviti"),
    SOLAR("Solar Vision", "Android Suria", Material.SUNFLOWER, Color.fromRGB(40, 140, 90),
            "Badan sintetik", "Sinar Dahi", 4, "Tembus Fasa", "Hentaman Padat"),
    WINTER("Winter Assassin", "Lengan Bionik", Material.DIAMOND_SWORD, Color.fromRGB(70, 70, 80),
            "Pedang Sharpness II + crossbow", "Tumbukan Bionik", 6, null, "Mod Taktikal"),
    TERRA("Earth Shaker", "Penggegar Bumi", Material.BRICK, Color.fromRGB(150, 120, 60),
            "Kawalan batu", "Lontaran Batu", 3, "Tembok Batu", "Gempa Bumi"),
    FROST("Frost Giant", "Raksasa Fros", Material.PRISMARINE_SHARD, Color.fromRGB(110, 190, 230),
            "Aura sejuk & jejak ais", "Pancang Ais", 3, null, "Sifar Mutlak"),
    FLAME("Flame Torch", "Obor Manusia", Material.BLAZE_POWDER, Color.fromRGB(240, 120, 20),
            "Kebal api", "Bebola Api", 2, "Pecutan Api", "Supernova"),
    DOOM("Doomsday Lord", "Penguasa Kiamat", Material.STICK, Color.fromRGB(20, 100, 40),
            "Zirah besi-zamrud", "Bolt Plasma", 3, "Medan Daya", "Incursion Doom"),
    CAPTAIN("Star Captain", "Tenaga Kosmik", Material.NETHER_STAR, Color.fromRGB(30, 40, 150),
            "Hati Absorption", "Letupan Foton", 3, null, "Meteor Binari");

    final String title, epithet, passive, primary, secondary, ultimate;
    final Material weapon;
    final Color color;
    final int cooldown;

    Hero(String title, String epithet, Material weapon, Color color, String passive,
         String primary, int cooldown, String secondary, String ultimate) {
        this.title = title;
        this.epithet = epithet;
        this.weapon = weapon;
        this.color = color;
        this.passive = passive;
        this.primary = primary;
        this.cooldown = cooldown;
        this.secondary = secondary;
        this.ultimate = ultimate;
    }
}
