-- On the satellite, write /uplink.lua yourself. Nothing listens at boot.
-- It must return a function (channel, reply, token, action, arguments, link)
-- returning true only for commands you wish to expose. Radio is public!
assert(orbit.isOnboard(), "请把电脑装到卫星上")
local authorize = assert(loadfile("/uplink.lua"))()
assert(type(authorize) == "function", "请先编写 /uplink.lua")
local arg = ...
-- Wireless request limits count bytes even on a Unicode-aware computer.
local byte_len = unicode and unicode.byte_len or string.len
local channel = arg and assert(tonumber(arg), "频道必须是数字") or 4815
local commands = {
  status = orbit.telemetry, inspect = orbit.inspect,
  power = orbit.power, plan = orbit.plan, relative = orbit.relative, link = satcom.link,
  track = function(body) orbit.attitude("track", body) end,
  resume = function() orbit.fly("orbit") orbit.attitude("level") orbit.setAvoidance(true) end,
  orbit = orbit.setOrbit,
  meet = function(body, speed) orbit.fly("rendezvous", body, speed) end,
  impact = function(body, speed) orbit.fly("impact", body, speed) end,
  capture = orbit.capture, photo = orbit.photo, chunk = orbit.readPhoto,
}
local function process(ch, reply, text, link)
  if type(text) ~= "string" or byte_len(text) > 512 then return end
  local id, token, action, rest = text:match("^(%d+) (%S+) (%w+)%s*(.*)$")
  if not commands[action] then return end
  local args = {}
  for word in rest:gmatch("%S+") do args[#args + 1] = tonumber(word) or word end
  if authorize(ch, reply, token, action, args, link) ~= true then return end
  local ok, data = pcall(commands[action], table.unpack(args))
  if not ok then data = tostring(data)
  elseif type(data) == "table" then data = textutils.serialize(data, { compact = true })
  elseif data == nil then data = "ok" end
  satcom.transmit(reply, ch, id .. (ok and " ok " or " err ") .. tostring(data))
end
satcom.open(channel)
print("监听频道 " .. channel)
while true do
  local _, ch, reply, text, link = os.pullEventRaw()
  if _ == "terminate" then satcom.close(channel) return end
  if _ == "satcom_message" and ch == channel then
    local ok, why = pcall(process, ch, reply, text, link)
    if not ok then printError(why) end
  end
end
