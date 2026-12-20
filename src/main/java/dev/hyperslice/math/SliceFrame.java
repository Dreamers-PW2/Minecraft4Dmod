package dev.hyperslice.math;

/**
 * A 3D hyperplane ("slice") embedded in 4D world space, together with an orthonormal
 * coordinate system on it.
 *
 * <pre>
 *   world point  X = A + lx * R + ly * U + lz * F        (lx,ly,lz) = slice-local ("vanilla") coordinates
 *   hyperplane   { X : N . (X - A) = 0 }
 * </pre>
 *
 * R (right), U (up), F (forward) lie in the hyperplane, N is its unit normal. All four axes
 * are 4D unit vectors and mutually orthogonal. The slice-local coordinates (lx,ly,lz) are the
 * ordinary Minecraft coordinates the player experiences; the frame is the mapping to the 4D world.
 *
 * Rotating the frame around a pivot (the player) keeps the pivot's world position fixed, so rotation
 * never moves the player. Translating along N moves the player through the fourth dimension.
 */
public final class SliceFrame {
    public static final int RIGHT = 0, UP = 1, FORWARD = 2, NORMAL = 3;
    private static final int REORTHO_INTERVAL = 32;

    private final double[] ax = new double[16]; // ax[i*4+k] = component k of slice axis i
    private double ox, oy, oz, ow;
    private int revision;
    private int rotationsSinceOrtho;

    public SliceFrame() {
        ax[0] = ax[5] = ax[10] = ax[15] = 1;
    }

    public static SliceFrame identity() { return new SliceFrame(); }

    public SliceFrame copy() {
        SliceFrame f = new SliceFrame();
        f.set(this);
        return f;
    }

    public void set(SliceFrame o) {
        System.arraycopy(o.ax, 0, ax, 0, 16);
        ox = o.ox; oy = o.oy; oz = o.oz; ow = o.ow;
        revision++;
    }

    /** Monotonic counter, incremented on every change. Used as cache key by meshers. */
    public int revision() { return revision; }

    public double axis(int i, int k) { return ax[i * 4 + k]; }
    public Vec4 axisVec(int i) { return Vec4.of(ax, i * 4); }
    public Vec4 normal() { return axisVec(NORMAL); }
    public Vec4 origin() { return new Vec4(ox, oy, oz, ow); }
    public double originComponent(int k) { return k == 0 ? ox : k == 1 ? oy : k == 2 ? oz : ow; }
    public Mat4 orientation() { return new Mat4(ax); }

    // ------------------------------------------------------------------ coordinates

    public Vec4 toWorld(double lx, double ly, double lz) { return toWorld(lx, ly, lz, 0); }

    public Vec4 toWorld(double lx, double ly, double lz, double ln) {
        return new Vec4(
            ox + lx * ax[0] + ly * ax[4] + lz * ax[8] + ln * ax[12],
            oy + lx * ax[1] + ly * ax[5] + lz * ax[9] + ln * ax[13],
            oz + lx * ax[2] + ly * ax[6] + lz * ax[10] + ln * ax[14],
            ow + lx * ax[3] + ly * ax[7] + lz * ax[11] + ln * ax[15]);
    }

    /** Local coordinates (lx, ly, lz, ln) of a world point; ln is the signed distance from the hyperplane. */
    public void toLocal(double wx, double wy, double wz, double ww, double[] out4) {
        double dx = wx - ox, dy = wy - oy, dz = wz - oz, dw = ww - ow;
        for (int i = 0; i < 4; i++)
            out4[i] = dx * ax[i * 4] + dy * ax[i * 4 + 1] + dz * ax[i * 4 + 2] + dw * ax[i * 4 + 3];
    }

    public double[] toLocal(Vec4 p) {
        double[] r = new double[4];
        toLocal(p.x(), p.y(), p.z(), p.w(), r);
        return r;
    }

    /** Signed distance from the hyperplane (N . (p - A)). */
    public double signedDistance(double wx, double wy, double wz, double ww) {
        return (wx - ox) * ax[12] + (wy - oy) * ax[13] + (wz - oz) * ax[14] + (ww - ow) * ax[15];
    }

    /** Direction in 4D of a slice-local direction vector. */
    public Vec4 directionToWorld(double lx, double ly, double lz) {
        return new Vec4(
            lx * ax[0] + ly * ax[4] + lz * ax[8],
            lx * ax[1] + ly * ax[5] + lz * ax[9],
            lx * ax[2] + ly * ax[6] + lz * ax[10],
            lx * ax[3] + ly * ax[7] + lz * ax[11]);
    }

    // ------------------------------------------------------------------ mutation

    /**
     * Rotates the frame in the local plane (a,b) by {@code angle} radians, keeping the world point at local
     * coordinates (px,py,pz) fixed. New axes: a' = cos*a + sin*b, b' = -sin*a + cos*b.
     */
    public void rotateAround(int a, int b, double angle, double px, double py, double pz) {
        if (a == b) throw new IllegalArgumentException();
        Vec4 pivot = toWorld(px, py, pz);
        double c = Math.cos(angle), s = Math.sin(angle);
        for (int k = 0; k < 4; k++) {
            double va = ax[a * 4 + k], vb = ax[b * 4 + k];
            ax[a * 4 + k] = c * va + s * vb;
            ax[b * 4 + k] = -s * va + c * vb;
        }
        if (++rotationsSinceOrtho >= REORTHO_INTERVAL) orthonormalizeAxes();
        reanchor(pivot, px, py, pz);
        revision++;
    }

    public void rotateAround(RotationPlane plane, double angle, double px, double py, double pz) {
        rotateAround(plane.a, plane.b, angle, px, py, pz);
    }

    /** Replaces the orientation (rows = axes) while keeping the world point at local (px,py,pz) fixed. */
    public void setOrientationAround(Mat4 orientation, double px, double py, double pz) {
        Vec4 pivot = toWorld(px, py, pz);
        double[] a = orientation.toArray();
        System.arraycopy(a, 0, ax, 0, 16);
        orthonormalizeAxes();
        reanchor(pivot, px, py, pz);
        revision++;
    }

    private void reanchor(Vec4 pivotWorld, double px, double py, double pz) {
        ox = pivotWorld.x() - (px * ax[0] + py * ax[4] + pz * ax[8]);
        oy = pivotWorld.y() - (px * ax[1] + py * ax[5] + pz * ax[9]);
        oz = pivotWorld.z() - (px * ax[2] + py * ax[6] + pz * ax[10]);
        ow = pivotWorld.w() - (px * ax[3] + py * ax[7] + pz * ax[11]);
    }

    /** Moves the whole slice (and therefore the player living in it) along the hyperplane normal. */
    public void translateAlongNormal(double d) {
        ox += d * ax[12]; oy += d * ax[13]; oz += d * ax[14]; ow += d * ax[15];
        revision++;
    }

    public void translateWorld(double dx, double dy, double dz, double dw) {
        ox += dx; oy += dy; oz += dz; ow += dw;
        revision++;
    }

    public void setOrigin(Vec4 o) {
        ox = o.x(); oy = o.y(); oz = o.z(); ow = o.w();
        revision++;
    }

    /** Anchors the frame so that local coordinates (lx,ly,lz) correspond to the given world point. */
    public void anchorLocalAt(Vec4 world, double lx, double ly, double lz) {
        reanchor(world, lx, ly, lz);
        revision++;
    }

    public void orthonormalize() {
        orthonormalizeAxes();
        revision++;
    }

    private void orthonormalizeAxes() {
        Mat4 o = new Mat4(ax).orthonormalizedRows();
        System.arraycopy(o.toArray(), 0, ax, 0, 16);
        rotationsSinceOrtho = 0;
    }

    public boolean isOrthonormal(double eps) {
        return new Mat4(ax).isRotation(eps);
    }

    /** Angle (radians) between the slice normal and the world W axis: 0 = ordinary XYZ slice. */
    public double tiltAngle() {
        return Math.acos(Math.max(-1, Math.min(1, ax[15])));
    }

    @Override
    public String toString() {
        return "SliceFrame{origin=" + origin() + ", R=" + axisVec(0) + ", U=" + axisVec(1)
            + ", F=" + axisVec(2) + ", N=" + axisVec(3) + "}";
    }
}
