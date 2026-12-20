package dev.hyperslice.net;

import dev.hyperslice.math.Mat4;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.math.Vec4;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Network protocol. The server never sends meshes or chunks: clients regenerate terrain from the seed, and only
 * sparse edit diffs, block changes, entity snapshots and slice frames travel over the wire.
 *
 * S2C: WORLD_INFO (seed + block-name palette), CHUNK_DIFF (edits of one modified chunk), BLOCK_CHANGE, ENTITIES, FRAME_SET
 * C2S: SLICE_STATE (the player's own slice: authoritative for rendering/reach checks), BREAK, PLACE, ATTACK
 */
public final class Net {
    public static final String NS = "hyperslice";
    public static final Identifier WORLD_INFO = new Identifier(NS, "world_info");
    public static final Identifier CHUNK_DIFF = new Identifier(NS, "chunk_diff");
    public static final Identifier BLOCK_CHANGE = new Identifier(NS, "block_change");
    public static final Identifier ENTITIES = new Identifier(NS, "entities");
    public static final Identifier FRAME_SET = new Identifier(NS, "frame_set");
    public static final Identifier SLICE_STATE = new Identifier(NS, "slice_state");
    public static final Identifier BREAK = new Identifier(NS, "break");
    public static final Identifier PLACE = new Identifier(NS, "place");
    public static final Identifier ATTACK = new Identifier(NS, "attack");

    private Net() {}

    public static void writeFrame(PacketByteBuf b, SliceFrame f) {
        for (int k = 0; k < 4; k++) b.writeDouble(f.originComponent(k));
        for (int i = 0; i < 4; i++) for (int k = 0; k < 4; k++) b.writeDouble(f.axis(i, k));
    }

    public static SliceFrame readFrame(PacketByteBuf b) {
        double[] o = new double[4];
        for (int k = 0; k < 4; k++) o[k] = b.readDouble();
        double[] a = new double[16];
        for (int i = 0; i < 16; i++) a[i] = b.readDouble();
        SliceFrame f = new SliceFrame();
        f.setOrientationAround(new Mat4(a), 0, 0, 0);
        f.setOrigin(new Vec4(o[0], o[1], o[2], o[3]));
        return f;
    }
}
