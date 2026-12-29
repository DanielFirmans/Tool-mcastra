package app.mctoolha.crp.engine

object CubiomesNative {
    init {
        System.loadLibrary("cubiomes_jni")
    }

    external fun renderBiomeTile(
        seed: Long,
        mcVersion: Int,
        dim: Int,
        largeBiomes: Boolean,
        isBedrock: Boolean,
        startBlockX: Int,
        startBlockZ: Int,
        yLevel: Int,
        blocksPerPixel: Int,
        widthPx: Int,
        heightPx: Int,
        showBorders: Boolean,
        showSlimeChunks: Boolean,
        showChunkGrid: Boolean,
        highlightBiomes: IntArray?,
        dimUnhighlighted: Boolean
    ): IntArray?

    external fun getBiomeAt(
        seed: Long,
        mcVersion: Int,
        dim: Int,
        largeBiomes: Boolean,
        blockX: Int,
        blockY: Int,
        blockZ: Int
    ): Int

    external fun getBiomeName(mcVersion: Int, biomeId: Int): String

    external fun getBiomeColor(biomeId: Int): Int

    external fun getWorldSpawn(
        seed: Long,
        mcVersion: Int,
        largeBiomes: Boolean
    ): IntArray

    external fun findStructuresInArea(
        seed: Long,
        mcVersion: Int,
        dim: Int,
        largeBiomes: Boolean,
        minX: Int,
        minZ: Int,
        maxX: Int,
        maxZ: Int,
        structureTypes: IntArray?,
        includeStrongholds: Boolean
    ): IntArray

    external fun findNearestStructures(
        seed: Long,
        mcVersion: Int,
        dim: Int,
        largeBiomes: Boolean,
        structureType: Int,
        originX: Int,
        originZ: Int,
        villageBiomeFilter: Int,
        maxResults: Int
    ): IntArray

    external fun findNearestBiome(
        seed: Long,
        mcVersion: Int,
        dim: Int,
        largeBiomes: Boolean,
        targetBiomeId: Int,
        originX: Int,
        originZ: Int,
        yLevel: Int,
        maxRadiusBlocks: Int
    ): IntArray

    external fun findSlimeClusters(
        seed: Long,
        isBedrock: Boolean,
        clusterW: Int,
        clusterH: Int,
        maxDistanceBlocks: Int,
        maxResults: Int
    ): IntArray

    external fun getTerrainGrid(
        seed: Long,
        mcVersion: Int,
        dim: Int,
        largeBiomes: Boolean,
        centerBlockX: Int,
        centerBlockZ: Int,
        gridSize: Int,
        blockStep: Int
    ): IntArray?

    external fun getCaveVolume(
        seed: Long,
        mcVersion: Int,
        largeBiomes: Boolean,
        centerBlockX: Int,
        centerBlockZ: Int,
        gridXZ: Int,
        stepXZ: Int,
        yMin: Int,
        yMax: Int,
        stepY: Int
    ): ByteArray?

    external fun computeLootContainers(
        seed: Long,
        structTypes: IntArray,
        structXs: IntArray,
        structZs: IntArray
    ): IntArray
}
