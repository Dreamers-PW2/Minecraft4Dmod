package dev.hyperslice.server;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.HypersliceMod;
import dev.hyperslice.entity.EntityDef;
import dev.hyperslice.entity.EntityDefs;
import dev.hyperslice.entity.HyperEntity;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.math.Vec4;
import dev.hyperslice.net.Net;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Server-side lifecycle: creates the 4D state for hyper worlds, wires events, packet receivers and commands. */
public final class HyperServer {
    private static final Map<ServerWorld, HyperServerWorld> WORLDS = new ConcurrentHashMap<>();

    private HyperServer() {}

    public static HyperServerWorld get(World w) {
        return w instanceof ServerWorld sw ? WORLDS.get(sw) : null;
    }

    /** A world is a 4D world when it is the overworld of the "Hyperslice 4D" preset (void flat), or forced in the config. */
    static boolean isHyper(ServerWorld w) {
        if (w.getRegistryKey() != World.OVERWORLD) return false;
        if (HypersliceConfig.get().forceEnableAllWorlds) return true;
        ChunkGenerator g = w.getChunkManager().getChunkGenerator();
        if (g instanceof FlatChunkGenerator flat) {
            for (BlockState s : flat.getConfig().getLayerBlocks()) if (!s.isAir()) return false;
            return true;
        }
        return false;
    }

    public static void init() {
        ServerWorldEvents.LOAD.register((server, world) -> {
            if (isHyper(world)) WORLDS.put(world, new HyperServerWorld(world));
        });
        ServerWorldEvents.UNLOAD.register((server, world) -> {
            HyperServerWorld h = WORLDS.remove(world);
            if (h != null) h.save();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> WORLDS.values().forEach(HyperServerWorld::save));
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            HyperServerWorld h = WORLDS.get(world);
            if (h != null) h.tick();
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            HyperServerWorld h = get(handler.player.getWorld());
            if (h != null) h.onJoin(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            HyperServerWorld h = get(handler.player.getWorld());
            if (h != null) h.onLeave(handler.player);
        });

        ServerPlayNetworking.registerGlobalReceiver(Net.SLICE_STATE, (server, player, handler, buf, sender) -> {
            SliceFrame f = Net.readFrame(buf);
            server.execute(() -> {
                HyperServerWorld h = get(player.getWorld());
                if (h != null) h.updateSlice(player, f);
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(Net.BREAK, (server, player, handler, buf, sender) -> {
            int x = buf.readInt(), y = buf.readInt(), z = buf.readInt(), w = buf.readInt();
            server.execute(() -> {
                HyperServerWorld h = get(player.getWorld());
                if (h != null) h.handleBreak(player, x, y, z, w);
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(Net.PLACE, (server, player, handler, buf, sender) -> {
            int x = buf.readInt(), y = buf.readInt(), z = buf.readInt(), w = buf.readInt();
            server.execute(() -> {
                HyperServerWorld h = get(player.getWorld());
                if (h != null) h.handlePlace(player, x, y, z, w);
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(Net.ATTACK, (server, player, handler, buf, sender) -> {
            int id = buf.readInt();
            server.execute(() -> {
                HyperServerWorld h = get(player.getWorld());
                if (h != null) h.handleAttack(player, id);
            });
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            CommandManager.literal("hyperslice").requires(s -> s.hasPermissionLevel(2))
                .then(CommandManager.literal("info").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    HyperServerWorld h = get(p.getWorld());
                    if (h == null) { ctx.getSource().sendError(Text.literal("This world is not a Hyperslice 4D world")); return 0; }
                    Vec4 c = h.playerCentre(p);
                    ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                        "4D position %s | loaded 4D chunks %d | 4D entities %d", c, h.hyper.loadedCount(), h.entities.size())), false);
                    return 1;
                }))
                .then(CommandManager.literal("tp")
                    .then(CommandManager.argument("x", DoubleArgumentType.doubleArg())
                    .then(CommandManager.argument("y", DoubleArgumentType.doubleArg())
                    .then(CommandManager.argument("z", DoubleArgumentType.doubleArg())
                    .then(CommandManager.argument("w", DoubleArgumentType.doubleArg()).executes(ctx -> {
                        ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                        HyperServerWorld h = get(p.getWorld());
                        if (h == null) return 0;
                        Vec4 t = new Vec4(DoubleArgumentType.getDouble(ctx, "x"), DoubleArgumentType.getDouble(ctx, "y"),
                            DoubleArgumentType.getDouble(ctx, "z"), DoubleArgumentType.getDouble(ctx, "w"));
                        h.teleport(p, t);
                        return 1;
                    }))))))
                .then(CommandManager.literal("spawn")
                    .then(CommandManager.argument("type", IdentifierArgumentType.identifier())
                        .executes(ctx -> spawn(ctx.getSource().getPlayerOrThrow(), IdentifierArgumentType.getIdentifier(ctx, "type"), 1))
                        .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 50))
                            .executes(ctx -> spawn(ctx.getSource().getPlayerOrThrow(), IdentifierArgumentType.getIdentifier(ctx, "type"),
                                IntegerArgumentType.getInteger(ctx, "count")))))))
        );
        HypersliceMod.LOGGER.info("Hyperslice server systems registered");
    }

    private static int spawn(ServerPlayerEntity p, Identifier type, int count) {
        HyperServerWorld h = get(p.getWorld());
        if (h == null) return 0;
        String kind = type.toString();
        if (!EntityDefs.has(kind)) {
            var et = Registries.ENTITY_TYPE.get(type);
            if (!Registries.ENTITY_TYPE.containsId(type)) {
                p.sendMessage(Text.literal("Unknown entity type " + kind));
                return 0;
            }
            EntityDefs.fallback(kind, et.getWidth(), et.getHeight()); // any vanilla/modded entity becomes a hyper-box
        }
        double yaw = Math.toRadians(p.getYaw());
        h.slices.get(p.getUuid());
        var slice = h.slices.get(p.getUuid());
        if (slice == null) return 0;
        for (int i = 0; i < count; i++) {
            double d = 3 + i * 0.7;
            Vec4 at = slice.frame.toWorld(p.getX() - Math.sin(yaw) * d, p.getY() + 0.5, p.getZ() + Math.cos(yaw) * d);
            HyperEntity e = h.entities.spawn(kind, at.x(), at.y(), at.z(), at.w());
            if (e == null) return 0;
        }
        return count;
    }
}
