package dev.hyperslice.server;

import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.HypersliceMod;
import dev.hyperslice.api.HypersliceApi;
import dev.hyperslice.bridge.BlockBridge;
import dev.hyperslice.entity.*;
import dev.hyperslice.math.*;
import dev.hyperslice.mixin.ServerPlayNetworkHandlerAccessor;
import dev.hyperslice.net.Net;
import dev.hyperslice.physics.*;
import dev.hyperslice.world.*;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityGroup;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.*;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Server-authoritative state of one hyper world: the shared 4D voxel world, all 4D entities, and one independent slice
 * frame per player. Changing a player's slice only changes that player's frame; the world is never touched.
 */
public final class HyperServerWorld {
    public static final class PlayerSlice {
        public final SliceFrame frame = new SliceFrame();
    }

    public final ServerWorld world;
    public final HyperWorld hyper;
    public final HyperEntityManager entities;
    public final Map<UUID, PlayerSlice> slices = new HashMap<>();
    private final Path dir;
    private int tickCount;
    private final List<HyperEntity> pendingKills = new ArrayList<>();

    HyperServerWorld(ServerWorld world) {
        this.world = world;
        this.dir = world.getServer().getSavePath(WorldSavePath.ROOT).resolve("hyperslice");
        long seed = world.getSeed();
        var factory = HypersliceApi.generatorFactory();
        this.hyper = factory != null ? new HyperWorld(seed, factory.apply(seed)) : HyperWorld.standard(seed);
        hyper.setStorage(new ChunkIO(dir.resolve("chunks")));
        hyper.addListener(this::broadcastBlock);
        this.entities = new HyperEntityManager(hyper, new HyperEntityManager.Events() {
            @Override public void onDeath(HyperEntity e) { pendingKills.add(e); }
            @Override public void onRemoved(HyperEntity e) {}
        });
        Path ef = dir.resolve("entities.dat");
        if (Files.exists(ef)) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(ef)))) {
                entities.load(in);
            } catch (IOException e) {
                HypersliceMod.LOGGER.warn("Could not load 4D entities", e);
            }
        }
        HypersliceMod.LOGGER.info("Hyper world ready (seed {}, storage {})", seed, dir);
    }

    // ------------------------------------------------------------------ players

    public void onJoin(ServerPlayerEntity p) {
        PlayerSlice s = new PlayerSlice();
        Path pf = dir.resolve("players").resolve(p.getUuid() + ".dat");
        boolean loaded = false;
        if (Files.exists(pf)) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(pf)))) {
                double[] o = new double[4];
                for (int k = 0; k < 4; k++) o[k] = in.readDouble();
                double[] a = new double[16];
                for (int k = 0; k < 16; k++) a[k] = in.readDouble();
                s.frame.setOrientationAround(new Mat4(a), 0, 0, 0);
                s.frame.setOrigin(new Vec4(o[0], o[1], o[2], o[3]));
                loaded = true;
            } catch (IOException e) {
                HypersliceMod.LOGGER.warn("Could not read slice of {}", p.getName().getString(), e);
            }
        }
        slices.put(p.getUuid(), s);
        sendWorldInfo(p);
        if (!loaded) {
            int[] sp = spawnPoint();
            s.frame.setOrigin(new Vec4(0, 0, 0, sp[3] + 0.5));
            p.teleport(world, sp[0] + 0.5, sp[1], sp[2] + 0.5, p.getYaw(), p.getPitch());
            p.fallDistance = 0;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        Net.writeFrame(buf, s.frame);
        ServerPlayNetworking.send(p, Net.FRAME_SET, buf);
    }

    private int[] spawnPoint() {
        if (hyper.generator() instanceof StandardHyperGenerator g) return g.findSpawn();
        return new int[] {0, hyper.generator().surfaceHeight(0, 0, 0) + 1, 0, 0};
    }

    public void onLeave(ServerPlayerEntity p) {
        PlayerSlice s = slices.remove(p.getUuid());
        if (s == null) return;
        try {
            Path pf = dir.resolve("players").resolve(p.getUuid() + ".dat");
            Files.createDirectories(pf.getParent());
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(pf)))) {
                for (int k = 0; k < 4; k++) out.writeDouble(s.frame.originComponent(k));
                for (int i = 0; i < 4; i++) for (int k = 0; k < 4; k++) out.writeDouble(s.frame.axis(i, k));
            }
        } catch (IOException e) {
            HypersliceMod.LOGGER.warn("Could not save slice of {}", p.getName().getString(), e);
        }
    }

    public void updateSlice(ServerPlayerEntity p, SliceFrame f) {
        PlayerSlice s = slices.get(p.getUuid());
        if (s != null) s.frame.set(f);
    }

    /** 4D position of a player's body centre. */
    public Vec4 playerCentre(ServerPlayerEntity p) {
        PlayerSlice s = slices.get(p.getUuid());
        return s == null ? Vec4.ZERO : s.frame.toWorld(p.getX(), p.getY() + 0.9, p.getZ());
    }

    // ------------------------------------------------------------------ networking

    private void sendWorldInfo(ServerPlayerEntity p) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeLong(hyper.seed());
        int n = HyperBlocks.count();
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) buf.writeString(HyperBlocks.nameOf((short) i));
        ServerPlayNetworking.send(p, Net.WORLD_INFO, buf);
        for (long key : hyper.modifiedKeys()) {
            HyperChunk c = hyper.chunk(HyperWorld.keyX(key), HyperWorld.keyY(key), HyperWorld.keyZ(key), HyperWorld.keyW(key));
            int[] diff = hyper.computeDiff(c);
            if (diff.length == 0) continue;
            PacketByteBuf d = PacketByteBufs.create();
            d.writeLong(key);
            d.writeIntArray(diff);
            ServerPlayNetworking.send(p, Net.CHUNK_DIFF, d);
        }
    }

    private void broadcastBlock(int x, int y, int z, int w, short old, short now) {
        for (ServerPlayerEntity p : world.getPlayers()) {
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeInt(x); buf.writeInt(y); buf.writeInt(z); buf.writeInt(w);
            buf.writeShort(now);
            ServerPlayNetworking.send(p, Net.BLOCK_CHANGE, buf);
        }
    }

    private void sendEntities(ServerPlayerEntity p, PlayerSlice s) {
        double range = 176;
        double[] me = {p.getX(), p.getY(), p.getZ()};
        double[] l = new double[4];
        List<HyperEntity> mobs = new ArrayList<>();
        for (HyperEntity e : entities.all()) {
            s.frame.toLocal(e.pos[0], e.pos[1] + e.def.height * 0.5, e.pos[2], e.pos[3], l);
            if (Math.abs(l[3]) > 4.0) continue; // cannot possibly intersect this player's slice
            double dx = l[0] - me[0], dy = l[1] - me[1], dz = l[2] - me[2];
            if (dx * dx + dy * dy + dz * dz > range * range) continue;
            mobs.add(e);
        }
        List<ServerPlayerEntity> others = new ArrayList<>();
        for (ServerPlayerEntity q : world.getPlayers()) if (q != p && slices.containsKey(q.getUuid())) others.add(q);
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(mobs.size() + others.size());
        for (HyperEntity e : mobs) {
            buf.writeInt(e.id);
            buf.writeByte(0);
            buf.writeString(e.def.kind);
            for (int k = 0; k < 4; k++) buf.writeFloat((float) e.pos[k]);
            buf.writeFloat(e.yaw);
            buf.writeByte(e.hurtTicks());
            buf.writeFloat(e.health);
        }
        for (ServerPlayerEntity q : others) {
            SliceFrame qf = slices.get(q.getUuid()).frame;
            buf.writeInt(-q.getId() - 1);
            buf.writeByte(1);
            Vec4 pos = qf.toWorld(q.getX(), q.getY(), q.getZ());
            buf.writeFloat((float) pos.x()); buf.writeFloat((float) pos.y()); buf.writeFloat((float) pos.z()); buf.writeFloat((float) pos.w());
            buf.writeFloat(0);
            buf.writeByte(q.hurtTime);
            buf.writeFloat(q.getHealth());
            double phi = Math.toRadians(q.getBodyYaw());
            Vec4 right = qf.directionToWorld(-Math.cos(phi), 0, -Math.sin(phi));
            Vec4 up = qf.directionToWorld(0, 1, 0);
            Vec4 fwd = qf.directionToWorld(-Math.sin(phi), 0, Math.cos(phi));
            Vec4 nrm = qf.normal();
            for (Vec4 v : new Vec4[] {right, up, fwd, nrm}) {
                buf.writeFloat((float) v.x()); buf.writeFloat((float) v.y()); buf.writeFloat((float) v.z()); buf.writeFloat((float) v.w());
            }
        }
        ServerPlayNetworking.send(p, Net.ENTITIES, buf);
    }

    // ------------------------------------------------------------------ tick

    private final class PlayerRef implements HyperEntityManager.PlayerTarget {
        final ServerPlayerEntity p;
        final PlayerSlice s;
        PlayerRef(ServerPlayerEntity p, PlayerSlice s) { this.p = p; this.s = s; }

        @Override public Vec4 position() { return s.frame.toWorld(p.getX(), p.getY() + 0.9, p.getZ()); }
        @Override public boolean targetable() { return p.isAlive() && !p.isCreative() && !p.isSpectator(); }

        @Override
        public void damage(float amount, Vec4 dir) {
            p.damage(world.getDamageSources().generic(), amount);
            Vec4 d = dir.normalized();
            double lx = d.dot(s.frame.axisVec(0)), lz = d.dot(s.frame.axisVec(2));
            p.addVelocity(lx * 0.4, 0.3, lz * 0.4);
            p.velocityModified = true;
        }
    }

    void tick() {
        tickCount++;
        HypersliceConfig cfg = HypersliceConfig.get();
        entities.maxPerPlayer = cfg.spawnMobs ? cfg.maxMobsPerPlayer : 0;
        entities.spawnHostiles = cfg.hostileMobs;
        List<PlayerRef> refs = new ArrayList<>();
        for (ServerPlayerEntity p : world.getPlayers()) {
            PlayerSlice s = slices.get(p.getUuid());
            if (s == null) continue;
            refs.add(new PlayerRef(p, s));
            // players walk on 4D terrain, not on vanilla blocks: vanilla's "flying" check must not kick them
            ((ServerPlayNetworkHandlerAccessor) p.networkHandler).hyperslice$setFloatingTicks(0);
        }
        entities.tick(refs);
        pendingKills.clear();
        if (tickCount % 2 == 0) for (PlayerRef r : refs) sendEntities(r.p, r.s);
        if (tickCount % 200 == 0) {
            hyper.unloadIdle(60_000_000_000L, false);
        }
        if (tickCount % 6000 == 0) save();
    }

    public void save() {
        int n = hyper.saveAll();
        try {
            Files.createDirectories(dir);
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(dir.resolve("entities.dat"))))) {
                entities.save(out);
            }
        } catch (IOException e) {
            HypersliceMod.LOGGER.warn("Could not save 4D entities", e);
        }
        if (n > 0) HypersliceMod.LOGGER.debug("Saved {} modified 4D chunks", n);
    }

    // ------------------------------------------------------------------ interaction (server validates everything)

    private boolean inReach(ServerPlayerEntity p, PlayerSlice s, int x, int y, int z, int w, double reach) {
        double[] l = new double[4];
        s.frame.toLocal(x + 0.5, y + 0.5, z + 0.5, w + 0.5, l);
        if (Math.abs(l[3]) > 1.1) return false; // the block must actually intersect the player's slice
        double dx = l[0] - p.getX(), dy = l[1] - p.getEyeY(), dz = l[2] - p.getZ();
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    public void handleBreak(ServerPlayerEntity p, int x, int y, int z, int w) {
        PlayerSlice s = slices.get(p.getUuid());
        if (s == null || !inReach(p, s, x, y, z, w, 8.5)) return;
        short id = hyper.getBlock(x, y, z, w);
        if (id == 0) return;
        if (id == HyperBlocks.BEDROCK && !p.isCreative()) return;
        BlockState st = BlockBridge.stateOf(id);
        ItemStack tool = p.getMainHandStack();
        if (!hyper.setBlock(x, y, z, w, HyperBlocks.AIR)) return;
        world.playSound(null, p.getX(), p.getY(), p.getZ(), st.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, 1f, 0.8f);
        if (!p.isCreative()) {
            if (p.canHarvest(st)) {
                for (ItemStack drop : net.minecraft.block.Block.getDroppedStacks(st, world, BlockPos.ORIGIN, null, p, tool)) {
                    p.getInventory().offerOrDrop(drop);
                }
            }
            tool.postMine(world, st, BlockPos.ORIGIN, p);
            p.addExhaustion(0.005f);
        }
    }

    public void handlePlace(ServerPlayerEntity p, int x, int y, int z, int w) {
        PlayerSlice s = slices.get(p.getUuid());
        ItemStack stack = p.getMainHandStack();
        if (s == null || !(stack.getItem() instanceof BlockItem bi) || !inReach(p, s, x, y, z, w, 8.5)) return;
        short cur = hyper.getBlock(x, y, z, w);
        if (cur != 0 && !HyperBlocks.get(cur).liquid()) return;
        short id = BlockBridge.idOf(bi.getBlock());
        if (id == 0) return;
        BlockProps props = HyperBlocks.get(id);
        if (props.collidable()) { // never entomb the player inside the new block's slice
            Section sec = SliceSections.build(new ParallelotopeSlicer(), s.frame, props, x, y, z, w, new double[4], new double[16]);
            if (sec != null && SliceCollision.overlaps(dev.hyperslice.bridge.PhysicsBridge.box(p), sec)) return;
        }
        if (!hyper.setBlock(x, y, z, w, id)) return;
        BlockState st = BlockBridge.stateOf(id);
        world.playSound(null, p.getX(), p.getY(), p.getZ(), st.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, 1f, 0.9f);
        if (!p.isCreative()) stack.decrement(1);
    }

    public void handleAttack(ServerPlayerEntity p, int entityId) {
        PlayerSlice s = slices.get(p.getUuid());
        HyperEntity e = entities.get(entityId);
        if (s == null || e == null) return;
        Vec4 me = s.frame.toWorld(p.getX(), p.getEyeY(), p.getZ());
        Vec4 c = e.center();
        double[] l = s.frame.toLocal(c);
        if (Math.abs(l[3]) > e.def.wThickness / 2 + 2.5 || me.distanceTo(c) > 9) return;
        float cd = p.getAttackCooldownProgress(0.5f);
        float dmg = (float) p.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        dmg += EnchantmentHelper.getAttackDamage(p.getMainHandStack(), EntityGroup.DEFAULT);
        dmg *= 0.2f + cd * cd * 0.8f;
        p.resetLastAttackedTicks();
        p.swingHand(net.minecraft.util.Hand.MAIN_HAND, true);
        boolean died = entities.damage(entityId, Math.max(1f, dmg), c.sub(me));
        world.playSound(null, p.getX(), p.getY(), p.getZ(), net.minecraft.sound.SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 1f, 1f);
        if (died) giveDrops(p, e);
    }

    private void giveDrops(ServerPlayerEntity p, HyperEntity e) {
        Random r = new Random();
        List<ItemStack> drops = new ArrayList<>();
        switch (e.def.kind) {
            case "minecraft:pig" -> drops.add(new ItemStack(Items.PORKCHOP, 1 + r.nextInt(3)));
            case "minecraft:cow" -> { drops.add(new ItemStack(Items.BEEF, 1 + r.nextInt(3))); drops.add(new ItemStack(Items.LEATHER, r.nextInt(3))); }
            case "minecraft:sheep" -> { drops.add(new ItemStack(Items.MUTTON, 1 + r.nextInt(2))); drops.add(new ItemStack(Items.WHITE_WOOL)); }
            case "minecraft:chicken" -> { drops.add(new ItemStack(Items.CHICKEN)); drops.add(new ItemStack(Items.FEATHER, r.nextInt(3))); }
            case "minecraft:zombie" -> drops.add(new ItemStack(Items.ROTTEN_FLESH, r.nextInt(3)));
            case "minecraft:creeper" -> drops.add(new ItemStack(Items.GUNPOWDER, r.nextInt(3)));
            case "minecraft:skeleton" -> { drops.add(new ItemStack(Items.BONE, r.nextInt(3))); drops.add(new ItemStack(Items.ARROW, r.nextInt(3))); }
            default -> {}
        }
        for (ItemStack d : drops) if (!d.isEmpty()) p.getInventory().offerOrDrop(d);
    }

    /** Teleports a player's body to a 4D point, keeping their slice orientation. */
    public void teleport(ServerPlayerEntity p, Vec4 target) {
        PlayerSlice s = slices.get(p.getUuid());
        if (s == null) return;
        s.frame.anchorLocalAt(target, p.getX(), p.getY(), p.getZ());
        PacketByteBuf buf = PacketByteBufs.create();
        Net.writeFrame(buf, s.frame);
        ServerPlayNetworking.send(p, Net.FRAME_SET, buf);
    }
}
