package fr.voronoiworld.core;

/** Un relief = une cellule. Le poids règle la fréquence d'apparition. */
public enum CellType {
    OCEAN(10), PLAINS(8), MEADOW(5), STEPPE(7), MARSH(6), FOREST(6), TAIGA(5), SNOWY(4), CHERRY(3),
    DESERT(5), BADLANDS(3), MOUNTAINS(9), VALLEY(7), CANYON(9), MESA(8);

    public final int weight;
    CellType(int weight) { this.weight = weight; }
}
