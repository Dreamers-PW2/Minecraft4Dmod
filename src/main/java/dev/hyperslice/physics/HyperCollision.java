package dev.hyperslice.physics;

import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import dev.hyperslice.world.HyperWorld;

/**
 * Collision of full 4D axis-aligned boxes against the voxel world, for entities (mobs) that live in 4D and are not
 * tied to any slice. Axis-by-axis resolution identical in spirit to vanilla, generalised to four axes.
 * Boxes are given as min/max arrays over (x, y, z, w).
 */
public final class HyperCollision {
    private static final double EPS = 1e-7;

    private HyperCollision() {}

    /** Moves {@code min/max} by {@code motion} in place (y first, then the others by descending magnitude). Returns flags: bit0 = onGround, bit1 = horizontal hit. */
    public static int move(HyperWorld world, double[] min, double[] max, double[] motion, double stepHeight, boolean wasOnGround) {
        double[] start = {min[0], min[1], min[2], min[3]};
        double[] smin = min.clone(), smax = max.clone();
        int flags = resolve(world, min, max, motion);
        boolean horizontalHit = (flags & 2) != 0;
        if (stepHeight > 0 && (wasOnGround || (flags & 1) != 0) && horizontalHit) {
            double[] rmin = smin.clone(), rmax = smax.clone();
            double[] up = {0, stepHeight, 0, 0};
            resolve(world, rmin, rmax, up);
            double[] horiz = {motion[0], 0, motion[2], motion[3]};
            resolve(world, rmin, rmax, horiz);
            double[] down = {0, -(rmin[1] - smin[1]) + Math.min(0, motion[1]), 0, 0};
            resolve(world, rmin, rmax, down);
            double d1 = sq(min[0] - start[0]) + sq(min[2] - start[2]) + sq(min[3] - start[3]);
            double d2 = sq(rmin[0] - start[0]) + sq(rmin[2] - start[2]) + sq(rmin[3] - start[3]);
            if (d2 > d1 + 1e-9) {
                System.arraycopy(rmin, 0, min, 0, 4);
                System.arraycopy(rmax, 0, max, 0, 4);
                flags = (flags & ~2) | 1;
            }
        }
        return flags;
    }

    private static double sq(double v) { return v * v; }

    private static int resolve(HyperWorld world, double[] min, double[] max, double[] motion) {
        int flags = 0;
        double[] actual = new double[4];
        actual[1] = moveAxis(world, min, max, 1, motion[1]);
        if (actual[1] != motion[1] && motion[1] < 0) flags |= 1;
        Integer[] order = {0, 2, 3};
        java.util.Arrays.sort(order, (a, b) -> Double.compare(Math.abs(motion[b]), Math.abs(motion[a])));
        for (int a : order) {
            actual[a] = moveAxis(world, min, max, a, motion[a]);
            if (Math.abs(actual[a] - motion[a]) > 1e-9) flags |= 2;
        }
        return flags;
    }

    private static double moveAxis(HyperWorld world, double[] min, double[] max, int axis, double d) {
        if (d == 0) return 0;
        double[] lo = min.clone(), hi = max.clone();
        if (d > 0) hi[axis] += d; else lo[axis] += d;
        int[] a = new int[4], b = new int[4];
        for (int i = 0; i < 4; i++) {
            a[i] = (int) Math.floor(lo[i] - 1e-9) - (i == 1 ? 0 : 0);
            b[i] = (int) Math.floor(hi[i] + 1e-9);
        }
        a[1] = Math.max(a[1], 0);
        b[1] = Math.min(b[1], HyperWorld.HEIGHT - 1);
        double result = d;
        for (int w = a[3]; w <= b[3]; w++)
            for (int y = a[1]; y <= b[1]; y++)
                for (int z = a[2]; z <= b[2]; z++)
                    for (int x = a[0]; x <= b[0]; x++) {
                        short id = world.getBlock(x, y, z, w);
                        if (id == 0) continue;
                        BlockProps p = HyperBlocks.get(id);
                        if (!p.collidable()) continue;
                        double[] bmin = {x + p.minX, y + p.minY, z + p.minZ, w};
                        double[] bmax = {x + p.maxX, y + p.maxY, z + p.maxZ, w + 1};
                        boolean overlapOthers = true;
                        for (int i = 0; i < 4 && overlapOthers; i++) {
                            if (i == axis) continue;
                            overlapOthers = max[i] > bmin[i] + EPS && min[i] < bmax[i] - EPS;
                        }
                        if (!overlapOthers) continue;
                        if (d > 0) {
                            double gap = bmin[axis] - max[axis];
                            if (gap >= -EPS && gap < result) result = Math.max(0, gap);
                        } else {
                            double gap = bmax[axis] - min[axis];
                            if (gap <= EPS && gap > result) result = Math.min(0, gap);
                        }
                    }
        min[axis] += result;
        max[axis] += result;
        return result;
    }

    /** True if the 4D box overlaps any block satisfying the filter (used for fluid / climbing / spawn checks). */
    public static boolean overlapsAny(HyperWorld world, double[] min, double[] max, java.util.function.Predicate<BlockProps> f) {
        int[] a = new int[4], b = new int[4];
        for (int i = 0; i < 4; i++) { a[i] = (int) Math.floor(min[i] + EPS); b[i] = (int) Math.floor(max[i] - EPS); }
        a[1] = Math.max(a[1], 0);
        b[1] = Math.min(b[1], HyperWorld.HEIGHT - 1);
        for (int w = a[3]; w <= b[3]; w++)
            for (int y = a[1]; y <= b[1]; y++)
                for (int z = a[2]; z <= b[2]; z++)
                    for (int x = a[0]; x <= b[0]; x++) {
                        short id = world.getBlock(x, y, z, w);
                        if (id != 0 && f.test(HyperBlocks.get(id))) return true;
                    }
        return false;
    }
}
