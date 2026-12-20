package dev.hyperslice.math;

/** Immutable 4D vector (X, Y, Z, W). All world-space positions in Hyperslice are Vec4. */
public record Vec4(double x, double y, double z, double w) {
    public static final Vec4 ZERO = new Vec4(0, 0, 0, 0);

    public static Vec4 axis(int i) {
        return switch (i) {
            case 0 -> new Vec4(1, 0, 0, 0);
            case 1 -> new Vec4(0, 1, 0, 0);
            case 2 -> new Vec4(0, 0, 1, 0);
            default -> new Vec4(0, 0, 0, 1);
        };
    }

    public static Vec4 of(double[] a, int off) {
        return new Vec4(a[off], a[off + 1], a[off + 2], a[off + 3]);
    }

    public double get(int i) {
        return switch (i) {
            case 0 -> x;
            case 1 -> y;
            case 2 -> z;
            default -> w;
        };
    }

    public Vec4 with(int i, double v) {
        return new Vec4(i == 0 ? v : x, i == 1 ? v : y, i == 2 ? v : z, i == 3 ? v : w);
    }

    public Vec4 add(Vec4 o) { return new Vec4(x + o.x, y + o.y, z + o.z, w + o.w); }
    public Vec4 sub(Vec4 o) { return new Vec4(x - o.x, y - o.y, z - o.z, w - o.w); }
    public Vec4 scale(double s) { return new Vec4(x * s, y * s, z * s, w * s); }
    public double dot(Vec4 o) { return x * o.x + y * o.y + z * o.z + w * o.w; }
    public double lengthSq() { return dot(this); }
    public double length() { return Math.sqrt(lengthSq()); }
    public double distanceTo(Vec4 o) { return sub(o).length(); }
    public double distanceSqTo(Vec4 o) { return sub(o).lengthSq(); }

    public Vec4 normalized() {
        double l = length();
        return l < 1e-12 ? this : scale(1.0 / l);
    }

    public Vec4 lerp(Vec4 o, double t) {
        return new Vec4(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t, w + (o.w - w) * t);
    }

    public double[] toArray() { return new double[] {x, y, z, w}; }

    @Override
    public String toString() {
        return String.format("(%.3f, %.3f, %.3f, %.3f)", x, y, z, w);
    }
}
