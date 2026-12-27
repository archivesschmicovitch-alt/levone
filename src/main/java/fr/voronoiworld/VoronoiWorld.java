package fr.voronoiworld;

import com.mojang.serialization.Codec;
import fr.voronoiworld.mc.VoronoiBiomeSource;
import fr.voronoiworld.mc.VoronoiChunkGenerator;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;

@Mod(VoronoiWorld.MODID)
public class VoronoiWorld {
    public static final String MODID = "voronoiworld";

    private static final DeferredRegister<Codec<? extends ChunkGenerator>> GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, MODID);
    private static final DeferredRegister<Codec<? extends BiomeSource>> SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, MODID);

    static {
        GENERATORS.register("voronoi", () -> VoronoiChunkGenerator.CODEC);
        SOURCES.register("voronoi", () -> VoronoiBiomeSource.CODEC);
    }

    public VoronoiWorld() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        GENERATORS.register(bus);
        SOURCES.register(bus);
        MinecraftForge.EVENT_BUS.addListener(this::onServerAboutToStart);
    }

    /** La graine n'est pas transmise aux générateurs : on la leur donne avant la création des mondes. */
    private void onServerAboutToStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        long seed = server.getWorldData().worldGenOptions().seed();
        for (LevelStem stem : server.registryAccess().registryOrThrow(Registries.LEVEL_STEM)) {
            if (stem.generator() instanceof VoronoiChunkGenerator generator) {
                generator.bind(seed);
            }
        }
    }
}
