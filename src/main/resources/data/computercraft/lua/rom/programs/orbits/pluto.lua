-- One self-contained onboard mission. Never install or overwrite startup.lua.
local mission = require("orbits.pluto_mission")
mission.run(orbit, require("orbits.pluto_marker"), sleep, print,
    require("orbits.pluto_survey"), require("orbits.pluto_candidates"))
