package dev.hyperslice.math;

/**
 * The six independent rotation planes of 4D space, expressed in the slice's own local axes
 * (0 = right, 1 = up, 2 = forward, 3 = slice normal / "W").
 *
 * XY, XZ and YZ only spin the 3D coordinate system inside the hyperplane.
 * XW, YW and ZW tilt the hyperplane itself into the fourth dimension.
 */
public enum RotationPlane {
    XY(0, 1, false),
    XZ(0, 2, false),
    YZ(1, 2, false),
    XW(0, 3, true),
    YW(1, 3, true),
    ZW(2, 3, true);

    public final int a;
    public final int b;
    /** True when this plane involves the slice normal, i.e. it really tilts the hyperplane. */
    public final boolean tilts;

    RotationPlane(int a, int b, boolean tilts) {
        this.a = a;
        this.b = b;
        this.tilts = tilts;
    }

    /** Next tilting plane in the cycle XW -> YW -> ZW -> XW. */
    public RotationPlane nextTilting() {
        return switch (this) {
            case XW -> YW;
            case YW -> ZW;
            default -> XW;
        };
    }
}
