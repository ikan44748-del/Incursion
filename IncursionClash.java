package com.incursionclash;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class IncursionClash extends JavaPlugin implements TabCompleter {
    MapManager map;
    GameManager game;
    HeroManager heroes;
    CinematicManager cinematic;
    AdminGui gui;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        map = new MapManager(this);
        game = new GameManager(this);
        heroes = new HeroManager(this);
        cinematic = new CinematicManager(this);
        gui = new AdminGui(this);
        getServer().getPluginManager().registerEvents(game, this);
        getServer().getPluginManager().registerEvents(heroes, this);
        getServer().getPluginManager().registerEvents(gui, this);
        getCommand("incursion").setTabCompleter(this);
    }

    @Override
    public void onDisable() {
        if (cinematic != null) cinematic.cancelAll();
        if (game != null) game.shutdown();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Arahan ini hanya untuk pemain.");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase();
        if (sub.equals("skip")) {
            cinematic.skip(p);
            return true;
        }
        if (sub.equals("cinematic")) {
            cinematic.preview(p);
            return true;
        }
        if (sub.equals("join")) {
            game.join(p);
            return true;
        }
        if (sub.equals("leave")) {
            game.leave(p);
            return true;
        }
        if (!p.hasPermission("incursion.admin")) {
            Util.msg(p, "&cAnda tiada kebenaran, wira.");
            return true;
        }
        switch (sub) {
            case "admin" -> gui.openMain(p);
            case "start" -> game.start(p);
            case "stop" -> game.forceEnd(p);
            case "buildmap" -> map.build(p);
            case "undomap" -> map.undo(p);
            case "setlobby" -> game.setLobby(p);
            default -> Util.msg(p, "&e/incursion <join|leave|admin|start|stop|cinematic|skip|buildmap|undomap|setlobby>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] args) {
        if (args.length != 1) return List.of();
        return List.of("join", "leave", "admin", "start", "stop", "cinematic", "skip", "buildmap", "undomap", "setlobby")
                .stream().filter(x -> x.startsWith(args[0].toLowerCase())).toList();
    }
}
