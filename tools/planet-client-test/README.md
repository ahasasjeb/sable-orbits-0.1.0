# Actual planetary client and multiplayer checks

Prepare the mod and its **test-only** render/connection observers using the repository JDK/Gradle requirements:

```sh
./gradlew -I tools/planet-client-test/init.gradle --no-configuration-cache preparePlanetClientChecks
python3 tools/planet-client-test/run.py --case smoke --world ordinary --clients 1
python3 tools/planet-client-test/run.py --case camera --world planetary --clients 1 --limit 900
python3 tools/planet-client-test/run.py --case blocks --world planetary --clients 1 --limit 900
python3 tools/planet-client-test/run.py --case motion --world planetary --clients 2 --limit 1200
```

Use an available OpenGL desktop/display. Software OpenGL is fine for functional validation; it is not a GPU performance measurement. `motion` uses genuine independent Minecraft client processes and the native loopback-only dedicated server on an ephemeral port. Offline development identities never connect to public servers. No user save or login is needed. Repeat relevant cases with `--world ordinary` for normal-gravity controls. `--case smoke` verifies world join and ticking, not camera or animation correctness. Case-specific probes live in `tools/planet-camera-test` and `tools/surface-motion-test`; their sources compile only in this isolated test build, never in the normal JAR.

Each run creates a fresh directory and disposable world, retains its role logs/receipts and any probe evidence, then stops its processes and removes only the game directories it created. Pass `--output /path/to/empty-directory` to choose the evidence directory or `--keep-game` to preserve a particular test world. Avoid starting several full suites together on a memory-constrained host.

`blocks` plants a vanilla dandelion on the outward face of a grass pedestal, on the actual Earth +X plot. It captures two framebuffer images from the same viewpoint before/after removing just the flower. Counts refer to yellow pixels in the central third of the screen, not to block IDs.

The server also records independent movement/plot velocities in `server-motion.csv` during a planetary motion run. Use `python3 tools/planet-client-test/motion_summary.py /path/to/server-motion.csv` to compare the accepted player movement with a plot-relative step and the motion of the planet itself. Software-rendered clients sometimes advance several steps per sampled server tick; the script reports single-step measurements separately and labels its inferred batch sizes.

Run `python3 tools/planet-client-test/run.py --case snowball --world planetary --clients 2 --limit 900` for the independent firing-range fixture. The two clients settle on nearby marked actual pads, each verifies the occupied plot sections, and each captures a real framebuffer with a visible central lime marker. Only then does the server provide the stock snowball. The observer watches the open flight direction and subsequently tracks the actual received entity. The launcher scores the two scene receipts, server launch/clear-ray measurements, and the UUID-matched stock model draw; it neither requires nor writes gait results. Repeat with `--world ordinary` for the matching normal-world control.

On the moving range the release waits until the observer genuinely sees uncompiled backing sections along the next 3–12 blocks of the intended path. This isolates the empty-world regression; it does not suppress or populate sections. At the measured draw, the physical world would have rejected the item on the planet and would have accepted it in the ordinary control. A clean throw through an already compiled section is not evidence for the missing-backing fix.

Add `--check-snowball` to either the planetary or ordinary two-client motion run for a separate, post-gait check: one vanilla use-key click, server-authoritative moving-surface launch, and a second client receiving the same entity and actually submitting its ordinary item model after the near-camera suppression window. It saves the peer framebuffer. Neither client is given an altered projectile or an artificial flight path.

Add `--check-camera` to that motion command to reuse the connected actor for the ordinary or planetary F5/aim check as a separate final phase. It writes `camera-extra.txt` after gait (and any requested snowball observation) has finished; no earlier assertion or result is replaced.

With `--case blocks --garden-sign`, the flower/control pair is followed by three first-person framebuffer captures. The server moves the real actor in front of one standing oak sign (magenta NADIR), behind that same sign (cyan BACK), and in front of an adjacent wall sign (red WALL). Each capture waits for the correct signed viewpoint, compiled mesh and stable aim; it counts the expected ink in the central region rather than treating a synced block entity as a visible label. Inspect all three PNGs for readable glyphs and a correctly oriented wood model; per-view results are kept even if another view fails.

### Two players and a minecart

```sh
python3 tools/planet-client-test/run.py --case minecart --world planetary --clients 2 --limit 900
NADIR_QA_FACE=underside python3 tools/planet-client-test/run.py --case minecart --world planetary --clients 2 --limit 900
python3 tools/planet-client-test/run.py --case minecart --world ordinary --clients 2 --limit 900
```

A dedicated server builds a real powered track on the Earth plot (or a flat platform in the ordinary control). It places the cart using the vanilla minecart item, not a raw entity teleport. The actor must put its own crosshair over the cart and use it; the peer must receive both the same cart UUID and its player passenger. The actor uses F5 and then the ordinary dismount key. Backing redstone, not forced cart speed, drives the measured trip. The probes inspect the stock cart model's submitted basis, the seated player model, the camera and picking origin, and the server's actual dismount. The output directory retains `qa-result.txt`, per-client receipts and real game framebuffer PNGs. Connection readiness alone is not a pass. These are behavioral checks, not FPS measurements or a guarantee of continuity across a cube edge.

A late-joining peer can receive the cart and rail blocks before Sable finishes compiling the plot mesh. `observer-second-view`, when present, records a normal move to the vacated boarding pad. It does not force a chunk reload or mark any mesh compiled. `sameFrame` counts actual cart and seated-player model submissions in the same rendered frame; `emptyBackingBoth` records how often that happened while the physical air section lacked a mesh and the true rail section had one. The two `*-rear.png` screenshots wait until the train has travelled at least 3.5 blocks so the stationary launch backstop does not cover the vehicle.
