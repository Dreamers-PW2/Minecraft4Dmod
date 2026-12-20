# Architecture and design decisions

## 1. One world, two coordinate systems

* **World coordinates** `(x, y, z, w)`: where blocks and entities *are*. Blocks are unit hypercubes
  `[x,x+1)×[y,y+1)×[z,z+1)×[w,w+1)`.
* **Slice coordinates** `(lx, ly, lz)`: the ordinary Minecraft coordinates the player walks in.

Each player has a `SliceFrame`: `X = A + lx·R + ly·U + lz·F`, hyperplane `N·(X−A)=0`, with `R,U,F,N` an orthonormal frame
in 4D. The vanilla server world of the *Hyperslice 4D* preset is an empty void; vanilla entities (players, items) simply
live in slice coordinates, so **walking, jumping, inventories, items, hunger, … keep working unchanged**, while a few
mixins redirect "what blocks are around me" to the 4D world (collision, sneaking-at-ledges, fluids, ladders).

* **Rotation never moves the player**: `rotateAround(plane, angle, pivot)` rotates the frame about the player's body and
  re-anchors `A` so the pivot's world point is unchanged (tested to 1e-9 over thousands of rotations).
* **Moving through W** translates `A` along `N` (the player rides with the slice). Moving into rising terrain steps up like
  walking up a slope; otherwise it is blocked (or phases if *Phase through W* is on). Gravity is world −Y: its in-slice part
  is vanilla gravity when the slice "up" is world up (XW/ZW tilts), otherwise it is applied by the mod; the part along `N`
  slides the player through W.
* Because the player always lies in his own slice, other players' slices are independent: a player's frame lives only in
  `HyperServerWorld.slices` and in his own client; changing it never touches the shared world.

## 2. Slicing algorithm (`ParallelotopeSlicer`)

For a parallelotope with orthogonal edge vectors (a block, a scaled/rotated entity part, a chunk box):

1. Signed distance `s(v)` of the 16 vertices (incrementally, one add each); early reject by min/max.
2. Edge `(a,b)` is crossed iff `(s_a>0) ≠ (s_b>0)`; crossing point by linear interpolation.
3. The section `K∩H` is a convex polyhedron whose faces are the sections of the 8 cubic cells. Within a cell, every square
   face is crossed by exactly 0 or 2 edges (`s` is affine on a parallelogram), so crossed edges link into **one closed
   loop** — no angle sorting, no saddle cases.
4. Outward normal = projection of the cell's 4D normal onto the hyperplane (`(R·e, U·e, F·e)`, normalised); winding is fixed
   against it with the Newell vector.
5. UVs: the cell-local parameters of the crossing points, projected along the cell parameter with the largest slope of `s`
   (triplanar-style, ≤ √3 stretch). For an axis-aligned slice this is exactly vanilla's face mapping.
6. Strict predicate `s > 0` = symbolic infinitesimal shift of the plane: slices exactly on a boundary are half-open, never
   duplicated, never missing. Coincident crossing points (slice through vertices) are merged.

Special case worth knowing: when the slice *contains* a facet exactly, the section jumps (this is a property of polytope
sections, not a bug) — the half-open rule picks one of the two neighbouring blocks consistently.

Tests prove: regular octahedron / tetrahedron sections, `∫V(t)dt = 1` in random orientations, closed outward manifolds,
continuity of volume under rotation and while moving through a block.

## 3. Render-distance coverage (`RegionQuery`, `SliceMesher`)

The visible part of the slice is a 3D ball of radius `r` around the camera *in the hyperplane*. A 4D ball of chunks would
be `O((2r/16)^4)`; we enumerate exactly the chunks whose box meets the hyperplane inside the ball, `O((2r/16)^3)`:
iterate the three axes other than the pivot axis `k = argmax|N|`, compute the interval of `x_k` the plane covers in each
prism, and test candidates exactly with the distance from the camera to `box ∩ plane` (a monotone 1D root problem —
Lagrange multiplier of the clamp projection, bisection). It is independent of ordinary 4D distance to the player.

Pipeline: planning (on a worker) → chunks grouped into 2×2×2×2 batches, nearest first → workers slice only each chunk's
cached *exposed* blocks (`ChunkSurface`: facets hidden by opaque full neighbours are culled, independent of the slice) into
`BufferBuilder`s → render thread uploads within a time budget → generation swapped atomically. While the slice is unchanged
batches whose chunk revisions did not change are reused, so walking and edits only mesh what is new. While the slice rotates,
every batch is re-meshed (full distance by default; *Radius while rotating* can trade distance for update rate).

## 4. Physics consistent with what is drawn

`SliceSections` builds the same convex polytope that is rendered for every block near the player. `SliceCollision` tests the
player's box against them with SAT. A hypercube section only has 4 distinct face-normal directions (projected axes) and 4
edge directions, so SAT needs 3 + 4 + 12 = 19 axes. Movement is resolved axis by axis with sub-stepped sweeps (no tunnelling
of thin slivers) plus vanilla-style step-up. Invisible portions of blocks therefore never collide. Picking
(`SlicePicker`) intersects the ray with the same polygons, and placement uses the 4D neighbour across the hit facet.

## 5. World, persistence, networking

* `HyperChunk`: 16⁴ blocks; uniform / palette+bytes (64 KiB) / short array (128 KiB). Terrain is a pure function of the seed
  (`StandardHyperGenerator`: 4D gradient noise height field over `(x,z,w)`, caves from intersecting two noise iso-surfaces,
  4D ore pockets, trees with hyper-ball leaves, *Tesseract Ruins*).
* Only chunks that differ from the baseline are saved (`ChunkIO`, block-name palettes ⇒ survives registry changes).
* Network: seed + block-name palette at join, then **sparse diffs** per modified chunk, then single block changes; entity
  snapshots (4D position, yaw) every 2 ticks for entities that could intersect that player's slice; remote players are sent
  with their own frame axes so they appear as a normal person extruded along *their* slice normal. Meshes are never sent.
  The server validates reach and slice intersection for every mine/place/attack.
* Server unloads idle chunks (saving dirty ones); clients keep modified chunks.

## 6. Known limitations / risks

* **Client rendering/input/movement paths have not been executed** (no GPU in the build sandbox). Mixin targets were
  checked with `javap` against the mapped jar; common mixins applied in a real server boot. Expect fixes on first client run.
* No 4D lighting: sky light is uniform, faces are shaded from the slice normal; no shadows or AO.
* Mobs are coloured hyper-box bodies with their own simple AI; vanilla models/textures/AI are not used.
* Non-cube blocks use their bounding box; block entities (chests, furnaces…) are boxes without GUIs; no redstone, growth,
  fluid flow or random ticks in 4D; non-block items (buckets, hoes…) do not act on the 4D world; items drop straight into the
  inventory.
* Translucent faces are sorted per batch only. Join sync sends every modified chunk diff at once (no streaming).
* Gravity direction is fixed to world −Y (decomposed into in-slice / along-W parts).
* Dropped items, vanilla mobs and other vanilla entities are not 4D-aware (they live in slice space of nobody).
* Compatibility with other mods is by design (block/entity fallbacks, plugin API) and untested.
