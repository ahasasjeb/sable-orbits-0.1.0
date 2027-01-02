# Pluto pad regression (local, disposable worlds)

Run on the candidate with the ROM modules actually installed:

```bash
./gradlew --no-configuration-cache -Pcc -I tools/pluto-marker-test/init.gradle runServer
./gradlew --no-configuration-cache -Pcc -PplutoMission -I tools/pluto-marker-test/init.gradle runServer
./gradlew --no-configuration-cache -Pcc -PplutoEmpty -I tools/pluto-marker-test/init.gradle runServer
./gradlew --no-configuration-cache -Pcc -PplutoCutoff -I tools/pluto-marker-test/init.gradle runServer
```

All modes manufacture a stock Workshop kit, mount a single ordinary CC:Tweaked Advanced Computer, and
initialize the craft co-moving near Pluto. They do **not** test the Earth–Pluto
transfer. Never use an existing player world. No fixtures are included in release
JARs. Game files and PNG evidence are kept in a new directory under the test build.

* **Optical run**: one CC computer uses the physical lens, waits for the completed
  exposure and calls the shipping RGB detector on that exposure ID. Its only
  test input is a serial case number. The server paints real solid surface
  cells on Pluto and compares the externally observed pixel center to the
  true pad projected at the exposure tick, not to a new pose at render completion.
  It also checks a square, line, short arm, undersize plus, opaque cover, double
  marker ambiguity, and the unmarked pad. Each received PNG is saved unchanged. RGB can
  identify a rendered color/shape, not prove a block registry ID when two
  materials share the same Minecraft map color.
* **Moving survey** (mission and empty runs): launch near Pluto on the opposite side
  from a private prepared pad. Observe the real craft in Pluto's rotating frame
  each game tick, and record each shutter's frozen eye and forward axis. Verify
  actual angular travel around two distinct planes, non-hovering transverse motion,
  lens alignment between exposures, and at least 80 ticks between survey photos.
  Candidate review must follow the moving survey, not interrupt it. `-PplutoEmpty`
  paints a filled blue square instead of a cross and verifies safe parking without
  a false landing. The observer cannot steer the mission or tell the CC where to look.
* **Mission run**: boots the shipping `orbits/pluto` program, not a scripted
  solution in the harness. Pad coordinates, materials, geometry, and
  ground truth are private to the observer. It measures low-speed touchdown
  against actual collision-shape boxes, time stationary against the rotating pad,
  departure, orbital radius range and angular travel, and clearance from Charon.
  A geometric near pass is not a touchdown. Logs are separated from
  photographic detection and are not inputs into navigation. Both the candidate and
  independent confirmation photos taken by the mission itself are exported unchanged.

* **Emergency-cutoff run**: the real CC first starts and cancels a moving survey;
  stale survey exposures, arrival and move must all be refused. It then selects a berth, parks, and cuts the
  engines. Stale arrival, move, and orbit-widen requests must not reacquire the
  craft. An authorized parking monitor may run; after the pilot replaces that
  orbit, even with the same primary, the old monitor has no authority. A new
  real Pluto rendezvous can still authorize arrival. During a fresh active move
  the independent rig drains the real battery bus to zero (explicit electrical
  fault injection, not a claim about natural endurance). The CC must cut to
  freefall, refuse stale requests, and show zero propulsion for 60 ticks.
  After restoring 32 J, ordinary paid coast must succeed. The observer never
  writes post-launch guidance, pose, or velocity.
