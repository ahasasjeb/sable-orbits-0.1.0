-- ground <token> <action> [arguments...]  |  ground <token> download <id> <path>
-- Set orbits.modem true for a physical wireless modem instead of satcom.
local args = {...}
-- Radio and file sizes count bytes even on a Unicode-aware computer.
local byte_len = unicode and unicode.byte_len or string.len
local key = assert(table.remove(args, 1), "请输入口令")
assert(key:match("^%S+$"), "口令中不能包含空白字符")
local action = assert(table.remove(args, 1), "请输入指令")
local ch, reply = settings.get("orbits.channel", 4815), 10000 + os.getComputerID() % 40000
local modem
if settings.get("orbits.modem", false) then
  modem = assert(peripheral.find("modem", function(_, m) return m.isWireless() end), "未找到无线调制解调器")
end
local radio = modem or satcom
local function request(op, ...)
  local id = tostring(math.random(1, 99999999))
  radio.transmit(ch, reply, table.concat({id, key, op, ...}, " "))
  local timer = os.startTimer(10)
  while true do
    local ev, a, b, c, d = os.pullEvent()
    if ev == "timer" and a == timer then error("无回应或授权失败") end
    if (modem and ev == "modem_message") or (not modem and ev == "satcom_message") then
      if modem then a, b, c = b, c, d end
      if a == reply and b == ch and type(c) == "string" then
        local seq, status, data = c:match("^(%d+) (%w+) (.*)$")
        if seq == id then
          os.cancelTimer(timer)
          if status ~= "ok" then error(data) end
          return data
        end
      end
    end
  end
end
local function run()
  if action ~= "download" then print(request(action, table.unpack(args))) return end
  local id, path = assert(args[1]), shell.resolve(assert(args[2], "请输入保存路径"))
  local info = assert(textutils.unserialize(request("photo", id)))
  assert(type(info) == "table" and info.progress == 100, "曝光尚未完成")
  -- Radio replies are public. Reject impossible sizes before opening the output file.
  assert(type(info.bytes) == "number" and info.bytes > 0 and info.bytes <= 64 * 1024 * 1024
    and info.chunks == math.ceil(info.bytes / 12288), "无效的照片信息")
  assert(not fs.exists(path), "文件已存在")
  local free = fs.getFreeSpace(fs.getDir(path))
  assert(free == "unlimited" or free >= info.bytes, "空间不足")
  local out = assert(fs.open(path, "wb"))
  local ok, err = pcall(function()
    for i = 1, info.chunks do
      local data = request("chunk", id, i)
      assert(byte_len(data) == math.min(12288, info.bytes - (i - 1) * 12288), "照片分块大小错误")
      out.write(data)
    end
  end)
  out.close()
  if not ok or fs.getSize(path) ~= info.bytes then fs.delete(path) error(err or "传输不完整") end
  print("已保存 " .. path)
end
radio.open(reply)
local ok, err = pcall(run)
radio.close(reply)
if not ok then error(err) end
