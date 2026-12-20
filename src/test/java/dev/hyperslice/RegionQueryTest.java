package dev.hyperslice;

import dev.hyperslice.math.*;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class RegionQueryTest {
    @Test
    void reportsEveryChunkTheVisibleSliceTouches() {
        Random r = new Random(21);
        for (int trial = 0; trial < 12; trial++) {
            SliceFrame f = SlicerTest.randomFrame(r);
            f.setOrigin(new Vec4(r.nextInt(400) - 200, 40, r.nextInt(400) - 200, r.nextInt(400) - 200));
            double rad = 48 + r.nextInt(48);
            double cx = r.nextDouble() * 8, cy = r.nextDouble() * 60, cz = r.nextDouble() * 8;

            Set<Long> reported = new HashSet<>();
            RegionQuery.forEachChunk(f, cx, cy, cz, rad, -100, 100, (a, b, c, d) -> reported.add(key(a, b, c, d)));

            // independent check: sample the visible 3D ball densely and map each sample point into its chunk
            Set<Long> reached = new HashSet<>();
            for (int i = 0; i < 120000; i++) {
                double x, y, z;
                do { x = (r.nextDouble() * 2 - 1); y = (r.nextDouble() * 2 - 1); z = (r.nextDouble() * 2 - 1); } while (x * x + y * y + z * z > 1);
                Vec4 p = f.toWorld(cx + x * rad, cy + y * rad, cz + z * rad);
                reached.add(key(Math.floorDiv((int) Math.floor(p.x()), 16), Math.floorDiv((int) Math.floor(p.y()), 16),
                    Math.floorDiv((int) Math.floor(p.z()), 16), Math.floorDiv((int) Math.floor(p.w()), 16)));
            }
            for (long k : reached) assertTrue(reported.contains(k), "missing chunk " + Long.toHexString(k));
            // and it is a tight, 3D-sized set, far smaller than a 4D ball of chunks
            int ballChunks4D = (int) Math.pow(2 * rad / 16 + 1, 4);
            assertTrue(reported.size() < ballChunks4D / 3, reported.size() + " vs 4D box " + ballChunks4D);
        }
    }

    @Test
    void findsChunksFarFromThePlayerInOrdinary4DDistance() {
        // Camera 90 blocks "in front" of the player along a slice tilted 80 degrees into W: the chunks there have
        // a W coordinate far from the player's, but they are exactly what the slice shows.
        SliceFrame f = SliceFrame.identity();
        f.rotateAround(RotationPlane.XW, Math.toRadians(80), 0, 0, 0);
        Vec4 player = f.toWorld(0, 30, 0);
        Set<Long> reported = new HashSet<>();
        RegionQuery.forEachChunk(f, 0, 30, 0, 160, 0, 7, (a, b, c, d) -> reported.add(key(a, b, c, d)));
        Vec4 far = f.toWorld(150, 30, 0);
        long k = key(Math.floorDiv((int) Math.floor(far.x()), 16), 1, Math.floorDiv((int) Math.floor(far.z()), 16),
            Math.floorDiv((int) Math.floor(far.w()), 16));
        assertTrue(reported.contains(k));
        assertTrue(far.w() > 100, "that chunk really is far away in W: " + far);
        assertEquals(150, player.distanceTo(far), 1e-6);
    }

    @Test
    void exactDistanceMatchesBruteForceOnBoxPlane() {
        Random r = new Random(4);
        for (int t = 0; t < 200; t++) {
            double[] n = new double[4];
            double l = 0;
            for (int i = 0; i < 4; i++) { n[i] = r.nextGaussian(); l += n[i] * n[i]; }
            l = Math.sqrt(l);
            for (int i = 0; i < 4; i++) n[i] /= l;
            double[] c = new double[4], lo = new double[4], hi = new double[4];
            for (int i = 0; i < 4; i++) { c[i] = r.nextDouble() * 30; lo[i] = r.nextDouble() * 30; hi[i] = lo[i] + 16; }
            double exact = RegionQuery.minDistSqBoxPlane(lo, hi, c, n);
            if (Double.isInfinite(exact)) continue;
            double brute = Double.MAX_VALUE;
            for (int i = 0; i < 60000; i++) {
                double[] x = new double[4];
                double dot = 0;
                for (int k = 0; k < 4; k++) x[k] = lo[k] + r.nextDouble() * 16;
                // project sample onto the plane through c, keep if still inside the box
                for (int k = 0; k < 4; k++) dot += n[k] * (x[k] - c[k]);
                boolean in = true;
                double d2 = 0;
                for (int k = 0; k < 4; k++) {
                    double p = x[k] - dot * n[k];
                    if (p < lo[k] || p > hi[k]) in = false;
                    d2 += (p - c[k]) * (p - c[k]);
                }
                if (in) brute = Math.min(brute, d2);
            }
            if (brute != Double.MAX_VALUE) assertTrue(exact <= brute + 1e-6, "exact " + exact + " must not exceed sampled " + brute);
        }
    }

    static long key(int a, int b, int c, int d) {
        return ((long) (a & 0xFFFF)) | ((long) (b & 0xFFFF) << 16) | ((long) (c & 0xFFFF) << 32) | ((long) (d & 0xFFFF) << 48);
    }
}
