package dev.hyperslice.entity;

/**
 * One hyper-box of an entity body in model space (origin = feet centre; +x right, +y up, +z forward, w = fourth axis).
 * Half extents are given per axis, so a pig leg might be 0.09 x 0.15 x 0.09 x 0.12. Every part is sliced independently,
 * which lets a single mob appear as several disconnected pieces depending on the slice.
 */
public record BodyPart(double cx, double cy, double cz, double hx, double hy, double hz, double hw, int rgb) {}
