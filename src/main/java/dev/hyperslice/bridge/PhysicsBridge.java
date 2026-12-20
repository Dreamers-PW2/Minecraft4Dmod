package dev.hyperslice.bridge;

import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.physics.Box3;
import dev.hyperslice.physics.Section;
import dev.hyperslice.physics.SliceCollision;
import dev.hyperslice.physics.SliceSections;
import dev.hyperslice.server.HyperServer;
import dev.hyperslice.server.HyperServerWorld;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperWorld;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.fluid.Fluid;

import java.util.List;
import java.util.function.Predicate;

/**
 * Glue between vanilla entity movement (kept for walking, jumping, swimming, items, ...) and the 4D world. Mixins call
 * these functions for entities that live in a hyper world: the local client player and server players. They replace
 * vanilla's block-collision / fluid / ladder queries (which would only see the empty "slice space" world) with queries
 * against the exact sliced geometry, so collision always matches what is rendered.
 */
public final class PhysicsBridge {
    public record Ctx(HyperWorld world, SliceFrame frame) {}

    public interface ClientContext {
        Ctx contextFor(Entity e);
    }

    /** Set by the client entrypoint; null on dedicated servers. */
    public static volatile ClientContext client;

    private PhysicsBridge() {}

    public static Ctx ctx(Entity e) {
        if (e.getWorld().isClient) {
            ClientContext c = client;
            return c == null ? null : c.contextFor(e);
        }
        if (e instanceof ServerPlayerEntity sp) {
            HyperServerWorld hs = HyperServer.get(sp.getServerWorld());
            if (hs == null) return null;
            HyperServerWorld.PlayerSlice s = hs.slices.get(sp.getUuid());
            return s == null ? null : new Ctx(hs.hyper, s.frame);
        }
        return null;
    }

    public static Box3 box(Entity e) {
        Box b = e.getBoundingBox();
        return new Box3(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
    }

    public static Vec3d collide(Entity e, Ctx c, Vec3d m) {
        Box3 box = box(e);
        float step = e.getStepHeight();
        double ext = Math.abs(m.x) + Math.abs(m.y) + Math.abs(m.z) + step + 0.5;
        List<Section> secs = SliceSections.gather(c.world(), c.frame(), box.expand(ext), SliceSections.COLLIDABLE);
        if (secs.isEmpty()) return m;
        double[] r = SliceCollision.collide(box, m.x, m.y, m.z, secs, step, e.isOnGround());
        return new Vec3d(r[0], r[1], r[2]);
    }

    /** Vanilla "do not walk off ledges while sneaking" using sliced ground instead of vanilla blocks. */
    public static Vec3d sneak(Entity e, Ctx c, Vec3d m) {
        double x = m.x, z = m.z;
        float step = e.getStepHeight();
        Box3 box = box(e);
        List<Section> secs = SliceSections.gather(c.world(), c.frame(),
            box.expand(Math.abs(x) + Math.abs(z) + step + 1), SliceSections.COLLIDABLE);
        while (x != 0 && !SliceCollision.blocked(box.offset(x, -step, 0), secs)) x = shrink(x);
        while (z != 0 && !SliceCollision.blocked(box.offset(0, -step, z), secs)) z = shrink(z);
        while (x != 0 && z != 0 && !SliceCollision.blocked(box.offset(x, -step, z), secs)) {
            x = shrink(x);
            z = shrink(z);
        }
        return new Vec3d(x, m.y, z);
    }

    private static double shrink(double v) {
        return Math.abs(v) < 0.05 ? 0 : v - Math.signum(v) * 0.05;
    }

    private static boolean isWater(BlockProps p) { return p.name.equals("minecraft:water"); }
    private static boolean isLava(BlockProps p) { return p.name.equals("minecraft:lava"); }

    /** Replacement for Entity.updateMovementInFluid: returns whether the entity touches the fluid. */
    public static boolean fluid(Entity e, Ctx c, TagKey<Fluid> tag, Object2DoubleMap<TagKey<Fluid>> heights) {
        Predicate<BlockProps> f = tag == FluidTags.WATER ? PhysicsBridge::isWater : tag == FluidTags.LAVA ? PhysicsBridge::isLava : null;
        if (f == null) { heights.put(tag, 0); return false; }
        Box3 box = box(e);
        Box3 shrunk = new Box3(box.minX + 0.001, box.minY + 0.001, box.minZ + 0.001, box.maxX - 0.001, box.maxY - 0.001, box.maxZ - 0.001);
        List<Section> secs = SliceSections.gather(c.world(), c.frame(), shrunk, f);
        double h = 0;
        boolean touching = false;
        for (Section s : secs) {
            if (SliceCollision.overlaps(shrunk, s)) {
                touching = true;
                h = Math.max(h, Math.min(s.maxY, shrunk.maxY) - shrunk.minY);
            }
        }
        heights.put(tag, h);
        return touching;
    }

    public static boolean climbing(LivingEntity e, Ctx c) {
        Box3 box = box(e);
        List<Section> secs = SliceSections.gather(c.world(), c.frame(), box, SliceSections.CLIMBABLE);
        for (Section s : secs) if (SliceCollision.overlaps(box, s)) return true;
        return false;
    }
}
