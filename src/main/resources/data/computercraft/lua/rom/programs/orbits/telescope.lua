-- telescope mars jupiter neptune | telescope add ... | telescope list/run/clear
assert(orbit.isOnboard(), "请在星载电脑上运行")
local args = {...}
local planets = {"mercury","venus","earth","mars","jupiter","saturn","uranus","neptune"}
local directory, queueFile = "/telescope", "/telescope/queue.txt"
local pending = {}
if fs.exists(queueFile) then
    local file = assert(fs.open(queueFile, "r"))
    local text = file.readAll() or ""
    for line in text:gmatch("[^\r\n]+") do pending[#pending+1] = line end
    file.close()
end

local function saveQueue()
    if not fs.exists(directory) then fs.makeDir(directory) end
    local file = assert(fs.open(queueFile, "w"))
    file.write(table.concat(pending, "\n"))
    file.close()
end

local command = args[1]
if command == "clear" then
    pending = {}
    saveQueue()
    print("已清空待拍任务")
    return
end
if command == "add" then table.remove(args,1) end
if command ~= "list" and command ~= "run" and #args > 0 then
    if #args == 1 and args[1] == "all" then args = planets end
    for _,name in ipairs(args) do
        local target = orbit.inspect(name:lower())
        assert(target.surface, "请指定行星、天然卫星或太阳")
        pending[#pending+1] = target.type
    end
    saveQueue()
end
if #pending == 0 then
    print("队列为空")
    print("telescope mars jupiter neptune")
    print("telescope add all")
    print("telescope list | run | clear")
    return
end
print("待拍 " .. table.concat(pending, " "))
if command == "list" or command == "add" then return end

local function ready(id)
    local photo = orbit.photo(id)
    while photo.progress < 100 do
        sleep(.15)
        photo = orbit.photo(id)
    end
    return photo
end

-- Snapshot the guide field before the first slew. For nearby targets the
-- spacecraft's motion during processing matters, so use continuous tracking.
local function navigate()
    if orbit.power().eclipse then return end
    local id = orbit.capture("optical",512,320,90)
    print("正在匹配背景恒星")
    ready(id)
    local fix = require("orbits.starnav").solve(orbit,id)
    if fix and fix.position then
        print("匹配 " .. #fix.hr .. " 星，已取得太阳定位")
        return fix
    end
end

local function expose(name, fix)
    local target = orbit.inspect(name)
    local pointing = false
    if fix and target.camera.tick - fix.tick < 1200 then
        local c, p = target.opticalCenter, fix.position
        local x, y, z = c.x-p.x, c.y-p.y, c.z-p.z
        if x*x+y*y+z*z > 10000^2 then
            orbit.attitude("point", x,y,z)
            pointing = true
        end
    end
    if not pointing then orbit.attitude("track", name) end
    local start = os.clock()
    while os.clock() - start < 20 do
        sleep(.25)
        local ok, id = pcall(orbit.telescope, name, 512)
        if ok then return ready(id) end
        local message = tostring(id)
        if message:find("target occulted",1,true) then return end
        if not message:find("not aligned",1,true) and not message:find("cooldown",1,true)
            and not message:find("queue full",1,true) then error(message,0) end
        if pointing and os.clock() - start >= 8 then
            orbit.attitude("track", name)
            pointing = false
        end
    end
    error("等待精跟踪超时，任务保留 " .. name,0)
end

-- A satellite retains four completed photos. Save each PNG before moving on.
local function save(name, photo)
    local path = string.format("%s/%s-%d-%d.png", directory,name,photo.tick,photo.id)
    assert(not fs.exists(path), "文件已存在 " .. path)
    local free = fs.getFreeSpace(directory)
    assert(free == "unlimited" or free >= photo.bytes, "磁盘空间不足，照片编号 " .. photo.id)
    local file = assert(fs.open(path, "wb"))
    local ok, why = pcall(function()
        for i=1,photo.chunks do file.write(orbit.readPhoto(photo.id,i)) end
    end)
    file.close()
    if not ok then fs.delete(path) error(why,0) end
    return path
end

local function display(photo,path)
    local w, h = term.getSize()
    local rows = photo.preview
    local height = math.min(#rows, h-5)
    local width = math.min(w, math.floor(height*1.5))
    term.clear()
    for y=1,height do
        local row = rows[1+math.floor((y-.5)*#rows/height)]
        local colors = {}
        for x=1,width do
            local col = 1+math.floor((x-.5)*#row/width)
            colors[x] = row:sub(col,col)
        end
        local line = table.concat(colors)
        term.setCursorPos(1+math.floor((w-width)/2),y)
        term.blit((" "):rep(width),line,line)
    end
    term.setCursorPos(1,math.max(1,height+1))
    print(string.format("视场 %.6f 度  %d 像素",photo.fov,photo.telescope.pixels))
    print(path)
end

local function run()
    local total, retry = #pending, {}
    local ok, fix = pcall(navigate)
    if not ok then
        if fix == "Terminated" then error(fix,0) end
        print("导星相机 " .. tostring(fix))
        fix = nil
    end
    if not fix then print("本次使用飞控跟踪") end
    local waiting = false
    while #pending > 0 do
        local index
        for i,name in ipairs(pending) do
            if (retry[name] or 0) <= os.clock() and orbit.relative(name).visible then
                index = i
                break
            end
        end
        if not index then
            if not waiting then print("等待目标越过遮挡，Ctrl+T 暂停") end
            waiting = true
            sleep(5)
        else
            waiting = false
            local name = pending[index]
            print(string.format("[%d/%d] 指向 %s",total-#pending+1,total,name))
            local photo = expose(name,fix)
            if photo and photo.telescope.pixels >= photo.width*photo.height*.01 then
                local path = save(name,photo)
                table.remove(pending,index)
                saveQueue()
                display(photo,path)
            else
                print("目标受遮挡，稍后重试 " .. name)
                retry[name] = os.clock()+10
            end
        end
    end
    print("拍摄完成，共 " .. total .. " 张，保存在 " .. directory)
end

local ok, why = pcall(run)
pcall(orbit.attitude,"level")
if not ok then error(why,0) end
