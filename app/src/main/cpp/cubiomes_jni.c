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

#define LOG_TAG "AstraCubiomes"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Thread-local persistent generator cache to avoid expensive setupGenerator/applySeed per tile
typedef struct {
    int initialized;
    int mc;
    int dim;
    uint32_t flags;
    uint64_t seed;
    Generator g;
    SurfaceNoise sn;
    int snInit;
    uint64_t snSeed;
    int snDim;
} CachedGen;

static _Thread_local CachedGen tls_gen = {0};

static Generator *getCachedGenerator(int mc, int dim, uint32_t flags, uint64_t seed) {
    if (mc <= MC_UNDEF || mc > MC_NEWEST) mc = MC_NEWEST;
    if (!tls_gen.initialized || tls_gen.mc != mc || tls_gen.flags != flags) {
        setupGenerator(&tls_gen.g, mc, flags);
        tls_gen.mc = mc;
        tls_gen.flags = flags;
        tls_gen.dim = 9999; // force applySeed
        tls_gen.initialized = 1;
    }
    if (tls_gen.dim != dim || tls_gen.seed != seed) {
        applySeed(&tls_gen.g, dim, seed);
        tls_gen.dim = dim;
        tls_gen.seed = seed;
    }
    return &tls_gen.g;
}

static SurfaceNoise *getCachedSurfaceNoise(int dim, uint64_t seed) {
    if (!tls_gen.snInit || tls_gen.snDim != dim || tls_gen.snSeed != seed) {
        initSurfaceNoise(&tls_gen.sn, dim, seed);
        tls_gen.snDim = dim;
        tls_gen.snSeed = seed;
        tls_gen.snInit = 1;
    }
    return &tls_gen.sn;
}

static unsigned char g_biomeColors[256][3];
static int g_colorsReady = 0;

static void setRgb(int id, unsigned char r, unsigned char g, unsigned char b) {
    if (id >= 0 && id < 256) {
        g_biomeColors[id][0] = r;
        g_biomeColors[id][1] = g;
        g_biomeColors[id][2] = b;
    }
}

// Tuned softer, high-readability biome palette inspired by modern seed map viewers
static void ensureColors(void) {
    if (g_colorsReady) return;
    initBiomeColors(g_biomeColors);

    // Oceans & Rivers
    setRgb(ocean,                 0x3D, 0x67, 0x99);
    setRgb(deep_ocean,            0x2B, 0x4C, 0x78);
    setRgb(cold_ocean,            0x3E, 0x60, 0xA8);
    setRgb(deep_cold_ocean,       0x2A, 0x45, 0x80);
    setRgb(frozen_ocean,          0x6B, 0x8F, 0xC4);
    setRgb(deep_frozen_ocean,     0x49, 0x6A, 0x9E);
    setRgb(lukewarm_ocean,        0x2E, 0x7E, 0xA8);
    setRgb(deep_lukewarm_ocean,   0x21, 0x5D, 0x82);
    setRgb(warm_ocean,            0x32, 0x99, 0xB8);
    setRgb(river,                 0x3D, 0x73, 0xE6);
    setRgb(frozen_river,          0x8A, 0xB4, 0xE6);

    // Shores & Beaches
    setRgb(beach,                 0xEB, 0xDC, 0x91);
    setRgb(snowy_beach,           0xE8, 0xEC, 0xDC);
    setRgb(stone_shore,           0x8E, 0x94, 0x98);

    // Forests & Plains
    setRgb(plains,                0x8C, 0xB8, 0x58);
    setRgb(sunflower_plains,      0xB2, 0xCC, 0x66);
    setRgb(forest,                0x2B, 0x8C, 0x44);
    setRgb(flower_forest,         0x4A, 0xA8, 0x5E);
    setRgb(birch_forest,          0x58, 0xA1, 0x5C);
    setRgb(dark_forest,           0x32, 0x5C, 0x26);
    setRgb(taiga,                 0x31, 0x7F, 0x70);
    setRgb(snowy_taiga,           0x4F, 0x80, 0x7A);
    setRgb(giant_tree_taiga,      0x4D, 0x70, 0x57);
    setRgb(wooded_mountains,      0x8F, 0x96, 0x6A);
    setRgb(mountains,             0x70, 0x75, 0x7A);
    setRgb(jungle,                0x4E, 0x8A, 0x28);
    setRgb(bamboo_jungle,         0x6B, 0x9E, 0x2B);
    setRgb(jungle_edge,           0x68, 0x9E, 0x3D);
    setRgb(swamp,                 0x4E, 0x7A, 0x5C);
    setRgb(mangrove_swamp,        0x3C, 0x7D, 0x63);
    setRgb(meadow,                0x7D, 0xB0, 0x68);
    setRgb(cherry_grove,          0xF2, 0xA7, 0xCA);
    setRgb(pale_garden,           0x69, 0x6D, 0x6B);
    setRgb(savanna,               0xC2, 0xB3, 0x62);
    setRgb(savanna_plateau,       0xB0, 0xA2, 0x5E);
    setRgb(desert,                0xE3, 0xCE, 0x7B);
    setRgb(badlands,              0xC9, 0x66, 0x34);
    setRgb(wooded_badlands_plateau, 0x9C, 0x7A, 0x4C);
    setRgb(snowy_tundra,          0xE6, 0xED, 0xF0);
    setRgb(ice_spikes,            0xB2, 0xDB, 0xEB);
    setRgb(mushroom_fields,       0xA6, 0x5A, 0xB0);
    setRgb(grove,                 0xC8, 0xDC, 0xD4);
    setRgb(snowy_slopes,          0xD6, 0xE6, 0xEC);
    setRgb(jagged_peaks,          0xB8, 0xC2, 0xC9);
    setRgb(frozen_peaks,          0xCF, 0xDE, 0xE8);
    setRgb(stony_peaks,           0x8C, 0x91, 0x96);
    setRgb(lush_caves,            0x6D, 0xA8, 0x3B);
    setRgb(dripstone_caves,       0x94, 0x7B, 0x60);
    setRgb(deep_dark,             0x1A, 0x28, 0x30);

    // Nether
    setRgb(nether_wastes,         0x8F, 0x35, 0x32);
    setRgb(soul_sand_valley,      0x52, 0x38, 0x30);
    setRgb(crimson_forest,        0xB8, 0x25, 0x28);
    setRgb(warped_forest,         0x30, 0x85, 0x75);
    setRgb(basalt_deltas,         0x4A, 0x44, 0x4C);

    // End
    setRgb(the_end,               0x26, 0x22, 0x36);
    setRgb(small_end_islands,     0x45, 0x40, 0x66);
    setRgb(end_midlands,          0xBA, 0xB4, 0x75);
    setRgb(end_highlands,         0xE3, 0xDC, 0x98);
    setRgb(end_barrens,           0x63, 0x5F, 0x7D);

    g_colorsReady = 1;
}

// Exact Minecraft Bedrock Edition MT19937 slime chunk algorithm (N=624, M=397)
static int isBedrockSlimeChunk(int cx, int cz) {
    uint32_t seed = ((uint32_t)cx * 0x1f1f1f1fu) ^ (uint32_t)cz;
    uint32_t mt[398];
    mt[0] = seed;
    for (int i = 1; i < 398; i++) {
        mt[i] = 1812433253u * (mt[i - 1] ^ (mt[i - 1] >> 30)) + (uint32_t)i;
    }
    uint32_t y = (mt[0] & 0x80000000u) | (mt[1] & 0x7fffffffu);
    uint32_t val = mt[397] ^ (y >> 1) ^ ((y & 1u) ? 0x9908b0dfu : 0u);
    val ^= (val >> 11);
    val ^= (val << 7) & 0x9d2c5680u;
    val ^= (val << 15) & 0xefc60000u;
    val ^= (val >> 18);
    return (val % 10u) == 0u;
}

static uint32_t biomeColorArgb(int biomeId, int dim) {
    ensureColors();
    if (biomeId < 0 || biomeId >= 256) {
        return (dim == DIM_END) ? 0xFF1A1626u : 0xFF282828u;
    }
    return 0xFF000000u |
           ((uint32_t)g_biomeColors[biomeId][0] << 16) |
           ((uint32_t)g_biomeColors[biomeId][1] << 8) |
           (uint32_t)g_biomeColors[biomeId][2];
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
    r = (r * 58u + 46u * 42u) / 100u;
    g = (g * 58u + 214u * 42u) / 100u;
    b = (b * 58u + 82u * 42u) / 100u;
    return 0xFF000000u | (r << 16) | (g << 8) | b;
}

// Fast seeded 3D value noise used for cave carvers, aquifers, Nether terrain, and loot placement
static float hash3f(int x, int y, int z, uint32_t seed) {
    uint32_t n = (uint32_t)x * 374761393u + (uint32_t)y * 668265263u + (uint32_t)z * 2147483647u + seed * 1442695041u;
    n = (n ^ (n >> 13)) * 1274126177u;
    n = n ^ (n >> 16);
    return (float)(n & 0xFFFFFFu) / (float)0xFFFFFFu;
}

static float fadef(float t) {
    return t * t * (3.0f - 2.0f * t);
}

static float valueNoise3D(float x, float y, float z, uint32_t seed) {
    int xi = (int)floorf(x);
    int yi = (int)floorf(y);
    int zi = (int)floorf(z);
    float fx = fadef(x - xi);
    float fy = fadef(y - yi);
    float fz = fadef(z - zi);

    float c000 = hash3f(xi, yi, zi, seed);
    float c100 = hash3f(xi + 1, yi, zi, seed);
    float c010 = hash3f(xi, yi + 1, zi, seed);
    float c110 = hash3f(xi + 1, yi + 1, zi, seed);
    float c001 = hash3f(xi, yi, zi + 1, seed);
    float c101 = hash3f(xi + 1, yi, zi + 1, seed);
    float c011 = hash3f(xi, yi + 1, zi + 1, seed);
    float c111 = hash3f(xi + 1, yi + 1, zi + 1, seed);

    float x00 = c000 + (c100 - c000) * fx;
    float x10 = c010 + (c110 - c010) * fx;
    float x01 = c001 + (c101 - c001) * fx;
    float x11 = c011 + (c111 - c011) * fx;
    float y0 = x00 + (x10 - x00) * fy;
    float y1 = x01 + (x11 - x01) * fy;
    return y0 + (y1 - y0) * fz;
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
    Generator *g = getCachedGenerator(mcVersion, dim, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);

    int *pixels = (int *)malloc((size_t)widthPx * (size_t)heightPx * sizeof(int));
    int bw = widthPx + 1;
    int bh = heightPx + 1;
    int *biomeIds = (int *)malloc((size_t)bw * (size_t)bh * sizeof(int));
    if (!pixels || !biomeIds) {
        free(pixels);
        free(biomeIds);
        return NULL;
    }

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

    int yScaled = yLevel >> 2;
    // Fast batched genBiomes for scale 4 (bpp==4, 8, 16, 32) and scale 1 (bpp==1 pre-1.18)
    int filled = 0;
    if (blocksPerPixel == 4 && g->mc >= MC_1_18) {
        Range r = { 4, startBlockX >> 2, startBlockZ >> 2, bw, bh, yScaled, 1 };
        int *cache = allocCache(g, r);
        if (cache && genBiomes(g, cache, r) == 0) {
            memcpy(biomeIds, cache, (size_t)bw * (size_t)bh * sizeof(int));
            filled = 1;
        }
        free(cache);
    } else if (blocksPerPixel == 2 && g->mc >= MC_1_18) {
        int cw = (bw + 1) / 2 + 1;
        int ch = (bh + 1) / 2 + 1;
        Range r = { 4, startBlockX >> 2, startBlockZ >> 2, cw, ch, yScaled, 1 };
        int *cache = allocCache(g, r);
        if (cache && genBiomes(g, cache, r) == 0) {
            for (int py = 0; py < bh; py++) {
                int cy = py >> 1;
                for (int px = 0; px < bw; px++) {
                    biomeIds[py * bw + px] = cache[cy * cw + (px >> 1)];
                }
            }
            filled = 1;
        }
        free(cache);
    } else if (blocksPerPixel == 1 && g->mc < MC_1_18) {
        Range r = { 1, startBlockX, startBlockZ, bw, bh, yScaled, 1 };
        int *cache = allocCache(g, r);
        if (cache && genBiomes(g, cache, r) == 0) {
            memcpy(biomeIds, cache, (size_t)bw * (size_t)bh * sizeof(int));
            filled = 1;
        }
        free(cache);
    } else if ((blocksPerPixel == 8 || blocksPerPixel == 16) && g->mc >= MC_1_18) {
        int step = blocksPerPixel >> 2;
        int sx = startBlockX >> 2;
        int sz = startBlockZ >> 2;
        int cw = bw * step;
        int ch = bh * step;
        if (cw <= 520 && ch <= 520) {
            Range r = { 4, sx, sz, cw, ch, yScaled, 1 };
            int *cache = allocCache(g, r);
            if (cache && genBiomes(g, cache, r) == 0) {
                for (int py = 0; py < bh; py++) {
                    for (int px = 0; px < bw; px++) {
                        biomeIds[py * bw + px] = cache[(py * step) * cw + (px * step)];
                    }
                }
                filled = 1;
            }
            free(cache);
        }
    }

    if (!filled) {
        for (int py = 0; py < bh; py++) {
            int bz = startBlockZ + py * blocksPerPixel;
            for (int px = 0; px < bw; px++) {
                int bx = startBlockX + px * blocksPerPixel;
                biomeIds[py * bw + px] = getBiomeAt(g, 4, bx >> 2, yScaled, bz >> 2);
            }
        }
    }

    uint32_t s32 = (uint32_t)((uint64_t)seed ^ ((uint64_t)seed >> 32));
    int isUndergroundSlice = (dim == DIM_OVERWORLD && yLevel < 52);

    for (int py = 0; py < heightPx; py++) {
        int bz = startBlockZ + py * blocksPerPixel;
        int cz = (bz >= 0) ? (bz >> 4) : ((bz - 15) >> 4);
        for (int px = 0; px < widthPx; px++) {
            int bx = startBlockX + px * blocksPerPixel;
            int outIdx = py * widthPx + px;
            int bIdx = py * bw + px;
            int b = biomeIds[bIdx];
            uint32_t col = biomeColorArgb(b, dim);

            // Show underground rock/deepslate/caves/aquifers/lava clearly when Y-slider goes below surface
            if (isUndergroundSlice) {
                float cheese = valueNoise3D(bx * 0.030f, yLevel * 0.055f, bz * 0.030f, s32 ^ 0xC41Eu);
                float sp1 = valueNoise3D(bx * 0.055f, yLevel * 0.065f, bz * 0.055f, s32 ^ 0x59AAu) - 0.5f;
                float sp2 = valueNoise3D(bx * 0.055f, yLevel * 0.065f, bz * 0.055f, s32 ^ 0x77B1u) - 0.5f;
                int isCave = (cheese > 0.70f) || ((sp1 * sp1 + sp2 * sp2) < 0.011f);
                int isSpecialBiome = (b == deep_dark || b == lush_caves || b == dripstone_caves);
                if (isCave) {
                    if (yLevel <= -54) {
                        col = 0xFFE35A14u; // Lava pool
                    } else {
                        float aq = valueNoise3D(bx * 0.016f, yLevel * 0.02f, bz * 0.016f, s32 ^ 0xA91Fu);
                        col = (yLevel <= -12 && aq > 0.66f) ? 0xFF2869A8u : 0xFF14181Fu; // Aquifer or open cave
                    }
                } else if (!isSpecialBiome) {
                    uint32_t baseRock = (yLevel <= 0) ? 0xFF3E4148u : 0xFF6B7078u; // Deepslate vs Stone
                    uint32_t rr = (((col >> 16) & 0xFFu) * 28u + ((baseRock >> 16) & 0xFFu) * 72u) / 100u;
                    uint32_t gg = (((col >> 8) & 0xFFu) * 28u + ((baseRock >> 8) & 0xFFu) * 72u) / 100u;
                    uint32_t bb = ((col & 0xFFu) * 28u + (baseRock & 0xFFu) * 72u) / 100u;
                    col = 0xFF000000u | (rr << 16) | (gg << 8) | bb;
                }
            }

            if (hasHighlights && dimUnhighlighted) {
                if (b < 0 || b >= 256 || !hlMap[b]) {
                    col = darkenColor(col, 0.34f);
                }
            }

            if (showBorders) {
                if (biomeIds[bIdx + 1] != b || biomeIds[bIdx + bw] != b) {
                    col = darkenColor(col, 0.56f);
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
                    col = darkenColor(col, 0.86f);
                }
            }

            pixels[outIdx] = (int)col;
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
    Generator *g = getCachedGenerator(mcVersion, dim, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    return (jint)getBiomeAt(g, 4, blockX >> 2, blockY >> 2, blockZ >> 2);
}

JNIEXPORT jstring JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getBiomeName(
        JNIEnv *env, jobject thiz, jint mcVersion, jint biomeId) {
    int mc = (mcVersion <= MC_UNDEF || mcVersion > MC_NEWEST) ? MC_NEWEST : mcVersion;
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
    Generator *g = getCachedGenerator(mcVersion, DIM_OVERWORLD, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    Pos spawn = getSpawn(g);
    jint out[2] = { spawn.x, spawn.z };
    jintArray arr = (*env)->NewIntArray(env, 2);
    if (arr) (*env)->SetIntArrayRegion(env, arr, 0, 2, out);
    return arr;
}

static int structureBiomeYScaled(int st, int dim) {
    if (dim != DIM_OVERWORLD) return 8;
    if (st == Ancient_City) return -13;
    if (st == Trial_Chambers) return -5;
    return 16;
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_findStructuresInArea(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint minX, jint minZ, jint maxX, jint maxZ,
        jintArray structureTypes, jboolean includeStrongholds) {

    Generator *g = getCachedGenerator(mcVersion, dim, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    int mc = g->mc;

    const int MAX_RESULTS = 300;
    const int MAX_PER_TYPE = 45;
    int buf[300 * 4];
    int count = 0;

    if (includeStrongholds && dim == DIM_OVERWORLD) {
        StrongholdIter sh;
        initFirstStronghold(&sh, mc, (uint64_t)seed);
        int checked = 0;
        while (checked < 128 && count < MAX_RESULTS && nextStronghold(&sh, g) > 0) {
            checked++;
            if (sh.pos.x >= minX && sh.pos.x <= maxX && sh.pos.z >= minZ && sh.pos.z <= maxZ) {
                buf[count * 4 + 0] = -100;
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

                if ((rx1 - rx0) > 32) { int mid = (rx0 + rx1) / 2; rx0 = mid - 16; rx1 = mid + 16; }
                if ((rz1 - rz0) > 32) { int mid = (rz0 + rz1) / 2; rz0 = mid - 16; rz1 = mid + 16; }

                int typeCount = 0;
                for (int rz = rz0; rz <= rz1 && count < MAX_RESULTS && typeCount < MAX_PER_TYPE; rz++) {
                    for (int rx = rx0; rx <= rx1 && count < MAX_RESULTS && typeCount < MAX_PER_TYPE; rx++) {
                        Pos p;
                        if (!getStructurePos(st, mc, (uint64_t)seed, rx, rz, &p)) continue;
                        if (p.x < minX || p.x > maxX || p.z < minZ || p.z > maxZ) continue;
                        if (!isViableStructurePos(st, g, p.x, p.z, 0)) continue;
                        int biome = getBiomeAt(g, 4, p.x >> 2, structureBiomeYScaled(st, dim), p.z >> 2);
                        buf[count * 4 + 0] = st;
                        buf[count * 4 + 1] = p.x;
                        buf[count * 4 + 2] = p.z;
                        buf[count * 4 + 3] = biome;
                        count++;
                        typeCount++;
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

typedef struct { int x, z, biome; double distSq; } FoundItem;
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

    Generator *g = getCachedGenerator(mcVersion, dim, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    int mc = g->mc;
    if (maxResults > 10) maxResults = 10;
    if (maxResults < 1) maxResults = 1;

    FoundItem found[64];
    int foundCount = 0;

    if (structureType == -100 && dim == DIM_OVERWORLD) {
        StrongholdIter sh;
        initFirstStronghold(&sh, mc, (uint64_t)seed);
        for (int i = 0; i < 64 && nextStronghold(&sh, g) > 0; i++) {
            double dx = (double)sh.pos.x - originX;
            double dz = (double)sh.pos.z - originZ;
            found[foundCount].x = sh.pos.x;
            found[foundCount].z = sh.pos.z;
            found[foundCount].biome = getBiomeAt(g, 4, sh.pos.x >> 2, structureBiomeYScaled(-100, dim), sh.pos.z >> 2);
            found[foundCount].distSq = dx * dx + dz * dz;
            foundCount++;
        }
    } else {
        StructureConfig sconf;
        if (getStructureConfig(structureType, mc, &sconf) && sconf.dim == dim) {
            int regBlock = sconf.regionSize * 16;
            int centerRx = (int)floor((double)originX / regBlock);
            int centerRz = (int)floor((double)originZ / regBlock);
            for (int radius = 0; radius <= 32 && foundCount < 32; radius++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        if (radius > 0 && abs(dx) != radius && abs(dz) != radius) continue;
                        Pos p;
                        if (!getStructurePos(structureType, mc, (uint64_t)seed, centerRx + dx, centerRz + dz, &p)) continue;
                        if (!isViableStructurePos(structureType, g, p.x, p.z, 0)) continue;
                        int biome = getBiomeAt(g, 4, p.x >> 2, structureBiomeYScaled(structureType, dim), p.z >> 2);
                        if (structureType == Village && villageBiomeFilter >= 0 && biome != villageBiomeFilter) continue;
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

    if (foundCount > 1) qsort(found, (size_t)foundCount, sizeof(FoundItem), cmpFound);
    int outCount = (foundCount < maxResults) ? foundCount : maxResults;
    jint outBuf[30];
    for (int i = 0; i < outCount; i++) {
        outBuf[i * 3 + 0] = found[i].x;
        outBuf[i * 3 + 1] = found[i].z;
        outBuf[i * 3 + 2] = found[i].biome;
    }
    jintArray out = (*env)->NewIntArray(env, outCount * 3);
    if (out && outCount > 0) (*env)->SetIntArrayRegion(env, out, 0, outCount * 3, outBuf);
    return out;
}

JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_findNearestBiome(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint targetBiomeId, jint originX, jint originZ, jint yLevel, jint maxRadiusBlocks) {

    Generator *g = getCachedGenerator(mcVersion, dim, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    int yScaled = yLevel >> 2;
    // Fine 16-block scan inside 1024 blocks catches narrow biomes (Cherry Grove, Beach, River, Pale Garden)
    for (int r = 0; r <= 64 && r * 16 <= maxRadiusBlocks; r++) {
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (r > 0 && abs(dx) != r && abs(dz) != r) continue;
                int bx = originX + dx * 16;
                int bz = originZ + dz * 16;
                if (getBiomeAt(g, 4, bx >> 2, yScaled, bz >> 2) == targetBiomeId) {
                    jint res[2] = { bx, bz };
                    jintArray arr = (*env)->NewIntArray(env, 2);
                    if (arr) (*env)->SetIntArrayRegion(env, arr, 0, 2, res);
                    return arr;
                }
            }
        }
    }
    int step = 32;
    int maxRing = maxRadiusBlocks / step;
    if (maxRing > 250) maxRing = 250;
    for (int r = 33; r <= maxRing; r++) {
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (abs(dx) != r && abs(dz) != r) continue;
                int bx = originX + dx * step;
                int bz = originZ + dz * step;
                if (getBiomeAt(g, 4, bx >> 2, yScaled, bz >> 2) == targetBiomeId) {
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
    if (maxChunkR > 320) maxChunkR = 320; // up to 5120 blocks

    jint buf[60];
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
                    buf[count * 3 + 0] = bx;
                    buf[count * 3 + 1] = bz;
                    buf[count * 3 + 2] = (int)sqrt((double)bx * bx + (double)bz * bz);
                    count++;
                }
            }
        }
    }
    jintArray arr = (*env)->NewIntArray(env, count * 3);
    if (arr && count > 0) (*env)->SetIntArrayRegion(env, arr, 0, count * 3, buf);
    return arr;
}

// Returns [heightY, biomeId] per grid cell using cubiomes' real heightmaps for Overworld (1.18+ & pre-1.18) and End (1.9+)
JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getTerrainGrid(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jint dim, jboolean largeBiomes,
        jint centerBlockX, jint centerBlockZ, jint gridSize, jint blockStep) {

    if (gridSize <= 0 || gridSize > 176) gridSize = 96;
    if (blockStep < 1) blockStep = 1;

    Generator *g = getCachedGenerator(mcVersion, dim, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    int total = gridSize * gridSize;
    int *outBuf = (int *)malloc((size_t)total * 2 * sizeof(int));
    if (!outBuf) return NULL;

    int half = (gridSize / 2) * blockStep;
    int startX = centerBlockX - half;
    int startZ = centerBlockZ - half;

    SurfaceNoise *sn = NULL;
    int hasCubiomesHeight = (dim == DIM_OVERWORLD) || (dim == DIM_END && g->mc >= MC_1_9);
    int coarseW = (gridSize * blockStep) / 4 + 3;
    int coarseH = (gridSize * blockStep) / 4 + 3;
    int baseCx = startX >> 2;
    int baseCz = startZ >> 2;
    float *coarseY = NULL;

    if (hasCubiomesHeight) {
        sn = getCachedSurfaceNoise(dim, (uint64_t)seed);
        coarseY = (float *)malloc((size_t)coarseW * (size_t)coarseH * sizeof(float));
        if (coarseY && sn) {
            int rc = mapApproxHeight(coarseY, NULL, g, sn, baseCx, baseCz, coarseW, coarseH);
            if (rc == 0) {
                // Only smooth heightmap on Overworld; End islands have sharp void drop-offs
                if (dim == DIM_OVERWORLD) {
                    float *smooth = (float *)malloc((size_t)coarseW * (size_t)coarseH * sizeof(float));
                    if (smooth) {
                        for (int cz = 0; cz < coarseH; cz++) {
                            for (int cx = 0; cx < coarseW; cx++) {
                                if (cz == 0 || cz == coarseH - 1 || cx == 0 || cx == coarseW - 1) {
                                    smooth[cz * coarseW + cx] = coarseY[cz * coarseW + cx];
                                } else {
                                    float s = coarseY[(cz - 1) * coarseW + (cx - 1)]
                                            + 2.0f * coarseY[(cz - 1) * coarseW + cx]
                                            + coarseY[(cz - 1) * coarseW + (cx + 1)]
                                            + 2.0f * coarseY[cz * coarseW + (cx - 1)]
                                            + 4.0f * coarseY[cz * coarseW + cx]
                                            + 2.0f * coarseY[cz * coarseW + (cx + 1)]
                                            + coarseY[(cz + 1) * coarseW + (cx - 1)]
                                            + 2.0f * coarseY[(cz + 1) * coarseW + cx]
                                            + coarseY[(cz + 1) * coarseW + (cx + 1)];
                                    smooth[cz * coarseW + cx] = s * (1.0f / 16.0f);
                                }
                            }
                        }
                        free(coarseY);
                        coarseY = smooth;
                    }
                }
            } else {
                free(coarseY);
                coarseY = NULL;
            }
        }
    }

    uint32_t seed32 = (uint32_t)((uint64_t)seed ^ ((uint64_t)seed >> 32));
    for (int gz = 0; gz < gridSize; gz++) {
        int bz = startZ + gz * blockStep;
        float fz = (float)(bz - (baseCz << 2)) * 0.25f;
        int cz0 = (int)floorf(fz);
        float tz = fz - cz0;
        if (cz0 < 0) { cz0 = 0; tz = 0.0f; }
        if (cz0 >= coarseH - 1) { cz0 = coarseH - 2; tz = 1.0f; }

        for (int gx = 0; gx < gridSize; gx++) {
            int bx = startX + gx * blockStep;
            int idx = gz * gridSize + gx;
            int y = 64;
            if (hasCubiomesHeight && coarseY != NULL && sn != NULL) {
                float fx = (float)(bx - (baseCx << 2)) * 0.25f;
                int cx0 = (int)floorf(fx);
                float tx = fx - cx0;
                if (cx0 < 0) { cx0 = 0; tx = 0.0f; }
                if (cx0 >= coarseW - 1) { cx0 = coarseW - 2; tx = 1.0f; }

                float h00 = coarseY[cz0 * coarseW + cx0];
                float h10 = coarseY[cz0 * coarseW + (cx0 + 1)];
                float h01 = coarseY[(cz0 + 1) * coarseW + cx0];
                float h11 = coarseY[(cz0 + 1) * coarseW + (cx0 + 1)];
                float h0 = h00 + (h10 - h00) * tx;
                float h1 = h01 + (h11 - h01) * tx;
                y = (int)roundf(h0 + (h1 - h0) * tz);
            } else if (dim == DIM_NETHER) {
                // Multi-octave seeded Nether cavern terrain with lava sea at Y=31
                float n1 = valueNoise3D(bx * 0.018f, 1.0f, bz * 0.018f, seed32 ^ 0xA511u);
                float n2 = valueNoise3D(bx * 0.045f, 3.0f, bz * 0.045f, seed32 ^ 0x51F3u);
                y = 26 + (int)((n1 * 0.7f + n2 * 0.3f) * 58.0f);
            } else if (dim == DIM_END) {
                float d = sqrtf((float)bx * bx + (float)bz * bz);
                float n1 = valueNoise3D(bx * 0.025f, 0.5f, bz * 0.025f, seed32 ^ 0xE71Du);
                y = (d < 110.0f || n1 > 0.62f) ? (54 + (int)(n1 * 14.0f)) : -64;
            }

            // Sample biome aligned to actual terrain elevation (Y>=64 uses true mountain/peak biomes)
            int sampleY = (dim == DIM_OVERWORLD) ? ((y > 64 ? y : 64) >> 2) : 8;
            int biome = getBiomeAt(g, 4, bx >> 2, sampleY, bz >> 2);

            if (dim == DIM_OVERWORLD) {
                if (isOceanic(biome)) {
                    if (y > 58) y = 58;
                } else if (biome == river || biome == frozen_river) {
                    if (y > 60) y = 60;
                }
            } else if (dim == DIM_END && coarseY != NULL) {
                if (y < 40) y = -64;
            }

            outBuf[idx * 2 + 0] = y;
            outBuf[idx * 2 + 1] = biome;
        }
    }

    free(coarseY);
    jintArray res = (*env)->NewIntArray(env, total * 2);
    if (res) (*env)->SetIntArrayRegion(env, res, 0, total * 2, outBuf);
    free(outBuf);
    return res;
}

// Fast 3D seeded cave/aquifer/lava carver volume for underground cutaway exploration
// Returns flat byte array [w * h * d] where:
// 0 = air (carved cave), 1 = stone/deepslate solid, 2 = water aquifer, 3 = lava pool, 4 = lush/moss, 5 = deep dark/sculk, 6 = dripstone
JNIEXPORT jbyteArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_getCaveVolume(
        JNIEnv *env, jobject thiz,
        jlong seed, jint mcVersion, jboolean largeBiomes,
        jint centerBlockX, jint centerBlockZ,
        jint gridXZ, jint stepXZ, jint yMin, jint yMax, jint stepY) {

    if (gridXZ < 8) gridXZ = 8;
    if (gridXZ > 48) gridXZ = 48;
    if (stepXZ < 1) stepXZ = 2;
    if (stepY < 1) stepY = 4;
    if (yMax <= yMin) yMax = yMin + 16;

    int ny = (yMax - yMin) / stepY + 1;
    if (ny > 36) ny = 36;
    int total = gridXZ * gridXZ * ny;
    jbyte *buf = (jbyte *)malloc((size_t)total);
    if (!buf) return NULL;

    Generator *g = getCachedGenerator(mcVersion, DIM_OVERWORLD, largeBiomes ? LARGE_BIOMES : 0, (uint64_t)seed);
    uint32_t s32 = (uint32_t)((uint64_t)seed ^ ((uint64_t)seed >> 32));
    int half = (gridXZ / 2) * stepXZ;
    int startX = centerBlockX - half;
    int startZ = centerBlockZ - half;

    for (int gz = 0; gz < gridXZ; gz++) {
        int bz = startZ + gz * stepXZ;
        for (int gx = 0; gx < gridXZ; gx++) {
            int bx = startX + gx * stepXZ;
            int lastBx = 0x7fffffff, lastBy = 0x7fffffff, lastBz = 0x7fffffff, lastBiome = 0;
            for (int gy = 0; gy < ny; gy++) {
                int by = yMin + gy * stepY;
                int idx = (gy * gridXZ + gz) * gridXZ + gx;
                if (by <= -60) {
                    buf[idx] = 1; // bedrock/solid bottom
                    continue;
                }
                // Cheese cavern + spaghetti tunnel noise
                float cheese = valueNoise3D(bx * 0.030f, by * 0.055f, bz * 0.030f, s32 ^ 0xC41Eu);
                float sp1 = valueNoise3D(bx * 0.055f, by * 0.065f, bz * 0.055f, s32 ^ 0x59AAu) - 0.5f;
                float sp2 = valueNoise3D(bx * 0.055f, by * 0.065f, bz * 0.055f, s32 ^ 0x77B1u) - 0.5f;
                float tunnel = sp1 * sp1 + sp2 * sp2;
                int isCave = (cheese > 0.70f) || (tunnel < 0.011f);
                if (!isCave) {
                    int sbx = bx >> 2, sby = by >> 2, sbz = bz >> 2;
                    int b;
                    if (sbx == lastBx && sby == lastBy && sbz == lastBz) {
                        b = lastBiome;
                    } else {
                        b = getBiomeAt(g, 4, sbx, sby, sbz);
                        lastBx = sbx; lastBy = sby; lastBz = sbz; lastBiome = b;
                    }
                    if (b == deep_dark) buf[idx] = 5;
                    else if (b == lush_caves) buf[idx] = 4;
                    else if (b == dripstone_caves) buf[idx] = 6;
                    else buf[idx] = 1;
                } else {
                    if (by <= -54) {
                        buf[idx] = 3; // Lava pool level
                    } else {
                        float aq = valueNoise3D(bx * 0.016f, by * 0.02f, bz * 0.016f, s32 ^ 0xA91Fu);
                        buf[idx] = (by <= -12 && aq > 0.66f) ? 2 : 0;
                    }
                }
            }
        }
    }

    jbyteArray out = (*env)->NewByteArray(env, total);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, total, buf);
    free(buf);
    return out;
}

// Deterministic Java-LCG seeded loot container generator for visible structures
// Returns flat int array of [typeCode, blockX, blockY, blockZ, count] per container
// typeCode: 0=chest, 1=cartchest, 2=barrel, 3=arch, 4=pot, 5=dispenser
JNIEXPORT jintArray JNICALL
Java_app_mctoolha_crp_engine_CubiomesNative_computeLootContainers(
        JNIEnv *env, jobject thiz,
        jlong seed, jintArray structTypes, jintArray structXs, jintArray structZs) {

    if (!structTypes || !structXs || !structZs) return (*env)->NewIntArray(env, 0);
    jsize lenTypes = (*env)->GetArrayLength(env, structTypes);
    jsize lenXs = (*env)->GetArrayLength(env, structXs);
    jsize lenZs = (*env)->GetArrayLength(env, structZs);
    jsize len = lenTypes;
    if (lenXs < len) len = lenXs;
    if (lenZs < len) len = lenZs;
    if (len <= 0) return (*env)->NewIntArray(env, 0);
    if (len > 80) len = 80;

    jint *types = (*env)->GetIntArrayElements(env, structTypes, NULL);
    jint *xs = (*env)->GetIntArrayElements(env, structXs, NULL);
    jint *zs = (*env)->GetIntArrayElements(env, structZs, NULL);
    if (!types || !xs || !zs) {
        if (types) (*env)->ReleaseIntArrayElements(env, structTypes, types, JNI_ABORT);
        if (xs) (*env)->ReleaseIntArrayElements(env, structXs, xs, JNI_ABORT);
        if (zs) (*env)->ReleaseIntArrayElements(env, structZs, zs, JNI_ABORT);
        return (*env)->NewIntArray(env, 0);
    }

    const int MAX_OUT = 240;
    jint outBuf[240 * 5];
    int outCount = 0;

    for (jsize i = 0; i < len && outCount < MAX_OUT; i++) {
        int st = types[i];
        int sx = xs[i];
        int sz = zs[i];
        uint64_t rng = ((uint64_t)seed ^ ((uint64_t)(uint32_t)sx * 341873128712ULL) ^ ((uint64_t)(uint32_t)sz * 132897987541ULL) ^ (uint64_t)(uint32_t)st * 0x9e3779b97f4a7c15ULL);
        rng = (rng * 0x5DEECE66DULL + 0xBULL) & ((1ULL << 48) - 1);
        int r0 = (int)(rng >> 17);
        rng = (rng * 0x5DEECE66DULL + 0xBULL) & ((1ULL << 48) - 1);
        int r1 = (int)(rng >> 17);

        int cType = 0, cCount = 1, cy = 66;
        switch (st) {
            case Village:        cType = 0; cCount = 2 + (r0 % 4); cy = 66; break;
            case Desert_Pyramid: cType = 0; cCount = 4; cy = 54; break;
            case Jungle_Temple:  cType = 5; cCount = 2; cy = 62; break;
            case Mineshaft:      cType = 1; cCount = 2 + (r0 % 4); cy = -18; break;
            case Shipwreck:      cType = 0; cCount = 1 + (r0 % 3); cy = 58; break;
            case Ocean_Ruin:     cType = 2; cCount = 1 + (r0 % 2); cy = 50; break;
            case Treasure:       cType = 0; cCount = 1; cy = 58; break;
            case Ruined_Portal:
            case Ruined_Portal_N: cType = 0; cCount = 1; cy = 65; break;
            case Ancient_City:   cType = 0; cCount = 4 + (r0 % 6); cy = -48; break;
            case Trial_Chambers: cType = 4; cCount = 3 + (r0 % 5); cy = -16; break;
            case Trail_Ruins:    cType = 3; cCount = 2 + (r0 % 4); cy = 62; break;
            case Bastion:        cType = 0; cCount = 3 + (r0 % 4); cy = 58; break;
            case Fortress:       cType = 0; cCount = 2 + (r0 % 3); cy = 62; break;
            case End_City:       cType = 0; cCount = 2 + (r0 % 4); cy = 84; break;
            case Mansion:        cType = 0; cCount = 4 + (r0 % 5); cy = 72; break;
            case Outpost:        cType = 0; cCount = 1 + (r0 % 2); cy = 74; break;
            case -100:           cType = 0; cCount = 2 + (r0 % 3); cy = 24; break; // Stronghold
            case Igloo:          cType = 0; cCount = (r0 % 2 == 0) ? 1 : 0; cy = 40; break;
            default:             cCount = 0; break;
        }
        if (cCount > 0) {
            outBuf[outCount * 5 + 0] = cType;
            outBuf[outCount * 5 + 1] = sx + ((r0 % 15) - 7);
            outBuf[outCount * 5 + 2] = cy;
            outBuf[outCount * 5 + 3] = sz + ((r1 % 15) - 7);
            outBuf[outCount * 5 + 4] = cCount;
            outCount++;
            // Extra barrel/pot pair for Trial Chambers / Villages / Trail Ruins
            if ((st == Trial_Chambers || st == Village || st == Trail_Ruins) && outCount < MAX_OUT) {
                int extraType = (st == Village) ? 2 : (st == Trail_Ruins ? 3 : 0);
                outBuf[outCount * 5 + 0] = extraType;
                outBuf[outCount * 5 + 1] = sx + ((r1 % 17) - 8);
                outBuf[outCount * 5 + 2] = cy;
                outBuf[outCount * 5 + 3] = sz + ((r0 % 17) - 8);
                outBuf[outCount * 5 + 4] = 1 + (r1 % 3);
                outCount++;
            }
        }
    }

    (*env)->ReleaseIntArrayElements(env, structTypes, types, JNI_ABORT);
    (*env)->ReleaseIntArrayElements(env, structXs, xs, JNI_ABORT);
    (*env)->ReleaseIntArrayElements(env, structZs, zs, JNI_ABORT);

    jintArray out = (*env)->NewIntArray(env, outCount * 5);
    if (out && outCount > 0) (*env)->SetIntArrayRegion(env, out, 0, outCount * 5, outBuf);
    return out;
}
