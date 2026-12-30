-- Ground station for the single-player Flight Lab. All flight logic stays on board.
local up, down = 42601, 42602
local buttons = {
  ["1"]="status", ["2"]="ellipse", ["3"]="optical", ["4"]="infrared",
  ["5"]="ultraviolet", ["6"]="depth", ["8"]="reset"
}
local labels = {
  status="遥测", ellipse="椭圆轨道", optical="光学", infrared="红外",
  ultraviolet="紫外", depth="深度", reset="恢复圆轨道"
}
local pending, operation, timeout, retry, preview
local paper = colors.white
local accent = term.isColor() and colors.cyan or paper
local orange = term.isColor() and colors.orange or paper

local function fit(message, width)
  if unicode and unicode.sub then return unicode.sub(message, 1, width) end
  -- Vanilla terminal columns count bytes. Do not split a valid UTF-8 character,
  -- even though vanilla still cannot draw it. Raw CraftOS glyph bytes stay raw.
  if string.len(message) <= width then return message end
  local boundary = utf8.offset(message, 0, width + 1)
  if boundary and boundary <= width then
    local ok, cp = pcall(utf8.codepoint, message, boundary)
    if ok then
      local bytes = cp < 0x80 and 1 or cp < 0x800 and 2 or cp < 0x10000 and 3 or 4
      if boundary + bytes - 1 > width then width = boundary - 1 end
    end
  end
  return message:sub(1, width)
end

local function line(y, message, color)
  term.setTextColor(color or paper)
  term.setCursorPos(1, y)
  term.clearLine()
  term.write(fit(message, term.getSize()))
end

local function menu(note)
  term.setBackgroundColor(colors.black)
  term.clear()
  line(1, "  SABLE ORBITS  /  飞行课", accent)
  line(3, "  1   查看卫星遥测")
  line(4, "  2   绕地椭圆轨道")
  line(5, "  3   拍摄地球")
  line(6, "  4   红外        5   紫外")
  line(7, "  6   深度图      7   测试推进器")
  line(8, "  8   恢复圆轨道")
  line(9, "  9   切换半重力")
  line(10, "  0   命令行  hello / edit pulse", accent)
  line(12, note or "按数字键开始", orange)
  line(18, "  地球可能遮挡信号")
  line(19, "  按 1 重试")
end

local function ask(op)
  operation = op
  pending = tostring(math.random(1, 9999999))
  local ok = pcall(satcom.transmit, up, down, "lab " .. pending .. " " .. op)
  menu(ok and "  等待卫星回应  " .. labels[op] or "  发送失败")
  timeout = os.startTimer(op == "status" and 4 or 32)
end

local function show(text)
  local code, data = text:match("^(%a+) (.+)$")
  if code == "status" and operation == "status" then
    local mode, height, mass, charge, capacity, watts, light =
      data:match("^(%a+) ([%d.-]+) ([%d.]+) (%d+) (%d+) ([%d.]+) (%a+)$")
    if not light then return end
    menu("  已连接卫星")
    line(14, "  高度  " .. height .. "  质量 " .. mass .. "  " .. (mode == "orbit" and "绕行" or mode))
    line(15, "  电量  " .. charge .. " / " .. capacity .. " J")
    line(16, "  发电  " .. watts .. " W   " .. (light == "SUN" and "日照" or "阴影"), accent)
    if os.getComputerLabel() ~= "Lab linked" then os.setComputerLabel("Lab linked") end
  elseif code == "image" and operation ~= "status" and operation ~= "ellipse" and operation ~= "reset" then
    local band, id, rows = data:match("^(%a+) (%d+) ([0-9a-f ]+)$")
    -- Reject unrelated or truncated frames before clearing the user's display.
    if not rows or not labels[band] or band ~= operation then return end
    local frame = {}
    for row in rows:gmatch("[0-9a-f]+") do
      if #frame >= 18 or #row ~= 48 then return end
      frame[#frame + 1] = row
    end
    if #frame ~= 18 then return end
    preview = true
    term.clear()
    for y, row in ipairs(frame) do
      term.setCursorPos(2, y)
      term.blit((" "):rep(#row), row, row)
    end
    line(19, "  " .. labels[band] .. " #" .. id .. "  右侧打印  数字键返回", accent)
    os.setComputerLabel("Lab photo")
  elseif code == "error" or (code == "notice" and (operation == "ellipse" or operation == "reset")) then
    menu("  " .. data)
  else
    return
  end
  return true
end

satcom.open(down)
ask("status")
-- Retry the first read, since the satellite may still be starting.
retry = os.startTimer(1)
while true do
  local event, a, b, msg = os.pullEventRaw()
  if event == "terminate" or (event == "char" and a == "0") then break end
  if event == "char" and a:match("%d") then
    retry = nil
    if preview then
      preview = nil
      menu()
    elseif a == "7" or a == "9" then
      pending = nil
      menu(a == "7" and "  推进器测试" or "  重力测试")
      term.setCursorPos(3, 14)
      shell.run(a == "7" and "/pulse.lua" or "/jump.lua")
    elseif buttons[a] then
      ask(buttons[a])
    end
  elseif event == "timer" and retry and a == retry and pending then
    retry = nil
    ask("status")
  elseif event == "timer" and a == timeout and pending then
    pending = nil
    menu("  无回应  按 1 重试")
  elseif event == "satcom_message" and a == down and b == up and pending and type(msg) == "string" then
    local seq, payload = msg:match("^(%d+) (.+)$")
    if seq == pending and show(payload) then
      pending, retry = nil, nil
    end
  end
end
satcom.close(down)
term.clear()
term.setCursorPos(1, 1)
term.setTextColor(colors.white)
print("试试 hello  pulse  edit pulse")
print("运行 startup 返回飞行课")
