# Planetary granular-block regression

Run with Java 21 and this repository's Gradle Wrapper:

```sh
./gradlew -I tools/planet-granular-test/init.gradle runServer --no-configuration-cache
```

The fixture runs in an isolated build directory and a new instance of the shipping
`sable_orbits:planetary` world preset (seed 12619). It excavates small closed stone
shafts in the actual Earth and Moon plots. On each of six faces it drops red sand
through air, gravel onto replaceable snow, and blue concrete powder into water.
After 120 server ticks it checks the exact contact cell and the number of grains
or solidified blocks left in the shaft. A sand column in the ordinary Nether is
a nonplanet control. The task fails unless all 37 checks pass.

For an upgrade test, add `-PgranularSource=/path/to/a/closed/world`. This copies
the save; the provided source is never opened by the server. Use
`-PgranularKeepWorld` to retain the disposable run directory. For a pre-fix
comparison, copy only this fixture onto the unmodified revision and add
`-PgranularBaseline` (requires at least one expected mismatch).

The production change applies to ordinary colored falling grains (sand, red
sand, gravel) and concrete powder on known planet plots. These move one cell
per scheduled block tick, not as globally falling entities; vanilla falling
callbacks for anvils, archaeology blocks and third-party subclasses are not
generalized by this change.
