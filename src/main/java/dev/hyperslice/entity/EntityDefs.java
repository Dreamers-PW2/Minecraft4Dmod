package dev.hyperslice.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of 4D entity bodies. Vanilla mobs get hand-authored hyper-box bodies; any other entity type (including
 * those from other mods) automatically falls back to a single hyper-box built from its vanilla hit-box dimensions,
 * so it still exists, collides and can be sliced. Mods can call {@link #register(EntityDef)} for richer bodies.
 */
public final class EntityDefs {
    private static final Map<String, EntityDef> DEFS = new ConcurrentHashMap<>();
    public static final String PLAYER = "hyperslice:player";

    static {
        register(pig());
        register(cow());
        register(sheep());
        register(chicken());
        register(humanoid("minecraft:zombie", 0x5A8F4A, 0x2F6FAD, 0x3B3B8A, 20, 0.07, true, false, true));
        register(humanoid("minecraft:skeleton", 0xD8D8D0, 0xC8C8C0, 0xB8B8B0, 20, 0.08, true, false, false));
        register(creeper());
        register(humanoid(PLAYER, 0xC69C6D, 0x00A8A8, 0x3B3BAA, 20, 0.1, false, false, false));
    }

    private EntityDefs() {}

    public static void register(EntityDef def) { DEFS.put(def.kind, def); }

    public static EntityDef get(String kind) { return DEFS.get(kind); }

    public static boolean has(String kind) { return DEFS.containsKey(kind); }

    /** Generic body: one hyper-box matching a vanilla hit-box. */
    public static EntityDef fallback(String kind, double width, double height) {
        EntityDef existing = DEFS.get(kind);
        if (existing != null) return existing;
        int h = kind.hashCode();
        int rgb = 0x606060 | ((h & 0x7F) << 16) | (((h >> 7) & 0x7F) << 8) | ((h >> 14) & 0x7F);
        EntityDef d = new EntityDef(kind, width, height, width, 10, 0.05, false, false,
            List.of(new BodyPart(0, height / 2, 0, width / 2, height / 2, width / 2, width / 2, rgb)));
        DEFS.put(kind, d);
        return d;
    }

    private static List<BodyPart> legs(double x, double z, double hx, double hy, double hz, double hw, int rgb) {
        List<BodyPart> l = new ArrayList<>();
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2)
                l.add(new BodyPart(sx * x, hy, sz * z, hx, hy, hz, hw, rgb));
        return l;
    }

    private static EntityDef pig() {
        List<BodyPart> p = new ArrayList<>(legs(0.18, 0.27, 0.09, 0.15, 0.09, 0.12, 0xE59A98));
        p.add(new BodyPart(0, 0.55, 0, 0.28, 0.21, 0.4, 0.35, 0xF0A5A2));
        p.add(new BodyPart(0, 0.62, 0.52, 0.21, 0.19, 0.18, 0.25, 0xF2ADAA));
        p.add(new BodyPart(0, 0.55, 0.72, 0.1, 0.07, 0.03, 0.12, 0xD9807E));
        return new EntityDef("minecraft:pig", 0.9, 0.9, 0.8, 10, 0.05, false, false, p);
    }

    private static EntityDef cow() {
        List<BodyPart> p = new ArrayList<>(legs(0.2, 0.4, 0.1, 0.3, 0.1, 0.12, 0x3E2F23));
        p.add(new BodyPart(0, 0.85, 0, 0.3, 0.25, 0.55, 0.4, 0x4A3A2A));
        p.add(new BodyPart(0.1, 0.9, 0.05, 0.2, 0.12, 0.3, 0.41, 0xEDEDED));
        p.add(new BodyPart(0, 1.08, 0.72, 0.2, 0.2, 0.17, 0.25, 0x5A4636));
        return new EntityDef("minecraft:cow", 0.9, 1.4, 0.9, 10, 0.045, false, false, p);
    }

    private static EntityDef sheep() {
        List<BodyPart> p = new ArrayList<>(legs(0.18, 0.3, 0.07, 0.25, 0.07, 0.1, 0xB8A89A));
        p.add(new BodyPart(0, 0.8, 0, 0.3, 0.27, 0.45, 0.4, 0xEFEFEF));
        p.add(new BodyPart(0, 0.95, 0.55, 0.16, 0.17, 0.15, 0.22, 0x8A735F));
        return new EntityDef("minecraft:sheep", 0.9, 1.3, 0.85, 8, 0.05, false, false, p);
    }

    private static EntityDef chicken() {
        List<BodyPart> p = new ArrayList<>();
        p.add(new BodyPart(0, 0.38, 0, 0.14, 0.14, 0.18, 0.18, 0xF2F2F2));
        p.add(new BodyPart(0, 0.62, 0.18, 0.07, 0.1, 0.07, 0.1, 0xF5F5F5));
        p.add(new BodyPart(0, 0.58, 0.28, 0.04, 0.03, 0.04, 0.05, 0xE8A02A));
        p.add(new BodyPart(-0.06, 0.1, 0, 0.02, 0.1, 0.02, 0.04, 0xE8A02A));
        p.add(new BodyPart(0.06, 0.1, 0, 0.02, 0.1, 0.02, 0.04, 0xE8A02A));
        return new EntityDef("minecraft:chicken", 0.4, 0.7, 0.4, 4, 0.045, false, false, p);
    }

    private static EntityDef creeper() {
        List<BodyPart> p = new ArrayList<>(legs(0.13, 0.13, 0.12, 0.19, 0.12, 0.12, 0x3F9F3F));
        p.add(new BodyPart(0, 0.78, 0, 0.25, 0.375, 0.13, 0.25, 0x4FBF4F));
        p.add(new BodyPart(0, 1.5, 0, 0.25, 0.25, 0.25, 0.25, 0x58C858));
        return new EntityDef("minecraft:creeper", 0.6, 1.7, 0.6, 20, 0.06, true, true, p);
    }

    private static EntityDef humanoid(String kind, int skin, int shirt, int pants, float hp, double speed,
                                      boolean hostile, boolean explodes, boolean armsForward) {
        List<BodyPart> p = new ArrayList<>();
        p.add(new BodyPart(-0.125, 0.375, 0, 0.125, 0.375, 0.125, 0.125, pants));
        p.add(new BodyPart(0.125, 0.375, 0, 0.125, 0.375, 0.125, 0.125, pants));
        p.add(new BodyPart(0, 1.125, 0, 0.25, 0.375, 0.125, 0.25, shirt));
        p.add(new BodyPart(0, 1.75, 0, 0.25, 0.25, 0.25, 0.25, skin));
        if (armsForward) {
            p.add(new BodyPart(-0.375, 1.35, 0.3, 0.125, 0.125, 0.375, 0.125, skin));
            p.add(new BodyPart(0.375, 1.35, 0.3, 0.125, 0.125, 0.375, 0.125, skin));
        } else {
            p.add(new BodyPart(-0.375, 1.125, 0, 0.125, 0.375, 0.125, 0.125, shirt));
            p.add(new BodyPart(0.375, 1.125, 0, 0.125, 0.375, 0.125, 0.125, shirt));
        }
        return new EntityDef(kind, 0.6, 1.95, 0.5, hp, speed, hostile, explodes, p);
    }
}
