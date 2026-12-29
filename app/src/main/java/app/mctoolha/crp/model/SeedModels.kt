package app.mctoolha.crp.model

enum class McDimension(val cubiomesDim: Int, val label: String) {
    OVERWORLD(0, "Overworld"),
    NETHER(-1, "Nether"),
    THE_END(1, "The End")
}

data class McVersionEntry(
    val label: String,
    val cubiomesMc: Int,
    val isBedrock: Boolean,
    val tag: String = "",
    val supports3D: Boolean = false
)

data class StructureCatalogItem(
    val cubiomesType: Int, // -100 for Stronghold
    val key: String,
    val name: String,
    val subtitle: String,
    val dim: McDimension,
    val defaultEnabled: Boolean = false
)

data class BiomeCatalogItem(
    val id: Int,
    val name: String,
    val dim: McDimension,
    val argb: Long
)

data class MapStructureMarker(
    val type: Int,
    val name: String,
    val key: String,
    val x: Int,
    val z: Int,
    val biomeId: Int
)

data class LootMarker(
    val key: String, // chest, cartchest, barrel, arch, pot, dispenser
    val x: Int,
    val y: Int,
    val z: Int,
    val count: Int
)

data class SelectedPoint(
    val title: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val category: String = "point",
    val isPinned: Boolean = false,
    val pinId: Long? = null
)

data class SlimeClusterResult(
    val blockX: Int,
    val blockZ: Int,
    val distance: Int
)

data class LootContainerItem(
    val key: String,
    val name: String,
    val estimatedCount: Int,
    val enabled: Boolean
)

object SeedUtils {
    /**
     * Parses numeric 64-bit Minecraft seeds or converts text seeds using Java String.hashCode().
     */
    fun parseSeed(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0L
        return trimmed.toLongOrNull() ?: trimmed.hashCode().toLong()
    }

    fun formatBiomeName(raw: String): String {
        if (raw.isBlank() || raw == "unknown") return "Unknown"
        return raw.split('_').joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }
}

object McCatalog {
    // Matches cubiomes MCVersion enum values from biomes.h
    private const val MC_1_0 = 3
    private const val MC_1_1 = 4
    private const val MC_1_2 = 5
    private const val MC_1_3 = 6
    private const val MC_1_4 = 7
    private const val MC_1_6 = 9
    private const val MC_1_7 = 10
    private const val MC_1_8 = 11
    private const val MC_1_9 = 12
    private const val MC_1_11 = 14
    private const val MC_1_12 = 15
    private const val MC_1_13 = 16
    private const val MC_1_14 = 17
    private const val MC_1_15 = 18
    private const val MC_1_16_1 = 19
    private const val MC_1_16_5 = 20
    private const val MC_1_17 = 21
    private const val MC_1_18 = 22
    private const val MC_1_19_2 = 23
    private const val MC_1_19_4 = 24
    private const val MC_1_20 = 25
    private const val MC_1_21_1 = 26
    private const val MC_1_21_3 = 27
    private const val MC_1_21_WD = 28

    val javaVersions: List<McVersionEntry> = listOf(
        McVersionEntry("26.4.1", MC_1_21_WD, false, "Latest", true),
        McVersionEntry("26.4", MC_1_21_WD, false, "", true),
        McVersionEntry("26.3", MC_1_21_WD, false, "", true),
        McVersionEntry("26.2", MC_1_21_WD, false, "", true),
        McVersionEntry("1.21.5 – 1.21.11", MC_1_21_WD, false, "", true),
        McVersionEntry("1.21.4", MC_1_21_WD, false, "", true),
        McVersionEntry("1.21.2 – 1.21.3", MC_1_21_3, false, "", true),
        McVersionEntry("1.21.0 – 1.21.1", MC_1_21_1, false, "", true),
        McVersionEntry("1.20.0 – 1.20.6", MC_1_20, false, "", true),
        McVersionEntry("1.19.3 – 1.19.4", MC_1_19_4, false, "", false),
        McVersionEntry("1.19.0 – 1.19.2", MC_1_19_2, false, "", false),
        McVersionEntry("1.18.0 – 1.18.2", MC_1_18, false, "", false),
        McVersionEntry("1.17.0 – 1.17.1", MC_1_17, false, "", false),
        McVersionEntry("1.16.2 – 1.16.5", MC_1_16_5, false, "", false),
        McVersionEntry("1.16.0 – 1.16.1", MC_1_16_1, false, "", false),
        McVersionEntry("1.15.0 – 1.15.2", MC_1_15, false, "", false),
        McVersionEntry("1.14.0 – 1.14.4", MC_1_14, false, "", false),
        McVersionEntry("1.13.0 – 1.13.2", MC_1_13, false, "", false),
        McVersionEntry("1.11.0 – 1.12.2", MC_1_12, false, "", false),
        McVersionEntry("1.9.0 – 1.10.2", MC_1_9, false, "", false),
        McVersionEntry("1.8.0 – 1.8.9", MC_1_8, false, "", false),
        McVersionEntry("1.7.2 – 1.7.10", MC_1_7, false, "", false),
        McVersionEntry("1.3.1 – 1.6.4", MC_1_6, false, "", false),
        McVersionEntry("1.0.0 – 1.2.5", MC_1_2, false, "", false)
    )

    val bedrockVersions: List<McVersionEntry> = listOf(
        McVersionEntry("26.71", MC_1_21_WD, true, "Latest", true),
        McVersionEntry("27.0.22", MC_1_21_WD, true, "Preview", true),
        McVersionEntry("26.60 – 26.70", MC_1_21_WD, true, "", true),
        McVersionEntry("26.0 – 26.52", MC_1_21_WD, true, "", false),
        McVersionEntry("1.21.90 – 1.21.132", MC_1_21_WD, true, "", false),
        McVersionEntry("1.21.50 – 1.21.84", MC_1_21_3, true, "", false),
        McVersionEntry("1.21.0 – 1.21.44", MC_1_21_1, true, "", false),
        McVersionEntry("1.20.0 – 1.20.81", MC_1_20, true, "", false),
        McVersionEntry("1.19.0 – 1.19.83", MC_1_19_4, true, "", false),
        McVersionEntry("1.18.0 – 1.18.33", MC_1_18, true, "", false),
        McVersionEntry("1.17.0 – 1.17.41", MC_1_17, true, "", false),
        McVersionEntry("1.16.0 – 1.16.221", MC_1_16_5, true, "", false),
        McVersionEntry("1.11.0 – 1.14.60", MC_1_14, true, "", false),
        McVersionEntry("1.0.0 – 1.10.1", MC_1_11, true, "", false)
    )

    fun resolveVersion(isBedrock: Boolean, label: String): McVersionEntry {
        val list = if (isBedrock) bedrockVersions else javaVersions
        return list.firstOrNull { it.label == label } ?: list.first()
    }

    // Matches cubiomes StructureType enum in finders.h
    val structures: List<StructureCatalogItem> = listOf(
        // Overworld
        StructureCatalogItem(5, "village", "Village", "Plains, Desert, Savanna, Taiga, Snowy", McDimension.OVERWORLD, true),
        StructureCatalogItem(-100, "stronghold", "Stronghold", "End Portal & Libraries", McDimension.OVERWORLD, true),
        StructureCatalogItem(13, "ancient", "Ancient City", "Deep Dark • Y -51", McDimension.OVERWORLD, true),
        StructureCatalogItem(24, "trial", "Trial Chambers", "Vaults & Breeze rooms", McDimension.OVERWORLD, true),
        StructureCatalogItem(9, "mansion", "Woodland Mansion", "Dark Forest", McDimension.OVERWORLD, false),
        StructureCatalogItem(8, "monument", "Ocean Monument", "Sponge & Gold rooms", McDimension.OVERWORLD, false),
        StructureCatalogItem(10, "outpost", "Pillager Outpost", "Allay / Iron Golem cage", McDimension.OVERWORLD, true),
        StructureCatalogItem(15, "mineshaft", "Mineshaft", "Includes Cave Spider spawners", McDimension.OVERWORLD, false),
        StructureCatalogItem(1, "temple", "Desert Temple", "Dune Trim & Vaults", McDimension.OVERWORLD, true),
        StructureCatalogItem(2, "jungle_temple", "Jungle Temple", "Wild Trim & Traps", McDimension.OVERWORLD, false),
        StructureCatalogItem(3, "witch_hut", "Witch Hut", "Swamp Witch Farms", McDimension.OVERWORLD, false),
        StructureCatalogItem(17, "geode", "Amethyst Geode", "Budding Amethyst & Shards", McDimension.OVERWORLD, false),
        StructureCatalogItem(23, "trail_ruins", "Trail Ruins", "Armor Trims & Sherds", McDimension.OVERWORLD, false),
        StructureCatalogItem(11, "portal", "Ruined Portal", "Overworld Portal Ruins", McDimension.OVERWORLD, false),
        StructureCatalogItem(14, "treasure", "Buried Treasure", "Heart of the Sea", McDimension.OVERWORLD, false),
        StructureCatalogItem(7, "shipwreck", "Shipwreck", "Coast Trim & Chests", McDimension.OVERWORLD, false),
        StructureCatalogItem(4, "igloo", "Igloo", "Secret Basement", McDimension.OVERWORLD, false),
        StructureCatalogItem(6, "ocean_ruin", "Ocean Ruins", "Sniffer Eggs & Sherds", McDimension.OVERWORLD, false),
        StructureCatalogItem(16, "desert_well", "Desert Well", "Suspicious Sand", McDimension.OVERWORLD, false),
        // Nether
        StructureCatalogItem(18, "fortress", "Nether Fortress", "Blaze Spawner & Nether Wart", McDimension.NETHER, true),
        StructureCatalogItem(19, "bastion", "Bastion Remnant", "Treasure & Piglin Brutes", McDimension.NETHER, true),
        StructureCatalogItem(12, "portal", "Ruined Portal", "Nether Portal Ruins", McDimension.NETHER, false),
        // The End
        StructureCatalogItem(20, "end_city", "End City", "End Ships & Elytra", McDimension.THE_END, true),
        StructureCatalogItem(21, "end_gateway", "End Gateway", "Return Gateways", McDimension.THE_END, false),
        StructureCatalogItem(22, "end_island", "Small End Island", "Outer End Islands", McDimension.THE_END, false)
    )

    val villageFilterBiomes: List<Pair<String, Int>> = listOf(
        "Any" to -1,
        "Plains" to 1,
        "Desert" to 2,
        "Savanna" to 35,
        "Taiga" to 5,
        "Snowy" to 12
    )

    val biomes: List<BiomeCatalogItem> = listOf(
        // Overworld key biomes (matching cubiomes BiomeID)
        BiomeCatalogItem(1, "Plains", McDimension.OVERWORLD, 0xFF8DB360),
        BiomeCatalogItem(129, "Sunflower Plains", McDimension.OVERWORLD, 0xFFB5DB88),
        BiomeCatalogItem(4, "Forest", McDimension.OVERWORLD, 0xFF056621),
        BiomeCatalogItem(132, "Flower Forest", McDimension.OVERWORLD, 0xFF2D8E49),
        BiomeCatalogItem(27, "Birch Forest", McDimension.OVERWORLD, 0xFF307444),
        BiomeCatalogItem(29, "Dark Forest", McDimension.OVERWORLD, 0xFF40511A),
        BiomeCatalogItem(185, "Cherry Grove", McDimension.OVERWORLD, 0xFFF7B9DC),
        BiomeCatalogItem(5, "Taiga", McDimension.OVERWORLD, 0xFF0B6659),
        BiomeCatalogItem(30, "Snowy Taiga", McDimension.OVERWORLD, 0xFF31554A),
        BiomeCatalogItem(2, "Desert", McDimension.OVERWORLD, 0xFFFA9418),
        BiomeCatalogItem(35, "Savanna", McDimension.OVERWORLD, 0xFFBDB25F),
        BiomeCatalogItem(37, "Badlands", McDimension.OVERWORLD, 0xFFD94515),
        BiomeCatalogItem(21, "Jungle", McDimension.OVERWORLD, 0xFF537B09),
        BiomeCatalogItem(168, "Bamboo Jungle", McDimension.OVERWORLD, 0xFF768E14),
        BiomeCatalogItem(6, "Swamp", McDimension.OVERWORLD, 0xFF07F9B2),
        BiomeCatalogItem(184, "Mangrove Swamp", McDimension.OVERWORLD, 0xFF2CCC8E),
        BiomeCatalogItem(14, "Mushroom Fields", McDimension.OVERWORLD, 0xFFFF00FF),
        BiomeCatalogItem(16, "Beach", McDimension.OVERWORLD, 0xFFFADE55),
        BiomeCatalogItem(0, "Ocean", McDimension.OVERWORLD, 0xFF000070),
        BiomeCatalogItem(24, "Deep Ocean", McDimension.OVERWORLD, 0xFF000030),
        BiomeCatalogItem(12, "Snowy Plains", McDimension.OVERWORLD, 0xFFFFFFFF),
        BiomeCatalogItem(140, "Ice Spikes", McDimension.OVERWORLD, 0xFFB4DCDC),
        BiomeCatalogItem(177, "Meadow", McDimension.OVERWORLD, 0xFF8CA470),
        BiomeCatalogItem(178, "Grove", McDimension.OVERWORLD, 0xFFDFECE5),
        BiomeCatalogItem(179, "Snowy Slopes", McDimension.OVERWORLD, 0xFFDAEBF0),
        BiomeCatalogItem(180, "Jagged Peaks", McDimension.OVERWORLD, 0xFFC0C8CC),
        BiomeCatalogItem(174, "Dripstone Caves", McDimension.OVERWORLD, 0xFF8C735B),
        BiomeCatalogItem(175, "Lush Caves", McDimension.OVERWORLD, 0xFF6FB33E),
        BiomeCatalogItem(183, "Deep Dark", McDimension.OVERWORLD, 0xFF101C22),
        BiomeCatalogItem(186, "Pale Garden", McDimension.OVERWORLD, 0xFF696D6B),
        // Nether
        BiomeCatalogItem(8, "Nether Wastes", McDimension.NETHER, 0xFFBF3B3B),
        BiomeCatalogItem(170, "Soul Sand Valley", McDimension.NETHER, 0xFF5E3830),
        BiomeCatalogItem(171, "Crimson Forest", McDimension.NETHER, 0xFFDD0808),
        BiomeCatalogItem(172, "Warped Forest", McDimension.NETHER, 0xFF49907B),
        BiomeCatalogItem(173, "Basalt Deltas", McDimension.NETHER, 0xFF403636),
        // The End
        BiomeCatalogItem(9, "The End", McDimension.THE_END, 0xFF8080FF),
        BiomeCatalogItem(40, "Small End Islands", McDimension.THE_END, 0xFF4B4B7A),
        BiomeCatalogItem(41, "End Midlands", McDimension.THE_END, 0xFFC9C97E),
        BiomeCatalogItem(42, "End Highlands", McDimension.THE_END, 0xFFE8E8A2),
        BiomeCatalogItem(43, "End Barrens", McDimension.THE_END, 0xFF707094)
    )

    val defaultLootContainers: List<LootContainerItem> = listOf(
        LootContainerItem("chest", "Chests", 28, true),
        LootContainerItem("cartchest", "Chest Minecarts", 3, true),
        LootContainerItem("barrel", "Barrels", 4, true),
        LootContainerItem("arch", "Archaeology", 2, false),
        LootContainerItem("pot", "Decorated Pots", 6, false),
        LootContainerItem("dispenser", "Dispensers", 2, false)
    )
}
