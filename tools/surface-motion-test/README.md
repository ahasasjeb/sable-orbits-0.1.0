# Planet player presentation test

This optional **development-only** source set goes with `tools/planet-client-test`. It does
not ship in the mod and it never changes any saved player world. Use a disposable world and
the same fixture on both the previous release and the proposed change.

Run `preparePlanetClientChecks` with the launcher's Gradle init script, then, with an OpenGL
display available:

    python3 tools/planet-client-test/run.py --case motion --clients 2 --world planetary --limit 720
    python3 tools/planet-client-test/run.py --case motion --clients 2 --world ordinary --limit 720

To exercise an actual upside-down face instead of a side face, prefix the planetary run
with `NADIR_QA_FACE=underside`.

The server waits for two actual players, lays a marked runway on a side of the rotating
Earth plot (or a normal flat-world runway), and brings each player into range. After both clients actually have the runway blocks and
visible game scene it drops each once onto the measured surface; the foot must settle
at its expected height before any input.
The actor then uses the normal forward and backward key bindings. The second client watches
the network-controlled player. No packets, positions, camera angles, gait counters or renderer
matrices are fabricated to simulate walking. The two processes use small files to synchronize
which scenario to observe.

* First person: record real main-hand render matrices with view bobbing on and then off (including lateral excursion in camera space),
  alongside vanilla walk distance and bob amplitude.
* Third person: a no-op player render layer samples the actual model/armor transform and leg
  rotations on the actor and observer. The observer must really render the actor for the
  scenario to pass. The probe separates frustum and world/plot mesh visibility from actual
  draw calls and records the final two-client position gap. Both clients check the limbs
  settle to idle. F5 goes through the normal key handler, not just an option switch.
* The ordinary-world control checks the same camera option and unmodified renderer path.
  A pre-fix planetary checkout is expected to demonstrate the defect, not pass the fixed
  behavior criteria.

The output directory retains role logs, captured values in `qa-result.txt` and
`screenshots/motion-actor.png` / `motion-observer.png`. Timing and frame counts depend on
the test machine; these are correctness checks rather than frame-rate benchmarks.
