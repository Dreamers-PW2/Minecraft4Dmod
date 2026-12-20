package dev.hyperslice;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** All user-tunable settings, persisted to {@code config/hyperslice.json}. Edited in-game via the config screen. */
public final class HypersliceConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static HypersliceConfig instance = new HypersliceConfig();

    // ---- slice controls
    /** Radians of slice rotation per mouse-wheel notch. */
    public double rotationSpeed = 0.07;
    /** Time constant (seconds) of the rotation smoothing; 0 = instant. */
    public double rotationSmoothing = 0.10;
    /** Speed of moving the slice (and yourself) through W, blocks per second. */
    public double sliceMoveSpeed = 3.0;
    public boolean invertScroll = false;
    /** Moving through W is blocked by solid terrain unless enabled (phase mode). */
    public boolean phaseThroughW = false;
    /** Which plane R+scroll rotates: XW, YW or ZW (cycled with a key). */
    public String rotationPlane = "XW";

    // ---- rendering / performance
    /** 0 = follow the vanilla render distance, otherwise an override in chunks. */
    public int renderDistanceChunks = 0;
    /** While the slice is rotating, mesh only this fraction of the radius (1 = full distance, always). */
    public double motionRadiusScale = 1.0;
    /** Mesh worker threads, 0 = automatic. */
    public int meshThreads = 0;
    /** Max milliseconds per frame spent uploading finished meshes to the GPU. */
    public double uploadBudgetMs = 3.0;
    /** 0 = low (no translucency sorting, flat shading), 1 = medium, 2 = high. */
    public int geometryQuality = 2;
    /** 0 = bounding hyper-boxes only, 1 = body parts within 48 blocks, 2 = all body parts. */
    public int entitySliceQuality = 2;
    public boolean translucentBlocks = true;

    // ---- debug
    public boolean debugHud = false;
    public boolean debugChunkBounds = false;
    public boolean debugHitboxes = false;
    public boolean debugTarget = true;
    public boolean debugColorCells = false;

    // ---- server side
    public boolean spawnMobs = true;
    public boolean hostileMobs = true;
    public int maxMobsPerPlayer = 14;
    public boolean forceEnableAllWorlds = false;

    public static HypersliceConfig get() { return instance; }

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("hyperslice.json"); }

    public static void load() {
        try {
            Path p = path();
            if (Files.exists(p)) {
                HypersliceConfig c = GSON.fromJson(Files.readString(p), HypersliceConfig.class);
                if (c != null) instance = c;
            } else {
                save();
            }
        } catch (Exception e) {
            HypersliceMod.LOGGER.warn("Could not read hyperslice.json, using defaults", e);
        }
    }

    public static void save() {
        try {
            Files.createDirectories(path().getParent());
            Files.writeString(path(), GSON.toJson(instance));
        } catch (IOException e) {
            HypersliceMod.LOGGER.warn("Could not save hyperslice.json", e);
        }
    }
}
