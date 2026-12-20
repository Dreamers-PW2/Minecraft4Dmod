package dev.hyperslice;

import dev.hyperslice.api.HyperslicePlugin;
import dev.hyperslice.bridge.BlockBridge;
import dev.hyperslice.server.HyperServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HypersliceMod implements ModInitializer {
    public static final String MOD_ID = "hyperslice";
    public static final Logger LOGGER = LoggerFactory.getLogger("Hyperslice");

    @Override
    public void onInitialize() {
        HypersliceConfig.load();
        HyperServer.init();
        // Blocks of other mods are registered while mods initialise; map them all once the registry is complete.
        ServerLifecycleEvents.SERVER_STARTING.register(server -> registerBlocksAndPlugins());
    }

    private static boolean pluginsDone;

    /** Idempotent: called from the server start and from the client start-up. */
    public static synchronized void registerBlocksAndPlugins() {
        BlockBridge.registerAll();
        if (pluginsDone) return;
        pluginsDone = true;
        for (HyperslicePlugin p : FabricLoader.getInstance().getEntrypoints("hyperslice", HyperslicePlugin.class)) {
            try {
                p.onHyperslice();
            } catch (Throwable t) {
                LOGGER.error("Hyperslice plugin {} failed", p.getClass().getName(), t);
            }
        }
    }
}
