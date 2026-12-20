package dev.hyperslice.entity;

import java.util.List;

/** Static description of a 4D entity type: hit-box, stats and body. Other mods can register their own. */
public final class EntityDef {
    public final String kind;
    public final double width;
    public final double height;
    /** Full thickness of the hit-box along W. */
    public final double wThickness;
    public final float maxHealth;
    public final double speed;
    public final boolean hostile;
    public final boolean explodes;
    public final List<BodyPart> parts;

    public EntityDef(String kind, double width, double height, double wThickness, float maxHealth, double speed,
                     boolean hostile, boolean explodes, List<BodyPart> parts) {
        this.kind = kind;
        this.width = width;
        this.height = height;
        this.wThickness = wThickness;
        this.maxHealth = maxHealth;
        this.speed = speed;
        this.hostile = hostile;
        this.explodes = explodes;
        this.parts = List.copyOf(parts);
    }
}
