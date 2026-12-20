package dev.hyperslice.client;

import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.api.HypersliceApi;
import dev.hyperslice.bridge.BlockBridge;
import dev.hyperslice.client.mixin.MinecraftClientAccessor;
import dev.hyperslice.client.render.EntityGeometry;
import dev.hyperslice.client.render.SliceMesher;
import dev.hyperslice.entity.BodyPart;
import dev.hyperslice.entity.EntityDef;
import dev.hyperslice.entity.EntityDefs;
import dev.hyperslice.entity.HyperEntity;
import dev.hyperslice.math.*;
import dev.hyperslice.net.Net;
import dev.hyperslice.physics.*;
import dev.hyperslice.world.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EmptyBlockView;

import java.util.*;

/**
 * Client-side 4D state: the mirrored world, this player's slice frame, smoothing/input, collision-checked movement
 * through W, picking (rays against the real sliced polygons), mining and placing.
 */
public final class ClientHyper {
    public static volatile boolean active;
    public static HyperWorld world;
    public static final SliceFrame frame = new SliceFrame();
    public static final SliceSmoother smoother = new SliceSmoother(frame);
    public static RotationPlane plane = RotationPlane.XW;
    public static SliceMesher mesher;
    public static final Map<Integer, ClientEntity> entities = new HashMap<>();

    public static SlicePicker.Hit blockHit;
    public static ClientEntity entityHit;
    public static double entityHitDist;
    public static float miningProgress;

    private static short[] remap = new short[0];
    private static long lastNanos = System.nanoTime();
    private static long tickCounter;
    private static int lastSentRev = -1;
    private static double normalVel;
    private static long miningKey = -1;
    private static int miningCooldown;
    private static int lastFrameRev = -1;
    public static boolean frameChangedThisFrame;

    private ClientHyper() {}

    // ------------------------------------------------------------------ session

    public static void onWorldInfo(long seed, String[] names) {
        shutdown();
        var factory = HypersliceApi.generatorFactory();
        world = factory != null ? new HyperWorld(seed, factory.apply(seed)) : HyperWorld.standard(seed);
        remap = new short[names.length];
        for (int i = 0; i < names.length; i++) {
            short id = HyperBlocks.idOf(names[i]);
            remap[i] = id < 0 ? 0 : id;
        }
        mesher = new SliceMesher(world);
        entities.clear();
        active = true;
        try {
            plane = RotationPlane.valueOf(HypersliceConfig.get().rotationPlane);
        } catch (IllegalArgumentException e) {
            plane = RotationPlane.XW;
        }
    }

    public static void shutdown() {
        active = false;
        if (mesher != null) { mesher.close(); mesher = null; }
        world = null;
        entities.clear();
        blockHit = null;
        entityHit = null;
        normalVel = 0;
    }

    private static short map(int serverId) {
        return serverId >= 0 && serverId < remap.length ? remap[serverId] : 0;
    }

    public static void onChunkDiff(long key, int[] diff) {
        if (world == null) return;
        int[] d = new int[diff.length];
        for (int i = 0; i < diff.length; i++) d[i] = (diff[i] & 0xFFFF0000) | (map(diff[i] & 0xFFFF) & 0xFFFF);
        world.queueDiff(key, d);
    }

    public static void onBlockChange(int x, int y, int z, int w, int id) {
        if (world != null) world.setBlock(x, y, z, w, map(id));
    }

    public static void onFrameSet(SliceFrame f) {
        frame.set(f);
        smoother.cancelReset();
        lastSentRev = -1;
    }

    public record EntityData(int id, int type, String kind, float[] pos, float yaw, int hurt, float health, float[] axes) {}

    public static void onEntities(List<EntityData> list) {
        if (!active) return;
        for (EntityData d : list) {
            ClientEntity ce = entities.get(d.id());
            if (ce == null) {
                EntityDef def = d.type() == 1 ? EntityDefs.get(EntityDefs.PLAYER) : defFor(d.kind());
                ce = new ClientEntity(new HyperEntity(d.id(), def), d.type() == 1);
                for (int k = 0; k < 4; k++) { ce.prev[k] = d.pos()[k]; ce.cur[k] = d.pos()[k]; }
                entities.put(d.id(), ce);
            } else {
                double[] now = ce.lerp(tickCounter, 0);
                System.arraycopy(now, 0, ce.prev, 0, 4);
                for (int k = 0; k < 4; k++) ce.cur[k] = d.pos()[k];
            }
            ce.updateTick = tickCounter;
            ce.seenTick = tickCounter;
            ce.hurt = d.hurt();
            ce.e.yaw = d.yaw();
            ce.e.health = d.health();
            if (d.axes() != null) {
                double[] a = new double[16];
                for (int i = 0; i < 16; i++) a[i] = d.axes()[i];
                ce.e.bodyAxes = a;
            }
        }
    }

    private static EntityDef defFor(String kind) {
        EntityDef d = EntityDefs.get(kind);
        if (d != null) return d;
        var type = Registries.ENTITY_TYPE.get(new Identifier(kind));
        return EntityDefs.fallback(kind, type.getWidth(), type.getHeight());
    }

    // ------------------------------------------------------------------ input

    public static void onScroll(double amount) {
        HypersliceConfig c = HypersliceConfig.get();
        double a = amount * c.rotationSpeed * (c.invertScroll ? -1 : 1);
        smoother.addRotation(plane, a);
    }

    // ------------------------------------------------------------------ per frame

    public static void frameStart(MinecraftClient mc, float tickDelta) {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastNanos) / 1e9);
        lastNanos = now;
        if (!active || mc.player == null || world == null) return;
        ClientPlayerEntity p = mc.player;
        HypersliceConfig cfg = HypersliceConfig.get();
        double px = p.getX(), py = p.getY() + 0.9, pz = p.getZ();
        boolean changed = smoother.update(dt, cfg.rotationSmoothing, px, py, pz);
        double dir = mc.currentScreen == null ? (KeyBinds.W_POS.isPressed() ? 1 : 0) - (KeyBinds.W_NEG.isPressed() ? 1 : 0) : 0;
        if (dir != 0) { moveAlongNormal(p, dir * cfg.sliceMoveSpeed * dt); changed = true; }
        if (changed) resolvePenetration(p);
        frameChangedThisFrame = frame.revision() != lastFrameRev;
        lastFrameRev = frame.revision();
        pick(mc, tickDelta);
    }

    private static boolean blockedAt(SliceFrame f, Box3 box) {
        List<Section> secs = SliceSections.gather(world, f, box.expand(0.05), SliceSections.COLLIDABLE);
        return SliceCollision.blocked(box, secs);
    }

    /** Moves the slice (and the player riding in it) along the hyperplane normal, i.e. through W. Returns the distance moved. */
    public static double moveAlongNormal(ClientPlayerEntity p, double dist) {
        if (dist == 0) return 0;
        if (HypersliceConfig.get().phaseThroughW) { frame.translateAlongNormal(dist); return dist; }
        Box3 box = PhysicsHelper.box(p);
        SliceFrame t = frame.copy();
        t.translateAlongNormal(dist);
        if (!blockedAt(t, box)) { frame.translateAlongNormal(dist); return dist; }
        // terrain rising under the feet as we slide through W: step up like walking up a slope
        for (double lift = 0.1; lift <= 0.6001; lift += 0.1) {
            if (!blockedAt(t, box.offset(0, lift, 0))) {
                frame.translateAlongNormal(dist);
                p.setPosition(p.getX(), p.getY() + lift, p.getZ());
                return dist;
            }
        }
        double lo = 0, hi = dist;
        for (int i = 0; i < 12; i++) {
            double mid = (lo + hi) * 0.5;
            SliceFrame m = frame.copy();
            m.translateAlongNormal(mid);
            if (blockedAt(m, box)) hi = mid; else lo = mid;
        }
        if (lo != 0) frame.translateAlongNormal(lo);
        return lo;
    }

    /** After the slice rotated/moved, geometry may have swept into the player's body: push the player out gently. */
    private static void resolvePenetration(ClientPlayerEntity p) {
        Box3 box = PhysicsHelper.box(p);
        List<Section> secs = SliceSections.gather(world, frame, box.expand(0.6), SliceSections.COLLIDABLE);
        if (secs.isEmpty()) return;
        double[] push = SliceCollision.depenetrate(box, secs, 0.4);
        if (push[0] != 0 || push[1] != 0 || push[2] != 0) {
            p.setPosition(p.getX() + push[0], p.getY() + push[1], p.getZ() + push[2]);
            if (push[1] > 0 && p.getVelocity().y < 0) p.setVelocity(p.getVelocity().x, 0, p.getVelocity().z);
        }
    }

    private static void pick(MinecraftClient mc, float tickDelta) {
        blockHit = null;
        entityHit = null;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        Vec3d eye = p.getCameraPosVec(tickDelta);
        Vec3d look = p.getRotationVec(tickDelta);
        double reach = mc.interactionManager.getReachDistance();
        blockHit = SlicePicker.raycastBlocks(world, frame, eye.x, eye.y, eye.z, look.x, look.y, look.z, reach,
            pr -> !pr.isAir() && !pr.liquid());
        double best = blockHit != null ? blockHit.dist : reach;
        double[] l = new double[4];
        double[] origin = new double[4];
        double[] axes = new double[16];
        for (ClientEntity ce : entities.values()) {
            if (ce.player) continue; // remote players are hit via vanilla-like rules only when close; skipped for now
            double[] pos = ce.lerp(tickCounter, tickDelta);
            frame.toLocal(pos[0], pos[1] + ce.e.def.height * 0.5, pos[2], pos[3], l);
            if (Math.abs(l[3]) > 3) continue;
            double dx = l[0] - eye.x, dy = l[1] - eye.y, dz = l[2] - eye.z;
            if (dx * dx + dy * dy + dz * dz > (reach + 3) * (reach + 3)) continue;
            double[] ax = ce.e.axes();
            for (BodyPart part : ce.e.def.parts) {
                EntityGeometry.partBox(pos, ax, part, origin, axes);
                double d = SlicePicker.raycastParallelotope(origin, axes, frame, eye.x, eye.y, eye.z, look.x, look.y, look.z, best);
                if (d >= 0 && d < best) { best = d; entityHit = ce; entityHitDist = d; }
            }
        }
        if (entityHit != null) blockHit = blockHit != null && blockHit.dist < entityHitDist ? blockHit : null;
        if (blockHit == null && entityHit == null) miningProgress = 0;
    }

    // ------------------------------------------------------------------ per tick

    public static void tick(MinecraftClient mc) {
        if (!active || mc.player == null || world == null) return;
        tickCounter++;
        ClientPlayerEntity p = mc.player;
        HypersliceConfig cfg = HypersliceConfig.get();

        while (KeyBinds.CYCLE_PLANE.wasPressed()) {
            plane = plane.nextTilting();
            cfg.rotationPlane = plane.name();
            p.sendMessage(Text.literal("Hyperslice: R + scroll now rotates the " + plane + " plane"), true);
        }
        while (KeyBinds.RESET.wasPressed()) smoother.requestReset();
        while (KeyBinds.DEBUG.wasPressed()) { cfg.debugHud = !cfg.debugHud; HypersliceConfig.save(); }
        while (KeyBinds.CONFIG.wasPressed()) mc.setScreen(new dev.hyperslice.client.ui.ConfigScreen(null));

        gravity(p);
        if (frame.revision() != lastSentRev && (tickCounter % 2 == 0 || lastSentRev < 0) || tickCounter % 40 == 0) sendFrame();
        mine(mc, p);

        if (tickCounter % 10 == 0) entities.values().removeIf(e -> e.seenTick < tickCounter - 12);
        if (tickCounter % 100 == 0) world.unloadIdle(120_000_000_000L, true);
    }

    /** Gravity is world -Y. Its in-slice part is vanilla gravity (when slice up == world up); the rest acts along W. */
    private static void gravity(ClientPlayerEntity p) {
        double uy = frame.axis(1, 1);
        boolean tilted = Math.abs(uy) < 0.9995;
        p.setNoGravity(tilted);
        if (tilted && !p.isOnGround() && !p.getAbilities().flying && !p.isTouchingWater()) {
            Vec3d v = p.getVelocity();
            double gx = -frame.axis(0, 1), gy = -frame.axis(1, 1), gz = -frame.axis(2, 1);
            p.setVelocity(v.x + gx * 0.08, v.y + gy * 0.08, v.z + gz * 0.08);
        }
        double gn = -frame.axis(3, 1);
        if (Math.abs(gn) > 1e-3 && !p.getAbilities().flying && !HypersliceConfig.get().phaseThroughW) {
            normalVel = (normalVel + gn * 0.08) * 0.98;
            double moved = moveAlongNormal(p, normalVel);
            if (Math.abs(moved) < Math.abs(normalVel) * 0.5) normalVel = 0;
            resolvePenetration(p);
        } else {
            normalVel = 0;
        }
    }

    private static void sendFrame() {
        PacketByteBuf buf = PacketByteBufs.create();
        Net.writeFrame(buf, frame);
        ClientPlayNetworking.send(Net.SLICE_STATE, buf);
        lastSentRev = frame.revision();
    }

    private static void mine(MinecraftClient mc, ClientPlayerEntity p) {
        if (miningCooldown > 0) miningCooldown--;
        boolean holding = mc.options.attackKey.isPressed() && mc.currentScreen == null && mc.mouse.isCursorLocked();
        if (!holding || blockHit == null || entityHit != null) {
            miningKey = -1;
            miningProgress = 0;
            return;
        }
        SlicePicker.Hit h = blockHit;
        long key = HyperWorld.key(h.bx, h.by & 15, h.bz, h.bw) ^ ((long) h.by << 8);
        if (key != miningKey) { miningKey = key; miningProgress = 0; }
        if (miningCooldown > 0) return;
        BlockState st = BlockBridge.stateOf(h.block);
        float delta = p.isCreative() ? 1f : st.calcBlockBreakingDelta(p, EmptyBlockView.INSTANCE, BlockPos.ORIGIN);
        miningProgress += delta;
        if (tickCounter % 4 == 0) p.swingHand(Hand.MAIN_HAND);
        if (miningProgress >= 1f) {
            sendFrame();
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeInt(h.bx); buf.writeInt(h.by); buf.writeInt(h.bz); buf.writeInt(h.bw);
            ClientPlayNetworking.send(Net.BREAK, buf);
            miningProgress = 0;
            miningKey = -1;
            miningCooldown = 5;
        }
    }

    // ------------------------------------------------------------------ click interception (called from mixins)

    public static boolean interceptAttack() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!active || mc.player == null) return false;
        if (entityHit != null) {
            sendFrame();
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeInt(entityHit.e.id);
            ClientPlayNetworking.send(Net.ATTACK, buf);
            mc.player.swingHand(Hand.MAIN_HAND);
            return true;
        }
        if (blockHit != null) {
            mc.player.swingHand(Hand.MAIN_HAND);
            return true; // progress is handled per tick while the button is held
        }
        return false;
    }

    public static boolean interceptUse() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!active || mc.player == null || blockHit == null) return false;
        if (!(mc.player.getMainHandStack().getItem() instanceof BlockItem)) return false;
        int[] n = blockHit.neighbour();
        sendFrame();
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(n[0]); buf.writeInt(n[1]); buf.writeInt(n[2]); buf.writeInt(n[3]);
        ClientPlayNetworking.send(Net.PLACE, buf);
        mc.player.swingHand(Hand.MAIN_HAND);
        ((MinecraftClientAccessor) mc).hyperslice$setItemUseCooldown(4);
        return true;
    }

    public static long tickCount() { return tickCounter; }

    /** Small helper to avoid a dependency cycle with PhysicsBridge in client code. */
    private static final class PhysicsHelper {
        static Box3 box(ClientPlayerEntity p) { return dev.hyperslice.bridge.PhysicsBridge.box(p); }
    }
}
