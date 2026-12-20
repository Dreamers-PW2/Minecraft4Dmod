package dev.hyperslice.physics;

import dev.hyperslice.math.ParallelotopeSlicer;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Builds the exact slice geometry (convex sections) of all 4D blocks near a region of slice space. This is what
 * collision, picking and fluid queries use, so they always agree with what the renderer draws.
 */
public final class SliceSections {
    private static final ThreadLocal<ParallelotopeSlicer> SLICER = ThreadLocal.withInitial(ParallelotopeSlicer::new);

    private SliceSections() {}

    public static final Predicate<BlockProps> COLLIDABLE = BlockProps::collidable;
    public static final Predicate<BlockProps> LIQUID = BlockProps::liquid;
    public static final Predicate<BlockProps> CLIMBABLE = p -> p.has(BlockProps.CLIMBABLE);
    public static final Predicate<BlockProps> ANY_VISIBLE = p -> !p.isAir();

    public static List<Section> gather(HyperWorld world, SliceFrame f, Box3 region, Predicate<BlockProps> filter) {
        // world-space bounding box of the region (corners at slice normal offset 0; blocks within |s|<=1 are tested)
        double[] mn = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] mx = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 8; i++) {
            var p = f.toWorld((i & 1) == 0 ? region.minX : region.maxX,
                (i & 2) == 0 ? region.minY : region.maxY, (i & 4) == 0 ? region.minZ : region.maxZ);
            for (int k = 0; k < 4; k++) {
                mn[k] = Math.min(mn[k], p.get(k));
                mx[k] = Math.max(mx[k], p.get(k));
            }
        }
        int x0 = (int) Math.floor(mn[0]) - 1, x1 = (int) Math.floor(mx[0]) + 1;
        int y0 = Math.max(0, (int) Math.floor(mn[1]) - 1), y1 = Math.min(HyperWorld.HEIGHT - 1, (int) Math.floor(mx[1]) + 1);
        int z0 = (int) Math.floor(mn[2]) - 1, z1 = (int) Math.floor(mx[2]) + 1;
        int w0 = (int) Math.floor(mn[3]) - 1, w1 = (int) Math.floor(mx[3]) + 1;

        double halfL1 = 0;
        for (int k = 0; k < 4; k++) halfL1 += Math.abs(f.axis(3, k));
        halfL1 = 0.5 * halfL1 + 1e-6;

        ParallelotopeSlicer slicer = SLICER.get();
        double[] origin = new double[4];
        double[] axes = new double[16];
        List<Section> out = new ArrayList<>();
        for (int w = w0; w <= w1; w++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++)
                    for (int x = x0; x <= x1; x++) {
                        double s = f.signedDistance(x + 0.5, y + 0.5, z + 0.5, w + 0.5);
                        if (Math.abs(s) > halfL1) continue;
                        short id = world.getBlock(x, y, z, w);
                        if (id == 0) continue;
                        BlockProps p = dev.hyperslice.world.HyperBlocks.get(id);
                        if (!filter.test(p)) continue;
                        Section sec = build(slicer, f, p, x, y, z, w, origin, axes);
                        if (sec != null && sec.aabbIntersects(region)) out.add(sec);
                    }
        return out;
    }

    public static Section build(ParallelotopeSlicer slicer, SliceFrame f, BlockProps p, int x, int y, int z, int w,
                                double[] origin, double[] axes) {
        origin[0] = x + p.minX; origin[1] = y + p.minY; origin[2] = z + p.minZ; origin[3] = w;
        java.util.Arrays.fill(axes, 0);
        axes[0] = p.maxX - p.minX;
        axes[5] = p.maxY - p.minY;
        axes[10] = p.maxZ - p.minZ;
        axes[15] = 1;
        int n = slicer.crossingPoints(origin, axes, f);
        if (n < 4) return null;
        double[] px = java.util.Arrays.copyOf(slicer.crossX(), n);
        double[] py = java.util.Arrays.copyOf(slicer.crossY(), n);
        double[] pz = java.util.Arrays.copyOf(slicer.crossZ(), n);
        double[] fn = new double[12], ed = new double[12];
        for (int a = 0; a < 4; a++) {
            double ex = slicer.edgeX(a), ey = slicer.edgeY(a), ez = slicer.edgeZ(a);
            ed[a * 3] = ex; ed[a * 3 + 1] = ey; ed[a * 3 + 2] = ez;
            double l = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (l > 1e-9) { fn[a * 3] = ex / l; fn[a * 3 + 1] = ey / l; fn[a * 3 + 2] = ez / l; }
        }
        return new Section(n, px, py, pz, fn, ed, x, y, z, w, p.id);
    }
}
