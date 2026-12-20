package dev.hyperslice.world;

import java.util.SplittableRandom;

/** Seeded 4D gradient (Perlin-style) noise with quintic fade. Output is roughly in [-1, 1]. Thread-safe (immutable). */
public final class Noise4D {
    private static final int[][] GRAD = new int[32][4];

    static {
        int n = 0;
        for (int zero = 0; zero < 4; zero++)
            for (int sgn = 0; sgn < 8; sgn++) {
                int bit = 0;
                for (int k = 0; k < 4; k++) {
                    if (k == zero) { GRAD[n][k] = 0; continue; }
                    GRAD[n][k] = ((sgn >> bit++) & 1) == 0 ? 1 : -1;
                }
                n++;
            }
    }

    private final int[] perm = new int[512];

    public Noise4D(long seed) {
        int[] p = new int[256];
        for (int i = 0; i < 256; i++) p[i] = i;
        SplittableRandom r = new SplittableRandom(seed);
        for (int i = 255; i > 0; i--) {
            int j = r.nextInt(i + 1);
            int t = p[i]; p[i] = p[j]; p[j] = t;
        }
        for (int i = 0; i < 512; i++) perm[i] = p[i & 255];
    }

    private static double fade(double t) { return t * t * t * (t * (t * 6 - 15) + 10); }

    public double noise(double x, double y, double z, double w) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z), wi = (int) Math.floor(w);
        double xf = x - xi, yf = y - yi, zf = z - zi, wf = w - wi;
        double u = fade(xf), v = fade(yf), s = fade(zf), t = fade(wf);
        int X = xi & 255, Y = yi & 255, Z = zi & 255, W = wi & 255;
        double sum = 0;
        for (int dx = 0; dx < 2; dx++) {
            int a = perm[X + dx];
            double wx = dx == 0 ? 1 - u : u;
            for (int dy = 0; dy < 2; dy++) {
                int b = perm[a + Y + dy];
                double wy = wx * (dy == 0 ? 1 - v : v);
                for (int dz = 0; dz < 2; dz++) {
                    int c = perm[b + Z + dz];
                    double wz = wy * (dz == 0 ? 1 - s : s);
                    for (int dw = 0; dw < 2; dw++) {
                        int[] g = GRAD[perm[c + W + dw] & 31];
                        double d = g[0] * (xf - dx) + g[1] * (yf - dy) + g[2] * (zf - dz) + g[3] * (wf - dw);
                        sum += d * wz * (dw == 0 ? 1 - t : t);
                    }
                }
            }
        }
        return sum * 0.8;
    }

    /** Fractal sum over octaves, normalised to roughly [-1, 1]. */
    public double fbm(double x, double y, double z, double w, int octaves) {
        double amp = 1, freq = 1, sum = 0, norm = 0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * noise(x * freq + i * 31.7, y * freq + i * 17.3, z * freq - i * 11.1, w * freq + i * 5.9);
            norm += amp;
            amp *= 0.5;
            freq *= 2.0;
        }
        return sum / norm;
    }
}
