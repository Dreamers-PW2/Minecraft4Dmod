package dev.hyperslice;

import dev.hyperslice.math.*;
import dev.hyperslice.physics.SlicePicker;
import dev.hyperslice.world.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PickerTest {
    private static HyperWorld flat(int top) {
        return new HyperWorld(0, new HyperGenerator() {
            public void generate(HyperChunk c) {
                short[] a = new short[HyperChunk.VOLUME];
                boolean any = false;
                for (int i = 0; i < a.length; i++) {
                    int y = c.cy * 16 + ((i >> 8) & 15), x = c.cx * 16 + (i & 15);
                    if (y <= top || (x >= 5 && x < 8 && y <= top + 6)) { a[i] = HyperBlocks.STONE; any = true; }
                }
                if (any) c.fill(a); else c.setUniform(HyperBlocks.AIR);
            }
            public int surfaceHeight(int x, int z, int w) { return top; }
        });
    }

    @Test
    void rayHitsTopFaceOfGroundAndReportsPlacementNeighbour() {
        HyperWorld w = flat(10);
        for (double tilt : new double[] {0, 0.5, 1.0}) {
            SliceFrame f = SliceFrame.identity();
            f.setOrigin(new Vec4(0, 0, 0, 0.4));
            f.rotateAround(RotationPlane.XW, tilt, 0, 0, 0);
            var hit = SlicePicker.raycastBlocks(w, f, 0.5, 14, 0.5, 0, -1, 0, 6, p -> !p.isAir());
            assertNotNull(hit, "tilt " + tilt);
            assertEquals(3.0, hit.dist, 1e-6);
            assertEquals(3, hit.cell, "top (+Y) facet");
            assertEquals(10, hit.by);
            assertEquals(11, hit.neighbour()[1]);
        }
    }

    @Test
    void rayHitsWallAtSlicedDistanceAndFacetOfFourthAxisIsPlaceable() {
        HyperWorld w = flat(10);
        double tilt = Math.toRadians(45);
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.2));
        f.rotateAround(RotationPlane.XW, tilt, 0, 0, 0);
        var hit = SlicePicker.raycastBlocks(w, f, 0.5, 12, 0.5, 1, 0, 0, 12, p -> !p.isAir());
        assertNotNull(hit);
        assertEquals(5 / Math.cos(tilt) - 0.5, hit.dist, 1e-6);
        // the wall is a column of blocks at world x=5 and every w; the slanted slice hits its -X facet
        assertEquals(0, hit.cell);
        assertEquals(4, hit.neighbour()[0]);
    }

    @Test
    void rayMissesWhenSliceDoesNotIntersectGeometryInReach() {
        HyperWorld w = flat(10);
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.5));
        assertNull(SlicePicker.raycastBlocks(w, f, 0.5, 30, 0.5, 0, 1, 0, 6, p -> !p.isAir()));
    }
}
