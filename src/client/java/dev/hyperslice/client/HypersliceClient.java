package dev.hyperslice.client;

import dev.hyperslice.HypersliceMod;
import dev.hyperslice.bridge.PhysicsBridge;
import dev.hyperslice.client.render.SliceRenderer;
import dev.hyperslice.client.ui.DebugHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

public class HypersliceClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        KeyBinds.init();
        ClientNet.register();
        SliceRenderer.init();
        ClientLifecycleEvents.CLIENT_STARTED.register(c -> HypersliceMod.registerBlocksAndPlugins());
        ClientTickEvents.END_CLIENT_TICK.register(ClientHyper::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(ClientHyper::shutdown));
        HudRenderCallback.EVENT.register(DebugHud::render);

        // physics for the local player is resolved against the sliced world
        PhysicsBridge.client = e -> ClientHyper.active && ClientHyper.world != null && e == MinecraftClient.getInstance().player
            ? new PhysicsBridge.Ctx(ClientHyper.world, ClientHyper.frame) : null;

        // resource packs: re-read block textures/models and re-mesh when they change
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override public Identifier getFabricId() { return new Identifier("hyperslice", "appearances"); }
            @Override public void reload(ResourceManager manager) {
                BlockAppearances.clear();
                if (ClientHyper.mesher != null) ClientHyper.mesher.invalidateAll();
            }
        });
    }
}
