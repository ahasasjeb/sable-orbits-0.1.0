# Server-authoritative planetary falls

```sh
./gradlew -I tools/planet-fall-test/init.gradle runServer --no-configuration-cache
```

This is a disposable dedicated `sable_orbits:planetary` world. The fixture uses
real survival ServerPlayers, native move packets in Sable's tracked plot
coordinate format, the normal packet acceptance path, and actual health and
block landing callbacks. No client account is needed; a sink replaces the
network writes, not the movement or damage implementation. The ordinary-server
controls require standard `pvp=true`: on a dedicated server this permits fall
damage during the brief spawn protection of the newly created test players.

* All six faces of a moving Earth: drop 6.75 blocks onto stone and hay (4 and
  1 damage respectively); skim along the surface instead of descending
  (no damage). A tiny outward correction is included on the ground packet.
* Drop into water, descend in creative flight, and compare straight drops
  onto stone and hay in an ordinary Nether column.
* Over 40 real server ticks hold a fixed position relative to the moving
  planet (measurable world displacement, no fall); then use a real
  server teleport and acknowledgement (no synthetic fall on the next packet).

The run requires `FALL_PASS 24/24` and exits. Use
`-PfallSource=/path/to/closed/world` to copy a previously generated seed
without altering the source; `-PfallKeepWorld` preserves the disposable run.
To measure the original behavior, copy this fixture alone to the earlier
revision and use `-PfallBaseline`; it requires the two ordinary controls to
pass and at least one planetary check to fail.
