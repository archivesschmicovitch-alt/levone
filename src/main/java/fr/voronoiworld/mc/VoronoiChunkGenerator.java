package fr.voronoiworld.mc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import fr.voronoiworld.core.Material;
import fr.voronoiworld.core.WorldModel;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class VoronoiChunkGenerator extends ChunkGenerator {
    public static final Codec<VoronoiChunkGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource)
    ).apply(i, i.stable(VoronoiChunkGenerator::new)));

    private static final int WATER_TOP = WorldModel.SEA - 1;

    public VoronoiChunkGenerator(BiomeSource source) {
        super(source);
        if (!(source instanceof VoronoiBiomeSource)) {
            throw new IllegalArgumentException("Le générateur voronoi exige la source de biomes voronoi");
        }
    }

    private WorldModel model() {
        return ((VoronoiBiomeSource) biomeSource).model();
    }

    public void bind(long seed) {
        ((VoronoiBiomeSource) biomeSource).bind(seed);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structures, ChunkAccess chunk) {
        return CompletableFuture.supplyAsync(() -> {
            fill(chunk);
            return chunk;
        }, Util.backgroundExecutor());
    }

    private void fill(ChunkAccess chunk) {
        WorldModel m = model();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        // Une colonne de marge de chaque côté pour calculer les pentes.
        WorldModel.Column[][] columns = new WorldModel.Column[18][18];
        for (int i = 0; i < 18; i++)
            for (int j = 0; j < 18; j++)
                columns[i][j] = m.column(x0 + i - 1, z0 + j - 1);

        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                WorldModel.Column column = columns[i + 1][j + 1];
                int h = column.height(), x = x0 + i, z = z0 + j;
                int[] near = {columns[i][j + 1].height(), columns[i + 2][j + 1].height(),
                        columns[i + 1][j].height(), columns[i + 1][j + 2].height()};
                int slope = 0, wetFloor = Integer.MAX_VALUE;
                for (int n : near) {
                    slope = Math.max(slope, Math.abs(n - h));
                    if (n < WATER_TOP) wetFloor = Math.min(wetFloor, n);
                }
                Material top = m.surface(x, z, column, slope);

                for (int y = WorldModel.MIN_Y; y <= Math.max(h, WATER_TOP); y++) {
                    BlockState state;
                    if (y > h) {
                        state = Blocks.WATER.defaultBlockState();
                    } else if (y < WorldModel.MIN_Y + 5 && bedrock(x, y, z)) {
                        state = Blocks.BEDROCK.defaultBlockState();
                    } else if (!(y >= wetFloor && y <= WATER_TOP) && m.cave(x, y, z, h)) {
                        if (y >= -54) continue;
                        state = Blocks.LAVA.defaultBlockState();
                    } else {
                        state = terrain(top, y, h, slope);
                    }
                    pos.set(x, y, z);
                    chunk.setBlockState(pos, state, false);
                    floor.update(i, y, j, state);
                    surface.update(i, y, j, state);
                }
            }
        }
    }

    private static boolean bedrock(int x, int y, int z) {
        int hash = (x * 73428767) ^ (z * 912271) ^ (y * 438289);
        return Math.floorMod(hash ^ (hash >>> 13), 5) >= y - WorldModel.MIN_Y;
    }

    private static BlockState terrain(Material top, int y, int h, int slope) {
        int depth = h - y;
        // Les strates descendent assez bas pour habiller toute la hauteur des falaises.
        boolean strata = top == Material.STRATA_RED || top == Material.STRATA_SAND || top == Material.STRATA_ROCK;
        if (strata && depth < Math.max(12, slope + 4)) return strata(top, y);
        if (top == Material.RED_SAND && depth >= 3 && depth < 20) return strata(Material.STRATA_RED, y);
        if (depth == 0) return block(top);
        if (depth < 4) {
            return switch (top) {
                case GRASS, PODZOL, COARSE_DIRT, MUD -> Blocks.DIRT.defaultBlockState();
                case SAND -> Blocks.SAND.defaultBlockState();
                case RED_SAND -> Blocks.RED_SAND.defaultBlockState();
                case GRAVEL -> Blocks.GRAVEL.defaultBlockState();
                default -> Blocks.STONE.defaultBlockState();
            };
        }
        if (top == Material.SAND && depth < 10) return Blocks.SANDSTONE.defaultBlockState();
        return y < 0 ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    /** Couches horizontales : identiques d'une paroi à l'autre, comme des sédiments. */
    private static BlockState strata(Material type, int y) {
        int band = Math.floorMod(y, 24) / 3;
        return (switch (type) {
            case STRATA_RED -> switch (band) {
                case 0, 4 -> Blocks.TERRACOTTA;
                case 1 -> Blocks.ORANGE_TERRACOTTA;
                case 2, 6 -> Blocks.RED_TERRACOTTA;
                case 3 -> Blocks.WHITE_TERRACOTTA;
                case 5 -> Blocks.BROWN_TERRACOTTA;
                default -> Blocks.YELLOW_TERRACOTTA;
            };
            case STRATA_SAND -> switch (band) {
                case 2 -> Blocks.TERRACOTTA;
                case 5 -> Blocks.WHITE_TERRACOTTA;
                case 1, 6 -> Blocks.SMOOTH_SANDSTONE;
                default -> Blocks.SANDSTONE;
            };
            default -> switch (band) {
                case 2 -> Blocks.ANDESITE;
                case 4 -> Blocks.GRANITE;
                case 6 -> Blocks.TUFF;
                default -> Blocks.STONE;
            };
        }).defaultBlockState();
    }

    private static BlockState block(Material material) {
        return (switch (material) {
            case GRASS -> Blocks.GRASS_BLOCK;
            case DIRT -> Blocks.DIRT;
            case COARSE_DIRT -> Blocks.COARSE_DIRT;
            case PODZOL -> Blocks.PODZOL;
            case MUD -> Blocks.MUD;
            case SAND -> Blocks.SAND;
            case SANDSTONE -> Blocks.SANDSTONE;
            case RED_SAND -> Blocks.RED_SAND;
            case GRAVEL -> Blocks.GRAVEL;
            case SNOW -> Blocks.SNOW_BLOCK;
            default -> Blocks.STONE;
        }).defaultBlockState();
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) {
        // La surface est posée directement par fillFromNoise.
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {
        // Les grottes sont creusées par fillFromNoise.
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        ChunkPos center = region.getCenter();
        Holder<Biome> biome = region.getBiome(center.getWorldPosition().atY(region.getMaxBuildHeight() - 1));
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(region.getSeed(), center.getMinBlockX(), center.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(region, biome, center, random);
    }

    @Override
    public int getGenDepth() {
        return 384;
    }

    @Override
    public int getSeaLevel() {
        return WorldModel.SEA;
    }

    @Override
    public int getMinY() {
        return WorldModel.MIN_Y;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        int h = model().column(x, z).height();
        if (h < WATER_TOP && type.isOpaque().test(Blocks.WATER.defaultBlockState())) return WATER_TOP + 1;
        return h + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        int h = model().column(x, z).height();
        BlockState[] states = new BlockState[level.getHeight()];
        for (int i = 0; i < states.length; i++) {
            int y = level.getMinBuildHeight() + i;
            states[i] = (y <= h ? Blocks.STONE : y <= WATER_TOP ? Blocks.WATER : Blocks.AIR).defaultBlockState();
        }
        return new NoiseColumn(level.getMinBuildHeight(), states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        WorldModel.Site site = model().site(pos.getX(), pos.getZ());
        info.add("Voronoi : " + site.cell().type() + " | frontiere a " + (int) site.edge() + " blocs");
    }
}
