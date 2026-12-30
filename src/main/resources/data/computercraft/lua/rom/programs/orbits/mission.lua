-- Set up a tilted ellipse, then report altitude and collision alerts.
local body, axis, inclination, e = ...
body, e = body or "earth", tonumber(e) or 0.1
assert(e >= 0 and e <= 0.85, "偏心率范围为 0 至 0.85")
-- An explicit axis is the player's choice. By default even periapsis stays
-- outside the preset moons' orbit envelopes in the current world.
local a = tonumber(axis)
    or math.ceil(assert(orbit.inspect(body).parkingRadius, "请选择自然天体") / (1 - e))
orbit.setOrbit(body, a, 0, tonumber(inclination) or 20, 0, e)
orbit.attitude("track", body)
while true do
  local s = orbit.telemetry()
  print(("高度 %.1f  相位 %.1f  光照 %.2f"):format(s.altitude, s.phase, s.solarFlux))
  if s.hazard.id then print("正在避开 " .. s.hazard.id) end
  sleep(1)
end
