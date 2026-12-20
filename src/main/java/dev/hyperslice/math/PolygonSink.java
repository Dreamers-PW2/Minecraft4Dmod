package dev.hyperslice.math;

/**
 * Receives the convex polygons that make up the boundary of a sliced 4D object.
 * Arrays are reused by the slicer between calls: copy what you need.
 */
public interface PolygonSink {
    /**
     * @param cell  0..7 = axis*2+side: which 3D cell (facet) of the 4D object this polygon belongs to.
     *              axis 0..3 = X,Y,Z,W; side 0 = low (-axis) facet, 1 = high (+axis) facet.
     * @param n     vertex count (3..12), counter-clockwise when viewed from outside the section
     * @param xyz   n*3 slice-local coordinates
     * @param uv    n*2 texture coordinates in [0,1]^2 relative to the facet (block face) texture
     * @param nx    unit outward normal in slice space
     */
    void polygon(int cell, int n, double[] xyz, double[] uv, double nx, double ny, double nz);
}
