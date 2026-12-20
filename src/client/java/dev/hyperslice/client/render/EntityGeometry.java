package dev.hyperslice.client.render;

import dev.hyperslice.entity.BodyPart;

/** Maps a body part (model space) to the 4D parallelotope (origin + 4 edge vectors) it occupies in the world. */
public final class EntityGeometry {
    private EntityGeometry() {}

    /**
     * @param pos  entity feet position in 4D
     * @param ax   body axes (right, up, forward, w), 16 doubles, rows
     * @param origin out: min-corner vertex (4)
     * @param axes out: edge vectors (16)
     */
    public static void partBox(double[] pos, double[] ax, BodyPart p, double[] origin, double[] axes) {
        for (int k = 0; k < 4; k++) {
            double e0 = 2 * p.hx() * ax[k], e1 = 2 * p.hy() * ax[4 + k], e2 = 2 * p.hz() * ax[8 + k], e3 = 2 * p.hw() * ax[12 + k];
            axes[k] = e0; axes[4 + k] = e1; axes[8 + k] = e2; axes[12 + k] = e3;
            double c = pos[k] + p.cx() * ax[k] + p.cy() * ax[4 + k] + p.cz() * ax[8 + k];
            origin[k] = c - 0.5 * (e0 + e1 + e2 + e3);
        }
    }
}
