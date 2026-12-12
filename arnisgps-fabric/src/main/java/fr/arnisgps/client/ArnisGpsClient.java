package fr.arnisgps.client;

import fr.arnisgps.geo.GeoMapper;
import fr.arnisgps.geo.GeoMath;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

public final class ArnisGpsClient {
    private static final String CAT = "key.categories.arnisgps";
    public static final KeyBinding OPEN_MAP = new KeyBinding("key.arnisgps.open_map",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, CAT);
    public static final KeyBinding TOGGLE_HUD = new KeyBinding("key.arnisgps.toggle_hud",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, CAT);
    public static final KeyBinding CYCLE_STYLE = new KeyBinding("key.arnisgps.cycle_style",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, CAT);
    public static final KeyBinding CYCLE_ROUTE = new KeyBinding("key.arnisgps.cycle_route",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, CAT);
    public static final KeyBinding TOGGLE_ROTATE = new KeyBinding("key.arnisgps.toggle_rotate",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, CAT);
    public static final KeyBinding ZOOM_IN = new KeyBinding("key.arnisgps.zoom_in",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_KP_ADD, CAT);
    public static final KeyBinding ZOOM_OUT = new KeyBinding("key.arnisgps.zoom_out",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_KP_SUBTRACT, CAT);

    public static volatile boolean hudVisible = true;
    public static volatile boolean rotateMap = true;
    public static volatile int hudZoom = 17;

    /** Destination choisie sur la grande carte (NaN = aucune). */
    private static volatile double destLat = Double.NaN, destLon = Double.NaN;
    /** Style choisi en jeu (touche B) ; null = valeur du fichier de config. */
    private static volatile MapStyle styleOverride;
    /** Mode d'itinéraire choisi en jeu (touche G) ; null = config. */
    private static volatile RouteMode routeOverride;

    private static GeoMapper mapper;
    private static boolean loadFailed;
    private static int tickCount;
    private static boolean hudInit;

    private ArnisGpsClient() {}

    public static void init() {
        for (KeyBinding k : new KeyBinding[] {OPEN_MAP, TOGGLE_HUD, CYCLE_STYLE, CYCLE_ROUTE, TOGGLE_ROTATE, ZOOM_IN, ZOOM_OUT}) {
            KeyBindingHelper.registerKeyBinding(k);
        }
        HudRenderCallback.EVENT.register((gg, counter) -> GpsHud.render(gg, counter.getTickDelta(true)));
        ClientTickEvents.END_CLIENT_TICK.register(ArnisGpsClient::onTick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(ArnisGpsClient::onLogin));
        // peut arriver sur le thread réseau : les textures se libèrent sur le thread client
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(ArnisGpsClient::onLogout));
    }

    /** Chargement paresseux (le config/monde sont prêts à ce stade). */
    public static GeoMapper mapper() {
        if (mapper == null && !loadFailed) {
            mapper = MetadataLoader.load(MinecraftClient.getInstance());
            loadFailed = mapper == null;
        }
        if (!hudInit) {
            hudInit = true;
            hudVisible = GpsConfig.HUD_ENABLED.get();
            rotateMap = GpsConfig.HUD_ROTATE.get();
            hudZoom = GpsConfig.HUD_ZOOM.get();
        }
        return mapper;
    }

    public static MapStyle style() {
        MapStyle s = styleOverride;
        return s != null ? s : GpsConfig.MAP_STYLE.get();
    }

    public static RouteMode routeMode() {
        RouteMode r = routeOverride;
        return r != null ? r : GpsConfig.ROUTE_MODE.get();
    }

    // ---- destination

    public static boolean hasDestination() { return !Double.isNaN(destLat); }
    public static double destLat() { return destLat; }
    public static double destLon() { return destLon; }
    public static void setDestination(double lat, double lon) {
        destLat = lat;
        destLon = lon;
        MinecraftClient mc = MinecraftClient.getInstance();
        GeoMapper m = mapper();
        if (mc.player != null && m != null) {
            RouteManager.INSTANCE.request(m.lat(mc.player.getZ()), m.lon(mc.player.getX()), lat, lon);
        }
    }

    public static void clearDestination() {
        destLat = Double.NaN;
        destLon = Double.NaN;
        RouteManager.INSTANCE.clear();
    }

    // ---- évènements

    private static void onTick(MinecraftClient mc) {
        while (OPEN_MAP.wasPressed()) {
            if (mc.player != null && mc.currentScreen == null) mc.setScreen(new GpsScreen());
        }
        while (TOGGLE_HUD.wasPressed()) hudVisible = !hudVisible;
        while (TOGGLE_ROTATE.wasPressed()) rotateMap = !rotateMap;
        while (ZOOM_IN.wasPressed()) hudZoom = MathHelper.clamp(hudZoom + 1, 12, 19);
        while (ZOOM_OUT.wasPressed()) hudZoom = MathHelper.clamp(hudZoom - 1, 12, 19);
        while (CYCLE_STYLE.wasPressed()) cycleStyle(mc);
        while (CYCLE_ROUTE.wasPressed()) cycleRoute(mc);

        // itinéraire : progression / recalcul, puis arrivée à destination
        if (hasDestination() && mc.player != null) {
            GeoMapper m = mapper();
            if (m != null) {
                if (++tickCount % 5 == 0) {
                    RouteManager.INSTANCE.update(m.lat(mc.player.getZ()), m.lon(mc.player.getX()));
                }
                double d = GeoMath.haversine(m.lat(mc.player.getZ()), m.lon(mc.player.getX()), destLat, destLon);
                if (d < 6.0) {
                    clearDestination();
                    mc.player.sendMessage(Text.translatable("gui.arnisgps.arrived"), true);
                }
            }
        }
    }

    private static void cycleStyle(MinecraftClient mc) {
        MapStyle next = style().next();
        styleOverride = next;
        try {
            GpsConfig.MAP_STYLE.set(next); // mémorisé pour le prochain lancement
            GpsConfig.MAP_STYLE.save();
        } catch (Exception ignored) {
            // pas grave : le style reste actif pour cette session
        }
        if (mc.player != null) {
            mc.player.sendMessage(Text.translatable("gui.arnisgps.style", next.label), true);
        }
    }

    private static void cycleRoute(MinecraftClient mc) {
        RouteMode cur = routeMode();
        RouteMode[] v = RouteMode.values();
        RouteMode next = v[(cur.ordinal() + 1) % v.length];
        routeOverride = next;
        try {
            GpsConfig.ROUTE_MODE.set(next);
            GpsConfig.ROUTE_MODE.save();
        } catch (Exception ignored) {
            // pas grave : actif pour cette session
        }
        if (mc.player != null) {
            mc.player.sendMessage(Text.translatable("gui.arnisgps.route_mode", next.label), true);
            if (hasDestination()) setDestination(destLat, destLon); // recalcul avec le nouveau mode
        }
    }

    private static void onLogin() {
        mapper = null;
        loadFailed = false;
    }

    private static void onLogout() {
        mapper = null;
        clearDestination();
        TileManager.INSTANCE.clear();
    }
}
