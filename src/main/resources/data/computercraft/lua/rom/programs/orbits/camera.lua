-- camera <side|connected-peripheral> [band] [width] [height] [fov] [yaw] [pitch] [roll] [output.png]
local name, band, w, h, fov, yaw, pitch, roll, path = ...
assert(name, "用法: camera <外围设备名> [波段] [宽] [高] [视场] [偏航] [俯仰] [滚转] [文件]")
local cam = peripheral.wrap(name)
assert(cam and peripheral.hasType(name, "orbit_camera"), "请选择已连接的相机外围设备")
local function number(value, default)
  return value == nil and default or assert(tonumber(value), "无效数字参数")
end
if path then
  path = shell.resolve(path)
  assert(not fs.exists(path), "文件已存在")
end
local id = cam.capture(band or "optical", number(w,640), number(h,360), number(fov,60),
  number(yaw,0), number(pitch,0), number(roll,0))
print("已曝光 " .. cam.getID() .. " / " .. id)
local info
repeat sleep(0.2) info = cam.photo(id) until info.progress == 100
if path then
  assert(not fs.exists(path), "文件已存在")
  local free = fs.getFreeSpace(fs.getDir(path))
  assert(free == "unlimited" or free >= info.bytes, "空间不足")
  local file = assert(fs.open(path,"wb"))
  local ok, why = pcall(function()
    for i=1,info.chunks do file.write(cam.readPhoto(id,i)) end
  end)
  file.close()
  if not ok then fs.delete(path) error(why) end
end
term.clear()
local tw, th = term.getSize()
for y, row in ipairs(info.preview) do
  if y >= th then break end
  local cells = row:sub(1,tw)
  term.setCursorPos(1,y)
  term.blit((" "):rep(#cells),cells,cells)
end
term.setCursorPos(1, th)
write("照片 " .. id .. "  " .. info.bytes .. " B")
