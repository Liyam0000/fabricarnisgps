package fr.arnisgps;

import fr.arnisgps.client.ArnisGpsClient;
import fr.arnisgps.client.GpsConfig;
import net.fabricmc.api.ClientModInitializer;

/** Mod 100 % client : rien à installer sur le serveur. */
public class ArnisGpsMod implements ClientModInitializer {
    public static final String MODID = "arnisgps";

    @Override
    public void onInitializeClient() {
        GpsConfig.load();
        ArnisGpsClient.init();
    }
}
