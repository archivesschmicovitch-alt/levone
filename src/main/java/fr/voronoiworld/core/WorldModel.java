package fr.voronoiworld.core;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Toute la géométrie du monde, déterministe et thread-safe.
 * Niveau de la mer : SEA = 63 (dernier bloc d'eau à y = 62), identique partout,
 * ce qui garantit qu'aucune rivière ne "flotte".
 */
public final class WorldModel {
    public static final int SEA = 63, MIN_Y = -64, MAX_Y = 319;
    /** Plus petit espacement qui garantit des cellules d'au moins 1000 blocs. */
    public static final int MIN_CELL_SIZE = 1600;
    private static final double BANK = 63.6;

    public enum Climate { COLD, TEMPERATE, ARID }
    /** Variante des canyons et mesas. */
    public enum Ground { DESERT, BADLANDS, PLAINS }

    public record Cell(int gx, int gz, double x, double z, CellType type, Ground ground,
                       int variant, double angle) {
        public Climate climate() {
            return switch (type) {
                case TAIGA, SNOWY -> Climate.COLD;
                case DESERT, BADLANDS -> Climate.ARID;
                case CANYON, MESA -> ground == Ground.PLAINS ? Climate.TEMPERATE : Climate.ARID;
                default -> Climate.TEMPERATE;
            };
        }
    }

    /** Position par rapport aux frontières : distances en blocs. */
    public record Site(Cell cell, double edge, double landEdge, double oceanEdge) {}

    public record Column(int height, Site site) {}

    private final long seed;
    private final int size;
    private final Noise warp, detail, hill, shape, cave1, cave2, cave3;
    private final ConcurrentHashMap<Long, Cell> cells = new ConcurrentHashMap<>();

    public WorldModel(long seed, int cellSize) {
        this.seed = seed;
        this.size = Math.max(MIN_CELL_SIZE, cellSize);
        warp = new Noise(seed ^ 0x11); detail = new Noise(seed ^ 0x22); hill = new Noise(seed ^ 0x33);
        shape = new Noise(seed ^ 0x44); cave1 = new Noise(seed ^ 0x55); cave2 = new Noise(seed ^ 0x66);
        cave3 = new Noise(seed ^ 0x77);
    }

    // ------------------------------------------------------------ cellules

    private static long mix(long v) {
        v = (v ^ (v >>> 30)) * 0xbf58476d1ce4e5b9L;
        v = (v ^ (v >>> 27)) * 0x94d049bb133111ebL;
        return v ^ (v >>> 31);
    }

    public Cell cell(int gx, int gz) {
        long key = ((long) gx << 32) ^ (gz & 0xffffffffL);
        Cell c = cells.get(key);
        if (c != null) return c;
        java.util.SplittableRandom r = new java.util.SplittableRandom(mix(seed ^ mix(key)));
        // Jitter limité : distance minimale entre deux germes = size * 0.725 >= 1160 blocs.
        double j = size * 0.1375;
        // Rangées décalées d'une demi-maille : cellules hexagonales plutôt que carrées.
        double x = (gx + 0.5 + 0.5 * (gz & 1)) * size + r.nextDouble(-j, j);
        double z = (gz + 0.5) * size + r.nextDouble(-j, j);
        int total = 0;
        for (CellType t : CellType.values()) total += t.weight;
        int pick = r.nextInt(total);
        CellType type = CellType.PLAINS;
        for (CellType t : CellType.values()) { pick -= t.weight; if (pick < 0) { type = t; break; } }
        // Pas d'océan autour de l'origine : le point d'apparition doit être sur la terre ferme.
        if (type == CellType.OCEAN && gx >= -1 && gx <= 0 && gz >= -1 && gz <= 0) type = CellType.PLAINS;
        Ground ground = Ground.values()[r.nextInt(3)];
        c = new Cell(gx, gz, x, z, type, ground, r.nextInt(1 << 20), r.nextDouble(Math.PI));
        if (cells.size() > 4096) cells.clear();
        cells.put(key, c);
        return c;
    }

    public Site site(int bx, int bz) {
        // Déformation du plan pour des frontières naturelles.
        double px = bx + 36 * warp.n2(bx / 420.0, bz / 420.0) + 7 * warp.n2(bx / 70.0, bz / 70.0);
        double pz = bz + 36 * warp.n2(bx / 420.0 + 31, bz / 420.0) + 7 * warp.n2(bx / 70.0, bz / 70.0 + 53);
        int gx = Math.floorDiv((int) Math.floor(px), size), gz = Math.floorDiv((int) Math.floor(pz), size);
        Cell[] near = new Cell[25];
        Cell best = null;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < 25; i++) {
            Cell c = cell(gx + i % 5 - 2, gz + i / 5 - 2);
            near[i] = c;
            double d = sq(px - c.x) + sq(pz - c.z);
            if (d < bd) { bd = d; best = c; }
        }
        double edge = 1e9, land = 1e9, ocean = 1e9;
        for (Cell c : near) {
            if (c == best || (c.gx == best.gx && c.gz == best.gz)) continue;
            double len = Math.sqrt(sq(c.x - best.x) + sq(c.z - best.z));
            double d = (sq(px - c.x) + sq(pz - c.z) - bd) / (2 * len);
            edge = Math.min(edge, d);
            if (c.type == CellType.OCEAN) ocean = Math.min(ocean, d);
            else land = Math.min(land, d);
        }
        return new Site(best, edge, land, ocean);
    }

    // ------------------------------------------------------------ relief

    static double sq(double v) { return v * v; }
    static double clamp(double v, double a, double b) { return v < a ? a : Math.min(v, b); }
    static double smooth(double a, double b, double v) {
        double t = clamp((v - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }
    static double lerp(double a, double b, double t) { return a + (b - a) * t; }

    public double riverHalfWidth(int x, int z) { return 17 + 6 * detail.n2(x / 260.0, z / 260.0); }

    public Column column(int x, int z) {
        Site s = site(x, z);
        return new Column((int) Math.floor(clamp(height(x, z, s), MIN_Y + 8, MAX_Y - 16)), s);
    }

    private double height(int x, int z, Site s) {
        Cell c = s.cell;
        double n = detail.fbm(x / 48.0, z / 48.0, 3);
        if (c.type == CellType.OCEAN) {
            double floor = 34 + 9 * hill.fbm(x / 220.0, z / 220.0, 4);
            return lerp(58, floor, smooth(0, 420, s.landEdge)) + n;
        }
        double rh = riverHalfWidth(x, z);
        double d = s.landEdge;
        double h = lerp(BANK, relief(x, z, s, n), smooth(rh, rh + blend(c.type), Math.min(d, s.oceanEdge + rh)));
        // Cours d'eau internes : appliqués après le fondu pour rejoindre la rivière.
        if (c.type == CellType.VALLEY) {
            double[] uv = local(x, z, c);
            double u = Math.abs(uv[0] + 110 * shape.n2(uv[1] / 330.0, c.variant % 97));
            if (u < 16) h = Math.min(h, lerp(59.5, BANK + 1, smooth(4, 16, u)));
        }
        // Côte : plage en pente douce vers l'océan.
        if (s.oceanEdge < 45) h = Math.min(h, lerp(58, 65, smooth(0, 45, s.oceanEdge)));
        // Lit de la rivière de frontière.
        if (d < rh) {
            double bed = 62.9 - 6 * (1 - sq(d / rh));
            h = Math.min(h, bed);
        }
        return h;
    }

    private static double blend(CellType t) {
        return switch (t) {
            case MOUNTAINS -> 520;
            case VALLEY -> 240;
            case CANYON, MESA -> 190;
            case MARSH -> 60;
            default -> 150;
        };
    }

    /** Coordonnées locales à la cellule, orientées selon son axe. */
    private static double[] local(int x, int z, Cell c) {
        double dx = x - c.x, dz = z - c.z, cos = Math.cos(c.angle), sin = Math.sin(c.angle);
        return new double[]{dx * cos + dz * sin, -dx * sin + dz * cos};
    }

    private double relief(int x, int z, Site s, double n) {
        Cell c = s.cell;
        return switch (c.type) {
            case PLAINS -> 68 + 5 * hill.fbm(x / 260.0, z / 260.0, 4) + n;
            case STEPPE -> 70 + 9 * hill.fbm(x / 340.0, z / 340.0, 4) + n;
            case MEADOW -> 76 + 14 * hill.fbm(x / 250.0, z / 250.0, 4) + n;
            case FOREST, TAIGA -> 74 + 18 * hill.fbm(x / 230.0, z / 230.0, 5) + 1.5 * n;
            case SNOWY -> 70 + 8 * hill.fbm(x / 300.0, z / 300.0, 4) + n;
            case CHERRY -> 80 + 24 * hill.fbm(x / 210.0, z / 210.0, 5) + 1.5 * n;
            case MARSH -> 62.7 + 2.6 * hill.fbm(x / 55.0, z / 55.0, 3) + 0.6 * n;
            case DESERT -> {
                double w = 40 * hill.fbm(x / 200.0, z / 200.0, 3);
                double dune = 1 - Math.abs(shape.n2((x + w) / 85.0, (z + 2 * w) / 190.0));
                yield 68 + 11 * dune * dune * smooth(-0.4, 0.4, hill.n2(x / 450.0, z / 450.0)) + n;
            }
            case BADLANDS -> {
                double gully = Math.abs(shape.fbm(x / 130.0, z / 130.0, 4));
                yield 68 + 26 * smooth(0, 0.22, gully) + 4 * hill.fbm(x / 300.0, z / 300.0, 3) + n;
            }
            case MOUNTAINS -> mountains(x, z, s, n);
            case VALLEY -> valley(x, z, c, n);
            case CANYON -> canyon(x, z, c, n);
            case MESA -> mesa(x, z, c, n);
            case OCEAN -> 40;
        };
    }

    private double mountains(int x, int z, Site s, double n) {
        double wx = x + 90 * warp.fbm(x / 310.0, z / 310.0, 3);
        double wz = z + 90 * warp.fbm(x / 310.0 + 9, z / 310.0, 3);
        double ridge = shape.ridged(wx / 520.0, wz / 520.0, 7);
        double radial = 1 - smooth(120, 800, Math.hypot(x - s.cell.x, z - s.cell.z));
        double mass = 0.65 + 0.35 * radial;
        double foothills = 14 * hill.fbm(x / 180.0, z / 180.0, 4);
        double t = clamp((ridge - 0.14) / 0.9, 0, 1);
        double crags = 24 * shape.ridged(wx / 95.0, wz / 95.0, 4) * t;
        double h = 78 + foothills + (215 * Math.pow(t, 1.5) + crags) * mass + 1.5 * n;
        // Compression douce sous la limite de construction.
        return h > 235 ? 235 + 60 * Math.tanh((h - 235) / 60) : h;
    }

    private double valley(int x, int z, Cell c, double n) {
        double[] uv = local(x, z, c);
        double u = Math.abs(uv[0] + 110 * shape.n2(uv[1] / 330.0, c.variant % 97));
        double wall = smooth(70, 430, u + 45 * hill.fbm(x / 140.0, z / 140.0, 4));
        double crest = 70 + 55 * shape.ridged(x / 300.0, z / 300.0, 5);
        return 66 + 1.5 * hill.n2(x / 90.0, z / 90.0) + wall * crest + n * (0.5 + 2 * wall);
    }

    /** Distance signée au fond du réseau de canyons (< 0 : au fond). */
    private double canyonDistance(int x, int z, Cell c) {
        double[] uv = local(x, z, c);
        double main = Math.abs(uv[0] + 130 * shape.fbm(uv[1] / 360.0, c.variant % 89, 3)) - 30;
        double wx = x + 35 * warp.n2(x / 110.0, z / 110.0), wz = z + 35 * warp.n2(x / 110.0 + 5, z / 110.0);
        double f = 390.0, e = 3;
        double v = shape.n2(wx / f, wz / f);
        double gx = (shape.n2((wx + e) / f, wz / f) - v) / e, gz = (shape.n2(wx / f, (wz + e) / f) - v) / e;
        double side = Math.abs(v) / Math.max(Math.hypot(gx, gz), 0.0015) - 11;
        return Math.min(main, side) + 6 * detail.fbm(x / 30.0, z / 30.0, 3);
    }

    private double canyon(int x, int z, Cell c, double n) {
        double top = 112 + 8 * hill.fbm(x / 300.0, z / 300.0, 4) + n;
        double floor = 66 + 0.8 * n;
        double t = clamp(canyonDistance(x, z, c) / 34.0, 0, 1);
        // Trois parois séparées par deux terrasses.
        double k = 0.40 * smooth(0.00, 0.16, t) + 0.33 * smooth(0.40, 0.55, t) + 0.27 * smooth(0.82, 0.97, t);
        return lerp(floor, top, k);
    }

    private double mesa(int x, int z, Cell c, double n) {
        double floor = 68 + 3 * hill.fbm(x / 200.0, z / 200.0, 3) + 0.6 * n;
        double wx = x + 30 * warp.n2(x / 90.0, z / 90.0), wz = z + 30 * warp.n2(x / 90.0, z / 90.0 + 7);
        double v = shape.fbm(wx / 290.0, wz / 290.0, 4);
        double talus = 9 * smooth(0.02, 0.13, v);
        double first = 27 * smooth(0.125, 0.160, v);
        double second = 19 * smooth(0.265, 0.290, v);
        // Cheminées de fée isolées.
        double butte = 26 * smooth(0.56, 0.64, detail.n2(wx / 58.0, wz / 58.0)) * (1 - smooth(0.0, 0.1, v));
        double top = first > 26 ? 0.7 * n : 0;
        return floor + talus + first + second + butte + top;
    }

    // ------------------------------------------------------------ biomes et surface

    /** Clé de biome, résolue en identifiant réel par le preset JSON. */
    public String biomeSlot(int x, int z, Column col) {
        Site s = col.site();
        Cell c = s.cell();
        int h = col.height();
        double rh = riverHalfWidth(x, z);
        if (c.type() == CellType.OCEAN) {
            double t = hill.n2(x / 2600.0, z / 2600.0);
            return t < -0.2 ? "ocean_cold" : t > 0.2 ? "ocean_warm" : "ocean_temperate";
        }
        if (s.landEdge() < rh + 3) return c.climate() == Climate.COLD ? "river_cold" : "river";
        if (s.oceanEdge() < 40) return c.climate() == Climate.COLD ? "beach_cold" : "beach";
        double belt = rh + 85 + 30 * detail.n2(x / 120.0, z / 120.0);
        if (Math.min(s.landEdge(), s.oceanEdge() + rh) < belt) {
            return switch (c.climate()) {
                case COLD -> "edge_cold";
                case ARID -> "edge_arid";
                default -> "edge_temperate";
            };
        }
        return switch (c.type()) {
            case MOUNTAINS -> h > 178 ? "mountain_peak" : h > 122 ? "mountain_slope" : "mountain_base";
            case CANYON, MESA -> c.type().name().toLowerCase() + "_" + c.ground().name().toLowerCase();
            default -> c.type().name().toLowerCase();
        };
    }

    public Material surface(int x, int z, Column col, int slope) {
        Site s = col.site();
        Cell c = s.cell();
        int h = col.height();
        String slot = biomeSlot(x, z, col);
        double speck = detail.n2(x / 13.0, z / 13.0);
        if (h < SEA - 1) {
            if (c.type() == CellType.MARSH) return Material.MUD;
            return speck > 0.15 ? Material.GRAVEL : c.climate() == Climate.COLD ? Material.GRAVEL : Material.SAND;
        }
        if (slot.startsWith("beach")) return Material.SAND;
        if (slot.startsWith("river")) return speck > 0.3 ? Material.GRAVEL : c.climate() == Climate.ARID ? Material.SAND : Material.GRASS;
        // Lisières : toujours un sol où les arbres poussent.
        if (slot.startsWith("edge")) {
            if (slope > 3) return Material.STONE;
            return speck > 0.35 ? Material.COARSE_DIRT : Material.GRASS;
        }
        return switch (c.type()) {
            case DESERT -> slope > 3 ? Material.STRATA_SAND : Material.SAND;
            case BADLANDS -> slope > 1 || h > 82 ? Material.STRATA_RED : Material.RED_SAND;
            case CANYON, MESA -> {
                if (slope > 2) yield switch (c.ground()) {
                    case DESERT -> Material.STRATA_SAND;
                    case BADLANDS -> Material.STRATA_RED;
                    case PLAINS -> Material.STRATA_ROCK;
                };
                yield switch (c.ground()) {
                    case DESERT -> Material.SAND;
                    case BADLANDS -> Material.RED_SAND;
                    case PLAINS -> Material.GRASS;
                };
            }
            case MOUNTAINS -> {
                double snowLine = 182 + 16 * hill.n2(x / 90.0, z / 90.0) + 5 * speck;
                if (h > snowLine && slope < 5) yield Material.SNOW;
                if (slope > 2 || (slope > 1 && h > 115) || h > 160) yield speck > 0.45 ? Material.GRAVEL : Material.STONE;
                yield Material.GRASS;
            }
            case VALLEY -> slope > 3 ? Material.STONE : Material.GRASS;
            case SNOWY -> Material.GRASS;
            case STEPPE -> speck > 0.42 ? Material.COARSE_DIRT : Material.GRASS;
            case MARSH -> speck > 0.3 ? Material.MUD : Material.GRASS;
            case TAIGA -> speck > 0.4 ? Material.PODZOL : Material.GRASS;
            default -> slope > 4 ? Material.STONE : Material.GRASS;
        };
    }

    // ------------------------------------------------------------ grottes

    /** true si le bloc (sous la surface) doit être creusé. */
    public boolean cave(int x, int y, int z, int surface) {
        if (y <= MIN_Y + 5 || y > surface) return false;
        // Sous l'eau et au fond des vallées basses : toit épais, pas de fuite.
        if (surface < SEA + 2 && y > surface - 12) return false;
        double a = cave1.n3(x / 70.0, y / 45.0, z / 70.0);
        if (Math.abs(a) < 0.09) {
            double b = cave2.n3(x / 70.0, y / 45.0, z / 70.0);
            if (a * a + b * b < 0.0075) {
                // Entrées rares, uniquement là où le terrain est nettement au-dessus de l'eau.
                return y < surface - 7 || (surface > 72 && cave3.n2(x / 90.0, z / 90.0) > 0.45);
            }
        }
        return y < 24 && y < surface - 16 && cave3.n3(x / 90.0, y / 45.0, z / 90.0) > 0.52;
    }
}
