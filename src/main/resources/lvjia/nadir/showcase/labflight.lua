-- Demonstration receiver for the single-player Flight Lab ONLY.
-- It accepts fixed tasks and snapshots, never Lua or arbitrary parameters.
-- Do not copy this public radio protocol to a shared server.
if not orbit.isOnboard() then error("请将电脑装到卫星上") end
local up, down = 42601, 42602
-- Wireless request limits count bytes even on a Unicode-aware computer.
local byte_len = unicode and unicode.byte_len or string.len
local bands = {optical=true, infrared=true, ultraviolet=true, depth=true}
local function status()
  local s, p = orbit.telemetry(), orbit.power()
  return ("status %s %.1f %.1f %.0f %.0f %.1f %s"):format(
    s.mode, s.altitude, s.mass, p.charge, p.capacity, p.generated,
    p.eclipse and "SHADOW" or "SUN")
end

local function aligned()
  local s, earth = orbit.telemetry(), orbit.inspect("earth")
  local x = earth.position.x - s.position.x
  local y = earth.position.y - s.position.y
  local z = earth.position.z - s.position.z
  return x*s.forward.x + y*s.forward.y + z*s.forward.z > earth.distance * 0.997
end

local function picture(band)
  orbit.attitude("track", "earth")
  local limit = os.clock() + 18
  while not aligned() do
    if os.clock() > limit then return "error 镜头仍在转动" end
    sleep(0.25)
  end
  local id = orbit.capture(band, 320, 180, 62)
  local info
  repeat
    sleep(0.2)
    info = orbit.photo(id)
  until info.progress == 100 or os.clock() > limit + 10
  if info.progress < 100 then return "error 曝光尚未完成" end
  return "image " .. band .. " " .. id .. " " .. table.concat(info.preview, " ")
end

local function perform(op)
  if op == "status" then return status() end
  if op == "ellipse" then
    local axis = math.ceil(orbit.inspect("earth").parkingRadius / 0.9)
    orbit.setOrbit("earth", axis, 0, 18, 0, 0.1)
    orbit.attitude("track", "earth")
    return ("notice 半长轴 %d  倾角 18  跟踪地球"):format(axis)
  end
  if op == "reset" then
    local radius = orbit.inspect("earth").parkingRadius
    orbit.setOrbit("earth", radius, 0)
    orbit.attitude("level")
    orbit.setAvoidance(true)
    return ("notice 圆轨道 %d  调平  避障开启"):format(radius)
  end
  if bands[op] then return picture(op) end
end

satcom.open(up)
os.setComputerLabel("Lab satellite")
print("飞行课  地球任务")
print("按住 Ctrl+T 结束接收")
print("试试 first  battery  aim")
while true do
  local event, ch, reply, msg = os.pullEventRaw()
  if event == "terminate" then satcom.close(up) return end
  if event == "satcom_message" and ch == up and reply == down and type(msg) == "string" and byte_len(msg) < 48 then
    local nonce, op = msg:match("^lab (%d+) (%a+)$")
    if nonce then
      local ok, response = pcall(perform, op)
      if not ok and response == "Terminated" then satcom.close(up) return end
      if not ok then
        printError(response)
        response = "error 请检查电量和镜头"
      end
      if response then
        print("已执行 " .. op)
        pcall(satcom.transmit, down, up, nonce .. " " .. response)
      end
    end
  end
end
