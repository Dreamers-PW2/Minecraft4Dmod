package dev.hyperslice;

import dev.hyperslice.math.*;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class MathTest {
    @Test
    void rotationsAreOrthonormalAndComposeCorrectly() {
        Mat4 r = Mat4.rotation(0, 3, 0.7).mul(Mat4.rotation(1, 3, -1.1)).mul(Mat4.rotation(2, 3, 2.0));
        assertTrue(r.isRotation(1e-12));
        Vec4 v = new Vec4(1, 2, 3, 4);
        assertEquals(v.length(), r.apply(v).length(), 1e-12);
        assertTrue(r.transpose().mul(r).approxEquals(Mat4.identity(), 1e-12));
        // XW by 90 degrees sends x to w
        Vec4 x = Mat4.rotation(0, 3, Math.PI / 2).apply(new Vec4(1, 0, 0, 0));
        assertEquals(1.0, x.w(), 1e-12);
    }

    @Test
    void rotationPathWalksFromIdentityToTargetWithoutDegeneracy() {
        Random rnd = new Random(3);
        for (int t = 0; t < 200; t++) {
            Mat4 m = Mat4.identity();
            for (int k = 0; k < 6; k++) {
                int a = rnd.nextInt(4), b = (a + 1 + rnd.nextInt(3)) % 4;
                m = m.mul(Mat4.rotation(a, b, (rnd.nextDouble() - 0.5) * 2 * Math.PI));
            }
            RotationPath p = new RotationPath(m);
            assertTrue(p.at(0).approxEquals(Mat4.identity(), 1e-9));
            assertTrue(p.at(1).approxEquals(m, 1e-9), "path end must equal target:\n" + m + "\nvs\n" + p.at(1));
            Mat4 prev = p.at(0);
            for (int i = 1; i <= 50; i++) {
                Mat4 cur = p.at(i / 50.0);
                assertTrue(cur.isRotation(1e-9));
                double diff = 0;
                for (int j = 0; j < 16; j++) diff = Math.max(diff, Math.abs(cur.toArray()[j] - prev.toArray()[j]));
                assertTrue(diff < 0.6, "continuous path");
                prev = cur;
            }
        }
        // the antipodal case that breaks nlerp: 180 degrees in XW
        RotationPath half = new RotationPath(Mat4.rotation(0, 3, Math.PI));
        assertTrue(half.at(1).approxEquals(Mat4.rotation(0, 3, Math.PI), 1e-9));
        assertTrue(half.at(0.5).isRotation(1e-9));
    }

    @Test
    void rotatingSliceKeepsPivotFixedAndFrameOrthonormal() {
        SliceFrame f = SliceFrame.identity();
        f.setOrigin(new Vec4(10, 20, 30, 5));
        double px = 3, py = 4, pz = -2;
        Vec4 before = f.toWorld(px, py, pz);
        Random r = new Random(1);
        for (int i = 0; i < 5000; i++) {
            RotationPlane p = RotationPlane.values()[r.nextInt(6)];
            f.rotateAround(p, (r.nextDouble() - 0.5) * 0.3, px, py, pz);
        }
        Vec4 after = f.toWorld(px, py, pz);
        assertEquals(0, before.distanceTo(after), 1e-9, "rotation must not move the player");
        assertTrue(f.isOrthonormal(1e-9), "no drift after many rotations");
    }

    @Test
    void translatingAlongNormalMovesPivotAlongNormalOnly() {
        SliceFrame f = SliceFrame.identity();
        f.rotateAround(RotationPlane.XW, 0.6, 0, 0, 0);
        Vec4 p0 = f.toWorld(1, 2, 3);
        f.translateAlongNormal(2.5);
        Vec4 p1 = f.toWorld(1, 2, 3);
        assertEquals(2.5, p1.sub(p0).length(), 1e-12);
        assertEquals(0, p1.sub(p0).sub(f.normal().scale(2.5)).length(), 1e-12);
        // local coordinates of a world point are consistent
        double[] l = f.toLocal(p1);
        assertEquals(1, l[0], 1e-12); assertEquals(2, l[1], 1e-12); assertEquals(3, l[2], 1e-12); assertEquals(0, l[3], 1e-12);
    }

    @Test
    void smootherAppliesExactTotalRotationAndConverges() {
        SliceFrame f = SliceFrame.identity();
        SliceSmoother sm = new SliceSmoother(f);
        sm.addRotation(RotationPlane.XW, 0.5);
        sm.addRotation(RotationPlane.XW, 0.25);
        Vec4 pivot = f.toWorld(1, 2, 3);
        double last = 0;
        for (int i = 0; i < 400; i++) {
            sm.update(1 / 60.0, 0.1, 1, 2, 3);
            double ang = Math.atan2(f.axis(0, 3), f.axis(0, 0));
            assertTrue(ang >= last - 1e-12, "monotonic smooth rotation");
            last = ang;
        }
        assertFalse(sm.isAnimating());
        assertEquals(0.75, last, 1e-4);
        assertEquals(0, pivot.distanceTo(f.toWorld(1, 2, 3)), 1e-9);
    }

    @Test
    void smoothResetReturnsToIdentityKeepingPlayerInPlace() {
        SliceFrame f = SliceFrame.identity();
        Random r = new Random(9);
        for (int i = 0; i < 6; i++) f.rotateAround(RotationPlane.values()[i], r.nextDouble() * 3, 1, 2, 3);
        Vec4 pivot = f.toWorld(1, 2, 3);
        SliceSmoother sm = new SliceSmoother(f);
        sm.requestReset();
        for (int i = 0; i < 600 && sm.isAnimating(); i++) sm.update(1 / 60.0, 0.15, 1, 2, 3);
        assertTrue(f.orientation().approxEquals(Mat4.identity(), 1e-6));
        assertEquals(0, pivot.distanceTo(f.toWorld(1, 2, 3)), 1e-9);
    }
}
