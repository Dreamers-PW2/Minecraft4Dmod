package dev.hyperslice.client;

import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.ArrayList;
import java.util.List;

/** Client packet receivers: decode on the network thread, apply on the game thread. */
public final class ClientNet {
    private ClientNet() {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(Net.WORLD_INFO, (client, handler, buf, sender) -> {
            long seed = buf.readLong();
            int n = buf.readVarInt();
            String[] names = new String[n];
            for (int i = 0; i < n; i++) names[i] = buf.readString();
            client.execute(() -> ClientHyper.onWorldInfo(seed, names));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.CHUNK_DIFF, (client, handler, buf, sender) -> {
            long key = buf.readLong();
            int[] diff = buf.readIntArray();
            client.execute(() -> ClientHyper.onChunkDiff(key, diff));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.BLOCK_CHANGE, (client, handler, buf, sender) -> {
            int x = buf.readInt(), y = buf.readInt(), z = buf.readInt(), w = buf.readInt();
            int id = buf.readShort() & 0xFFFF;
            client.execute(() -> ClientHyper.onBlockChange(x, y, z, w, id));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.FRAME_SET, (client, handler, buf, sender) -> {
            SliceFrame f = Net.readFrame(buf);
            client.execute(() -> ClientHyper.onFrameSet(f));
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.ENTITIES, (client, handler, buf, sender) -> {
            int n = buf.readVarInt();
            List<ClientHyper.EntityData> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int id = buf.readInt();
                int type = buf.readByte();
                String kind = type == 0 ? buf.readString() : "";
                float[] pos = {buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()};
                float yaw = buf.readFloat();
                int hurt = buf.readByte();
                float health = buf.readFloat();
                float[] axes = null;
                if (type == 1) {
                    axes = new float[16];
                    for (int k = 0; k < 16; k++) axes[k] = buf.readFloat();
                }
                list.add(new ClientHyper.EntityData(id, type, kind, pos, yaw, hurt, health, axes));
            }
            client.execute(() -> ClientHyper.onEntities(list));
        });
    }
}
