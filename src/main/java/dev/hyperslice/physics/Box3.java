package dev.hyperslice.physics;

/** Immutable axis-aligned box in slice-local (vanilla) coordinates. */
public final class Box3 {
    public final double minX, minY, minZ, maxX, maxY, maxZ;

    public Box3(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        this.minX = minX; this.minY = minY; this.minZ = minZ;
        this.maxX = maxX; this.maxY = maxY; this.maxZ = maxZ;
    }

    public static Box3 ofFeet(double x, double y, double z, double width, double height) {
        double h = width / 2;
        return new Box3(x - h, y, z - h, x + h, y + height, z + h);
    }

    public Box3 offset(double dx, double dy, double dz) {
        return new Box3(minX + dx, minY + dy, minZ + dz, maxX + dx, maxY + dy, maxZ + dz);
    }

    public Box3 offsetAxis(int axis, double d) {
        return axis == 0 ? offset(d, 0, 0) : axis == 1 ? offset(0, d, 0) : offset(0, 0, d);
    }

    public Box3 expand(double e) {
        return new Box3(minX - e, minY - e, minZ - e, maxX + e, maxY + e, maxZ + e);
    }

    public Box3 union(Box3 o) {
        return new Box3(Math.min(minX, o.minX), Math.min(minY, o.minY), Math.min(minZ, o.minZ),
            Math.max(maxX, o.maxX), Math.max(maxY, o.maxY), Math.max(maxZ, o.maxZ));
    }

    public boolean intersects(Box3 o) {
        return minX < o.maxX && maxX > o.minX && minY < o.maxY && maxY > o.minY && minZ < o.maxZ && maxZ > o.minZ;
    }

    public double centerX() { return (minX + maxX) * 0.5; }
    public double centerY() { return (minY + maxY) * 0.5; }
    public double centerZ() { return (minZ + maxZ) * 0.5; }
}
