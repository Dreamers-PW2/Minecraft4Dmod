package dev.hyperslice;

import dev.hyperslice.math.*;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SlicerTest {
    /** Collects polygons and computes signed volume (divergence theorem), area and manifold-ness. */
    static final class Collector implements PolygonSink {
        int polys, verts;
        double volume;
        final List<double[]> loops = new ArrayList<>();
        final Set<String> vertexSet = new HashSet<>();
        final Map<String, Integer> directedEdges = new HashMap<>();
        double minU = 9, maxU = -9;
        final List<double[]> normals = new ArrayList<>();

        @Override
        public void polygon(int cell, int n, double[] xyz, double[] uv, double nx, double ny, double nz) {
            polys++;
            verts += n;
            double[] p = Arrays.copyOf(xyz, n * 3);
            loops.add(p);
            normals.add(new double[] {nx, ny, nz});
            for (int i = 1; i + 1 < n; i++) {
                volume += triple(p, 0, i, i + 1) / 6.0;
            }
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                vertexSet.add(key(p, i));
                directedEdges.merge(key(p, i) + ">" + key(p, j), 1, Integer::sum);
                minU = Math.min(minU, uv[i * 2]);
                maxU = Math.max(maxU, uv[i * 2]);
            }
        }

        static String key(double[] p, int i) {
            return Math.round(p[i * 3] * 1e5) + "," + Math.round(p[i * 3 + 1] * 1e5) + "," + Math.round(p[i * 3 + 2] * 1e5);
        }

        static double triple(double[] p, int a, int b, int c) {
            double ax = p[a * 3], ay = p[a * 3 + 1], az = p[a * 3 + 2];
            double bx = p[b * 3], by = p[b * 3 + 1], bz = p[b * 3 + 2];
            double cx = p[c * 3], cy = p[c * 3 + 1], cz = p[c * 3 + 2];
            return ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx);
        }

        boolean isClosedOriented() {
            for (var e : directedEdges.entrySet()) {
                String[] ab = e.getKey().split(">");
                if (e.getValue() != 1) return false;
                if (!directedEdges.containsKey(ab[1] + ">" + ab[0])) return false;
            }
            return true;
        }
    }

    static final double[] ORIGIN = {0, 0, 0, 0};
    static final double[] UNIT_AXES = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    static final int ALL = 0xFF;

    static Collector slice(SliceFrame f) {
        Collector c = new Collector();
        new ParallelotopeSlicer().slice(ORIGIN, UNIT_AXES, f, ALL, c);
        return c;
    }

    static SliceFrame frame(Vec4 r, Vec4 u, Vec4 fw, Vec4 n, Vec4 origin) {
        SliceFrame f = new SliceFrame();
        f.setOrientationAround(Mat4.fromRows(r, u, fw, n), 0, 0, 0);
        f.setOrigin(origin);
        return f;
    }

    @Test
    void axisAlignedSliceThroughBlockIsUnitCube() {
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.5));
        Collector c = slice(f);
        assertEquals(6, c.polys);
        assertEquals(1.0, c.volume, 1e-9);
        assertTrue(c.isClosedOriented());
        assertEquals(8, c.vertexSet.size());
    }

    @Test
    void sliceExactlyOnBlockBoundaryUsesHalfOpenConvention() {
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0)); // plane w = 0: block [0,1) is included
        assertEquals(1.0, slice(f).volume, 1e-9);
        f.setOrigin(new Vec4(0, 0, 0, 1)); // plane w = 1: belongs to the next block, not this one
        assertEquals(0, slice(f).polys);
        f.setOrigin(new Vec4(0, 0, 0, -0.0001));
        assertEquals(0, slice(f).polys);
    }

    @Test
    void hyperplaneThroughCentreOfTesseractIsRegularOctahedron() {
        double s2 = Math.sqrt(2);
        SliceFrame f = frame(new Vec4(1 / s2, -1 / s2, 0, 0), new Vec4(0.5, 0.5, -0.5, -0.5),
            new Vec4(0, 0, 1 / s2, -1 / s2), new Vec4(0.5, 0.5, 0.5, 0.5), new Vec4(0.5, 0.5, 0.5, 0.5));
        Collector c = slice(f);
        assertEquals(8, c.polys, "octahedron has 8 faces");
        assertEquals(6, c.vertexSet.size(), "octahedron has 6 vertices");
        assertEquals(4.0 / 3.0, c.volume, 1e-9);
        assertTrue(c.isClosedOriented());
    }

    @Test
    void hyperplaneNearCornerIsTetrahedron() {
        double s2 = Math.sqrt(2);
        for (double t : new double[] {0.6, 1.0}) { // x+y+z+w = t ; t = 1 passes exactly through four vertices
            SliceFrame f = frame(new Vec4(1 / s2, -1 / s2, 0, 0), new Vec4(0.5, 0.5, -0.5, -0.5),
                new Vec4(0, 0, 1 / s2, -1 / s2), new Vec4(0.5, 0.5, 0.5, 0.5), new Vec4(t / 4, t / 4, t / 4, t / 4));
            Collector c = slice(f);
            assertEquals(4, c.polys, "t=" + t);
            assertEquals(4, c.vertexSet.size());
            assertEquals(t * t * t / 3.0, c.volume, 1e-9);
            assertTrue(c.isClosedOriented());
        }
    }

    @Test
    void windingIsOutwardForEveryOrientation() {
        Random r = new Random(7);
        for (int t = 0; t < 300; t++) {
            SliceFrame f = randomFrame(r);
            Collector c = slice(f);
            if (c.polys == 0) continue;
            assertTrue(c.volume > 0, "signed volume must be positive for outward winding");
            assertTrue(c.isClosedOriented(), "section must be a closed manifold");
        }
    }

    @Test
    void volumesIntegrateToTesseractVolume() {
        // Cavalieri: integrating the section volume along the unit normal gives the 4-volume (1) in any orientation
        Random r = new Random(11);
        for (int t = 0; t < 12; t++) {
            SliceFrame f = randomFrame(r);
            Vec4 centre = new Vec4(0.5, 0.5, 0.5, 0.5);
            double base = f.signedDistance(centre.x(), centre.y(), centre.z(), centre.w());
            f.translateAlongNormal(base); // plane through the centre
            double range = 0.5 * (Math.abs(f.axis(3, 0)) + Math.abs(f.axis(3, 1)) + Math.abs(f.axis(3, 2)) + Math.abs(f.axis(3, 3)));
            int steps = 800;
            double dt = 2 * range / steps, sum = 0;
            f.translateAlongNormal(-range + dt / 2);
            for (int i = 0; i < steps; i++) {
                sum += slice(f).volume * dt;
                f.translateAlongNormal(dt);
            }
            assertEquals(1.0, sum, 2e-3, "orientation " + t);
        }
    }

    @Test
    void geometryChangesContinuouslyWhileRotating() {
        for (RotationPlane plane : new RotationPlane[] {RotationPlane.XW, RotationPlane.YW, RotationPlane.ZW}) {
            SliceFrame f = SliceFrame.identity();
            f.setOrigin(new Vec4(0, 0, 0, 0.45)); // pivot (0.3,0.4,0.5) is strictly inside the block
            double prev = slice(f).volume;
            double step = Math.PI / 2 / 3000;
            double maxJump = 0;
            for (int i = 0; i < 3000; i++) {
                f.rotateAround(plane, step, 0.3, 0.4, 0.5); // rotate about a point of the block: player stays put
                double v = slice(f).volume;
                maxJump = Math.max(maxJump, Math.abs(v - prev));
                prev = v;
            }
            assertTrue(maxJump < 0.01, plane + ": volume jumped by " + maxJump);
            assertTrue(prev > 0, "block must not vanish while the slice still crosses it (" + plane + ")");
        }
    }

    @Test
    void movingTheSliceThroughABlockPassesThroughManyPolyhedra() {
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.5));
        assertEquals(6, slice(f).polys, "axis aligned: a cube");
        f.rotateAround(RotationPlane.XW, 0.5, 0.5, 0.5, 0.5);
        f.rotateAround(RotationPlane.YW, 0.4, 0.5, 0.5, 0.5);
        f.rotateAround(RotationPlane.ZW, 0.3, 0.5, 0.5, 0.5);
        double range = 0.5 * (Math.abs(f.axis(3, 0)) + Math.abs(f.axis(3, 1)) + Math.abs(f.axis(3, 2)) + Math.abs(f.axis(3, 3)));
        f.translateAlongNormal(f.signedDistance(0.5, 0.5, 0.5, 0.5));
        f.translateAlongNormal(-range);
        Set<Integer> faceCounts = new TreeSet<>();
        double prev = 0, maxJump = 0;
        int steps = 2000;
        for (int i = 0; i <= steps; i++) {
            Collector c = slice(f);
            faceCounts.add(c.polys);
            maxJump = Math.max(maxJump, Math.abs(c.volume - prev));
            prev = c.volume;
            f.translateAlongNormal(2 * range / steps);
        }
        assertTrue(faceCounts.contains(4), "enters as a tetrahedron: " + faceCounts);
        assertTrue(faceCounts.contains(8), "full cell count in the middle: " + faceCounts);
        assertTrue(faceCounts.size() >= 4, "several distinct polyhedra: " + faceCounts);
        assertTrue(maxJump < 0.01, "volume changes continuously, max step " + maxJump);
    }

    @Test
    void textureCoordinatesStayInsideFacetRange() {
        Random r = new Random(5);
        for (int t = 0; t < 200; t++) {
            Collector c = slice(randomFrame(r));
            assertTrue(c.minU >= -1e-9 && c.maxU <= 1 + 1e-9);
        }
    }

    @Test
    void scaledAndRotatedHyperBoxSlices() {
        // a 2x1x1x3 box rotated 30 degrees in the XW plane (like an entity part) is still sliced consistently
        double c = Math.cos(0.5), s = Math.sin(0.5);
        double[] axes = {2 * c, 0, 0, 2 * s, 0, 1, 0, 0, 0, 0, 1, 0, -3 * s, 0, 0, 3 * c};
        double[] origin = {0, 0, 0, 0};
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(0, 0, 0, 0.3));
        Collector col = new Collector();
        new ParallelotopeSlicer().slice(origin, axes, f, ALL, col);
        assertTrue(col.polys >= 6);
        assertTrue(col.volume > 0);
        assertTrue(col.isClosedOriented());
    }

    static SliceFrame randomFrame(Random r) {
        SliceFrame f = SliceFrame.identity();
        for (RotationPlane p : RotationPlane.values()) f.rotateAround(p, (r.nextDouble() - 0.5) * 2 * Math.PI, 0, 0, 0);
        f.setOrigin(new Vec4(r.nextDouble(), r.nextDouble(), r.nextDouble(), r.nextDouble()));
        return f;
    }
}
