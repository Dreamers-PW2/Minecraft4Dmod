package dev.hyperslice.math;

/**
 * A continuous path of 4D rotations from the identity (s = 0) to a given rotation matrix (s = 1).
 *
 * The matrix is factorised with Givens rotations (QR), M = G1(t1) G2(t2) ... Gk(tk) * D, where D is a
 * product of pi-rotations that fixes the diagonal signs. Scaling every angle by s gives a smooth path
 * with no gimbal/antipodal degeneracy (unlike nlerp of the rows). It is used for the smooth
 * "reset slice orientation" animation: path.at(1 - progress) walks from the current orientation to identity.
 */
public final class RotationPath {
    private final int[] pa = new int[16];
    private final int[] pb = new int[16];
    private final double[] ang = new double[16];
    private int count;
    private final Mat4 target;

    public RotationPath(Mat4 rotation) {
        this.target = rotation;
        double[] a = rotation.orthonormalizedRows().toArray();
        for (int j = 0; j < 3; j++) {
            for (int i = 3; i > j; i--) {
                double top = a[(i - 1) * 4 + j], bot = a[i * 4 + j];
                if (Math.abs(bot) < 1e-15) continue;
                double th = Math.atan2(bot, top);
                double c = Math.cos(th), s = Math.sin(th);
                for (int k = 0; k < 4; k++) {
                    double u = a[(i - 1) * 4 + k], v = a[i * 4 + k];
                    a[(i - 1) * 4 + k] = c * u + s * v;
                    a[i * 4 + k] = -s * u + c * v;
                }
                add(i - 1, i, th);
            }
        }
        // diagonal is now +-1 with an even number of -1: pair them up with pi rotations
        int first = -1;
        for (int i = 0; i < 4; i++) {
            if (a[i * 4 + i] < 0) {
                if (first < 0) first = i;
                else { add(first, i, Math.PI); first = -1; }
            }
        }
    }

    private void add(int a, int b, double angle) {
        pa[count] = a; pb[count] = b; ang[count] = angle; count++;
    }

    /** Rotation at path parameter s in [0,1]; at(0) = identity, at(1) = the original matrix. */
    public Mat4 at(double s) {
        Mat4 r = Mat4.identity();
        for (int i = 0; i < count; i++) r = r.mul(Mat4.rotation(pa[i], pb[i], ang[i] * s));
        return r;
    }

    public Mat4 target() { return target; }
}
