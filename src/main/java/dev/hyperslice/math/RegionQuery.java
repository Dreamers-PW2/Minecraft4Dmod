package dev.hyperslice.math;

/**
 * Exact enumeration of the 4D chunks (16^4 blocks) that can contribute geometry to the visible part of a slice.
 *
 * "Visible part" = the 3D ball of radius r around a camera point that lies in the hyperplane. A 4D chunk matters
 * iff its box intersects the hyperplane inside that ball. Naively loading a 4D ball around the player would touch
 * O((2r/16)^4) chunks; this query touches only O((2r/16)^3) candidates:
 * <ol>
 *   <li>Choose the pivot axis k with the largest |N_k| and iterate chunk indices over the other three axes only
 *       (within the bounding box of the ball, half-extent r*sqrt(1-N_i^2) per axis).</li>
 *   <li>For each prism, the hyperplane passes through a computable interval of x_k, which gives the (few) chunk
 *       indices along k that the plane actually crosses.</li>
 *   <li>Each candidate gets an exact test: the minimum distance between the camera and (box ∩ hyperplane) is the
 *       solution of a monotone 1D equation (Lagrange multiplier of the clamp-projection), solved by bisection.</li>
 * </ol>
 * The result is independent of the ordinary 4D distance to the player, so chunks the slice crosses far away are found.
 */
public final class RegionQuery {
    public static final int CHUNK = 16;

    @FunctionalInterface
    public interface ChunkConsumer {
        void accept(int cx, int cy, int cz, int cw);
    }

    private RegionQuery() {}

    /**
     * @param camX camera position in slice-local coordinates
     * @param minCy,maxCy inclusive range of valid vertical chunk indices
     * @return number of chunks reported
     */
    public static int forEachChunk(SliceFrame f, double camX, double camY, double camZ, double radius,
                                   int minCy, int maxCy, ChunkConsumer out) {
        Vec4 cw = f.toWorld(camX, camY, camZ);
        double[] c = {cw.x(), cw.y(), cw.z(), cw.w()};
        double[] n = new double[4];
        for (int i = 0; i < 4; i++) n[i] = f.axis(3, i);

        int[] lo = new int[4], hi = new int[4];
        for (int i = 0; i < 4; i++) {
            double h = radius * Math.sqrt(Math.max(0, 1 - n[i] * n[i])) + 1e-6;
            lo[i] = Math.floorDiv((int) Math.floor(c[i] - h), CHUNK);
            hi[i] = Math.floorDiv((int) Math.floor(c[i] + h), CHUNK);
        }
        lo[1] = Math.max(lo[1], minCy);
        hi[1] = Math.min(hi[1], maxCy);
        if (lo[1] > hi[1]) return 0;

        int k = 0;
        for (int i = 1; i < 4; i++) if (Math.abs(n[i]) > Math.abs(n[k])) k = i;
        int[] o = new int[3];
        int m = 0;
        for (int i = 0; i < 4; i++) if (i != k) o[m++] = i;

        double r2 = radius * radius;
        double[] blo = new double[4], bhi = new double[4];
        int[] idx = new int[4];
        int count = 0;
        for (int a = lo[o[0]]; a <= hi[o[0]]; a++)
            for (int b = lo[o[1]]; b <= hi[o[1]]; b++)
                for (int d = lo[o[2]]; d <= hi[o[2]]; d++) {
                    idx[o[0]] = a; idx[o[1]] = b; idx[o[2]] = d;
                    double smin = 0, smax = 0;
                    for (int q = 0; q < 3; q++) {
                        int ax = o[q];
                        double x0 = idx[ax] * CHUNK - c[ax], x1 = x0 + CHUNK;
                        double t0 = n[ax] * x0, t1 = n[ax] * x1;
                        smin += Math.min(t0, t1);
                        smax += Math.max(t0, t1);
                    }
                    double e0 = c[k] - smax / n[k], e1 = c[k] - smin / n[k];
                    double xlo = Math.min(e0, e1), xhi = Math.max(e0, e1);
                    int kl = Math.max(lo[k], Math.floorDiv((int) Math.floor(xlo), CHUNK));
                    int kh = Math.min(hi[k], Math.floorDiv((int) Math.floor(xhi), CHUNK));
                    for (int ik = kl; ik <= kh; ik++) {
                        idx[k] = ik;
                        for (int i = 0; i < 4; i++) { blo[i] = idx[i] * CHUNK; bhi[i] = blo[i] + CHUNK; }
                        if (minDistSqBoxPlane(blo, bhi, c, n) <= r2) {
                            out.accept(idx[0], idx[1], idx[2], idx[3]);
                            count++;
                        }
                    }
                }
        return count;
    }

    /**
     * Minimum squared distance from point c (lying on the hyperplane n.x = n.c) to box ∩ hyperplane.
     * Returns +inf if the box does not meet the hyperplane.
     */
    public static double minDistSqBoxPlane(double[] lo, double[] hi, double[] c, double[] n) {
        double target = 0, gmin = 0, gmax = 0;
        for (int i = 0; i < 4; i++) {
            target += n[i] * c[i];
            double a = n[i] * lo[i], b = n[i] * hi[i];
            gmin += Math.min(a, b);
            gmax += Math.max(a, b);
        }
        double eps = 1e-9 * (1 + Math.abs(target));
        if (target < gmin - eps || target > gmax + eps) return Double.POSITIVE_INFINITY;

        double l = -1e6, h = 1e6;
        for (int it = 0; it < 48; it++) {
            double mid = 0.5 * (l + h);
            double g = 0;
            for (int i = 0; i < 4; i++) g += n[i] * clamp(c[i] + mid * n[i], lo[i], hi[i]);
            if (g < target) l = mid; else h = mid;
        }
        double lam = 0.5 * (l + h), d2 = 0;
        for (int i = 0; i < 4; i++) {
            double x = clamp(c[i] + lam * n[i], lo[i], hi[i]);
            d2 += (x - c[i]) * (x - c[i]);
        }
        return d2;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
