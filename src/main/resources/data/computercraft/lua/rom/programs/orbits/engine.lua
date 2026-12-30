-- engine [id-or-alias] [power] [ticks] [new-alias]
local name, power, ticks, alias = ...
if name then name = name:lower() end
if name then
  if name == "" then error("请输入推进器 ID 或别名") end
  name = name:lower()
end
if power then
  power = tonumber(power)
  if not power or not (power >= 0 and power <= 100) then error("油门须为 0 到 100") end
  ticks = tonumber(ticks or "20")
  if not ticks or ticks % 1 ~= 0 or ticks < 1 or ticks > 1200 then
    error("点火时长须为 1 到 1200 的整数")
  end
end

for _, engine in ipairs({peripheral.find("orbit_thruster")}) do
  local s = engine.status()
  if not name then
    print(s.id, s.alias, s.rpm .. " RPM", s.lava .. " mB", s.output .. "%")
  elseif name == s.id or (s.alias ~= "" and name == s.alias) then
    if not s.advanced then error("请先开启高级模式") end
    if alias then engine.setAlias(alias) end
    if power then engine.pulse(power, ticks) end
    return
  end
end
if name then error("未找到指定推进器") end
