#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <math.h>
#include <android/log.h>

#include "generator.h"
#include "finders.h"
#include "util.h"
#include "biomes.h"

#define LOG_TAG "CubiomesJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static unsigned char g_biomeColors[256][3];
static int g_colorsReady = 0;

static void ensureColors(void) {
    if (!g_colorsReady) {
        initBiomeColors(g_biomeColors);
        g_colorsReady = 1;
    }
}

static int clampMcVersion(int mc) {
    if (mc <= MC_UNDEF || mc > MC_NEWEST) {
        return MC_NEWEST;
    }
    return mc;
}

static int isBedrockSlimeChunk(int cx, int cz) {
    // Bedrock uses a universal MT19937-based slime chunk pattern independent of world seed.
    uint32_t seed = ((uint32_t)cx * 0x1f1f1f1fu) ^ (uint32_t)cz;
    uint32_t mt = seed;
    uint32_t s1 = 1812433253u * (mt ^ (mt >> 30)) + 1u;
    uint32_t y = (mt & 0x80000000u) | (s1 & 0x7fffffffu);
    uint32_t val = (y >> 1) ^ ((y & 1u) ? 0x9908b0dfu : 0u);
    val ^= (val >> 11);
    val ^= (val << 7) & 0x9d2c5680u;
    val ^= (val << 15) & 0xefc60000u;
    val ^= (val >> 18);
    return (val % 10u) == 0u;
}

static uint32_t biomeColorArgb(int biomeId, int dim) {
    ensureColors();
    int idx = biomeId & 0xFF;
    if (biomeId < 0 || idx >= 256) {
        return (dim == DIM_END) ? 0xFF16131Cu : 0xFF1E1E1Eu;
    }
    unsigned char r = g_biomeColors[idx][0];
    unsigned char g = g_biomeColors[idx][1];
    unsigned char b = g_biomeColors[idx][2];
    return 0xFF000000u | ((uint32_t)r << 16) | ((uint32_t)g << 8) | (uint32_t)b;
}

static uint32_t darkenColor(uint32_t argb, float factor) {
    uint32_t r = (uint32_t)(((argb >> 16) & 0xFFu) * factor);
    uint32_t g = (uint32_t)(((argb >> 8) & 0xFFu) * factor);
    uint32_t b = (uint32_t)((argb & 0xFFu) * factor);
    return 0xFF000000u | (r << 16) | (g << 8) | b;
}

static uint32_t blendGreen(uint32_t argb) {
    uint32_t r = ((argb >> 16) & 0xFFu);
    uint32_t g = ((argb >> 8) & 0xFFu);
    uint32_t b = (argb & 0xFFu);
    r = (r * 55u + 46u * 45u) / 100u;
    g = (g * 55u + 210u * 45u) / 100u;
    b = (b * 55u + 74u * 45u) / 100u;
    return 0xFF000000u | (r << 16) | (g << 8) | b;
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_renderBiomeTile(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes, jboolean isBedrock,
        jint startBlockX, jint startBlockZ, jint yLevel,
        jint blocksPerPixel, jint widthPx, jint heightPx,
        jboolean showBorders, jboolean showSlimeChunks, jboolean showChunkGrid,
        jintArray highlightBiomes, jboolean dimUnhighlighted) {

    if (widthPx <= 0 || heightPx <= 0 || blocksPerPixel <= 0) {
        return NULL;
    }

    ensureColors();
    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, dim, (uint64_t)seed);

    // Choose cubiomes scale: 1, 4, 16, or 64
    int scale = 4;
    if (blocksPerPixel <= 1) scale = 1;
    else if (blocksPerPixel <= 4) scale = 4;
    else if (blocksPerPixel <= 16) scale = 16;
    else scale = 64;

    // For MC >= 1.18, scale 16/64 is not always supported directly by genBiomes in 3D, use 4
    if (mc >= MC_1_18 && scale > 4) {
        scale = 4;
    }

    int *pixels = (int *)malloc((size_t)widthPx * (size_t)heightPx * sizeof(int));
    int *biomeIds = (int *)malloc((size_t)widthPx * (size_t)heightPx * sizeof(int));
    if (!pixels || !biomeIds) {
        free(pixels);
        free(biomeIds);
        return NULL;
    }

    // Read highlighted biome set
    unsigned char hlMap[256];
    memset(hlMap, 0, sizeof(hlMap));
    int hasHighlights = 0;
    if (highlightBiomes != NULL) {
        jsize hlLen = (*env)->GetArrayLength(env, highlightBiomes);
        if (hlLen > 0) {
            jint *hlArr = (*env)->GetIntArrayElements(env, highlightBiomes, NULL);
            if (hlArr) {
                for (jsize i = 0; i < hlLen; i++) {
                    int b = hlArr[i];
                    if (b >= 0 && b < 256) {
                        hlMap[b] = 1;
                        hasHighlights = 1;
                    }
                }
                (*env)->ReleaseIntArrayElements(env, highlightBiomes, hlArr, JNI_ABORT);
            }
        }
    }

    int yScaled = yLevel / 4;
    if (blocksPerPixel == scale) {
        Range r;
        r.scale = scale;
        r.x = startBlockX / scale;
        r.z = startBlockZ / scale;
        r.sx = widthPx;
        r.sz = heightPx;
        r.y = yScaled;
        r.sy = 1;
        int *cache = allocCache(&g, r);
        if (cache && genBiomes(&g, cache, r) == 0) {
            memcpy(biomeIds, cache, (size_t)widthPx * (size_t)heightPx * sizeof(int));
        } else {
            for (int py = 0; py < heightPx; py++) {
                int bz = startBlockZ + py * blocksPerPixel;
                for (int px = 0; px < widthPx; px++) {
                    int bx = startBlockX + px * blocksPerPixel;
                    biomeIds[py * widthPx + px] = getBiomeAt(&g, 4, bx >> 2, yScaled, bz >> 2);
                }
            }
        }
        free(cache);
    } else {
        for (int py = 0; py < heightPx; py++) {
            int bz = startBlockZ + py * blocksPerPixel;
            for (int px = 0; px < widthPx; px++) {
                int bx = startBlockX + px * blocksPerPixel;
                biomeIds[py * widthPx + px] = getBiomeAt(&g, 4, bx >> 2, yScaled, bz >> 2);
            }
        }
    }

    for (int py = 0; py < heightPx; py++) {
        int bz = startBlockZ + py * blocksPerPixel;
        int cz = (bz >= 0) ? (bz >> 4) : ((bz - 15) >> 4);
        for (int px = 0; px < widthPx; px++) {
            int bx = startBlockX + px * blocksPerPixel;
            int idx = py * widthPx + px;
            int b = biomeIds[idx];
            uint32_t col = biomeColorArgb(b, dim);

            if (hasHighlights && dimUnhighlighted) {
                if (b < 0 || b >= 256 || !hlMap[b]) {
                    col = darkenColor(col, 0.35f);
                }
            }

            if (showBorders && px > 0 && py > 0) {
                if (biomeIds[idx - 1] != b || biomeIds[idx - widthPx] != b) {
                    col = darkenColor(col, 0.62f);
                }
            }

            if (showSlimeChunks && dim == DIM_OVERWORLD && blocksPerPixel <= 8) {
                int cx = (bx >= 0) ? (bx >> 4) : ((bx - 15) >> 4);
                int slime = isBedrock ? isBedrockSlimeChunk(cx, cz)
                                      : isSlimeChunk((uint64_t)seed, cx, cz);
                if (slime) {
                    col = blendGreen(col);
                }
            }

            if (showChunkGrid && blocksPerPixel <= 4) {
                int modX = ((bx % 16) + 16) % 16;
                int modZ = ((bz % 16) + 16) % 16;
                if (modX < blocksPerPixel || modZ < blocksPerPixel) {
                    col = darkenColor(col, 0.85f);
                }
            }

            pixels[idx] = (int)col;
        }
    }

    jintArray result = (*env)->NewIntArray(env, widthPx * heightPx);
    if (result != NULL) {
        (*env)->SetIntArrayRegion(env, result, 0, widthPx * heightPx, pixels);
    }

    free(pixels);
    free(biomeIds);
    return result;
}

JNIEXPORT jint JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getBiomeAt(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint blockX, jint blockY, jint blockZ) {
    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, dim, (uint64_t)seed);
    return (jint)getBiomeAt(&g, 4, blockX >> 2, blockY >> 2, blockZ >> 2);
}

JNIEXPORT jstring JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getBiomeName(
        JNIEnv *env, jobject thiz, jint mcVersion, jint biomeId) {
    int mc = clampMcVersion(mcVersion);
    const char *name = biome2str(mc, biomeId);
    if (!name) name = "unknown";
    return (*env)->NewStringUTF(env, name);
}

JNIEXPORT jint JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getBiomeColor(
        JNIEnv *env, jobject thiz, jint biomeId) {
    return (jint)biomeColorArgb(biomeId, DIM_OVERWORLD);
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getWorldSpawn(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jboolean largeBiomes) {
    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, DIM_OVERWORLD, (uint64_t)seed);
    Pos spawn = getSpawn(&g);
    jint out[2] = { spawn.x, spawn.z };
    jintArray arr = (*env)->NewIntArray(env, 2);
    if (arr) (*env)->SetIntArrayRegion(env, arr, 0, 2, out);
    return arr;
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_findStructuresInArea(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint minX, jint minZ, jint maxX, jint maxZ,
        jintArray structureTypes, jboolean includeStrongholds) {

    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, dim, (uint64_t)seed);

    const int MAX_RESULTS = 250;
    int buf[250 * 4]; // [type, x, z, extraBiome]
    int count = 0;

    if (includeStrongholds && dim == DIM_OVERWORLD) {
        StrongholdIter sh;
        initFirstStronghold(&sh, mc, (uint64_t)seed);
        int checked = 0;
        while (checked < 128 && count < MAX_RESULTS && nextStronghold(&sh, &g) > 0) {
            checked++;
            if (sh.pos.x >= minX && sh.pos.x <= maxX && sh.pos.z >= minZ && sh.pos.z <= maxZ) {
                buf[count * 4 + 0] = -100; // Special ID for Stronghold
                buf[count * 4 + 1] = sh.pos.x;
                buf[count * 4 + 2] = sh.pos.z;
                buf[count * 4 + 3] = 0;
                count++;
            }
        }
    }

    if (structureTypes != NULL) {
        jsize len = (*env)->GetArrayLength(env, structureTypes);
        jint *types = (*env)->GetIntArrayElements(env, structureTypes, NULL);
        if (types) {
            for (jsize ti = 0; ti < len && count < MAX_RESULTS; ti++) {
                int st = types[ti];
                if (st < 0 || st >= FEATURE_NUM) continue;
                StructureConfig sconf;
                if (!getStructureConfig(st, mc, &sconf)) continue;
                if (sconf.dim != dim) continue;

                int regBlock = sconf.regionSize * 16;
                if (regBlock <= 0) continue;

                int rx0 = (int)floor((double)minX / regBlock) - 1;
                int rz0 = (int)floor((double)minZ / regBlock) - 1;
                int rx1 = (int)floor((double)maxX / regBlock) + 1;
                int rz1 = (int)floor((double)maxZ / regBlock) + 1;

                // Cap region scan to avoid hanging when zoomed far out
                if ((rx1 - rx0) > 24) {
                    int mid = (rx0 + rx1) / 2;
                    rx0 = mid - 12;
                    rx1 = mid + 12;
                }
                if ((rz1 - rz0) > 24) {
                    int mid = (rz0 + rz1) / 2;
                    rz0 = mid - 12;
                    rz1 = mid + 12;
                }

                for (int rz = rz0; rz <= rz1 && count < MAX_RESULTS; rz++) {
                    for (int rx = rx0; rx <= rx1 && count < MAX_RESULTS; rx++) {
                        Pos p;
                        if (!getStructurePos(st, mc, (uint64_t)seed, rx, rz, &p)) continue;
                        if (p.x < minX || p.x > maxX || p.z < minZ || p.z > maxZ) continue;
                        if (!isViableStructurePos(st, &g, p.x, p.z, 0)) continue;
                        int biome = getBiomeAt(&g, 4, p.x >> 2, 16, p.z >> 2);
                        buf[count * 4 + 0] = st;
                        buf[count * 4 + 1] = p.x;
                        buf[count * 4 + 2] = p.z;
                        buf[count * 4 + 3] = biome;
                        count++;
                    }
                }
            }
            (*env)->ReleaseIntArrayElements(env, structureTypes, types, JNI_ABORT);
        }
    }

    jintArray out = (*env)->NewIntArray(env, count * 4);
    if (out && count > 0) {
        (*env)->SetIntArrayRegion(env, out, 0, count * 4, buf);
    }
    return out;
}

typedef struct {
    int x;
    int z;
    int biome;
    double distSq;
} FoundItem;

static int cmpFound(const void *a, const void *b) {
    double da = ((const FoundItem *)a)->distSq;
    double db = ((const FoundItem *)b)->distSq;
    return (da < db) ? -1 : (da > db ? 1 : 0);
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_findNearestStructures(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint structureType, jint originX, jint originZ,
        jint villageBiomeFilter, jint maxResults) {

    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, dim, (uint64_t)seed);

    if (maxResults > 10) maxResults = 10;
    if (maxResults < 1) maxResults = 1;

    FoundItem found[64];
    int foundCount = 0;

    if (structureType == -100 && dim == DIM_OVERWORLD) {
        StrongholdIter sh;
        initFirstStronghold(&sh, mc, (uint64_t)seed);
        for (int i = 0; i < 64 && nextStronghold(&sh, &g) > 0; i++) {
            double dx = (double)sh.pos.x - originX;
            double dz = (double)sh.pos.z - originZ;
            found[foundCount].x = sh.pos.x;
            found[foundCount].z = sh.pos.z;
            found[foundCount].biome = getBiomeAt(&g, 4, sh.pos.x >> 2, 16, sh.pos.z >> 2);
            found[foundCount].distSq = dx * dx + dz * dz;
            foundCount++;
        }
    } else {
        StructureConfig sconf;
        if (getStructureConfig(structureType, mc, &sconf) && sconf.dim == dim) {
            int regBlock = sconf.regionSize * 16;
            int centerRx = (int)floor((double)originX / regBlock);
            int centerRz = (int)floor((double)originZ / regBlock);

            for (int radius = 0; radius <= 28 && foundCount < 32; radius++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        if (radius > 0 && abs(dx) != radius && abs(dz) != radius) continue;
                        Pos p;
                        if (!getStructurePos(structureType, mc, (uint64_t)seed, centerRx + dx, centerRz + dz, &p)) continue;
                        if (!isViableStructurePos(structureType, &g, p.x, p.z, 0)) continue;
                        int biome = getBiomeAt(&g, 4, p.x >> 2, 16, p.z >> 2);
                        if (structureType == Village && villageBiomeFilter >= 0 && biome != villageBiomeFilter) {
                            continue;
                        }
                        if (foundCount < 64) {
                            double ddx = (double)p.x - originX;
                            double ddz = (double)p.z - originZ;
                            found[foundCount].x = p.x;
                            found[foundCount].z = p.z;
                            found[foundCount].biome = biome;
                            found[foundCount].distSq = ddx * ddx + ddz * ddz;
                            foundCount++;
                        }
                    }
                }
                if (foundCount >= maxResults && radius >= 4) break;
            }
        }
    }

    if (foundCount > 1) {
        qsort(found, (size_t)foundCount, sizeof(FoundItem), cmpFound);
    }
    int outCount = (foundCount < maxResults) ? foundCount : maxResults;
    jint outBuf[30];
    for (int i = 0; i < outCount; i++) {
        outBuf[i * 3 + 0] = found[i].x;
        outBuf[i * 3 + 1] = found[i].z;
        outBuf[i * 3 + 2] = found[i].biome;
    }

    jintArray out = (*env)->NewIntArray(env, outCount * 3);
    if (out && outCount > 0) {
        (*env)->SetIntArrayRegion(env, out, 0, outCount * 3, outBuf);
    }
    return out;
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_findNearestBiome(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint targetBiomeId, jint originX, jint originZ, jint yLevel, jint maxRadiusBlocks) {

    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, dim, (uint64_t)seed);

    int step = 32;
    int yScaled = yLevel >> 2;
    int maxRing = maxRadiusBlocks / step;
    if (maxRing > 250) maxRing = 250;

    for (int r = 0; r <= maxRing; r++) {
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (r > 0 && abs(dx) != r && abs(dz) != r) continue;
                int bx = originX + dx * step;
                int bz = originZ + dz * step;
                if (getBiomeAt(&g, 4, bx >> 2, yScaled, bz >> 2) == targetBiomeId) {
                    jint res[2] = { bx, bz };
                    jintArray arr = (*env)->NewIntArray(env, 2);
                    if (arr) (*env)->SetIntArrayRegion(env, arr, 0, 2, res);
                    return arr;
                }
            }
        }
    }
    return (*env)->NewIntArray(env, 0);
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_findSlimeClusters(
        JNIEnv *env, jobject thiz,
        jlong seed, jboolean isBedrock,
        jint clusterW, jint clusterH, jint maxDistanceBlocks, jint maxResults) {

    if (clusterW < 1) clusterW = 1;
    if (clusterH < 1) clusterH = 1;
    if (maxResults > 20) maxResults = 20;

    int maxChunkR = maxDistanceBlocks / 16;
    if (maxChunkR > 200) maxChunkR = 200;

    jint buf[60]; // [blockX, blockZ, distBlocks]
    int count = 0;

    for (int r = 0; r <= maxChunkR && count < maxResults; r++) {
        for (int cz = -r; cz <= r && count < maxResults; cz++) {
            for (int cx = -r; cx <= r && count < maxResults; cx++) {
                if (r > 0 && abs(cx) != r && abs(cz) != r) continue;
                int ok = 1;
                for (int dz = 0; dz < clusterH && ok; dz++) {
                    for (int dx = 0; dx < clusterW && ok; dx++) {
                        int s = isBedrock ? isBedrockSlimeChunk(cx + dx, cz + dz)
                                          : isSlimeChunk((uint64_t)seed, cx + dx, cz + dz);
                        if (!s) ok = 0;
                    }
                }
                if (ok) {
                    int bx = cx * 16;
                    int bz = cz * 16;
                    int dist = (int)sqrt((double)bx * bx + (double)bz * bz);
                    buf[count * 3 + 0] = bx;
                    buf[count * 3 + 1] = bz;
                    buf[count * 3 + 2] = dist;
                    count++;
                }
            }
        }
    }

    jintArray arr = (*env)->NewIntArray(env, count * 3);
    if (arr && count > 0) {
        (*env)->SetIntArrayRegion(env, arr, 0, count * 3, buf);
    }
    return arr;
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getTerrainGrid(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint centerBlockX, jint centerBlockZ, jint gridSize, jint blockStep) {

    if (gridSize <= 0 || gridSize > 96) gridSize = 48;
    if (blockStep < 1) blockStep = 2;

    int mc = clampMcVersion(mcVersion);
    Generator g;
    setupGenerator(&g, mc, largeBiomes ? LARGE_BIOMES : 0);
    applySeed(&g, dim, (uint64_t)seed);

    int total = gridSize * gridSize;
    int *outBuf = (int *)malloc((size_t)total * 2 * sizeof(int)); // [heightY, argbColor]
    if (!outBuf) return NULL;

    int half = (gridSize / 2) * blockStep;
    int startX = centerBlockX - half;
    int startZ = centerBlockZ - half;

    SurfaceNoise sn;
    int hasHeight = (dim == DIM_OVERWORLD && mc >= MC_1_18);
    if (hasHeight) {
        initSurfaceNoise(&sn, DIM_OVERWORLD, (uint64_t)seed);
    }

    for (int gz = 0; gz < gridSize; gz++) {
        int bz = startZ + gz * blockStep;
        for (int gx = 0; gx < gridSize; gx++) {
            int bx = startX + gx * blockStep;
            int idx = gz * gridSize + gx;
            int biome = getBiomeAt(&g, 4, bx >> 2, 16, bz >> 2);
            int y = 64;
            if (hasHeight) {
                float yf = 64.0f;
                mapApproxHeight(&yf, NULL, &g, &sn, bx >> 2, bz >> 2, 1, 1);
                y = (int)yf;
            } else if (dim == DIM_NETHER) {
                y = 48 + (int)(18.0 * sin(bx * 0.04) * cos(bz * 0.04));
            } else if (dim == DIM_END) {
                y = (biome == small_end_islands || biome == end_highlands || biome == end_midlands || biome == the_end)
                    ? (56 + (int)(8.0 * sin(bx * 0.07))) : -64;
            } else {
                // Smooth fallback elevation for older MC versions
                y = (biome == ocean || biome == deep_ocean) ? 58
                  : (biome == mountains || biome == snowy_mountains) ? 92
                  : 68 + (int)(6.0 * sin(bx * 0.03) * cos(bz * 0.03));
            }
            outBuf[idx * 2 + 0] = y;
            outBuf[idx * 2 + 1] = (int)biomeColorArgb(biome, dim);
        }
    }

    jintArray res = (*env)->NewIntArray(env, total * 2);
    if (res) {
        (*env)->SetIntArrayRegion(env, res, 0, total * 2, outBuf);
    }
    free(outBuf);
    return res;
}
