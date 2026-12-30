-- 每艘船都有自己的程序副本。按 Ctrl+T 停机，喷口会在一秒内关闭。
-- mission 可选 orbit 绕行、shuttle 往返、impact 撞击、formation 编队。
-- ports 是目的地列表，speed 是巡航速度，dwell 是每站停留秒数。
local leg, angle, rate, arrived = 1, nil, nil, nil
local mode = mission == "impact" and "impact" or "orbit"
local names = {orbit="绕行", shuttle="往返", impact="撞击", formation="编队", transfer="转场"}
local sizes = {SCOUT="侦察艇", COURIER="运输船", FREIGHTER="货船"}

local function limit(x, max)
  return math.max(-max, math.min(max, x))
end

local function navigate(fix)
  local dx = fix.target.x - fix.position.x
  local dy = fix.target.y - fix.position.y
  local dz = fix.target.z - fix.position.z
  local distance = math.sqrt(dx*dx + dy*dy + dz*dz)
  local correction = 0.18
  local cap = 1.5
  if mode == "impact" or mode == "transfer" then
    cap = speed
    if mode == "transfer" then
      -- 按剩余距离和可用推力提前减速。
      cap = math.min(cap, math.sqrt(distance * 128 / fix.mass))
    end
    correction = cap / math.max(0.01, distance)
  end

  local function force(axis)
    local error = fix.target[axis] - fix.position[axis]
    local wanted = fix.targetVelocity[axis] + limit(error * correction, cap)
    local acceleration = gain * (wanted - fix.velocity[axis])
    if avoid then
      acceleration = acceleration + fix.escape[axis] * 2.5
    end
    return limit(acceleration * fix.mass, 128)
  end
  convoy.burn(force("x"), force("y"), force("z"))
  return distance
end

local step = 0
while true do
  local phase
  if mission == "shuttle" and mode == "orbit" then
    -- sleep 和外设调用都要等服务器调度。用电脑的运行时间计算停留和轨道相位。
    local now = os.clock()
    arrived = arrived or now
    local elapsed = now - arrived
    if elapsed >= dwell then
      leg = leg % #ports + 1
      mode = "transfer"
    elseif angle then
      phase = angle + rate * elapsed
    end
  end
  local fix = convoy.fix(avoid, ports[leg], mode, phase, speed)
  local distance = navigate(fix)
  if mode == "transfer" and distance < 6 then
    mode, arrived, angle, rate = "orbit", os.clock(), fix.angle, fix.rate
  end
  if step % 10 == 0 then
    local fuel = convoy.fuel()
    term.clear()
    term.setCursorPos(1,1)
    print(sizes[fix.size] .. " " .. fix.number .. " / " .. fix.primary)
    print(names[mode == "transfer" and mode or mission], avoid and "避障" or "直飞")
    print(("速度 %.2f  距目标 %.1f"):format(speed, distance))
    print("备用熔岩桶", fuel.reserve)
    for side, engine in pairs(fuel) do
      if side ~= "reserve" then
        print(side, engine.id, engine.lava .. " mB", engine.power .. "%")
      end
    end
  end
  step = step + 1
  sleep(0.5)
end
