-- Set up a tilted ellipse, then report altitude and collision alerts.
local body, axis, inclination, e = ...
body = body or "earth"
axis = assert(tonumber(axis or "160"), "半长轴必须是数字")
inclination = assert(tonumber(inclination or "20"), "倾角必须是数字")
e = assert(tonumber(e or "0.1"), "偏心率必须是数字")
orbit.setOrbit(body, axis, 0, inclination, 0, e)
orbit.attitude("track", body)
while true do
  local s = orbit.telemetry()
  print(("高度 %.1f  相位 %.1f  光照 %.2f"):format(s.altitude, s.phase, s.solarFlux))
  if s.hazard.id then print("正在避开 " .. s.hazard.id) end
  sleep(1)
end
