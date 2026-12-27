package fr.voronoiworld.mc;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import fr.voronoiworld.core.WorldModel;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Associe chaque emplacement du moteur à un biome vanilla ou Biomes O' Plenty. */
public class VoronoiBiomeSource extends BiomeSource {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final Codec<VoronoiBiomeSource> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.intRange(WorldModel.MIN_CELL_SIZE, 16000)
                    .optionalFieldOf("cell_size", WorldModel.MIN_CELL_SIZE).forGetter(s -> s.cellSize),
            Codec.unboundedMap(Codec.STRING, Codec.STRING.listOf()).fieldOf("biomes").forGetter(s -> s.slots),
            RegistryOps.retrieveGetter(Registries.BIOME)
    ).apply(i, VoronoiBiomeSource::new));

    private final int cellSize;
    private final Map<String, List<String>> slots;
    private final Map<String, List<Holder<Biome>>> resolved = new HashMap<>();
    private final Holder<Biome> fallback;
    private volatile WorldModel model;

    public VoronoiBiomeSource(int cellSize, Map<String, List<String>> slots, HolderGetter<Biome> biomes) {
        this.cellSize = cellSize;
        this.slots = slots;
        this.fallback = biomes.getOrThrow(Biomes.PLAINS);
        slots.forEach((slot, ids) -> {
            List<Holder<Biome>> list = new ArrayList<>();
            for (String id : ids) {
                ResourceLocation location = ResourceLocation.tryParse(id);
                if (location == null) {
                    LOGGER.warn("[voronoiworld] identifiant invalide : {}", id);
                    continue;
                }
                biomes.get(ResourceKey.create(Registries.BIOME, location)).ifPresentOrElse(
                        list::add,
                        () -> LOGGER.warn("[voronoiworld] biome absent, ignoré : {} ({})", id, slot));
            }
            if (!list.isEmpty()) resolved.put(slot, list);
        });
    }

    public void bind(long seed) {
        model = new WorldModel(seed, cellSize);
    }

    public WorldModel model() {
        WorldModel m = model;
        if (m == null) {
            synchronized (this) {
                if (model == null) model = new WorldModel(0L, cellSize);
                m = model;
            }
        }
        return m;
    }

    @Override
    protected Codec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(Stream.of(fallback), resolved.values().stream().flatMap(List::stream)).distinct();
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        int x = (quartX << 2) + 2, z = (quartZ << 2) + 2;
        WorldModel m = model();
        WorldModel.Column column = m.column(x, z);
        String slot = m.biomeSlot(x, z, column);
        List<Holder<Biome>> list = resolved.get(slot);
        if (list == null) return fallback;
        // Un seul biome par cellule et par emplacement.
        int variant = column.site().cell().variant() + slot.hashCode();
        return list.get(Math.floorMod(variant, list.size()));
    }
}
