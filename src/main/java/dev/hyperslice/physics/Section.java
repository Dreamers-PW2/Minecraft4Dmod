package dev.hyperslice.physics;

/**
 * The convex 3D polytope in which one 4D block intersects the slice (the exact geometry that is rendered), stored
 * as its vertex set plus the only separating-axis candidates a hypercube section can have: its 4 face-normal
 * directions and 4 edge directions (projections of the 4 hypercube axes).
 */
public final class Section {
    public final int n;
    public final double[] x, y, z;
    public final double[] faceN = new double[12]; // 4 unit normals (3 comps), zero vector = unused
    public final double[] edgeD = new double[12]; // 4 edge directions (unnormalised)
    public final double minX, minY, minZ, maxX, maxY, maxZ;
    public final int bx, by, bz, bw;
    public final short block;

    Section(int n, double[] x, double[] y, double[] z, double[] faceN, double[] edgeD,
            int bx, int by, int bz, int bw, short block) {
        this.n = n;
        this.x = x; this.y = y; this.z = z;
        System.arraycopy(faceN, 0, this.faceN, 0, 12);
        System.arraycopy(edgeD, 0, this.edgeD, 0, 12);
        double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = Double.MAX_VALUE;
        double d = -Double.MAX_VALUE, e = -Double.MAX_VALUE, f = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            a = Math.min(a, x[i]); d = Math.max(d, x[i]);
            b = Math.min(b, y[i]); e = Math.max(e, y[i]);
            c = Math.min(c, z[i]); f = Math.max(f, z[i]);
        }
        minX = a; minY = b; minZ = c; maxX = d; maxY = e; maxZ = f;
        this.bx = bx; this.by = by; this.bz = bz; this.bw = bw; this.block = block;
    }

    public boolean aabbIntersects(Box3 b) {
        return minX < b.maxX && maxX > b.minX && minY < b.maxY && maxY > b.minY && minZ < b.maxZ && maxZ > b.minZ;
    }
}
