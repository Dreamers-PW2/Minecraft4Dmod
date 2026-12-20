package dev.hyperslice.math;

/**
 * Intersects a 4D parallelotope (an affine image of the unit hypercube with orthogonal edges:
 * a block, a scaled/rotated hyper-box of an entity, ...) with a {@link SliceFrame} hyperplane.
 *
 * <h3>Algorithm</h3>
 * A hypercube has 16 vertices, 32 edges, 24 square 2-faces and 8 cubic 3-cells. The section K ∩ H of a convex
 * 4-polytope with a hyperplane is a convex 3-polytope whose faces are the sections of the 8 cells:
 * <ol>
 *   <li>Evaluate the signed distance s(v) of the 16 vertices (incrementally, 1 add per vertex).</li>
 *   <li>Edges whose endpoints disagree on the predicate {@code s > 0} are crossed; the crossing point is found by
 *       linear interpolation. Because s is affine on every square face, a square is crossed by 0 or exactly 2 edges,
 *       so the crossed edges of a cell link up into a single closed loop (no angle sorting, no saddle ambiguity).</li>
 *   <li>The loop is one polygon of the 3D section; its outward normal is the projection of the cell's 4D normal
 *       onto the hyperplane. Texture coordinates come from the cell-local parameters of the crossing points,
 *       projected along the dominant direction of the cutting plane (a triplanar-style choice with bounded stretch).</li>
 * </ol>
 * Using the strict predicate {@code s > 0} acts as a symbolic infinitesimal shift of the hyperplane, so a slice lying
 * exactly on a block boundary (e.g. integer W with the identity frame) consistently selects the block that starts
 * there (half-open intervals) and never produces duplicate or missing geometry.
 *
 * Instances hold scratch buffers and are NOT thread-safe: use one per thread.
 */
public final class ParallelotopeSlicer {
    // ---------------------------------------------------------------- static topology
    private static final int[][] CELL_VERT = new int[8][8];
    private static final int[][] CELL_FREE = new int[8][3];
    private static final int[] EDGE_LA = new int[12];
    private static final int[] EDGE_LB = new int[12];
    private static final int[][] SQUARE = new int[6][4];

    static {
        int[][] edgeId = new int[3][8];
        int e = 0;
        for (int m = 0; m < 3; m++)
            for (int k = 0; k < 8; k++)
                if (((k >> m) & 1) == 0) {
                    EDGE_LA[e] = k;
                    EDGE_LB[e] = k | (1 << m);
                    edgeId[m][k] = e++;
                }
        int sq = 0;
        for (int m = 0; m < 3; m++)
            for (int b = 0; b < 2; b++) {
                int n = 0;
                for (int d = 0; d < 3; d++) {
                    if (d == m) continue;
                    for (int k = 0; k < 8; k++)
                        if (((k >> d) & 1) == 0 && ((k >> m) & 1) == b) SQUARE[sq][n++] = edgeId[d][k];
                }
                sq++;
            }
        for (int c = 0; c < 8; c++) {
            int a = c >> 1, b = c & 1;
            int[] free = new int[3];
            int n = 0;
            for (int i = 0; i < 4; i++) if (i != a) free[n++] = i;
            CELL_FREE[c] = free;
            for (int k = 0; k < 8; k++) {
                int g = b << a;
                for (int j = 0; j < 3; j++) g |= ((k >> j) & 1) << free[j];
                CELL_VERT[c][k] = g;
            }
        }
    }

    // ---------------------------------------------------------------- scratch
    private final double[] s = new double[16];
    private final double[] vx = new double[16], vy = new double[16], vz = new double[16];
    private final double[] dN = new double[4], dX = new double[4], dY = new double[4], dZ = new double[4];
    private final double[] len = new double[4];

    private final boolean[] crossed = new boolean[12];
    private final double[] ex = new double[12], ey = new double[12], ez = new double[12];
    private final double[] ep = new double[36];
    private final int[] adjA = new int[12], adjB = new int[12];
    private final double[] outXyz = new double[36];
    private final double[] outUv = new double[24];

    /** Edge direction i (4D axis i of the object) expressed in slice space. */
    public double edgeX(int i) { return dX[i]; }
    public double edgeY(int i) { return dY[i]; }
    public double edgeZ(int i) { return dZ[i]; }
    public double axisLength(int i) { return len[i]; }

    /**
     * Computes vertex signed distances and slice-space positions.
     * @param origin 4 doubles: the min-corner vertex of the parallelotope in world space
     * @param axes   16 doubles: axes[i*4+k] = component k of edge vector i (orthogonal, length = size along that axis)
     * @return false if the hyperplane certainly misses the object
     */
    public boolean prepare(double[] origin, double[] axes, SliceFrame f) {
        double s0 = 0, x0 = 0, y0 = 0, z0 = 0;
        for (int k = 0; k < 4; k++) {
            double rel = origin[k] - f.originComponent(k);
            s0 += rel * f.axis(3, k);
            x0 += rel * f.axis(0, k);
            y0 += rel * f.axis(1, k);
            z0 += rel * f.axis(2, k);
        }
        double smin = s0, smax = s0;
        for (int i = 0; i < 4; i++) {
            double n = 0, x = 0, y = 0, z = 0, l = 0;
            for (int k = 0; k < 4; k++) {
                double e = axes[i * 4 + k];
                n += e * f.axis(3, k);
                x += e * f.axis(0, k);
                y += e * f.axis(1, k);
                z += e * f.axis(2, k);
                l += e * e;
            }
            dN[i] = n; dX[i] = x; dY[i] = y; dZ[i] = z; len[i] = Math.sqrt(l);
            if (n < 0) smin += n; else smax += n;
        }
        if (smin > 0 || smax <= 0) return false;
        s[0] = s0; vx[0] = x0; vy[0] = y0; vz[0] = z0;
        for (int v = 1; v < 16; v++) {
            int low = Integer.numberOfTrailingZeros(v);
            int p = v & (v - 1);
            s[v] = s[p] + dN[low];
            vx[v] = vx[p] + dX[low];
            vy[v] = vy[p] + dY[low];
            vz[v] = vz[p] + dZ[low];
        }
        return true;
    }

    /** Slices one parallelotope and emits one polygon per intersected selected cell. Returns polygon count. */
    public int slice(double[] origin, double[] axes, SliceFrame f, int cellMask, PolygonSink sink) {
        if (cellMask == 0 || !prepare(origin, axes, f)) return 0;
        int emitted = 0;
        for (int c = 0; c < 8; c++) {
            if (((cellMask >> c) & 1) == 0) continue;
            if (emitCell(c, sink)) emitted++;
        }
        return emitted;
    }

    private boolean emitCell(int c, PolygonSink sink) {
        int[] cv = CELL_VERT[c];
        int[] free = CELL_FREE[c];
        int count = 0;
        for (int e = 0; e < 12; e++) {
            int la = EDGE_LA[e], lb = EDGE_LB[e];
            int va = cv[la], vb = cv[lb];
            double sa = s[va], sb = s[vb];
            boolean pa = sa > 0, pb = sb > 0;
            if (pa == pb) { crossed[e] = false; continue; }
            crossed[e] = true;
            count++;
            double t = sa / (sa - sb);
            ex[e] = vx[va] + t * (vx[vb] - vx[va]);
            ey[e] = vy[va] + t * (vy[vb] - vy[va]);
            ez[e] = vz[va] + t * (vz[vb] - vz[va]);
            for (int j = 0; j < 3; j++) {
                int ba = (la >> j) & 1, bb = (lb >> j) & 1;
                ep[e * 3 + j] = ba + t * (bb - ba);
            }
        }
        if (count < 3) return false;

        for (int e = 0; e < 12; e++) { adjA[e] = -1; adjB[e] = -1; }
        for (int q = 0; q < 6; q++) {
            int e1 = -1, e2 = -1;
            for (int j = 0; j < 4; j++) {
                int e = SQUARE[q][j];
                if (!crossed[e]) continue;
                if (e1 < 0) e1 = e; else e2 = e;
            }
            if (e1 >= 0 && e2 >= 0) {
                if (adjA[e1] < 0) adjA[e1] = e2; else adjB[e1] = e2;
                if (adjA[e2] < 0) adjA[e2] = e1; else adjB[e2] = e1;
            }
        }
        int start = -1;
        for (int e = 0; e < 12; e++) if (crossed[e]) { start = e; break; }
        int[] loop = new int[12]; // tiny, escape-analysed
        int n = 0, prev = -1, cur = start;
        do {
            loop[n++] = cur;
            int next = adjA[cur] != prev ? adjA[cur] : adjB[cur];
            prev = cur;
            cur = next;
        } while (cur != start && cur >= 0 && n < 12);
        if (cur != start || n < 3) return false; // numerically broken loop: skip, never crash

        // merge coincident points (slice passing exactly through hypercube vertices/edges)
        int m = 0;
        for (int i = 0; i < n; i++) {
            int p = loop[i];
            if (m > 0 && near(loop[m - 1], p)) continue;
            loop[m++] = p;
        }
        if (m > 1 && near(loop[0], loop[m - 1])) m--;
        n = m;
        if (n < 3) return false; // zero-area polygon

        // desired outward normal: projection of the 4D cell normal onto the hyperplane
        int a = c >> 1;
        double sign = (c & 1) == 1 ? 1 : -1;
        double inv = len[a] > 1e-12 ? sign / len[a] : 0;
        double nx = dX[a] * inv, ny = dY[a] * inv, nz = dZ[a] * inv;
        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1e-9) return false; // cell parallel to the slice: coplanar, not a boundary face
        nx /= nl; ny /= nl; nz /= nl;

        // winding via Newell vector
        double wx = 0, wy = 0, wz = 0;
        for (int i = 0; i < n; i++) {
            int p = loop[i], q = loop[(i + 1) % n];
            wx += (ey[p] - ey[q]) * (ez[p] + ez[q]);
            wy += (ez[p] - ez[q]) * (ex[p] + ex[q]);
            wz += (ex[p] - ex[q]) * (ey[p] + ey[q]);
        }
        boolean reverse = wx * nx + wy * ny + wz * nz < 0;

        // texture projection: drop the cell parameter with the largest slope of s
        double g0 = Math.abs(dN[free[0]]), g1 = Math.abs(dN[free[1]]), g2 = Math.abs(dN[free[2]]);
        int drop = g0 >= g1 && g0 >= g2 ? 0 : (g1 >= g2 ? 1 : 2);
        int r1 = drop == 0 ? 1 : 0;
        int r2 = drop == 2 ? 1 : 2;
        boolean yFirst = free[r1] == 1, ySecond = free[r2] == 1;

        for (int i = 0; i < n; i++) {
            int src = loop[reverse ? n - 1 - i : i];
            outXyz[i * 3] = ex[src];
            outXyz[i * 3 + 1] = ey[src];
            outXyz[i * 3 + 2] = ez[src];
            double p1 = ep[src * 3 + r1], p2 = ep[src * 3 + r2];
            double u, v;
            if (yFirst) { v = 1 - p1; u = p2; }
            else if (ySecond) { v = 1 - p2; u = p1; }
            else { u = p1; v = p2; }
            outUv[i * 2] = u;
            outUv[i * 2 + 1] = v;
        }
        sink.polygon(c, n, outXyz, outUv, nx, ny, nz);
        return true;
    }

    private boolean near(int a, int b) {
        return Math.abs(ex[a] - ex[b]) + Math.abs(ey[a] - ey[b]) + Math.abs(ez[a] - ez[b]) < 1e-9;
    }

    private final double[] cpX = new double[32], cpY = new double[32], cpZ = new double[32];

    /**
     * Collects the vertices of the 3D section polytope (crossing points of all 32 edges).
     * Returns the count; points are in {@link #crossX()} etc. Returns 0 if the slice misses the object.
     */
    public int crossingPoints(double[] origin, double[] axes, SliceFrame f) {
        if (!prepare(origin, axes, f)) return 0;
        int n = 0;
        for (int i = 0; i < 4; i++)
            for (int v = 0; v < 16; v++) {
                if (((v >> i) & 1) != 0) continue;
                int u = v | (1 << i);
                boolean pa = s[v] > 0, pb = s[u] > 0;
                if (pa == pb) continue;
                double t = s[v] / (s[v] - s[u]);
                cpX[n] = vx[v] + t * (vx[u] - vx[v]);
                cpY[n] = vy[v] + t * (vy[u] - vy[v]);
                cpZ[n] = vz[v] + t * (vz[u] - vz[v]);
                n++;
            }
        return n;
    }

    public double[] crossX() { return cpX; }
    public double[] crossY() { return cpY; }
    public double[] crossZ() { return cpZ; }
}
