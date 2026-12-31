-- Blind plate solution from RGB pixels. The only absolute position input is
-- the solar ephemeris, used after the heliocentric solution is complete.
local M = {}
local AU = 149597.8707
local function vec(x,y,z) return {x=x, y=y, z=z} end
local function dot(a,b) return a.x*b.x + a.y*b.y + a.z*b.z end
local function cross(a,b) return vec(a.y*b.z-a.z*b.y, a.z*b.x-a.x*b.z, a.x*b.y-a.y*b.x) end
local function add(a,b) return vec(a.x+b.x, a.y+b.y, a.z+b.z) end
local function sub(a,b) return vec(a.x-b.x, a.y-b.y, a.z-b.z) end
local function scale(a,k) return vec(a.x*k, a.y*k, a.z*k) end
local function unit(a) return scale(a, 1/math.sqrt(dot(a,a))) end

-- BSC5 J2000 equatorial to ecliptic, with astronomical Y and Z swapped for the game.
local catalogue
local function guides()
    if catalogue then return catalogue end
    local file = assert(fs.open("rom/orbits/bsc5.csv", "r"))
    file.readLine()
    local stars = {}
    local tilt = math.rad(84381.448/3600)
    while true do
        local line = file.readLine()
        if not line then break end
        local hr, ra, dec, mag = line:match("^(%d+),([^,]+),([^,]+),([^,]+),")
        mag = tonumber(mag)
        if mag > 3.6 then break end
        ra, dec = math.rad(tonumber(ra)), math.rad(tonumber(dec))
        local x, y, z = math.cos(dec)*math.cos(ra), math.cos(dec)*math.sin(ra), math.sin(dec)
        local star = vec(x, z*math.cos(tilt)-y*math.sin(tilt), y*math.cos(tilt)+z*math.sin(tilt))
        star.hr, star.signal = tonumber(hr), 292 - 38*mag
        stars[#stars+1] = star
    end
    file.close()
    catalogue = stars
    return stars
end

-- Subtract the surrounding sky from an isolated 3x3 point spread function.
-- Reject edges, extended objects and blended sources before matching.
local function centroid(rows, x)
    local peak = rows[3][x]
    local low, high, sky, sum, dx, dy = 255, 0, 0, 0, 0, 0
    for j=-2,2 do
        local row = rows[j+3]
        for i=-2,2 do
            local g = row[x+i]
            if math.abs(i)==2 or math.abs(j)==2 then
                low, high, sky = math.min(low,g), math.max(high,g), sky+g
            else
                if g > peak or (g == peak and (j < 0 or j == 0 and i < 0)) then return end
                sum, dx, dy = sum+g, dx+i*g, dy+j*g
            end
        end
    end
    local signal = sum - 9 * sky / 16
    if high-low > 2 or high > 30 or signal < 151 or signal > 352 then return end
    return signal, dx/signal, dy/signal
end

local function detections(sensor, id, w, h, focal)
    local rows, spots = {{},{},{},{},{}}, {}
    local step = math.min(64, math.max(1, math.floor(4096/w)))
    for top=0,h-1,step do
        local n = math.min(step,h-top)
        local raw = sensor.readPixels(id,0,top,math.min(w,4096),n)
        if w > 4096 then raw = raw .. sensor.readPixels(id,4096,top,w-4096,1) end
        for j=0,n-1 do
            local row = table.remove(rows,1)
            rows[5] = row
            for x=1,w do row[x] = raw:byte((j*w+x)*3-1) end
            if top+j >= 4 then
                for x=3,w-2 do
                    if rows[3][x] >= 37 then
                        local signal, dx, dy = centroid(rows,x)
                        if signal then
                            local px = x-.5+dx-w/2
                            local py = h/2-(top+j-2+.5+dy)
                            spots[#spots+1] = {ray=unit(vec(px,py,-focal)), signal=signal}
                        end
                    end
                end
            end
        end
    end
    table.sort(spots, function(a,b) return a.signal > b.signal end)
    local stars, points = guides(), {}
    for i=1,math.min(24,#spots) do
        local point = spots[i]
        point.candidates = {}
        for _,star in ipairs(stars) do
            if math.abs(star.signal-point.signal) <= 4 then
                point.candidates[#point.candidates+1] = star
            end
        end
        if #point.candidates > 0 then points[#points+1] = point end
    end
    return points
end

-- A pair of unit vectors defines perpendicular bisectors and a plane normal.
local function basis(a,b)
    local x, y = unit(add(a,b)), unit(sub(a,b))
    return x,y,cross(x,y)
end

local function rotation(a,b,starA,starB)
    local x,y,z = basis(a,b)
    local u,v,w = basis(starA,starB)
    return function(ray)
        return add(add(scale(u,dot(x,ray)),scale(v,dot(y,ray))),scale(w,dot(z,ray)))
    end
end

local function confirm(points, transform, tolerance)
    local matches, used = {}, {}
    for _,point in ipairs(points) do
        local ray = transform(point.ray)
        for _,star in ipairs(point.candidates) do
            if not used[star.hr] and dot(star,ray) > 1 - tolerance*tolerance/2 then
                used[star.hr] = true
                matches[#matches+1] = {ray=point.ray, star=star}
                break
            end
        end
    end
    if #matches >= 5 then return matches end
end

-- Propose widely separated pairs by angular distance. Require three further
-- independent stars at the predicted locations before accepting a rotation.
local function identify(points, tolerance)
    for i=1,math.min(12,#points) do
        local a = points[i]
        for j=i+1,#points do
            local b = points[j]
            local cosine = dot(a.ray,b.ray)
            if math.abs(cosine) < .92 then
                for _,starA in ipairs(a.candidates) do
                    for _,starB in ipairs(b.candidates) do
                        if math.abs(dot(starA,starB)-cosine) < tolerance then
                            local transform = rotation(a.ray,b.ray,starA,starB)
                            local matches = confirm(points, transform, tolerance)
                            if matches then return matches end
                        end
                    end
                end
            end
        end
    end
end

local function fit(matches)
    local right, up, ids = vec(0,0,0), vec(0,0,0), {}
    local east, top = vec(1,0,0), vec(0,1,0)
    for i,a in ipairs(matches) do
        ids[i] = a.star.hr
        for j=i+1,#matches do
            local b = matches[j]
            local weight = 1 - dot(a.ray,b.ray)^2
            if weight > .01 then
                local transform = rotation(a.ray,b.ray,a.star,b.star)
                right = add(right,scale(transform(east),weight))
                up = add(up,scale(transform(top),weight))
            end
        end
    end
    right = unit(right)
    local back = unit(cross(right,up))
    up = cross(back,right)
    local function world(ray)
        return add(add(scale(right,ray.x),scale(up,ray.y)),scale(back,ray.z))
    end
    local error2 = 0
    for _,match in ipairs(matches) do
        local delta = sub(world(match.ray),match.star)
        error2 = error2 + dot(delta,delta)
    end
    return {right=right, up=up, forward=scale(back,-1), hr=ids,
        rmsArcsec=3600*math.deg(math.sqrt(error2/#matches))}, world
end

function M.solve(sensor, id)
    local info = sensor.photo(id)
    if info.band ~= "optical" then return nil, "not_optical" end
    if info.progress ~= 100 then return nil, "not_ready" end
    local focal = info.width * .5 / math.tan(math.rad(info.horizontalFov * .5))
    if focal < 96 then return nil, "low_resolution" end
    local points = detections(sensor,id,info.width,info.height,focal)
    if #points < 5 then return nil, "too_few_stars" end
    local matches = identify(points, .12/focal)
    if not matches then return nil, "no_match" end
    local fix, world = fit(matches)
    fix.tick = info.tick
    local sun = info.sunSensor
    if not sun or not sun.ray or sun.flux <= 0 then return fix, "no_sun" end
    fix.sun = world(sun.ray)
    fix.distance = AU / math.sqrt(sun.flux)
    fix.heliocentric = scale(fix.sun, -fix.distance)
    fix.position = add(sun.origin,fix.heliocentric)
    return fix
end

return M
