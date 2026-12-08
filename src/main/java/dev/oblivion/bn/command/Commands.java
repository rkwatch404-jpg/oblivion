package dev.oblivion.bn.command;

import dev.oblivion.bn.OblivionPlugin;
import dev.oblivion.bn.identity.Names;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public final class Commands implements CommandExecutor, TabCompleter {
    private final OblivionPlugin plugin;
    private static final class Usage extends IllegalArgumentException {
        Usage(String usage) { super(usage); }
    }
    public Commands(OblivionPlugin plugin) { this.plugin = plugin; }
    private String sub(String[] args, String fallback) { return args.length == 0 ? fallback : args[0].toLowerCase(Locale.ROOT); }
    private void need(String[] args, int amount, String usage) { if (args.length < amount) throw new Usage(usage); }
    private String tail(String[] args, int start) { return String.join(" ", Arrays.copyOfRange(args, start, args.length)); }

    private String permission(String root, String[] args) {
        return switch (root) {
            case "oblivion" -> "oblivion.command." + sub(args, "status");
            case "immortal" -> "oblivion.immortal." + sub(args, "list");
            case "nick", "skin" -> "oblivion." + root + "." + sub(args, "random");
            case "scene" -> "oblivion.scene." + sub(args, "list");
            case "tabspoof" -> "oblivion.tabspoof." + (List.of("off", "refresh").contains(sub(args, "set")) ? sub(args, "set") : "set");
            case "fakedeath" -> args.length > 0 && args[0].equalsIgnoreCase("random") ? "oblivion.fakedeath.random" : "oblivion.fakedeath";
            default -> "oblivion." + root;
        };
    }

    private String module(String root) {
        return switch (root) {
            case "oblivion", "tabspoof" -> "";
            case "immortal", "god" -> "immortal";
            case "nick", "skin" -> "identity";
            case "fakedeath", "fakejoin", "fakeleave", "fakechat", "broadcastas", "fakeadvancement", "fakeban", "fakeop" -> "events";
            default -> "cinema";
        };
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String root = command.getName().toLowerCase(Locale.ROOT);
        String permission = permission(root, args);
        if (!sender.hasPermission(permission)) { plugin.messages.send(sender, "no-permission", Map.of("permission", permission)); return true; }
        String module = module(root);
        if (!module.isEmpty() && !plugin.module(module)) { plugin.messages.send(sender, "disabled"); return true; }
        try {
            switch (root) {
                case "oblivion" -> oblivion(sender, args);
                case "immortal" -> immortal(sender, args);
                case "nick" -> nick(sender, args);
                case "skin" -> skin(sender, args);
                case "tabspoof" -> tabspoof(sender, args);
                case "fakedeath" -> fakeDeath(sender, args);
                case "fakejoin", "fakeleave", "fakeban", "fakeop" -> {
                    need(args, 1, "/" + root + " <name>");
                    String key = switch (root) { case "fakejoin" -> "join"; case "fakeleave" -> "quit"; case "fakeban" -> "fake-ban"; default -> "fake-op"; };
                    Bukkit.broadcast(plugin.messages.render(key, Map.of("player", display(args[0]))));
                }
                case "fakechat", "broadcastas", "fakeadvancement" -> {
                    need(args, 2, "/" + root + " <name> <message>");
                    String key = root.equals("fakechat") ? "fake-chat" : root.equals("broadcastas") ? "broadcast-as" : "fake-advancement";
                    Bukkit.broadcast(plugin.messages.render(key, Map.of("player", display(args[0]), "message", tail(args, 1))));
                }
                case "freeze", "unfreeze", "freezeall", "unfreezeall" -> {
                    boolean all = root.endsWith("all"), frozen = !root.startsWith("un");
                    if (!all) need(args, 1, "/" + root + " <name|all>");
                    for (Player player : targets(all ? "all" : args[0])) plugin.cinema.freeze(player, frozen);
                    done(sender, frozen ? "freeze" : "unfreeze");
                }
                case "vanish" -> { Player player = self(sender); plugin.cinema.vanish(player, !plugin.cinema.vanished(player)); done(sender, "vanish=" + plugin.cinema.vanished(player)); }
                case "camera" -> { plugin.cinema.camera(self(sender)); done(sender, "camera"); }
                case "god" -> {
                    Player player = args.length == 0 ? self(sender) : online(args[0]);
                    UUID id = player.getUniqueId(); boolean state = !plugin.store.data.getBoolean(plugin.store.path(id) + ".immortal");
                    plugin.store.data.set(plugin.store.path(id) + ".immortal", state); plugin.store.changed(); done(sender, "immortal=" + state);
                }
                case "fly" -> {
                    Player player = args.length == 0 ? self(sender) : online(args[0]); boolean enabled = !player.getAllowFlight();
                    if (!enabled && player.isFlying()) player.setFlying(false);
                    player.setAllowFlight(enabled); plugin.store.data.set(plugin.store.path(player.getUniqueId()) + ".fly", enabled); plugin.store.changed(); done(sender, "fly=" + enabled);
                }
                case "speed" -> {
                    need(args, 1, "/speed <0.01-1> [name]");
                    float speed = Float.parseFloat(args[0]); if (!Float.isFinite(speed) || speed < .01f || speed > 1f) throw new IllegalArgumentException("Speed must be 0.01-1");
                    Player player = args.length > 1 ? online(args[1]) : self(sender); player.setFlySpeed(speed);
                    plugin.store.data.set(plugin.store.path(player.getUniqueId()) + ".fly-speed", speed); plugin.store.changed(); done(sender, "speed=" + speed);
                }
                case "lightning" -> { need(args, 1, "/lightning <name>"); Player target = online(args[0]); target.getWorld().strikeLightningEffect(target.getLocation()); done(sender, "lightning"); }
                case "title" -> {
                    need(args, 1, "/title <title> | <subtitle>");
                    String[] texts = tail(args, 0).split("\\|", 2);
                    Title title = Title.title(plugin.messages.raw(texts[0].trim(), Map.of()), plugin.messages.raw(texts.length > 1 ? texts[1].trim() : "", Map.of()), Title.Times.times(
                        Duration.ofMillis(Math.max(0, plugin.getConfig().getLong("deathban.effects.title-fade-in", 10)) * 50),
                        Duration.ofMillis(Math.max(0, plugin.getConfig().getLong("deathban.effects.title-stay", 50)) * 50),
                        Duration.ofMillis(Math.max(0, plugin.getConfig().getLong("deathban.effects.title-fade-out", 15)) * 50)));
                    Bukkit.getOnlinePlayers().forEach(player -> player.showTitle(title)); done(sender, "title");
                }
                case "scene" -> {
                    String sub = sub(args, "list");
                    if (sub.equals("list")) list(sender, "Scenes", plugin.cinema.scenes());
                    else if (sub.equals("save")) { need(args, 2, "/scene save <name>"); plugin.cinema.saveScene(args[1]); done(sender, "scene saved: " + args[1]); }
                    else if (sub.equals("load")) { need(args, 2, "/scene load <name>"); done(sender, "scene teleports queued: " + plugin.cinema.loadScene(args[1])); }
                    else throw new Usage("/scene <save|load|list> [name]");
                }
                case "timeset" -> {
                    need(args, 1, "/timeset <day|noon|sunset|night>");
                    Long time = Map.of("day", 1000L, "noon", 6000L, "sunset", 12000L, "night", 18000L).get(args[0].toLowerCase(Locale.ROOT));
                    if (time == null) throw new IllegalArgumentException("Unknown time preset");
                    Bukkit.getWorlds().forEach(world -> world.setTime(time)); done(sender, "time=" + args[0]);
                }
                case "weather" -> {
                    need(args, 1, "/weather <clear|rain|thunder>"); String weather = args[0].toLowerCase(Locale.ROOT);
                    if (!List.of("clear", "rain", "thunder").contains(weather)) throw new IllegalArgumentException("Unknown weather");
                    for (World world : Bukkit.getWorlds()) { world.setStorm(!weather.equals("clear")); world.setThundering(weather.equals("thunder")); world.setWeatherDuration(12000); if (weather.equals("clear")) world.setClearWeatherDuration(12000); }
                    done(sender, "weather=" + weather);
                }
                default -> throw new IllegalArgumentException("Unknown command");
            }
            if (plugin.getConfig().getBoolean("logging.admin-actions", true)) plugin.store.append("admin-actions.log", Instant.now() + " | " + sender.getName() + " | /" + label + " " + tail(args, 0));
        } catch (Usage exception) { plugin.messages.send(sender, "usage", Map.of("usage", exception.getMessage())); }
        catch (IllegalArgumentException exception) { plugin.messages.send(sender, "error", Map.of("error", Objects.toString(exception.getMessage(), "Invalid argument"))); }
        catch (Exception exception) {
            plugin.getLogger().log(Level.SEVERE, "Command failed: " + root, exception);
            plugin.messages.send(sender, "error", Map.of("error", "Internal error; see server log"));
        }
        return true;
    }

    private void oblivion(CommandSender sender, String[] args) {
        switch (sub(args, "status")) {
            case "reload" -> { plugin.reloadSettings(); plugin.messages.send(sender, "reloaded"); }
            case "toggle" -> { plugin.life.toggle(); done(sender, "deathban=" + plugin.life.enabled()); }
            case "status" -> plugin.messages.send(sender, "status", Map.of("enabled", String.valueOf(plugin.life.enabled()), "alive", String.valueOf(plugin.store.aliveCount()), "banned", String.valueOf(plugin.store.bannedCount())));
            case "unban" -> { need(args, 2, "/oblivion unban <name>"); UUID id = known(args[1]); plugin.life.unban(id); done(sender, "unban " + plugin.profiles.original(id)); }
            case "banlist" -> list(sender, "Death-banned", plugin.store.views().values().stream().filter(view -> view.banned()).map(view -> view.name()).sorted().toList());
            case "stats" -> {
                if (args.length > 1) {
                    UUID id = known(args[1]); var view = plugin.store.view(id);
                    plugin.messages.send(sender, "stats", Map.of("player", view.name(), "deaths", String.valueOf(view.deaths()), "lives", view.banned() ? "0" : "1"));
                } else plugin.messages.send(sender, "stats", Map.of("player", "Server", "deaths", String.valueOf(plugin.store.views().values().stream().mapToInt(view -> view.deaths()).sum()), "lives", String.valueOf(plugin.store.aliveCount())));
            }
            default -> throw new Usage("/oblivion <reload|unban|banlist|toggle|status|stats>");
        }
    }

    private void immortal(CommandSender sender, String[] args) {
        String sub = sub(args, "list");
        if (sub.equals("list")) { list(sender, "Immortal", plugin.store.views().values().stream().filter(view -> view.immortal()).map(view -> view.name()).sorted().toList()); return; }
        need(args, 2, "/immortal <set|remove|check> <name>"); UUID id = known(args[1]);
        if (sub.equals("check")) { plugin.messages.send(sender, "immortal-check", Map.of("player", plugin.profiles.original(id), "state", String.valueOf(plugin.store.data.getBoolean(plugin.store.path(id) + ".immortal")))); return; }
        if (!List.of("set", "remove").contains(sub)) throw new Usage("/immortal <set|remove|list|check> [name]");
        plugin.store.data.set(plugin.store.path(id) + ".immortal", sub.equals("set")); plugin.store.changed(); done(sender, "immortal " + sub + " " + plugin.profiles.original(id));
    }

    private void nick(CommandSender sender, String[] args) {
        need(args, 2, "/nick <random|set|reset> <name|all> [nickname|style]");
        String sub = sub(args, "random");
        if (sub.equals("set")) { need(args, 3, "/nick set <name> <nickname>"); plugin.profiles.setNick(known(args[1]), args[2]); }
        else if (sub.equals("reset")) {
            if (args[1].equalsIgnoreCase("all")) { for (UUID id : plugin.store.views().keySet()) plugin.profiles.setNick(id, ""); }
            else plugin.profiles.setNick(known(args[1]), "");
        } else if (sub.equals("random")) {
            String style = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : plugin.getConfig().getString("identity.default-style", "null");
            if (args[1].equalsIgnoreCase("all")) for (Player target : Bukkit.getOnlinePlayers()) plugin.profiles.setNick(target.getUniqueId(), Names.generate(plugin, style, plugin.profiles.reserved(target.getUniqueId())));
            else { UUID id = known(args[1]); plugin.profiles.setNick(id, Names.generate(plugin, style, plugin.profiles.reserved(id))); }
        } else throw new Usage("/nick <random|set|reset> <name|all>");
        done(sender, "nick " + sub);
    }

    private void skin(CommandSender sender, String[] args) {
        need(args, 2, "/skin <random|set|reset> <name|all> [account|preset]"); String sub = sub(args, "random");
        if (sub.equals("set")) { need(args, 3, "/skin set <name> <account|preset>"); plugin.skins.apply(online(args[1]), args[2], sender); return; }
        if (sub.equals("reset")) { for (Player target : targets(args[1])) plugin.profiles.resetSkin(target); done(sender, "skin reset"); return; }
        if (!sub.equals("random")) throw new Usage("/skin <random|set|reset> <name|all>");
        List<String> pool = plugin.getConfig().getStringList("skins.pool"); if (pool.isEmpty()) throw new IllegalArgumentException("skins.pool is empty");
        for (Player target : targets(args[1])) plugin.skins.apply(target, pool.get(ThreadLocalRandom.current().nextInt(pool.size())), sender);
    }

    private void tabspoof(CommandSender sender, String[] args) {
        need(args, 1, "/tabspoof <1-1000|set|off|refresh> [count|style]");
        String sub = sub(args, "set"), style = plugin.getConfig().getString("tabspoof.style", "null");
        if (sub.equals("off")) plugin.packets.configure(0, style);
        else if (sub.equals("refresh")) plugin.packets.configure(plugin.packets.count(), style);
        else {
            int index = sub.equals("set") ? 1 : 0; need(args, index + 1, "/tabspoof set <1-1000>");
            int count = Integer.parseInt(args[index]); if (count < 1 || count > 1000) throw new IllegalArgumentException("Count must be 1-1000");
            if (args.length > index + 1) style = args[index + 1].toLowerCase(Locale.ROOT);
            plugin.packets.configure(count, style);
        }
        done(sender, "tabspoof=" + plugin.packets.count());
    }

    private void fakeDeath(CommandSender sender, String[] args) {
        need(args, 1, "/fakedeath <name|random> [cause|style] [count]");
        Location origin = sender instanceof Player player ? player.getLocation() : Bukkit.getWorlds().getFirst().getSpawnLocation();
        if (args[0].equalsIgnoreCase("random")) {
            String style = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "null";
            int amount = args.length > 2 ? Integer.parseInt(args[2]) : 1;
            int maximum = Math.max(1, Math.min(100, plugin.getConfig().getInt("events.max-random-deaths", 100)));
            if (amount < 1 || amount > maximum) throw new IllegalArgumentException("Amount must be 1-" + maximum);
            Set<String> reserved = plugin.profiles.reserved(null);
            List<String> names = new ArrayList<>(); for (int i = 0; i < amount; i++) names.add(Names.generate(plugin, style, reserved));
            long interval = Math.max(2, plugin.getConfig().getLong("events.interval-ticks", 5));
            for (int i = 0; i < names.size(); i++) { String name = names.get(i); Bukkit.getScheduler().runTaskLater(plugin, () -> { if (plugin.module("events")) plugin.life.fake(name, null, origin, "Zombie"); }, i * interval); }
        } else {
            Player target = plugin.profiles.resolve(args[0]);
            plugin.life.fake(display(args[0]), args.length > 1 ? args[1] : null, target == null ? origin : target.getLocation(), sender instanceof Player player ? plugin.profiles.display(player.getUniqueId()) : "Zombie");
        }
    }

    private Player self(CommandSender sender) { if (sender instanceof Player player) return player; throw new IllegalArgumentException("This command requires an in-game player"); }
    private Player online(String name) { Player player = plugin.profiles.resolve(name); if (player == null) throw new IllegalArgumentException("Player is not online: " + name); return player; }
    private UUID known(String name) { Player player = plugin.profiles.resolve(name); if (player != null) return player.getUniqueId(); UUID id = plugin.store.find(name); if (id == null) throw new IllegalArgumentException("Unknown player: " + name); return id; }
    private List<Player> targets(String input) { return input.equalsIgnoreCase("all") ? List.copyOf(Bukkit.getOnlinePlayers()) : List.of(online(input)); }
    private String display(String name) { Player target = plugin.profiles.resolve(name); if (target != null) return plugin.profiles.display(target.getUniqueId()); if (!name.matches("[A-Za-z0-9_]{1,64}")) throw new IllegalArgumentException("Invalid display name"); return name; }
    private void done(CommandSender sender, String action) { plugin.messages.send(sender, "done", Map.of("action", action)); }
    private void list(CommandSender sender, String label, List<String> names) { plugin.messages.send(sender, "list", Map.of("label", label, "players", names.isEmpty() ? "-" : String.join(", ", names))); }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String root = command.getName().toLowerCase(Locale.ROOT);
        String module = module(root); if (!module.isEmpty() && !plugin.module(module)) return List.of();
        List<String> suggestions = new ArrayList<>();
        if (args.length == 1) {
            List<String> first = switch (root) {
                case "oblivion" -> List.of("reload", "unban", "banlist", "toggle", "status", "stats");
                case "immortal" -> List.of("set", "remove", "list", "check");
                case "nick", "skin" -> List.of("random", "set", "reset");
                case "tabspoof" -> List.of("off", "set", "refresh", "40", "80", "1000");
                case "scene" -> List.of("save", "load", "list");
                case "timeset" -> List.of("day", "noon", "sunset", "night");
                case "weather" -> List.of("clear", "rain", "thunder");
                default -> List.of();
            };
            for (String value : first) if (sender.hasPermission(permission(root, new String[]{value}))) suggestions.add(value);
            if (first.isEmpty() && sender.hasPermission(permission(root, args)) && List.of("freeze", "unfreeze", "fakedeath", "fakejoin", "fakeleave", "fakechat", "broadcastas", "fakeadvancement", "fakeban", "fakeop", "god", "fly", "lightning").contains(root)) {
                suggestions.addAll(names());
                if (List.of("freeze", "unfreeze").contains(root)) suggestions.add("all");
            }
            if (root.equals("fakedeath") && sender.hasPermission("oblivion.fakedeath.random")) suggestions.add("random");
            if (root.equals("speed") && sender.hasPermission("oblivion.speed")) suggestions.addAll(List.of("0.05", "0.1", "0.2", "0.5"));
        } else {
            if (!sender.hasPermission(permission(root, args))) return List.of();
            if (args.length == 2) {
                if (root.equals("scene")) suggestions.addAll(args[0].equalsIgnoreCase("load") ? plugin.cinema.scenes() : List.of("take_01", "intro"));
                else if (root.equals("tabspoof")) suggestions.addAll(args[0].equalsIgnoreCase("set") ? List.of("1", "40", "80", "1000") : Names.styles());
                else if (root.equals("fakedeath")) {
                    if (args[0].equalsIgnoreCase("random")) suggestions.addAll(Names.styles());
                    else { var causes = plugin.getConfig().getConfigurationSection("events.causes"); if (causes != null) suggestions.addAll(causes.getKeys(false)); }
                } else {
                    suggestions.addAll(names());
                    if (List.of("nick", "skin").contains(root) && !args[0].equalsIgnoreCase("set")) suggestions.add("all");
                }
            } else if (args.length == 3) {
                if ((root.equals("nick") && args[0].equalsIgnoreCase("random")) || root.equals("tabspoof")) suggestions.addAll(Names.styles());
                if (root.equals("fakedeath") && args[0].equalsIgnoreCase("random")) suggestions.addAll(List.of("1", "5", "10"));
                if (root.equals("skin") && args[0].equalsIgnoreCase("set")) { suggestions.addAll(plugin.getConfig().getStringList("skins.pool")); var presets = plugin.getConfig().getConfigurationSection("skins.presets"); if (presets != null) suggestions.addAll(presets.getKeys(false)); }
            }
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return suggestions.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix)).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    private List<String> names() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (var view : plugin.store.views().values()) { names.add(view.name()); if (!view.nick().isBlank()) names.add(view.nick()); }
        for (Player player : Bukkit.getOnlinePlayers()) names.add(player.getName());
        return new ArrayList<>(names);
    }
}
