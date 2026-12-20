package dev.hyperslice.math;

/**
 * Turns discrete input (scroll ticks, key presses) into smooth, continuous slice motion.
 *
 * Rotation requests accumulate as "pending" angles per rotation plane; every update a fraction
 * {@code 1 - exp(-dt/tau)} of the pending angle is applied as an exact plane rotation around the pivot (the player),
 * so the total rotation is never lost or scaled and the player never moves. Reset uses a {@link RotationPath}.
 */
public final class SliceSmoother {
    private final SliceFrame frame;
    private final double[] pending = new double[RotationPlane.values().length];
    private RotationPath resetPath;
    private double resetS;

    public SliceSmoother(SliceFrame frame) {
        this.frame = frame;
    }

    public SliceFrame frame() { return frame; }

    public void addRotation(RotationPlane plane, double radians) {
        cancelReset();
        pending[plane.ordinal()] += radians;
    }

    public double pending(RotationPlane plane) { return pending[plane.ordinal()]; }

    public void requestReset() {
        java.util.Arrays.fill(pending, 0);
        resetPath = new RotationPath(frame.orientation());
        resetS = 1;
    }

    public void cancelReset() { resetPath = null; }

    public boolean isAnimating() {
        if (resetPath != null) return true;
        for (double p : pending) if (Math.abs(p) > 1e-7) return true;
        return false;
    }

    /**
     * @param smoothing time constant in seconds (0 = instantaneous)
     * @return true if the frame changed
     */
    public boolean update(double dt, double smoothing, double px, double py, double pz) {
        boolean changed = false;
        double k = smoothing <= 1e-4 ? 1.0 : 1.0 - Math.exp(-dt / smoothing);
        if (resetPath != null) {
            resetS = k >= 1 ? 0 : resetS * (1.0 - k);
            if (resetS < 0.002) {
                resetS = 0;
            }
            frame.setOrientationAround(resetPath.at(resetS), px, py, pz);
            if (resetS == 0) resetPath = null;
            return true;
        }
        for (RotationPlane plane : RotationPlane.values()) {
            int i = plane.ordinal();
            double p = pending[i];
            if (Math.abs(p) <= 1e-7) { pending[i] = 0; continue; }
            double d = p * k;
            if (Math.abs(p - d) < 2e-5) d = p;
            pending[i] = p - d;
            frame.rotateAround(plane, d, px, py, pz);
            changed = true;
        }
        return changed;
    }
}
