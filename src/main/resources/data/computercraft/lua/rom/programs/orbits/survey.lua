-- survey <body> [band] [width] [height] [fov] [output.png]
local name, band, w, h, fov, path = ...
name = name or "earth"
band = (band or "optical"):lower()
assert(band == "optical" or band == "infrared" or band == "ultraviolet" or band == "depth", "未知波段")
w, h, fov = tonumber(w or 640), tonumber(h or 360), tonumber(fov or 60)
assert(w and h and w % 1 == 0 and h % 1 == 0 and w >= 1 and w <= 6144 and h >= 1 and h <= 3456,
  "图像宽度应为 1..6144、高度应为 1..3456 的整数")
assert(fov and fov >= 1 and fov <= 150, "水平视场应为 1..150 度")

-- Inspect is a geometric guidance aid, not an optical observation. Both the
-- target's displayed centre and the actual lens pose are sampled on one tick.
local sx = math.tan(math.rad(fov) / 2)
local sy = sx * h / w
local centerTolerance, driftTolerance = 0.1, 0.025
local commandTolerance = math.min(sx, sy) * driftTolerance
local function dot(a,b) return a.x*b.x + a.y*b.y + a.z*b.z end
local function norm(a) return math.sqrt(dot(a,a)) end
local function subtract(a,b) return {x=a.x-b.x, y=a.y-b.y, z=a.z-b.z} end
local function unit(a)
  local n = norm(a)
  assert(n > 0, "镜头与目标中心重合")
  return {x=a.x/n, y=a.y/n, z=a.z/n}
end
local command
local function expose()
  local deadline = os.clock() + 30
  local previous, consecutive, firstTick = nil, 0, nil
  while os.clock() <= deadline do
    local target = orbit.inspect(name)
    local camera = target.camera
    local direction = unit(subtract(target.opticalCenter, camera.eye))
    -- Keep the requested pointing direction ahead of the servo error without
    -- repeatedly charging for identical commands. The lens offset is important
    -- at close range, so pointing from the body's mass centre is not sufficient.
    if not command or norm(subtract(command, direction)) > commandTolerance then
      orbit.attitude("point", direction.x, direction.y, direction.z)
      command = direction
    end
    local z = dot(direction, camera.forward)
    local x, y = math.huge, math.huge
    if z > 0 then
      x, y = dot(direction, camera.right) / (z * sx), dot(direction, camera.up) / (z * sy)
    end
    local tick = camera.tick
    if not previous or tick ~= previous.tick then
      local inside = math.abs(x) <= centerTolerance and math.abs(y) <= centerTolerance
      local dt = previous and tick - previous.tick or 0
      local settled = inside and previous and previous.inside and dt > 0 and dt <= 10
        and math.abs(x-previous.x) <= driftTolerance * dt and math.abs(y-previous.y) <= driftTolerance * dt
      if settled then consecutive = consecutive + 1 else consecutive, firstTick = inside and 1 or 0, tick end
      previous = {tick=tick, x=x, y=y, inside=inside}
      -- Require independent samples spanning at least four ticks. The shutter
      -- itself also checks centre alignment so a drift between Lua calls cannot
      -- produce an accepted but off-centre exposure.
      if consecutive >= 3 and tick - firstTick >= 4 then
        local ok, id = pcall(orbit.capture, band, w, h, fov, name)
        if ok then return id, target.type end
        if not tostring(id):find("Camera target not centered", 1, true) then error(id, 0) end
        previous, consecutive, firstTick = nil, 0, nil
      end
    end
    sleep(0.1)
  end
  error("未能在所选视场内稳定对准目标，请尝试更宽视场", 0)
end
local ok, id, targetType = pcall(expose)
-- Survey leaves the satellite tracking the selected body, as before. Never
-- lose a successful exposure if restoring tracking runs out of power.
local restored = not command or pcall(orbit.attitude, "track", name)
if not ok then error(id, 0) end
if not restored then print("照片已曝光，但未能恢复目标跟踪") end
local info
repeat sleep(0.2) info = orbit.photo(id) until info.progress == 100
term.clear()
for y, row in ipairs(info.preview) do
  term.setCursorPos(1,y)
  term.blit((" "):rep(#row),row,row)
end
term.setCursorPos(1, select(2,term.getSize()))
write("照片 " .. id .. "  " .. info.bytes .. " B")
if path then
  path = shell.resolve(path)
  assert(not fs.exists(path), "文件已存在")
  local free = fs.getFreeSpace(fs.getDir(path))
  assert(free == "unlimited" or free >= info.bytes, "空间不足")
  local file = assert(fs.open(path,"wb"))
  local ok, why = pcall(function()
    for i=1,info.chunks do file.write(orbit.readPhoto(id,i)) end
  end)
  file.close()
  if not ok then fs.delete(path) error(why) end
end

-- This is separate from the geometric pointing aid above. Only the completed
-- optical image may supply a measured direction. Save any requested file first.
if band == "optical" and targetType == "sun" then
  print()
  local found, hit, why = pcall(function() return require("orbits.sun").find(orbit, id) end)
  if not found then
    print("太阳图像识别未完成：" .. tostring(hit))
  elseif hit then
    print("太阳亮区：" .. string.format("(%.1f, %.1f)", hit.x, hit.y))
    if hit.confidence ~= "high" or hit.clipped or hit.multiple then
      print("识别受限，亮区中心可能偏离太阳中心")
    end
  elseif why == "ambiguous" or why == "low_confidence" then
    print("图中亮源不明确，不能可靠识别太阳")
  else
    print("图中未识别太阳，可能被遮挡或太小")
  end
end
