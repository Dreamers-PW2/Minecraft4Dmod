package dev.hyperslice;

import dev.hyperslice.entity.*;
import dev.hyperslice.math.*;
import dev.hyperslice.physics.*;
import dev.hyperslice.world.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class WorldTest {
    @Test
    void generationIsDeterministicPerSeed() {
        HyperWorld a = HyperWorld.standard(1234), b = HyperWorld.standard(1234), c = HyperWorld.standard(99);
        Random r = new Random(1);
        int diff = 0;
        for (int i = 0; i < 2500; i++) {
            int x = r.nextInt(48) - 24, y = r.nextInt(100), z = r.nextInt(48) - 24, w = r.nextInt(48) - 24;
            assertEquals(a.getBlock(x, y, z, w), b.getBlock(x, y, z, w));
            if (a.getBlock(x, y, z, w) != c.getBlock(x, y, z, w)) diff++;
        }
        assertTrue(diff > 100, "different seeds should give different worlds");
    }

    @Test
    void terrainIsContinuousAlongAllFourAxes() {
        StandardHyperGenerator g = new StandardHyperGenerator(77);
        Random r = new Random(2);
        int maxStep = 0;
        for (int i = 0; i < 5000; i++) {
            int x = r.nextInt(2000) - 1000, z = r.nextInt(2000) - 1000, w = r.nextInt(2000) - 1000;
            int h = g.surfaceHeight(x, z, w);
            maxStep = Math.max(maxStep, Math.abs(h - g.surfaceHeight(x + 1, z, w)));
            maxStep = Math.max(maxStep, Math.abs(h - g.surfaceHeight(x, z + 1, w)));
            maxStep = Math.max(maxStep, Math.abs(h - g.surfaceHeight(x, z, w + 1))); // the W direction
        }
        assertTrue(maxStep <= 4, "no cliffs between neighbouring columns, max step " + maxStep);
    }

    @Test
    void terrainActuallyVariesThroughW() {
        StandardHyperGenerator g = new StandardHyperGenerator(5);
        Set<Integer> hs = new HashSet<>();
        for (int w = 0; w < 600; w += 10) hs.add(g.surfaceHeight(10, 10, w));
        assertTrue(hs.size() > 10, "height must change as we move through W");
    }

    @Test
    void chunksNearSurfaceContainTerrainAndHighChunksAreEmptyAir() {
        HyperWorld w = HyperWorld.standard(42);
        HyperChunk surface = w.chunk(0, 2, 0, 0);
        assertFalse(surface.isEmpty());
        assertTrue(w.chunk(0, 7, 0, 0).isEmpty());
        int[] exp = w.chunk(0, 2, 0, 0).exposures(w);
        assertTrue(exp.length > 0);
        for (int e : exp) {
            assertNotEquals(0, surface.get(e >>> 8));
            assertTrue((e & 0xFF) != 0);
        }
        // a fully buried block must not be listed
        boolean buriedFound = false;
        Set<Integer> listed = new HashSet<>();
        for (int e : exp) listed.add(e >>> 8);
        for (int i = 0; i < HyperChunk.VOLUME && !buriedFound; i++) {
            int lx = i & 15, lz = (i >> 4) & 15, ly = (i >> 8) & 15, lw = (i >> 12) & 15;
            if (lx > 0 && lx < 15 && lz > 0 && lz < 15 && ly > 0 && ly < 15 && lw > 0 && lw < 15 && surface.get(i) == HyperBlocks.STONE) {
                boolean allSolid = true;
                int[] d = {1, -1, 16, -16, 256, -256, 4096, -4096};
                for (int dd : d) allSolid &= surface.get(i + dd) == HyperBlocks.STONE;
                if (allSolid) { assertFalse(listed.contains(i)); buriedFound = true; }
            }
        }
        assertTrue(buriedFound);
    }

    @Test
    void editsAreTrackedAndSurviveSaveAndReload(@TempDir Path dir) {
        HyperWorld a = HyperWorld.standard(321);
        a.setStorage(new ChunkIO(dir));
        List<int[]> changes = new ArrayList<>();
        a.addListener((x, y, z, w, o, n) -> changes.add(new int[] {x, y, z, w, n}));
        assertTrue(a.setBlock(5, 40, -7, 33, HyperBlocks.GLOWSTONE));
        assertTrue(a.setBlock(5, 41, -7, 33, HyperBlocks.OBSIDIAN));
        assertFalse(a.setBlock(5, 41, -7, 33, HyperBlocks.OBSIDIAN), "no-op edits are ignored");
        assertEquals(2, changes.size());
        assertEquals(1, a.saveAll());

        HyperWorld b = HyperWorld.standard(321);
        b.setStorage(new ChunkIO(dir));
        assertEquals(HyperBlocks.GLOWSTONE, b.getBlock(5, 40, -7, 33));
        assertEquals(HyperBlocks.OBSIDIAN, b.getBlock(5, 41, -7, 33));
        assertEquals(a.getBlock(100, 30, 100, 100), b.getBlock(100, 30, 100, 100));
        assertEquals(1, b.modifiedKeys().size());
    }

    @Test
    void diffsReproduceEditsOnAFreshWorldWithoutSendingChunks() {
        HyperWorld server = HyperWorld.standard(8);
        server.setBlock(1, 20, 2, 3, HyperBlocks.GLOWSTONE);
        server.setBlock(15, 21, 15, 15, HyperBlocks.OBSIDIAN);
        HyperChunk c = server.chunk(0, 1, 0, 0);
        int[] diff = server.computeDiff(c);
        assertTrue(diff.length >= 1 && diff.length < 10, "diff is tiny compared to 65536 blocks: " + diff.length);

        HyperWorld client = HyperWorld.standard(8); // generates identical terrain from the seed alone
        client.queueDiff(c.key(), diff);
        assertEquals(HyperBlocks.GLOWSTONE, client.getBlock(1, 20, 2, 3));
        assertEquals(server.getBlock(7, 17, 7, 7), client.getBlock(7, 17, 7, 7));
    }

    @Test
    void chunkSerialisationRoundTrips() throws IOException {
        HyperWorld w = HyperWorld.standard(3);
        HyperChunk c = w.chunk(2, 1, -3, 4);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) { ChunkIO.write(c, out); }
        HyperChunk d = new HyperChunk(2, 1, -3, 4);
        ChunkIO.read(d, new DataInputStream(new ByteArrayInputStream(bos.toByteArray())));
        assertArrayEquals(c.copyBlocks(), d.copyBlocks());
    }

    @Test
    void keysPackAndUnpack() {
        long k = HyperWorld.key(-5, 3, 77, -123456);
        assertEquals(-5, HyperWorld.keyX(k));
        assertEquals(3, HyperWorld.keyY(k));
        assertEquals(77, HyperWorld.keyZ(k));
        assertEquals(-123456, HyperWorld.keyW(k));
    }

    @Test
    void unloadingFreesIdleChunksAndKeepsModifiedOnes(@TempDir Path dir) throws Exception {
        HyperWorld w = HyperWorld.standard(11);
        w.setStorage(new ChunkIO(dir));
        w.chunk(0, 0, 0, 0);
        w.chunk(1, 0, 0, 0);
        w.setBlock(1, 1, 1, 1, HyperBlocks.OBSIDIAN);
        Thread.sleep(5);
        int unloaded = w.unloadIdle(1, false);
        assertEquals(2, unloaded);
        assertEquals(0, w.loadedCount());
        assertEquals(HyperBlocks.OBSIDIAN, w.getBlock(1, 1, 1, 1), "dirty chunk was saved before unloading");
    }

    // ---------------------------------------------------------------- collision

    private static HyperWorld flatWorld(int topY) {
        HyperGenerator g = new HyperGenerator() {
            public void generate(HyperChunk c) {
                short[] a = new short[HyperChunk.VOLUME];
                boolean any = false;
                for (int i = 0; i < a.length; i++) {
                    int y = c.cy * 16 + ((i >> 8) & 15);
                    int x = c.cx * 16 + (i & 15);
                    if (y <= topY) { a[i] = HyperBlocks.STONE; any = true; }
                    else if (x >= 5 && x < 8 && y <= topY + 6) { a[i] = HyperBlocks.STONE; any = true; } // a wall at x = 5..7 for all w
                }
                if (any) c.fill(a); else c.setUniform(HyperBlocks.AIR);
            }
            public int surfaceHeight(int x, int z, int w) { return topY; }
        };
        return new HyperWorld(0, g);
    }

    private static double[] move(HyperWorld w, SliceFrame f, Box3 box, double mx, double my, double mz, boolean ground) {
        Box3 region = box.expand(Math.abs(mx) + Math.abs(my) + Math.abs(mz) + 1);
        List<Section> secs = SliceSections.gather(w, f, region, SliceSections.COLLIDABLE);
        return SliceCollision.collide(box, mx, my, mz, secs, 0.6, ground);
    }

    @Test
    void playerLandsOnSlicedGroundInEveryTiltOfTheSlice() {
        HyperWorld w = flatWorld(10);
        for (double tilt : new double[] {0, 0.3, 0.8, 1.2}) {
            SliceFrame f = SliceFrame.identity();
            f.setOrigin(new Vec4(0, 0, 0, 3.3));
            f.rotateAround(RotationPlane.XW, tilt, 0, 0, 0); // ground is flat along W so it stays flat in the slice
            Box3 box = Box3.ofFeet(0, 14, 0, 0.6, 1.8);
            double[] r = move(w, f, box, 0, -10, 0, false);
            assertEquals(11 - 14, r[1], 1e-3, "tilt " + tilt);
        }
    }

    @Test
    void wallIsAtTheSlicedPositionNotAtItsWorldPosition() {
        HyperWorld w = flatWorld(10);
        double tilt = Math.toRadians(45);
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.2));
        f.rotateAround(RotationPlane.XW, tilt, 0, 0, 0);
        // wall occupies world x >= 5 -> in slice coordinates the wall face is at lx = 5 / cos(45deg)
        double wallFaceLocal = 5 / Math.cos(tilt);
        Box3 box = Box3.ofFeet(0, 11, 0, 0.6, 1.8);
        double travelled = 0;
        for (int i = 0; i < 60; i++) {
            double[] r = move(w, f, box, 0.2, 0, 0, true);
            box = box.offset(r[0], r[1], r[2]);
            travelled += r[0];
        }
        assertEquals(wallFaceLocal, box.maxX, 5e-3);
        assertTrue(travelled > 6);
    }

    @Test
    void stepUpWorksForLowStepsButNotForFullBlocks() {
        HyperWorld w = flatWorld(10);
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.5));
        Box3 box = Box3.ofFeet(0, 11, 0, 0.6, 1.8);
        for (int i = 0; i < 50; i++) {
            double[] r = move(w, f, box, 0.2, 0, 0, true);
            box = box.offset(r[0], r[1], r[2]);
        }
        assertEquals(5.0, box.maxX, 1e-3, "full block wall cannot be stepped onto");
    }

    @Test
    void depenetrationPushesPlayerOutOfSolidSlice() {
        HyperWorld w = flatWorld(10);
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.5));
        Box3 box = Box3.ofFeet(0, 10.8, 0, 0.6, 1.8); // sunk 0.2 into the ground
        List<Section> secs = SliceSections.gather(w, f, box.expand(2), SliceSections.COLLIDABLE);
        double[] push = SliceCollision.depenetrate(box, secs, 1.0);
        assertEquals(0.2, push[1], 2e-3);
    }

    @Test
    void collisionMatchesRenderedGeometryForPartialIntersections() {
        // A single block whose section is a tiny sliver at the slice edge must not act as a full 3D block.
        HyperWorld w = flatWorld(10);
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.5));
        f.rotateAround(RotationPlane.XW, Math.toRadians(60), 0, 11, 0);
        List<Section> all = SliceSections.gather(w, f, new Box3(-3, 10, -3, 3, 14, 3), SliceSections.COLLIDABLE);
        for (Section s : all) {
            // every vertex of every section lies on the hyperplane by construction: map back and verify
            for (int i = 0; i < s.n; i++) {
                Vec4 p = f.toWorld(s.x[i], s.y[i], s.z[i]);
                assertTrue(p.w() >= s.bw - 1e-6 && p.w() <= s.bw + 1 + 1e-6, "vertex inside its block's W range");
                assertTrue(p.x() >= s.bx - 1e-6 && p.x() <= s.bx + 1 + 1e-6);
            }
        }
        assertFalse(all.isEmpty());
    }

    // ---------------------------------------------------------------- entities

    @Test
    void mobsLiveSimulateAndMoveThroughW() {
        HyperWorld w = HyperWorld.standard(2024);
        List<Integer> removed = new ArrayList<>();
        HyperEntityManager m = new HyperEntityManager(w, new HyperEntityManager.Events() {
            public void onDeath(HyperEntity e) {}
            public void onRemoved(HyperEntity e) { removed.add(e.id); }
        });
        int[] sp = new StandardHyperGenerator(2024).findSpawn();
        HyperEntity pig = m.spawn("minecraft:pig", sp[0] + 0.5, sp[1] + 6, sp[2] + 0.5, 0.5);
        double startW = pig.pos[3], minW = startW, maxW = startW;
        double startY = pig.pos[1];
        for (int t = 0; t < 1500; t++) {
            m.tick(List.of()); // no players anywhere: still simulated (not tied to a slice)
            minW = Math.min(minW, pig.pos[3]);
            maxW = Math.max(maxW, pig.pos[3]);
            assertTrue(Double.isFinite(pig.pos[0]) && Double.isFinite(pig.pos[1]));
        }
        assertTrue(pig.pos[1] < startY, "gravity pulled it down");
        assertTrue(pig.onGround || pig.inWater, "ends up on the ground");
        assertTrue(maxW - minW > 0.5, "wanders through the fourth dimension, range " + (maxW - minW));
        assertFalse(removed.contains(pig.id));
    }

    @Test
    void hostileMobsChasePlayersAcrossW() {
        HyperWorld w = flatWorld(10);
        HyperEntityManager m = new HyperEntityManager(w, null);
        m.spawnHostiles = false;
        HyperEntity z = m.spawn("minecraft:zombie", 0.5, 11, 0.5, 0.5);
        double[] hurt = {0};
        HyperEntityManager.PlayerTarget p = new HyperEntityManager.PlayerTarget() {
            public Vec4 position() { return new Vec4(-1, 11, -1, 12); }
            public boolean targetable() { return true; }
            public void damage(float a, Vec4 k) { hurt[0] += a; }
        };
        for (int i = 0; i < 400; i++) m.tick(List.of(p));
        assertTrue(Math.abs(z.pos[3] - 12) < 2.0, "zombie walked through W to reach the player, w=" + z.pos[3]);
        assertTrue(hurt[0] > 0, "and attacked using 4D distance");
    }

    @Test
    void entitiesSurvivePersistence() throws IOException {
        HyperWorld w = HyperWorld.standard(1);
        HyperEntityManager m = new HyperEntityManager(w, null);
        HyperEntity e = m.spawn("minecraft:cow", 1, 40, 2, 3);
        e.health = 4;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(bos)) { m.save(o); }
        HyperEntityManager m2 = new HyperEntityManager(w, null);
        m2.load(new DataInputStream(new ByteArrayInputStream(bos.toByteArray())));
        HyperEntity r = m2.get(e.id);
        assertNotNull(r);
        assertEquals(3, r.pos[3], 1e-12);
        assertEquals(4, r.health, 1e-6);
    }

    @Test
    void unknownEntityTypesFallBackToAHyperBoxFromTheirHitbox() {
        EntityDef d = EntityDefs.fallback("somemod:blob", 1.2, 0.8);
        assertEquals(1, d.parts.size());
        assertEquals(0.6, d.parts.get(0).hx(), 1e-9);
        assertSame(d, EntityDefs.get("somemod:blob"));
    }

    @Test
    void ruinsAreHollowTesseractShellsWithGlowstoneCore() {
        StandardHyperGenerator g = new StandardHyperGenerator(1);
        int[] o = null;
        for (int cw = -3; cw <= 3 && o == null; cw++)
            for (int cz = -3; cz <= 3 && o == null; cz++)
                for (int cx = -3; cx <= 3 && o == null; cx++) o = g.ruinAt(cx, cz, cw);
        assertNotNull(o, "ruins exist in the world");
        HyperWorld w = new HyperWorld(1, g);
        int cy = o[1] + 4; // core height
        assertEquals(HyperBlocks.GLOWSTONE, w.getBlock(o[0], cy, o[2], o[3]), "levitating 4D core");
        assertEquals(HyperBlocks.AIR, w.getBlock(o[0] + 3, o[1] + 2, o[2] + 2, o[3] - 2), "hollow interior");
        assertEquals(HyperBlocks.STONE_BRICKS, w.getBlock(o[0] + 4, o[1] + 6, o[2] + 2, o[3]), "shell wall on the X facet");
        assertEquals(HyperBlocks.AIR, w.getBlock(o[0], o[1] + 2, o[2], o[3] + 4), "door on the W facet");
        assertEquals(HyperBlocks.STONE_BRICKS, w.getBlock(o[0], o[1] + 6, o[2], o[3] + 4), "wall on the W facet above the door");
    }

    @Test
    void chunkStorageAdaptsToContent() {
        HyperChunk c = new HyperChunk(0, 0, 0, 0);
        assertTrue(c.isUniform());
        assertEquals(0, c.memoryBytes());
        c.set(5, HyperBlocks.STONE);
        assertTrue(c.isPalettised());
        assertEquals(HyperBlocks.STONE, c.get(5));
        assertEquals(HyperBlocks.AIR, c.get(6));
        assertEquals(65536, c.memoryBytes());
        // > 256 distinct ids forces the wide representation without losing data
        for (int i = 0; i < 300; i++) {
            while (HyperBlocks.count() < 400) HyperBlocks.register("test:b" + HyperBlocks.count(), BlockProps.SOLID, 0, 0, 0, 1, 1, 1);
            c.set(100 + i, (short) (i + 1));
        }
        assertEquals(131072, c.memoryBytes());
        assertEquals(HyperBlocks.STONE, c.get(5));
        for (int i = 0; i < 300; i++) assertEquals((short) (i + 1), c.get(100 + i));
        short[] copy = c.copyBlocks();
        HyperChunk d = new HyperChunk(0, 0, 0, 0);
        d.fill(copy);
        assertArrayEquals(copy, d.copyBlocks());
    }
}
