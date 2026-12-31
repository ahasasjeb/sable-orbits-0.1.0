-- Set up a tilted ellipse, then report altitude and collision alerts.
local body, axis, inclination, e = ...
orbit.setOrbit(body or "earth", tonumber(axis) or 160, 0, tonumber(inclination) or 20, 0, tonumber(e) or 0.1)
orbit.attitude("track", body or "earth")
while true do
  local s = orbit.telemetry()
  print(("高度 %.1f  相位 %.1f  光照 %.2f"):format(s.altitude, s.phase, s.solarFlux))
  if s.hazard.id then print("正在避开 " .. s.hazard.id) end
  sleep(1)
end
