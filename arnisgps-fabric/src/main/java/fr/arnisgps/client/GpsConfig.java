package fr.arnisgps.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** Réglages du mod, dans config/arnisgps-client.json (créé au premier lancement). */
public final class GpsConfig {
    private static final List<Value<?>> ALL = new ArrayList<>();

    public static final class Value<T> {
        private final String key;
        private final Function<String, T> parse;
        private final UnaryOperator<T> limit;
        private volatile T value;

        private Value(String key, T def, Function<String, T> parse, UnaryOperator<T> limit) {
            this.key = key;
            this.value = def;
            this.parse = parse;
            this.limit = limit;
            ALL.add(this);
        }

        public T get() { return value; }
        public void set(T v) { value = v; }
        public void save() { GpsConfig.save(); }

        private void read(String s) { value = limit.apply(parse.apply(s)); }
    }

    private static Value<Boolean> bool(String key, boolean def) {
        return new Value<>(key, def, Boolean::parseBoolean, v -> v);
    }

    private static Value<Integer> integer(String key, int def, int min, int max) {
        return new Value<>(key, def, s -> (int) Double.parseDouble(s), v -> Math.max(min, Math.min(max, v)));
    }

    private static Value<Double> real(String key) {
        return new Value<>(key, 0.0, Double::parseDouble, v -> v);
    }

    public static final Value<MapStyle> MAP_STYLE = new Value<>("mapStyle", MapStyle.DARK, MapStyle::valueOf, v -> v);
    public static final Value<String> CUSTOM_TILE_URL = new Value<>("customTileUrl", "", s -> s, v -> v);
    public static final Value<RouteMode> ROUTE_MODE = new Value<>("routeMode", RouteMode.FOOT, RouteMode::valueOf, v -> v);
    public static final Value<String> CUSTOM_ROUTE_URL = new Value<>("customRouteUrl", "", s -> s, v -> v);
    public static final Value<Boolean> RETINA = bool("retinaTiles", false);
    public static final Value<Boolean> HUD_ENABLED = bool("hudEnabled", true);
    public static final Value<Boolean> HUD_ROTATE = bool("hudRotate", true);
    public static final Value<Integer> HUD_SIZE = integer("hudSize", 140, 80, 256);
    public static final Value<Integer> HUD_ZOOM = integer("hudZoom", 17, 12, 19);
    public static final Value<Integer> MAX_TILES = integer("maxTiles", 128, 48, 1024);
    public static final Value<Boolean> PRELOAD_ENABLED = bool("preloadEnabled", true);
    public static final Value<Integer> PRELOAD_MAX_ZOOM = integer("preloadMaxZoom", 18, 16, 19);
    public static final Value<Integer> PRELOAD_MAX_TILES = integer("preloadMaxTiles", 3000, 100, 20000);
    public static final Value<Double> OFFSET_X = real("offsetX");
    public static final Value<Double> OFFSET_Z = real("offsetZ");

    private GpsConfig() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("arnisgps-client.json");
    }

    public static void load() {
        Path f = file();
        if (!Files.isRegularFile(f)) {
            save();
            return;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Value<?> v : ALL) {
                if (!o.has(v.key)) continue;
                try {
                    v.read(o.get(v.key).getAsString());
                } catch (Exception e) {
                    LogUtils.getLogger().warn("[arnisgps] réglage {} invalide, valeur par défaut", v.key);
                }
            }
        } catch (Exception e) {
            LogUtils.getLogger().warn("[arnisgps] configuration illisible: {}", e.toString());
        }
    }

    public static void save() {
        JsonObject o = new JsonObject();
        for (Value<?> v : ALL) {
            Object x = v.get();
            if (x instanceof Boolean b) o.add(v.key, new JsonPrimitive(b));
            else if (x instanceof Number n) o.add(v.key, new JsonPrimitive(n));
            else o.add(v.key, new JsonPrimitive(x.toString()));
        }
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), new GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LogUtils.getLogger().warn("[arnisgps] configuration non enregistrée: {}", e.toString());
        }
    }
}
