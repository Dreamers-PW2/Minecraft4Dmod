package dev.hyperslice.client;

import dev.hyperslice.entity.HyperEntity;

/** Client-side replica of a 4D entity, interpolated between server snapshots. */
public final class ClientEntity {
    public final HyperEntity e;
    public final boolean player;
    public final double[] prev = new double[4];
    public final double[] cur = new double[4];
    public long seenTick;
    public int hurt;
    public long updateTick;

    public ClientEntity(HyperEntity e, boolean player) {
        this.e = e;
        this.player = player;
    }

    /** Position interpolated across the ~2 tick snapshot interval. */
    public double[] lerp(long nowTick, float tickDelta) {
        double t = Math.min(1.0, ((nowTick - updateTick) + tickDelta) / 2.0);
        double[] r = new double[4];
        for (int k = 0; k < 4; k++) r[k] = prev[k] + (cur[k] - prev[k]) * t;
        return r;
    }
}
