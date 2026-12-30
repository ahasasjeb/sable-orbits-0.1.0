-- survey <body> [band] [width] [height] [fov] [output.png]
local name, band, w, h, fov, path = ...
name = name or "earth"
orbit.attitude("track", name)
local function aligned()
  local t, p = orbit.telemetry(), orbit.inspect(name).position
  local x,y,z = p.x-t.position.x, p.y-t.position.y, p.z-t.position.z
  return (x*t.forward.x + y*t.forward.y + z*t.forward.z) > math.sqrt(x*x+y*y+z*z)*0.999
end
local timeout = os.clock() + 30
while not aligned() do
  assert(os.clock() <= timeout, "未能对准目标")
  sleep(0.25)
end
local id = orbit.capture(band or "optical", tonumber(w) or 640, tonumber(h) or 360, tonumber(fov) or 60)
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
