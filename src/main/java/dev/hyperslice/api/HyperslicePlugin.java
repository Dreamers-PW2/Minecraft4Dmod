package dev.hyperslice.api;

/** Implemented by other mods to integrate with Hyperslice. Called once, after vanilla blocks are registered. */
public interface HyperslicePlugin {
    void onHyperslice();
}
