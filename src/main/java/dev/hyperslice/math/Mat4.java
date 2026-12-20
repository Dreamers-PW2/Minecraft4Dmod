package dev.hyperslice.math;

/**
 * Immutable 4x4 double matrix, row-major. Used for 4D rotations.
 * Convention: {@link #apply(Vec4)} computes M * v (column vector).
 */
public final class Mat4 {
    private final double[] m;

    public Mat4(double[] rowMajor) {
        if (rowMajor.length != 16) throw new IllegalArgumentException("need 16 values");
        this.m = rowMajor.clone();
    }

    public static Mat4 identity() {
        return new Mat4(new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
    }

    /**
     * Rotation by {@code angle} in the plane spanned by axes a and b (a != b).
     * Positive angle rotates axis a towards axis b: M[a][a]=cos, M[a][b]=-sin, M[b][a]=sin, M[b][b]=cos.
     */
    public static Mat4 rotation(int a, int b, double angle) {
        double[] r = identity().m;
        double c = Math.cos(angle), s = Math.sin(angle);
        r[a * 4 + a] = c;
        r[a * 4 + b] = -s;
        r[b * 4 + a] = s;
        r[b * 4 + b] = c;
        return new Mat4(r);
    }

    public static Mat4 fromRows(Vec4 r0, Vec4 r1, Vec4 r2, Vec4 r3) {
        return new Mat4(new double[] {
            r0.x(), r0.y(), r0.z(), r0.w(),
            r1.x(), r1.y(), r1.z(), r1.w(),
            r2.x(), r2.y(), r2.z(), r2.w(),
            r3.x(), r3.y(), r3.z(), r3.w()});
    }

    public double get(int r, int c) { return m[r * 4 + c]; }
    public double[] toArray() { return m.clone(); }
    public Vec4 row(int r) { return Vec4.of(m, r * 4); }
    public Vec4 col(int c) { return new Vec4(m[c], m[4 + c], m[8 + c], m[12 + c]); }

    public Mat4 mul(Mat4 o) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++)
            for (int j = 0; j < 4; j++) {
                double s = 0;
                for (int k = 0; k < 4; k++) s += m[i * 4 + k] * o.m[k * 4 + j];
                r[i * 4 + j] = s;
            }
        return new Mat4(r);
    }

    public Mat4 transpose() {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) r[j * 4 + i] = m[i * 4 + j];
        return new Mat4(r);
    }

    public Vec4 apply(Vec4 v) {
        return new Vec4(
            m[0] * v.x() + m[1] * v.y() + m[2] * v.z() + m[3] * v.w(),
            m[4] * v.x() + m[5] * v.y() + m[6] * v.z() + m[7] * v.w(),
            m[8] * v.x() + m[9] * v.y() + m[10] * v.z() + m[11] * v.w(),
            m[12] * v.x() + m[13] * v.y() + m[14] * v.z() + m[15] * v.w());
    }

    public double determinant() {
        double[] a = m.clone();
        double det = 1;
        for (int c = 0; c < 4; c++) {
            int p = c;
            for (int r = c + 1; r < 4; r++) if (Math.abs(a[r * 4 + c]) > Math.abs(a[p * 4 + c])) p = r;
            if (Math.abs(a[p * 4 + c]) < 1e-14) return 0;
            if (p != c) {
                for (int k = 0; k < 4; k++) { double t = a[c * 4 + k]; a[c * 4 + k] = a[p * 4 + k]; a[p * 4 + k] = t; }
                det = -det;
            }
            det *= a[c * 4 + c];
            for (int r = c + 1; r < 4; r++) {
                double f = a[r * 4 + c] / a[c * 4 + c];
                for (int k = c; k < 4; k++) a[r * 4 + k] -= f * a[c * 4 + k];
            }
        }
        return det;
    }

    /** Gram-Schmidt on the rows; removes numerical drift while keeping row 0 exact in direction. */
    public Mat4 orthonormalizedRows() {
        double[] r = m.clone();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < i; j++) {
                double d = 0;
                for (int k = 0; k < 4; k++) d += r[i * 4 + k] * r[j * 4 + k];
                for (int k = 0; k < 4; k++) r[i * 4 + k] -= d * r[j * 4 + k];
            }
            double l = 0;
            for (int k = 0; k < 4; k++) l += r[i * 4 + k] * r[i * 4 + k];
            l = Math.sqrt(l);
            if (l < 1e-12) throw new IllegalStateException("degenerate matrix");
            for (int k = 0; k < 4; k++) r[i * 4 + k] /= l;
        }
        return new Mat4(r);
    }

    public boolean isRotation(double eps) {
        Mat4 p = mul(transpose());
        for (int i = 0; i < 4; i++)
            for (int j = 0; j < 4; j++)
                if (Math.abs(p.get(i, j) - (i == j ? 1 : 0)) > eps) return false;
        return Math.abs(determinant() - 1) < eps;
    }

    public boolean approxEquals(Mat4 o, double eps) {
        for (int i = 0; i < 16; i++) if (Math.abs(m[i] - o.m[i]) > eps) return false;
        return true;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            sb.append(String.format("[% .3f % .3f % .3f % .3f]%n", m[i * 4], m[i * 4 + 1], m[i * 4 + 2], m[i * 4 + 3]));
        }
        return sb.toString();
    }
}
