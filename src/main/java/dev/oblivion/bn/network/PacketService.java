package dev.oblivion.bn.network;

import dev.oblivion.bn.OblivionPlugin;
import dev.oblivion.bn.identity.Names;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.*;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.play.server.*;
import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class PacketService extends PacketListenerAbstract implements Listener, AutoCloseable {
    private record Delivery(UUID viewer, List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> add, List<UUID> remove) {}
    private record Header(Component top, Component bottom) {}
    private final OblivionPlugin plugin;
    private final List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> entries = new ArrayList<>();
    private final Deque<Delivery> queue = new ArrayDeque<>();
    private final Map<UUID, Header> oldHeaders = new HashMap<>();
    private final Map<UUID, Set<UUID>> sentProfiles = new HashMap<>();
    private final BukkitTask pump;
    private volatile boolean hardcore;
    private volatile boolean hideDeathScreen;
    private int batch = 50, budget = 2;
    private static final EnumSet<WrapperPlayServerPlayerInfoUpdate.Action> ACTIONS = EnumSet.of(
        WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,
        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LISTED,
        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_GAME_MODE,
        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LATENCY,
        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME,
        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LIST_ORDER,
        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_HAT);

    public PacketService(OblivionPlugin plugin) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
        PacketEvents.getAPI().getEventManager().registerListener(this);
        pump = Bukkit.getScheduler().runTaskTimer(plugin, this::drain, 1L, 1L);
    }

    @Override public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() == PacketType.Play.Server.JOIN_GAME && hardcore) {
            WrapperPlayServerJoinGame packet = new WrapperPlayServerJoinGame(event);
            packet.setHardcore(true);
            event.markForReEncode(true);
        }
        if (hideDeathScreen && event.getPacketType() == PacketType.Play.Server.DEATH_COMBAT_EVENT && plugin.life != null && event.getUser() != null && plugin.life.pending.contains(event.getUser().getUUID())) event.setCancelled(true);
    }

    public void reload() {
        hardcore = plugin.module("hardcore") && plugin.getConfig().getBoolean("deathban.visual-hardcore", true);
        hideDeathScreen = plugin.getConfig().getBoolean("deathban.suppress-death-screen", true);
        batch = Math.max(10, Math.min(100, plugin.getConfig().getInt("tabspoof.batch-size", 50)));
        budget = Math.max(1, Math.min(10, plugin.getConfig().getInt("tabspoof.packets-per-tick", 2)));
        replace(plugin.module("tabspoof") ? plugin.getConfig().getInt("tabspoof.count", 40) : 0, plugin.getConfig().getString("tabspoof.style", "null"));
    }

    public void configure(int count, String style) {
        if (count < 0 || count > 1000) throw new IllegalArgumentException("Count must be 1-1000, or use off");
        if (!Names.styles().contains(style)) throw new IllegalArgumentException("Unknown nickname style");
        plugin.getConfig().set("modules.tabspoof", count > 0);
        if (count > 0) plugin.getConfig().set("tabspoof.count", count);
        plugin.getConfig().set("tabspoof.style", style);
        plugin.saveConfig();
        replace(count, style);
    }

    public int count() { return entries.size(); }

    private void replace(int count, String style) {
        queue.clear();
        enqueueRemovals();
        entries.clear();
        count = Math.max(0, Math.min(1000, count));
        Set<String> reserved = plugin.profiles.reserved(null);
        GameMode gameMode;
        try { gameMode = GameMode.valueOf(plugin.getConfig().getString("tabspoof.game-mode", "SURVIVAL").toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException exception) { gameMode = GameMode.SURVIVAL; }
        int min = Math.max(0, Math.min(9999, plugin.getConfig().getInt("tabspoof.ping-min", 20)));
        int max = Math.max(min, Math.min(9999, plugin.getConfig().getInt("tabspoof.ping-max", 150)));
        int order = plugin.getConfig().getInt("tabspoof.list-order-start", 1000);
        for (int i = 0; i < count; i++) {
            String name = Names.generate(plugin, style, reserved);
            UserProfile profile = new UserProfile(UUID.randomUUID(), name);
            entries.add(new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(profile, true, ThreadLocalRandom.current().nextInt(min, max + 1), gameMode, Component.text(name), null, order + i, true));
        }
        for (int start = 0; start < entries.size(); start += batch) {
            var chunk = List.copyOf(entries.subList(start, Math.min(start + batch, entries.size())));
            for (Player viewer : Bukkit.getOnlinePlayers()) queue.add(new Delivery(viewer.getUniqueId(), chunk, null));
        }
        Bukkit.getOnlinePlayers().forEach(this::header);
    }

    private void enqueueRemovals() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            List<UUID> ids = new ArrayList<>(sentProfiles.getOrDefault(viewer.getUniqueId(), Set.of()));
            for (int start = 0; start < ids.size(); start += batch) {
                List<UUID> chunk = List.copyOf(ids.subList(start, Math.min(start + batch, ids.size())));
                queue.add(new Delivery(viewer.getUniqueId(), null, chunk));
            }
        }
    }

    private void drain() {
        for (int sent = 0; sent < budget && !queue.isEmpty(); sent++) {
            Delivery delivery = queue.poll();
            Player viewer = Bukkit.getPlayer(delivery.viewer());
            if (viewer == null || !viewer.isOnline()) continue;
            Set<UUID> sentIds = sentProfiles.computeIfAbsent(viewer.getUniqueId(), ignored -> new HashSet<>());
            if (delivery.remove() != null) {
                PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, new WrapperPlayServerPlayerInfoRemove(delivery.remove()));
                sentIds.removeAll(delivery.remove());
            } else {
                PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, new WrapperPlayServerPlayerInfoUpdate(EnumSet.copyOf(ACTIONS), delivery.add()));
                delivery.add().forEach(info -> sentIds.add(info.getProfileId()));
            }
        }
    }

    public void sendCurrent(Player viewer) {
        queue.removeIf(delivery -> delivery.viewer().equals(viewer.getUniqueId()) && delivery.add() != null);
        for (int start = 0; start < entries.size(); start += batch) queue.add(new Delivery(viewer.getUniqueId(), List.copyOf(entries.subList(start, Math.min(start + batch, entries.size()))), null));
        header(viewer);
    }

    private void header(Player player) {
        if (entries.isEmpty() || !plugin.getConfig().getBoolean("tabspoof.header-enabled", true)) {
            Header previous = oldHeaders.remove(player.getUniqueId());
            if (previous != null) player.sendPlayerListHeaderAndFooter(previous.top(), previous.bottom());
            return;
        }
        oldHeaders.putIfAbsent(player.getUniqueId(), new Header(player.playerListHeader(), player.playerListFooter()));
        player.sendPlayerListHeaderAndFooter(plugin.messages.render("tab-header", Map.of("count", String.valueOf(entries.size() + Bukkit.getOnlinePlayers().size()))), plugin.messages.render("tab-footer"));
    }

    @EventHandler public void join(PlayerJoinEvent event) { Bukkit.getScheduler().runTaskLater(plugin, () -> { if (event.getPlayer().isOnline()) sendCurrent(event.getPlayer()); }, 2L); }
    @EventHandler public void quit(PlayerQuitEvent event) { oldHeaders.remove(event.getPlayer().getUniqueId()); sentProfiles.remove(event.getPlayer().getUniqueId()); queue.removeIf(job -> job.viewer().equals(event.getPlayer().getUniqueId())); }
    @EventHandler public void ping(PaperServerListPingEvent event) {
        if (!entries.isEmpty() && plugin.getConfig().getBoolean("tabspoof.spoof-server-list-count")) {
            event.setNumPlayers(event.getNumPlayers() + entries.size());
            event.setMaxPlayers(Math.max(event.getMaxPlayers(), event.getNumPlayers()));
        }
    }

    @Override public void close() {
        pump.cancel(); queue.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            List<UUID> ids = new ArrayList<>(sentProfiles.getOrDefault(player.getUniqueId(), Set.of()));
            for (int start = 0; start < ids.size(); start += 100) PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerPlayerInfoRemove(ids.subList(start, Math.min(start + 100, ids.size()))));
            Header previous = oldHeaders.get(player.getUniqueId());
            if (previous != null) player.sendPlayerListHeaderAndFooter(previous.top(), previous.bottom());
        }
        entries.clear(); oldHeaders.clear(); sentProfiles.clear();
        PacketEvents.getAPI().getEventManager().unregisterListener(this);
    }
}
