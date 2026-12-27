package fr.voronoiworld.core;

/** Bruit de gradient 2D/3D déterministe, sans dépendance. */
public final class Noise {
    private final int[] p = new int[512];

    public Noise(long seed) {
        int[] a = new int[256];
        for (int i = 0; i < 256; i++) a[i] = i;
        java.util.Random r = new java.util.Random(seed);
        for (int i = 255; i > 0; i--) { int j = r.nextInt(i + 1); int t = a[i]; a[i] = a[j]; a[j] = t; }
        for (int i = 0; i < 512; i++) p[i] = a[i & 255];
    }

    static double fade(double t) { return t * t * t * (t * (t * 6 - 15) + 10); }
    static double lerp(double a, double b, double t) { return a + (b - a) * t; }
    static int floor(double d) { int i = (int) d; return d < i ? i - 1 : i; }

    private static double grad(int h, double x, double y, double z) {
        h &= 15;
        double u = h < 8 ? x : y, v = h < 4 ? y : (h == 12 || h == 14 ? x : z);
        return ((h & 1) == 0 ? u : -u) + ((h & 2) == 0 ? v : -v);
    }

    /** Environ [-1, 1]. */
    public double n2(double x, double y) { return n3(x, y, 0.37); }

    public double n3(double x, double y, double z) {
        int X = floor(x), Y = floor(y), Z = floor(z);
        x -= X; y -= Y; z -= Z; X &= 255; Y &= 255; Z &= 255;
        double u = fade(x), v = fade(y), w = fade(z);
        int A = p[X] + Y, AA = p[A] + Z, AB = p[A + 1] + Z, B = p[X + 1] + Y, BA = p[B] + Z, BB = p[B + 1] + Z;
        return lerp(lerp(lerp(grad(p[AA], x, y, z), grad(p[BA], x - 1, y, z), u),
                         lerp(grad(p[AB], x, y - 1, z), grad(p[BB], x - 1, y - 1, z), u), v),
                    lerp(lerp(grad(p[AA + 1], x, y, z - 1), grad(p[BA + 1], x - 1, y, z - 1), u),
                         lerp(grad(p[AB + 1], x, y - 1, z - 1), grad(p[BB + 1], x - 1, y - 1, z - 1), u), v), w);
    }

    public double fbm(double x, double y, int octaves) {
        double s = 0, a = 1, n = 0;
        for (int i = 0; i < octaves; i++) {
            s += a * n2(x, y); n += a; a *= 0.5;
            x = x * 2.03 + 17.1; y = y * 2.03 - 9.7;
        }
        return s / n;
    }

    /** Multifractal à crêtes : [0, 1], arêtes vives et vallées ramifiées. */
    public double ridged(double x, double y, int octaves) {
        double s = 0, a = 0.5, w = 1, n = 0;
        for (int i = 0; i < octaves; i++) {
            double v = 1 - Math.abs(n2(x, y));
            v *= v;
            s += v * a * w; n += a;
            w = Math.min(1, Math.max(0, v * 1.6));
            a *= 0.52;
            x = x * 2.07 + 5.3; y = y * 2.07 + 11.9;
        }
        return s / n;
    }
}
