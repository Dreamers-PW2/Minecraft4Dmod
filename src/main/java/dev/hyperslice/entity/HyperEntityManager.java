package dev.hyperslice.entity;

import dev.hyperslice.math.Vec4;
import dev.hyperslice.physics.HyperCollision;
import dev.hyperslice.world.BlockProps;
import dev.hyperslice.world.HyperBlocks;
import dev.hyperslice.world.HyperWorld;
import dev.hyperslice.world.StandardHyperGenerator;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.*;

/**
 * Server-side simulation of all 4D entities. Entities are simulated everywhere in the 4D world (near any player in
 * 4D, independent of what slice that player currently looks through): gravity along Y, 4D box-vs-voxel collision,
 * 4D steering (they walk through X, Z *and* W), 4D distances for targeting and attacks, mob-vs-mob separation.
 */
public final class HyperEntityManager {
    /** What the AI needs to know about a player. */
    public interface PlayerTarget {
        Vec4 position();
        boolean targetable();
        void damage(float amount, Vec4 knockDirection);
    }

    public interface Events {
        void onDeath(HyperEntity e);
        void onRemoved(HyperEntity e);
    }

    private final HyperWorld world;
    private final Random rng;
    private final Map<Integer, HyperEntity> entities = new LinkedHashMap<>();
    private final Events events;
    private int nextId = 1;
    private int tick;
    public int maxPerPlayer = 14;
    public boolean spawnHostiles = true;

    public HyperEntityManager(HyperWorld world, Events events) {
        this.world = world;
        this.events = events;
        this.rng = new Random(world.seed() ^ 0x4D4F42L);
    }

    public Collection<HyperEntity> all() { return entities.values(); }
    public HyperEntity get(int id) { return entities.get(id); }
    public int size() { return entities.size(); }

    public HyperEntity spawn(String kind, double x, double y, double z, double w) {
        EntityDef def = EntityDefs.get(kind);
        if (def == null) return null;
        HyperEntity e = new HyperEntity(nextId++, def);
        e.setPosition(x, y, z, w);
        e.yaw = (float) (rng.nextDouble() * Math.PI * 2);
        entities.put(e.id, e);
        return e;
    }

    public void remove(int id) {
        HyperEntity e = entities.remove(id);
        if (e != null && events != null) events.onRemoved(e);
    }

    /** @return true if the entity died */
    public boolean damage(int id, float amount, Vec4 knockDir) {
        HyperEntity e = entities.get(id);
        if (e == null || e.hurtTicks > 10) return false;
        e.health -= amount;
        e.hurtTicks = 12;
        double l = Math.sqrt(knockDir.x() * knockDir.x() + knockDir.z() * knockDir.z() + knockDir.w() * knockDir.w());
        if (l > 1e-6) {
            e.vel[0] += knockDir.x() / l * 0.4;
            e.vel[2] += knockDir.z() / l * 0.4;
            e.vel[3] += knockDir.w() / l * 0.4;
            e.vel[1] = Math.max(e.vel[1], 0.3);
            e.onGround = false;
            e.fleeTicks = 80;
            e.fleeDir[0] = knockDir.x() / l; e.fleeDir[2] = knockDir.z() / l; e.fleeDir[3] = knockDir.w() / l;
        }
        if (e.health <= 0) {
            entities.remove(id);
            if (events != null) { events.onDeath(e); events.onRemoved(e); }
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ tick

    public void tick(List<? extends PlayerTarget> players) {
        tick++;
        if (tick % 20 == 0) trySpawn(players);
        List<HyperEntity> list = new ArrayList<>(entities.values());
        for (HyperEntity e : list) {
            if (!entities.containsKey(e.id)) continue;
            tickEntity(e, players);
        }
        if (tick % 10 == 0) separate(list);
    }

    private void tickEntity(HyperEntity e, List<? extends PlayerTarget> players) {
        if (e.hurtTicks > 0) e.hurtTicks--;
        if (e.attackCooldown > 0) e.attackCooldown--;

        PlayerTarget target = null;
        double best = e.def.hostile ? 24 * 24 : Double.MAX_VALUE;
        Vec4 c = e.center();
        double nearest = Double.MAX_VALUE;
        for (PlayerTarget p : players) {
            double d2 = p.position().distanceSqTo(c);
            nearest = Math.min(nearest, d2);
            if (e.def.hostile && p.targetable() && d2 < best) { best = d2; target = p; }
        }
        if (nearest > 192 * 192 && !players.isEmpty()) { // despawn far from everyone
            remove(e.id);
            return;
        }

        double[] want = new double[4];
        double speed = e.def.speed;
        if (e.fleeTicks > 0) {
            e.fleeTicks--;
            want[0] = e.fleeDir[0] * speed * 1.6; want[2] = e.fleeDir[2] * speed * 1.6; want[3] = e.fleeDir[3] * speed * 1.6;
        } else if (target != null) {
            Vec4 tp = target.position();
            double dx = tp.x() - e.pos[0], dz = tp.z() - e.pos[2], dw = tp.w() - e.pos[3];
            double dxz = Math.sqrt(dx * dx + dz * dz + dw * dw);
            double dist4 = Math.sqrt(best);
            if (e.def.explodes) {
                if (dist4 < 3.2) { if (e.fuse < 0) e.fuse = 30; } else if (e.fuse > 0 && dist4 > 6) e.fuse = -1;
                if (e.fuse >= 0 && --e.fuse == 0) { explode(e, players); return; }
            } else if (dist4 < 1.7 && e.attackCooldown == 0) {
                e.attackCooldown = 20;
                target.damage(3f, new Vec4(dx, 0, dz, dw));
            }
            if (dxz > 1.1 && e.fuse < 0) {
                want[0] = dx / dxz * speed; want[2] = dz / dxz * speed; want[3] = dw / dxz * speed;
            }
        } else {
            if (--e.wanderTicks <= 0) {
                e.wanderTicks = 40 + rng.nextInt(80);
                if (rng.nextFloat() < 0.35f) {
                    Arrays.fill(e.wanderDir, 0);
                } else {
                    double a = rng.nextGaussian(), b = rng.nextGaussian(), d = rng.nextGaussian();
                    double l = Math.sqrt(a * a + b * b + d * d);
                    e.wanderDir[0] = a / l; e.wanderDir[2] = b / l; e.wanderDir[3] = d / l;
                }
            }
            want[0] = e.wanderDir[0] * speed * 0.6; want[2] = e.wanderDir[2] * speed * 0.6; want[3] = e.wanderDir[3] * speed * 0.6;
        }

        double accel = e.onGround ? 0.3 : 0.06;
        for (int a : new int[] {0, 2, 3}) e.vel[a] += (want[a] - e.vel[a]) * accel;

        double[] min = e.boxMin(), max = e.boxMax();
        boolean wasWater = e.inWater;
        e.inWater = HyperCollision.overlapsAny(world, shrinkY(min, max, 0.4), max, p -> p.liquid());
        if (e.inWater) {
            e.vel[1] = e.vel[1] * 0.8 + 0.02;
        } else {
            e.vel[1] = (e.vel[1] - 0.08) * 0.98;
        }
        double[] motion = {e.vel[0], e.vel[1], e.vel[2], e.vel[3]};
        int flags = HyperCollision.move(world, min, max, motion, 0.6, e.onGround);
        e.pos[0] = (min[0] + max[0]) / 2; e.pos[1] = min[1]; e.pos[2] = (min[2] + max[2]) / 2; e.pos[3] = (min[3] + max[3]) / 2;
        e.onGround = (flags & 1) != 0;
        if (e.onGround && e.vel[1] < 0) e.vel[1] = 0;
        if (!e.onGround && e.vel[1] > 0) {
            double cy = (e.pos[1] + e.def.height) - (max[1]);
            if (Math.abs(cy) > 1e-9) e.vel[1] = 0; // bumped head
        }
        if ((flags & 2) != 0 && e.onGround && (want[0] != 0 || want[2] != 0 || want[3] != 0)) e.vel[1] = 0.42;
        if (e.inWater && (flags & 2) != 0) e.vel[1] = 0.2;
        double vh = Math.hypot(e.vel[0], e.vel[2]);
        if (vh > 0.005) e.yaw = (float) Math.atan2(e.vel[0], e.vel[2]);
        if (e.pos[1] < -20) remove(e.id);
        if (wasWater && !e.inWater) { /* splash would go here */ }
    }

    private static double[] shrinkY(double[] min, double[] max, double top) {
        double[] m = min.clone();
        m[1] = Math.max(min[1], max[1] - top - 0.2);
        return m;
    }

    private void separate(List<HyperEntity> list) {
        for (int i = 0; i < list.size(); i++) {
            HyperEntity a = list.get(i);
            for (int j = i + 1; j < list.size(); j++) {
                HyperEntity b = list.get(j);
                double dx = b.pos[0] - a.pos[0], dz = b.pos[2] - a.pos[2], dw = b.pos[3] - a.pos[3];
                double r = (a.def.width + b.def.width) * 0.5;
                double d2 = dx * dx + dz * dz + dw * dw;
                if (d2 >= r * r || d2 < 1e-8 || Math.abs(a.pos[1] - b.pos[1]) > 1.5) continue;
                double d = Math.sqrt(d2), f = (r - d) * 0.05 / d;
                a.vel[0] -= dx * f; a.vel[2] -= dz * f; a.vel[3] -= dw * f;
                b.vel[0] += dx * f; b.vel[2] += dz * f; b.vel[3] += dw * f;
            }
        }
    }

    private void explode(HyperEntity e, List<? extends PlayerTarget> players) {
        Vec4 c = e.center();
        double r = 2.6;
        int cx = (int) Math.floor(c.x()), cy = (int) Math.floor(c.y()), cz = (int) Math.floor(c.z()), cw = (int) Math.floor(c.w());
        int ir = (int) Math.ceil(r);
        for (int dw = -ir; dw <= ir; dw++)
            for (int dz = -ir; dz <= ir; dz++)
                for (int dy = -ir; dy <= ir; dy++)
                    for (int dx = -ir; dx <= ir; dx++) {
                        if (dx * dx + dy * dy + dz * dz + dw * dw > r * r) continue;
                        short id = world.getBlock(cx + dx, cy + dy, cz + dz, cw + dw);
                        if (id == 0 || id == HyperBlocks.BEDROCK || id == HyperBlocks.OBSIDIAN) continue;
                        world.setBlock(cx + dx, cy + dy, cz + dz, cw + dw, HyperBlocks.AIR);
                    }
        for (PlayerTarget p : players) {
            double d = p.position().distanceTo(c);
            if (d < 5) p.damage((float) (14 * (1 - d / 5)), p.position().sub(c));
        }
        e.health = 0;
        entities.remove(e.id);
        if (events != null) events.onRemoved(e);
    }

    // ------------------------------------------------------------------ spawning

    private static final String[] PASSIVE = {"minecraft:pig", "minecraft:cow", "minecraft:sheep", "minecraft:chicken"};
    private static final String[] HOSTILE = {"minecraft:zombie", "minecraft:creeper", "minecraft:skeleton"};

    private void trySpawn(List<? extends PlayerTarget> players) {
        if (players.isEmpty()) return;
        int cap = maxPerPlayer * players.size();
        if (entities.size() >= cap) return;
        PlayerTarget p = players.get(rng.nextInt(players.size()));
        Vec4 pp = p.position();
        for (int attempt = 0; attempt < 4; attempt++) {
            double ang = rng.nextDouble() * Math.PI * 2, ang2 = rng.nextDouble() * Math.PI;
            double r = 22 + rng.nextDouble() * 34;
            int x = (int) Math.floor(pp.x() + Math.cos(ang) * Math.sin(ang2) * r);
            int z = (int) Math.floor(pp.z() + Math.sin(ang) * Math.sin(ang2) * r);
            int w = (int) Math.floor(pp.w() + Math.cos(ang2) * r);
            int h = world.generator().surfaceHeight(x, z, w);
            int y = -1;
            for (int yy = Math.min(h + 6, HyperWorld.HEIGHT - 2); yy > Math.max(1, h - 6); yy--) {
                BlockProps below = world.getProps(x, yy - 1, z, w);
                if (below.collidable() && world.getBlock(x, yy, z, w) == 0 && world.getBlock(x, yy + 1, z, w) == 0) { y = yy; break; }
            }
            if (y < 0) continue;
            boolean hostile = spawnHostiles && rng.nextFloat() < 0.25f;
            String kind = hostile ? HOSTILE[rng.nextInt(HOSTILE.length)] : PASSIVE[rng.nextInt(PASSIVE.length)];
            spawn(kind, x + 0.5, y, z + 0.5, w + 0.5);
            return;
        }
    }

    // ------------------------------------------------------------------ persistence

    public void save(DataOutputStream out) throws IOException {
        out.writeInt(1);
        out.writeInt(nextId);
        out.writeInt(entities.size());
        for (HyperEntity e : entities.values()) {
            out.writeInt(e.id);
            out.writeUTF(e.def.kind);
            for (double v : e.pos) out.writeDouble(v);
            out.writeFloat(e.yaw);
            out.writeFloat(e.health);
        }
    }

    public void load(DataInputStream in) throws IOException {
        int version = in.readInt();
        if (version != 1) throw new IOException("bad entity file version");
        nextId = in.readInt();
        int n = in.readInt();
        for (int i = 0; i < n; i++) {
            int id = in.readInt();
            String kind = in.readUTF();
            double[] p = new double[4];
            for (int k = 0; k < 4; k++) p[k] = in.readDouble();
            float yaw = in.readFloat(), hp = in.readFloat();
            EntityDef def = EntityDefs.get(kind);
            if (def == null) continue;
            HyperEntity e = new HyperEntity(id, def);
            e.setPosition(p[0], p[1], p[2], p[3]);
            e.yaw = yaw;
            e.health = hp;
            entities.put(id, e);
        }
    }

    /** Convenience for tests and spawn commands: lands the entity on the terrain surface of the column. */
    public HyperEntity spawnOnSurface(String kind, int x, int z, int w) {
        int h = world.generator().surfaceHeight(x, z, w);
        return spawn(kind, x + 0.5, Math.max(h, StandardHyperGenerator.SEA_LEVEL) + 1, z + 0.5, w + 0.5);
    }
}
