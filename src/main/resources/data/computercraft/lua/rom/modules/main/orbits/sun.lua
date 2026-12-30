--- Detect the visible game photosphere in a completed optical exposure.
-- No ephemeris, current telemetry, or world queries. This is an image measurement,
-- not a complete attitude solution or a prediction of the Sun's true centre.
local M = {}
local byte_len = unicode and unicode.byte_len or string.len

-- The bundled optical renderer samples the unshaded solar atlas with nearest texels.
-- The 31 distinctive shades cannot be produced by the other bundled planet atlases
-- under their Lambert shading. The last shade also occurs elsewhere; permit its
-- participation in a component, but do not count it as distinctive evidence.
local palette = {}
for i, rgb in ipairs({
    0x842412, 0x962910, 0xa82e0f, 0xba330d, 0xcb380c, 0xd83f0b, 0xe0470c, 0xe8500d,
    0xf0590d, 0xf7620e, 0xf9700f, 0xfb7e0f, 0xfd8c10, 0xfe9a11, 0xffa514, 0xffb019,
    0xffba1e, 0xffc523, 0xffcd2a, 0xffd339, 0xffd849, 0xffdd58, 0xffe267, 0xffe676,
    0xffea86, 0xffee95, 0xfff2a4, 0xfff5b4, 0xfff8c4, 0xfffad3, 0xfffde3, 0xfffff3,
}) do palette[rgb] = i end

local MAX_SAMPLES = 262144
local function ray(info, x, y)
    local focal = info.width * 0.5 / math.tan(math.rad((info.horizontalFov or info.fov) * 0.5))
    local dx, dy = (x - info.width * 0.5) / focal, (info.height * 0.5 - y) / focal
    local norm = math.sqrt(dx*dx + dy*dy + 1)
    return {x=dx/norm, y=dy/norm, z=-1/norm}
end

--- Return a measurement of the centroid of a visible solar-coloured component,
-- or nil, reason. A partial/clipped image must not be interpreted as a measurement
-- of the hidden centre. A non-detection is not evidence that the Sun is absent.
-- The photosphere behind translucent material may be altered beyond recognition.
function M.find(sensor, id)
    local info = sensor.photo(id)
    if info.band ~= "optical" then return nil, "not_optical" end
    if info.progress ~= 100 then return nil, "not_ready" end
    local w, h = info.width, info.height
    local step = math.max(1, math.ceil(math.sqrt(w*h/MAX_SAMPLES)))
    local nx, ny = math.ceil(w/step), math.ceil(h/step)
    while nx*ny > MAX_SAMPLES do
        step = step + 1
        nx, ny = math.ceil(w/step), math.ceil(h/step)
    end

    local matches = {}
    -- Align horizontal chunk boundaries to the sample grid. Read a whole strip
    -- rather than invoking the peripheral once per pixel; each call is bounded
    -- by the raw RGB region API (4096 pixels, 64 rows).
    local tileW = math.floor(4096/step)*step
    local tileH = math.min(64, math.floor(4096/math.min(w,tileW)))
    local sampleRows = math.max(1, math.floor((tileH-1)/step)+1)
    for gy=0,ny-1,sampleRows do
        local sy = gy*step
        local rows = math.min(sampleRows, ny-gy)
        local rh = 1+(rows-1)*step
        for sx=0,w-1,tileW do
            local rw = math.min(w-sx,tileW)
            local raw = sensor.readPixels(id,sx,sy,rw,rh)
            assert(type(raw)=="string" and byte_len(raw)==3*rw*rh, "Invalid camera RGB area")
            for row=0,rows-1 do
                local k = row*step*rw*3 + 1
                local i = (gy+row)*nx + sx/step + 1
                for x=0,rw-1,step do
                    local r,g,b = raw:byte(k,k+2)
                    local shade = palette[r*65536+g*256+b]
                    if shade then matches[i]=shade end
                    i, k = i+1, k+step*3
                end
            end
        end
    end

    -- Flood-fill adjacent evidence, retaining only summaries of coherent regions.
    -- Individual yellow pixels, uniform lamps and isolated hot pixels are not
    -- credible detections. Use four-neighbour components for separated objects.
    local stack, best, strong, weak, visited = {}, nil, 0, false, 0
    local function push(i)
        local shade = matches[i]
        if shade then
            matches[i] = nil
            stack[#stack+1] = i
            stack[#stack+1] = shade
        end
    end
    for seed=1,nx*ny do
        if matches[seed] then
            push(seed)
            local count, distinct, sx, sy = 0,0,0,0
            local seen, left, top, right, bottom = {}, nx, ny, -1, -1
            while #stack > 0 do
                local shade = table.remove(stack)
                local i = table.remove(stack)
                local x, y = (i-1)%nx, math.floor((i-1)/nx)
                count, sx, sy = count+1, sx+x, sy+y
                if shade < 32 and not seen[shade] then seen[shade], distinct = true, distinct+1 end
                left, right = math.min(left,x), math.max(right,x)
                top, bottom = math.min(top,y), math.max(bottom,y)
                if x > 0 then push(i-1) end
                if x+1 < nx then push(i+1) end
                if y > 0 then push(i-nx) end
                if y+1 < ny then push(i+nx) end
                visited = visited+1
                if visited%8192 == 0 and sleep then sleep(0) end
            end
            if distinct >= 2 and count >= 3 then weak = true end
            if distinct >= 4 and count >= 9 then
                strong = strong+1
                local candidate = {count=count, shades=distinct, x=sx/count*step+.5, y=sy/count*step+.5,
                    sampleStep=step,
                    clipped=left==0 or top==0 or right==nx-1 or bottom==ny-1,
                    bbox={left=left*step+.5, top=top*step+.5, right=right*step+.5, bottom=bottom*step+.5}}
                local density = count/((right-left+1)*(bottom-top+1))
                candidate.confidence = count >= 36 and distinct >= 6 and density >= .5 and not candidate.clipped
                    and "high" or "limited"
                if best and count >= best.count*.5 and best.count >= count*.5 then
                    -- Comparable distinct regions could be two limbs of an eclipse
                    -- or unrelated objects. A single pointing result is ambiguous.
                    best.multiple = true
                    if count > best.count then candidate.multiple = true end
                end
                if not best or count > best.count then best = candidate end
            end
        end
    end
    if not best then return nil, weak and "low_confidence" or "not_detected" end
    if best.multiple then return nil, "ambiguous" end
    best.multiple = strong > 1
    if best.multiple then best.confidence = "limited" end
    best.ray = ray(info, best.x, best.y)
    best.tick = info.tick
    return best
end

return M
