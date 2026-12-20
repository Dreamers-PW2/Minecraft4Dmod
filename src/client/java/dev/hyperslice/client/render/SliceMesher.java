package dev.hyperslice.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.client.BlockAppearances;
import dev.hyperslice.math.ParallelotopeSlicer;
import dev.hyperslice.math.PolygonSink;
import dev.hyperslice.math.RegionQuery;
import dev.hyperslice.math.SliceFrame;
import dev.hyperslice.world.*;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;

import java.util.*;
import java.util.concurrent.*;

/**
 * Asynchronous, cached mesh generation for the whole visible slice.
 *
 * <ul>
 *   <li><b>Region query</b>: {@link RegionQuery} lists exactly the 4D chunks the slice crosses within the view radius.</li>
 *   <li><b>Batches</b>: those chunks are grouped (2x2x2x2) into batches, one GPU buffer pair per batch. Workers slice
 *       only the cached <i>exposed</i> blocks of each chunk, in parallel, nearest batches first.</li>
 *   <li><b>Generations</b>: while the slice rotates every batch is re-meshed for the new frame and the finished
 *       generation replaces the old one atomically (no mixed orientations on screen). While the slice is unchanged,
 *       batches whose chunks did not change are reused, so walking, block edits and chunk streaming only mesh what is new.</li>
 * </ul>
 */
public final class SliceMesher {
    /** One GPU-resident mesh of a few 4D chunks, valid for a fixed slice frame. */
    public static final class Batch {
        public final long key;
        public VertexBuffer solid, translucent;
        public int solidVerts, translucentVerts;
        public double bx, by, bz;      // slice-space base the vertices are relative to
        long[] chunkKeys;
        public long[] chunkKeys() { return chunkKeys; }
        int[] revisions;
        int refs;

        Batch(long key) { this.key = key; }

        void free() {
            if (solid != null) solid.close();
            if (translucent != null) translucent.close();
            solid = translucent = null;
        }
    }

    public static final class MeshSet {
        final int frameRev;
        final SliceFrame frame;
        final double camX, camY, camZ, radius;
        public final Map<Long, Batch> batches = new LinkedHashMap<>();
        int pending;
        volatile boolean planning = true;
        long startedNanos = System.nanoTime();

        MeshSet(SliceFrame frame, double cx, double cy, double cz, double radius) {
            this.frame = frame.copy();
            this.frameRev = frame.revision();
            this.camX = cx; this.camY = cy; this.camZ = cz; this.radius = radius;
        }
    }

    private record Job(MeshSet set, long batchKey, long[] chunks) {}

    private record Plan(MeshSet set, LinkedHashMap<Long, long[]> groups, int chunkCount) {}

    private record Result(MeshSet set, long batchKey, long[] chunks, int[] revisions,
                          BufferBuilder.BuiltBuffer solid, int solidVerts,
                          BufferBuilder.BuiltBuffer translucent, int translucentVerts, double bx, double by, double bz) {}

    private final HyperWorld world;
    private final ExecutorService pool;
    private final ConcurrentLinkedQueue<Result> results = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Plan> plans = new ConcurrentLinkedQueue<>();
    private MeshSet displayed, building;
    private volatile boolean closed;
    private int frameCounter;

    // statistics for the debug HUD
    public volatile double lastGenerationMs;
    public volatile long lastChunkCount;
    public volatile int generationsCompleted;

    public SliceMesher(HyperWorld world) {
        this.world = world;
        int cfg = HypersliceConfig.get().meshThreads;
        int threads = cfg > 0 ? cfg : Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "hyperslice-mesher");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
        pool = Executors.newFixedThreadPool(threads, tf);
    }

    public MeshSet displayed() { return displayed != null ? displayed : building; }
    public boolean isBuilding() { return building != null; }
    public int pendingJobs() { return building == null ? 0 : building.pending; }

    public void close() {
        closed = true;
        pool.shutdownNow();
        RenderSystem.assertOnRenderThread();
        if (displayed != null) release(displayed);
        if (building != null) release(building);
        displayed = building = null;
        Result r;
        while ((r = results.poll()) != null) { if (r.solid != null) r.solid.release(); if (r.translucent != null) r.translucent.release(); }
    }

    /** Forces everything to be re-meshed (resource reload). */
    public void invalidateAll() {
        if (displayed != null) { release(displayed); displayed = null; }
    }

    private void release(MeshSet s) {
        for (Batch b : s.batches.values()) if (--b.refs <= 0) b.free();
        s.batches.clear();
    }

    /** Called once per rendered frame on the render thread. */
    public void update(SliceFrame frame, double camX, double camY, double camZ, double radius, boolean rotating) {
        frameCounter++;
        HypersliceConfig cfg = HypersliceConfig.get();
        double r = rotating ? radius * Math.max(0.2, Math.min(1.0, cfg.motionRadiusScale)) : radius;

        applyPlans();
        drain(cfg.uploadBudgetMs);

        if (building != null && !building.planning && building.pending == 0) {
            if (displayed != null) release(displayed);
            displayed = building;
            building = null;
            lastGenerationMs = (System.nanoTime() - displayed.startedNanos) / 1e6;
            generationsCompleted++;
        }
        if (building != null) return;

        int rev = frame.revision();
        boolean need;
        if (displayed == null) {
            need = true;
        } else if (displayed.frameRev != rev) {
            need = true;                      // slice rotated or moved through W
        } else {
            double dx = camX - displayed.camX, dy = camY - displayed.camY, dz = camZ - displayed.camZ;
            need = dx * dx + dy * dy + dz * dz > 14 * 14 || Math.abs(r - displayed.radius) > 20 && r > displayed.radius;
            if (!need && frameCounter % 4 == 0) need = hasStaleBatch(displayed);
        }
        if (need) startGeneration(frame, camX, camY, camZ, r);
    }

    private boolean hasStaleBatch(MeshSet set) {
        for (Batch b : set.batches.values()) {
            for (int i = 0; i < b.chunkKeys.length; i++) {
                HyperChunk c = world.peek(b.chunkKeys[i]);
                if (c != null && c.revision() != b.revisions[i]) return true;
            }
        }
        return false;
    }

    private void startGeneration(SliceFrame frame, double camX, double camY, double camZ, double radius) {
        double genRadius = radius + 20;
        MeshSet set = new MeshSet(frame, camX, camY, camZ, genRadius);
        building = set;
        // The exact region enumeration touches thousands of candidate chunks: do it off the render thread.
        pool.execute(() -> {
            if (closed) return;
            List<long[]> list = new ArrayList<>(); // {key, distance^2 bits}
            double[] tmp = new double[4];
            RegionQuery.forEachChunk(set.frame, camX, camY, camZ, genRadius, 0, HyperWorld.SECTIONS_Y - 1, (cx, cy, cz, cw) -> {
                set.frame.toLocal(cx * 16 + 8, cy * 16 + 8, cz * 16 + 8, cw * 16 + 8, tmp);
                double dx = tmp[0] - camX, dy = tmp[1] - camY, dz = tmp[2] - camZ;
                list.add(new long[] {HyperWorld.key(cx, cy, cz, cw), Double.doubleToLongBits(dx * dx + dy * dy + dz * dz)});
            });
            list.sort(Comparator.comparingDouble(a -> Double.longBitsToDouble(a[1])));
            LinkedHashMap<Long, List<Long>> groups = new LinkedHashMap<>();
            for (long[] e : list) {
                long k = e[0];
                long bk = HyperWorld.key(HyperWorld.keyX(k) >> 1, HyperWorld.keyY(k) >> 1, HyperWorld.keyZ(k) >> 1, HyperWorld.keyW(k) >> 1);
                groups.computeIfAbsent(bk, x -> new ArrayList<>()).add(k);
            }
            LinkedHashMap<Long, long[]> plan = new LinkedHashMap<>();
            for (var g : groups.entrySet()) plan.put(g.getKey(), g.getValue().stream().mapToLong(Long::longValue).toArray());
            plans.add(new Plan(set, plan, list.size()));
        });
    }

    /** Render thread: turn a finished plan into reused batches plus new mesh jobs. */
    private void applyPlans() {
        Plan p;
        while ((p = plans.poll()) != null) {
            MeshSet set = p.set();
            if (set != building) continue;
            lastChunkCount = p.chunkCount();
            for (var g : p.groups().entrySet()) {
                long[] chunks = g.getValue();
                Batch reuse = displayed == null || displayed.frameRev != set.frameRev ? null : displayed.batches.get(g.getKey());
                if (reuse != null && Arrays.equals(reuse.chunkKeys, chunks) && !isStale(reuse)) {
                    reuse.refs++;
                    set.batches.put(g.getKey(), reuse);
                    continue;
                }
                set.pending++;
                Job job = new Job(set, g.getKey(), chunks);
                pool.execute(() -> run(job));
            }
            set.planning = false;
        }
    }

    private boolean isStale(Batch b) {
        for (int i = 0; i < b.chunkKeys.length; i++) {
            HyperChunk c = world.peek(b.chunkKeys[i]);
            if (c == null || c.revision() != b.revisions[i]) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ worker side

    private static final ThreadLocal<ParallelotopeSlicer> SLICER = ThreadLocal.withInitial(ParallelotopeSlicer::new);

    private void run(Job job) {
        if (closed) return;
        try {
            long[] keys = job.chunks();
            int[] revs = new int[keys.length];
            // base: slice-space position of the first chunk's centre, rounded
            double[] c = new double[4];
            long k0 = keys[0];
            job.set().frame.toLocal(HyperWorld.keyX(k0) * 16 + 8, HyperWorld.keyY(k0) * 16 + 8, HyperWorld.keyZ(k0) * 16 + 8,
                HyperWorld.keyW(k0) * 16 + 8, c);
            double bx = Math.floor(c[0]), by = Math.floor(c[1]), bz = Math.floor(c[2]);
            MeshWriter w = new MeshWriter(bx, by, bz);
            ParallelotopeSlicer slicer = SLICER.get();
            double[] origin = new double[4];
            double[] axes = new double[16];
            SliceFrame f = job.set().frame;
            for (int ci = 0; ci < keys.length; ci++) {
                long k = keys[ci];
                int cx = HyperWorld.keyX(k), cy = HyperWorld.keyY(k), cz = HyperWorld.keyZ(k), cw = HyperWorld.keyW(k);
                HyperChunk chunk = world.chunk(cx, cy, cz, cw);
                revs[ci] = chunk.revision();
                int[] ex = chunk.exposures(world);
                for (int e : ex) {
                    int idx = e >>> 8;
                    short id = chunk.get(idx);
                    BlockProps p = HyperBlocks.get(id);
                    origin[0] = cx * 16 + (idx & 15) + p.minX;
                    origin[1] = cy * 16 + ((idx >> 8) & 15) + p.minY;
                    origin[2] = cz * 16 + ((idx >> 4) & 15) + p.minZ;
                    origin[3] = cw * 16 + ((idx >> 12) & 15);
                    java.util.Arrays.fill(axes, 0);
                    axes[0] = p.maxX - p.minX; axes[5] = p.maxY - p.minY; axes[10] = p.maxZ - p.minZ; axes[15] = 1;
                    w.begin(id);
                    slicer.slice(origin, axes, f, e & 0xFF, w);
                }
            }
            results.add(w.finish(job, revs, bx, by, bz));
        } catch (Throwable t) {
            dev.hyperslice.HypersliceMod.LOGGER.error("Slice meshing failed", t);
            results.add(new Result(job.set(), job.batchKey(), job.chunks(), new int[job.chunks().length], null, 0, null, 0, 0, 0, 0));
        }
    }

    private final class MeshWriter implements PolygonSink {
        final double bx, by, bz;
        final boolean colorCells = HypersliceConfig.get().debugColorCells;
        final boolean translucentOn = HypersliceConfig.get().translucentBlocks;
        final boolean flat = HypersliceConfig.get().geometryQuality == 0;
        BufferBuilder solid, trans;
        int solidVerts, transVerts;
        BlockAppearances.App app;
        int light;

        MeshWriter(double bx, double by, double bz) { this.bx = bx; this.by = by; this.bz = bz; }

        void begin(short id) {
            app = BlockAppearances.get(id);
            light = LightmapTextureManager.pack(app.emissive ? 15 : 0, 15);
        }

        private BufferBuilder builder(boolean translucent) {
            if (translucent) {
                if (trans == null) {
                    trans = new BufferBuilder(1 << 14);
                    trans.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL);
                }
                return trans;
            }
            if (solid == null) {
                solid = new BufferBuilder(1 << 16);
                solid.begin(VertexFormat.DrawMode.TRIANGLES, VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL);
            }
            return solid;
        }

        @Override
        public void polygon(int cell, int n, double[] xyz, double[] uv, double nx, double ny, double nz) {
            boolean tr = app.translucent && translucentOn;
            BufferBuilder b = builder(tr);
            // face shading from the slice-space normal: reduces to vanilla's 1.0 / 0.5 / 0.6 / 0.8 on axis-aligned faces
            float shade = flat ? 0.85f : (float) ((ny > 0 ? ny * ny : 0.5 * ny * ny) + 0.6 * nx * nx + 0.8 * nz * nz);
            int tint = app.tint[cell];
            float r = 1, g = 1, bl = 1;
            if (tint != -1) { r = ((tint >> 16) & 255) / 255f; g = ((tint >> 8) & 255) / 255f; bl = (tint & 255) / 255f; }
            if (colorCells) { // debug: tint each facet by its 4D axis (X red, Y green, Z blue, W magenta)
                int a = cell >> 1;
                r = a == 0 || a == 3 ? 1f : 0.3f; g = a == 1 ? 1f : 0.3f; bl = a == 2 || a == 3 ? 1f : 0.3f;
            }
            r *= shade; g *= shade; bl *= shade;
            float alpha = tr ? app.alpha : 1f;
            float u0 = app.uv[cell * 4], v0 = app.uv[cell * 4 + 1], u1 = app.uv[cell * 4 + 2], v1 = app.uv[cell * 4 + 3];
            for (int i = 1; i + 1 < n; i++) {
                vertex(b, xyz, uv, 0, r, g, bl, alpha, u0, v0, u1, v1, nx, ny, nz);
                vertex(b, xyz, uv, i, r, g, bl, alpha, u0, v0, u1, v1, nx, ny, nz);
                vertex(b, xyz, uv, i + 1, r, g, bl, alpha, u0, v0, u1, v1, nx, ny, nz);
                if (tr) transVerts += 3; else solidVerts += 3;
            }
        }

        private void vertex(BufferBuilder b, double[] xyz, double[] uv, int i, float r, float g, float bl, float a,
                            float u0, float v0, float u1, float v1, double nx, double ny, double nz) {
            float u = (float) uv[i * 2], v = (float) uv[i * 2 + 1];
            b.vertex(xyz[i * 3] - bx, xyz[i * 3 + 1] - by, xyz[i * 3 + 2] - bz)
                .color(r, g, bl, a)
                .texture(u0 + (u1 - u0) * u, v0 + (v1 - v0) * v)
                .light(light)
                .normal((float) nx, (float) ny, (float) nz)
                .next();
        }

        Result finish(Job job, int[] revs, double bx, double by, double bz) {
            BufferBuilder.BuiltBuffer s = solidVerts > 0 ? solid.end() : null;
            BufferBuilder.BuiltBuffer t = transVerts > 0 ? trans.end() : null;
            return new Result(job.set(), job.batchKey(), job.chunks(), revs, s, solidVerts, t, transVerts, bx, by, bz);
        }
    }

    // ------------------------------------------------------------------ render thread: upload

    private void drain(double budgetMs) {
        long deadline = System.nanoTime() + (long) (budgetMs * 1e6);
        Result r;
        while ((r = results.poll()) != null) {
            MeshSet set = r.set();
            boolean alive = set == building || set == displayed;
            if (!alive || closed) {
                if (r.solid != null) r.solid.release();
                if (r.translucent != null) r.translucent.release();
                continue;
            }
            Batch b = new Batch(r.batchKey());
            b.chunkKeys = r.chunks();
            b.revisions = r.revisions();
            b.bx = r.bx(); b.by = r.by(); b.bz = r.bz();
            if (r.solid != null) {
                b.solid = new VertexBuffer(VertexBuffer.Usage.STATIC);
                b.solid.bind();
                b.solid.upload(r.solid);
                b.solidVerts = r.solidVerts();
            }
            if (r.translucent != null) {
                b.translucent = new VertexBuffer(VertexBuffer.Usage.STATIC);
                b.translucent.bind();
                b.translucent.upload(r.translucent);
                b.translucentVerts = r.translucentVerts();
            }
            VertexBuffer.unbind();
            b.refs = 1;
            set.batches.put(r.batchKey(), b);
            set.pending--;
            if (System.nanoTime() > deadline) break;
        }
    }

    public int totalVertices() {
        MeshSet s = displayed();
        if (s == null) return 0;
        long n = 0;
        for (Batch b : s.batches.values()) n += b.solidVerts + b.translucentVerts;
        return (int) n;
    }
}
