# Real planetary weather checks (NeoForge 1.21.1 / JDK 21)

From the project root:

```sh
./gradlew --no-configuration-cache -I tools/weather-test/init.gradle runServer
./gradlew --no-configuration-cache -I tools/weather-test/init.gradle -PweatherCase=ordinary runServer
```

These start a real, disposable dedicated server, one with the shipped `sable_orbits:planetary` preset and one with an ordinary flat plains Overworld. No connected client or CC installation is required. Test worlds are removed, and none of the fixture is compiled into the release. Pass `-PweatherPhotos=build/weather-photos` to keep the original PNG exposures only.

The fixture invokes the unmodified `/weather clear|rain|thunder` command dispatcher (including `execute in minecraft:the_nether run weather …`), waits for the vanilla fade, and checks frozen/resumed `doWeatherCycle` and duration expiry. It observes the same physical planet from all six folded faces, with real loaded vanilla plains/snowy plains/desert palettes for deterministic stations and unedited generated biomes elsewhere. Six `FakePlayer` probes run vanilla wetness checks. Glass attached to the planet, a separate moving Sable hull and stationary world blocks must all shelter the observer. Simultaneous Titan, Venus, four giants, thin atmospheres, and deep space must report physically supported phenomena only. A short flash cadence check is a game effect test, **not** an astronomical frequency measurement.

`WEATHER_SHUTTER` compares decoded pixels from a registered camera block under a settled thunder command against an independent control album at *the identical lens pose and server tick* with the two weather intensities temporarily zeroed for the reference exposure. Both use the production queue and PNG renderer. Earth must change; Venus and a Mars terrain view must not. Two upward-facing Venus cameras on opposite sides of the permanent cloud deck compare the exact same sky directions at the same tick. Isolated bright points in the above-cloud control must no longer be discernible on the ground. `WEATHER_VERIFIED` is emitted only after the command, local-geometry and camera checks finish.

To upgrade-test an actual save, use an empty scratch directory and a separate pre-weather checkout. Use an **absolute** path for the same Gradle fixture in both invocations (it chooses only the old-compatible writer during `prepare`):

```sh
fixture="$PWD/tools/weather-test/init.gradle"
game="$(mktemp -d)"
(cd /path/to/pre-weather-checkout && ./gradlew --no-configuration-cache -I "$fixture" -PweatherCase=prepare -PweatherGameDir="$game" runServer)
./gradlew --no-configuration-cache -I "$fixture" -PweatherCase=resume -PweatherGameDir="$game" runServer
```

The first instance writes `/weather thunder 98765t` with the cycle frozen using the old mod; the second verifies those exact persisted values before it runs the planetary cases. Never use a player world: the test intentionally edits blocks and palettes. Remove your disposable directory after this two-run check; neither run deletes an explicitly supplied path.
