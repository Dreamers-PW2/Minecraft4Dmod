package dev.hyperslice.entity;

import dev.hyperslice.math.Vec4;

/**
 * A mob or other entity living in the 4D world. It has a genuine 4D position and velocity and a 4D hit-box
 * (width x height x width x W-thickness); it is simulated whether or not any player's slice currently intersects it.
 */
public final class HyperEntity {
    public final int id;
    public final EntityDef def;
    public final double[] pos = new double[4];   // x, y (feet), z, w
    public final double[] vel = new double[4];
    public float yaw;                             // heading in the XZ plane, radians
    public float health;
    public boolean onGround;
    public boolean inWater;

    // AI state (server only)
    int wanderTicks;
    final double[] wanderDir = new double[4];
    int attackCooldown;
    int hurtTicks;
    int fuse = -1;
    int fleeTicks;
    final double[] fleeDir = new double[4];
    int lastUpdateTick;

    public HyperEntity(int id, EntityDef def) {
        this.id = id;
        this.def = def;
        this.health = def.maxHealth;
    }

    public Vec4 position() { return new Vec4(pos[0], pos[1], pos[2], pos[3]); }
    public Vec4 center() { return new Vec4(pos[0], pos[1] + def.height * 0.5, pos[2], pos[3]); }
    public void setPosition(double x, double y, double z, double w) { pos[0] = x; pos[1] = y; pos[2] = z; pos[3] = w; }
    public boolean isDead() { return health <= 0; }
    public int hurtTicks() { return hurtTicks; }

    public double[] boxMin() {
        return new double[] {pos[0] - def.width / 2, pos[1], pos[2] - def.width / 2, pos[3] - def.wThickness / 2};
    }

    public double[] boxMax() {
        return new double[] {pos[0] + def.width / 2, pos[1] + def.height, pos[2] + def.width / 2, pos[3] + def.wThickness / 2};
    }

    /**
     * World-space orthonormal body axes (right, up, forward, w) for rendering. Mobs only yaw in the XZ plane, remote
     * players supply the axes of their own slice frame via {@link #bodyAxes}.
     */
    public double[] bodyAxes;

    public double[] axes() {
        if (bodyAxes != null) return bodyAxes;
        double c = Math.cos(yaw), s = Math.sin(yaw);
        return new double[] {
            c, 0, -s, 0,
            0, 1, 0, 0,
            s, 0, c, 0,
            0, 0, 0, 1};
    }
}
