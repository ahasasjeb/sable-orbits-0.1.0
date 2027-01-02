# Planetary ladder regression

    ./gradlew -I tools/surface-ladder-test/init.gradle runServer --no-configuration-cache

This optional dedicated-server fixture uses a disposable registered planetary world and
never ships in the mod. Optionally pass `-PladderSource=/path/to/closed/world` to copy
an existing planetary save. Apply the fixture by itself to the old revision and pass
`-PladderBaseline` to require the previous failure as well as a passing ordinary control.

* On each of Earth's six moving faces, use the native ladder item on all four local
  wall headings, both dry and submerged. Check its shape and collision against the
  correct wall, waterlogged state, anti-stacking and removal when support breaks.
  The same eight placements in an ordinary Nether column must still follow vanilla.
* Drive native `Player.travel` with a fixture player reporting local-player status.
  Test pressing into the rungs, jumping away from the wall within the same ladder cell,
  crouch holding, release to slide and a bare-wall negative control. Report distances
  in the moving plot's coordinate system. This is a headless movement check, not a
  video of someone climbing or a claim about third-party climbable blocks.
* Check that accepted native player move packets clear a stored fall on the ladder,
  but preserve it at the very same location with the ladder removed.
