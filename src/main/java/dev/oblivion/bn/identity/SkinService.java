package dev.oblivion.bn.identity;

import dev.oblivion.bn.OblivionPlugin;
import dev.oblivion.bn.storage.Store;
import com.google.gson.*;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;

public final class SkinService implements AutoCloseable {
    public record Skin(String value, String signature, long fetched) {}
    private record Settings(long ttl, int maximum, long delay, int timeout, Map<String, Map<String, String>> presets) {}
    private final OblivionPlugin plugin;
    private final Path cacheFile;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "oblivion-skins"); thread.setDaemon(true); return thread;
    });
    private final ConcurrentMap<String, Skin> cache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CompletableFuture<Skin>> inFlight = new ConcurrentHashMap<>();
    private final Map<UUID, Long> revisions = new HashMap<>();
    private final Map<String, Long> failures = new ConcurrentHashMap<>();
    private long nextRequest;

    public SkinService(OblivionPlugin plugin) throws Exception {
        this.plugin = plugin;
        cacheFile = plugin.getDataFolder().toPath().resolve("skin-cache.yml");
        if (Files.exists(cacheFile)) {
            YamlConfiguration yaml = new YamlConfiguration(); yaml.load(cacheFile.toFile());
            for (String key : yaml.getKeys(false)) {
                String value = yaml.getString(key + ".value", "");
                if (!value.isBlank()) cache.put(key, new Skin(value, yaml.getString(key + ".signature"), yaml.getLong(key + ".fetched")));
            }
        }
    }

    private Settings settings() {
        Map<String, Map<String, String>> presets = new HashMap<>();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("skins.presets");
        if (section != null) for (String key : section.getKeys(false)) {
            ConfigurationSection preset = section.getConfigurationSection(key);
            if (preset == null) continue;
            Map<String, String> fields = new HashMap<>();
            for (String field : List.of("value", "signature", "name", "uuid")) if (preset.isString(field)) fields.put(field, preset.getString(field, ""));
            presets.put(key.toLowerCase(Locale.ROOT), Map.copyOf(fields));
        }
        return new Settings(Math.max(1, plugin.getConfig().getLong("skins.cache-hours", 24)) * 3600000L,
            Math.max(10, plugin.getConfig().getInt("skins.cache-max-entries", 500)),
            Math.max(1000, plugin.getConfig().getLong("skins.request-delay-ms", 1200)),
            Math.max(2, Math.min(30, plugin.getConfig().getInt("skins.request-timeout-seconds", 10))), Map.copyOf(presets));
    }

    public void invalidate(UUID id) { revisions.merge(id, 1L, Long::sum); }

    public void apply(Player target, String reference, CommandSender sender) {
        UUID id = target.getUniqueId();
        long revision = revisions.merge(id, 1L, Long::sum);
        Settings settings = settings();
        plugin.messages.send(sender, "skin-loading", Map.of("skin", reference.length() > 64 ? "custom texture" : reference));
        String preset = new TreeMap<>(settings.presets().getOrDefault(reference.toLowerCase(Locale.ROOT), Map.of())).toString();
        String key = reference.length() > 64 || !preset.equals("{}") ? digest(reference + preset) : reference.toLowerCase(Locale.ROOT);
        CompletableFuture<Skin> future = inFlight.computeIfAbsent(key, ignored -> CompletableFuture.supplyAsync(() -> {
            try { return resolve(key, reference, settings); }
            catch (Exception exception) { if (exception instanceof InterruptedException) Thread.currentThread().interrupt(); throw new CompletionException(exception); }
        }, worker));
        future.whenComplete((skin, error) -> {
            inFlight.remove(key, future);
            plugin.main(() -> {
                if (Bukkit.getPlayer(id) != target || revisions.getOrDefault(id, 0L) != revision || !plugin.module("identity")) return;
                if (error != null) {
                    Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                    plugin.messages.send(sender, "error", Map.of("error", Objects.toString(cause.getMessage(), "Skin lookup failed")));
                    return;
                }
                String path = plugin.store.path(id) + ".skin";
                plugin.store.data.set(path + ".value", skin.value());
                plugin.store.data.set(path + ".signature", skin.signature());
                plugin.store.data.set(path + ".source", reference);
                plugin.store.changed();
                plugin.profiles.apply(target);
                plugin.messages.send(sender, "skin-applied", Map.of("player", plugin.profiles.display(id)));
            });
        });
    }

    private Skin resolve(String key, String reference, Settings settings) throws Exception {
        Skin saved = cache.get(key);
        if (saved != null && System.currentTimeMillis() - saved.fetched() < settings.ttl()) return saved;
        if (failures.getOrDefault(key, 0L) > System.currentTimeMillis()) throw new IOException("Lookup is cooling down after an earlier failure");
        try {
            Map<String, String> preset = settings.presets().getOrDefault(reference.toLowerCase(Locale.ROOT), Map.of());
            Skin result;
            if (preset.containsKey("value") || reference.length() > 64) {
                String value = preset.getOrDefault("value", reference);
                if (value.length() > 32768) throw new IOException("Texture value is too large");
                JsonObject decoded = JsonParser.parseString(new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8)).getAsJsonObject();
                if (!decoded.has("textures") || !decoded.get("textures").isJsonObject()) throw new IOException("Texture must contain a textures object");
                result = new Skin(value, preset.get("signature"), System.currentTimeMillis());
            } else {
                String lookup = preset.getOrDefault("uuid", preset.getOrDefault("name", reference));
                String uuid = lookup.replace("-", "");
                if (!uuid.matches("[0-9a-fA-F]{32}")) {
                    if (!lookup.matches("[A-Za-z0-9_]{1,16}")) throw new IOException("Invalid skin account name or UUID");
                    JsonObject profile = request("https://api.mojang.com/users/profiles/minecraft/" + lookup, settings);
                    uuid = profile.get("id").getAsString();
                }
                JsonObject profile = request("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid + "?unsigned=false", settings);
                result = null;
                for (JsonElement element : profile.getAsJsonArray("properties")) {
                    JsonObject property = element.getAsJsonObject();
                    if ("textures".equals(property.get("name").getAsString())) {
                        result = new Skin(property.get("value").getAsString(), property.has("signature") ? property.get("signature").getAsString() : null, System.currentTimeMillis());
                        break;
                    }
                }
                if (result == null) throw new IOException("Account has no textures property");
            }
            cache.put(key, result);
            if (cache.size() > settings.maximum()) cache.entrySet().stream().min(Comparator.comparingLong(entry -> entry.getValue().fetched())).ifPresent(entry -> cache.remove(entry.getKey()));
            try { writeCache(); }
            catch (IOException exception) { plugin.getLogger().log(Level.WARNING, "Skin loaded but cache write failed", exception); }
            return result;
        } catch (Exception exception) {
            failures.put(key, System.currentTimeMillis() + 60000L);
            throw exception;
        }
    }

    private static String digest(String value) {
        try { return "texture_" + HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    private JsonObject request(String url, Settings settings) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            long wait = nextRequest - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            nextRequest = System.currentTimeMillis() + settings.delay();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(settings.timeout())).header("Accept", "application/json").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 429) {
                long retry = 30;
                try { retry = Long.parseLong(response.headers().firstValue("Retry-After").orElse("30")); }
                catch (NumberFormatException ignored) { }
                nextRequest = System.currentTimeMillis() + Math.max(1000L, Math.min(60000L, retry * 1000L));
                continue;
            }
            if (response.statusCode() == 404 || response.statusCode() == 204) throw new IOException("Mojang account not found");
            if (response.statusCode() != 200) throw new IOException("Mojang HTTP " + response.statusCode());
            if (response.body().length() > 131072) throw new IOException("Mojang response is too large");
            return JsonParser.parseString(response.body()).getAsJsonObject();
        }
        throw new IOException("Mojang rate limit; retry later");
    }

    private void writeCache() throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        for (var entry : cache.entrySet()) {
            String key = entry.getKey(); Skin skin = entry.getValue();
            yaml.set(key + ".value", skin.value()); yaml.set(key + ".signature", skin.signature()); yaml.set(key + ".fetched", skin.fetched());
        }
        Store.atomicWrite(cacheFile, yaml.saveToString());
    }

    @Override public void close() { worker.shutdownNow(); inFlight.values().forEach(future -> future.cancel(true)); }
}
