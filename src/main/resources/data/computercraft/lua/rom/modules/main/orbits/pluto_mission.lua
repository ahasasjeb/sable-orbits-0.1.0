-- Fixed survey chart of Pluto's 23-block cube. The camera is not a source
-- of velocity/position commands: visit known game berths; a cross may only
-- unlock a guarded vertical docking cycle at the already occupied berth.
local M = {}
local size, limit = 192, 9
local faces = {"up","down","north","south","west","east"}
local centers = {0,-6,6} -- overlapping coarse survey tiles
local fine = {0,-1,1,-2,2,-3,3} -- fixed local raster; no bearing pursuit
local function norm(v) return math.sqrt(v.x*v.x+v.y*v.y+v.z*v.z) end

-- Compare a real RGB detection to the existing berth's virtual reticle.
-- Measurements remain in camera pixels; no inverse projection or raycast.
function M.registered(hit, berth, fov, tolerance)
    if not hit or hit.confidence~="high" or berth.depth<8 or berth.offset>.45 or berth.surfaceSpeed>.3 then return false end
    local scale=size/(2*math.tan(math.rad(fov/2))*berth.depth)
    local bx=size/2 + berth.reticleX*scale
    local by=size/2 - berth.reticleY*scale
    return math.abs(hit.x-bx)<=scale*tolerance and math.abs(hit.y-by)<=scale*tolerance
end

function M.run(api, detector, wait, output)
    local function log(phase, ...)
        local parts={"PLUTO",phase}
        for i=1,select("#",...) do parts[#parts+1]=tostring(select(i,...)) end
        output(table.concat(parts," "))
    end
    local function pause(t) wait(t) end
    local function state() return api.plutoBerth("status") end
    local function deadline(s) return os.clock()+s end
    local frames=0
    local selected,transferStarted=false,false
    local function cutoff()
        return api.telemetry().mode=="freefall"
    end
    local function exposure(fov)
        if frames>=192 or api.power().charge<2600 then
            error("incomplete optical survey: exposure or return-energy budget reached",0)
        end
        local before=state()
        if before.stage~="hover" or before.reason~="" or before.offset>.45 then return nil end
        local id
        -- The camera serialises rendering, not exposure. Admission failure
        -- (e.g. cooldown or a full FIFO) never reuses an older picture.
        local expires=deadline(35)
        repeat
            local ok,result=pcall(api.capture,"optical",size,size,fov)
            if ok then id=result
            else
                if os.clock()>=expires then error("optical shutter unavailable: "..tostring(result),0) end
                pause(.35); before=state()
                if before.stage~="hover" or before.reason~="" then return nil end
            end
        until id
        frames=frames+1
        expires=deadline(90)
        local photo
        repeat
            photo=api.photo(id)
            if photo.progress==100 then break end
            if os.clock()>=expires then error("optical rendering timed out",0) end
            pause(.2)
        until false
        local hit,why=detector.find(api,id)
        if not hit then
            if why~="not_detected" then log("observation",id,why or "unresolved") end
            return nil,before,id,why
        end
        if hit.confidence~="high" then return nil,before,id,"low_confidence" end
        return hit,before,id
    end
    local function berth(face,u,v)
        local s=api.plutoBerth(selected and "move" or transferStarted and "arrive" or "select",face,u,v)
        selected=true
        local expires=deadline(175)
        repeat
            if s.stage=="hover" then return s.reason=="" and s or nil end
            if s.stage=="park" or s.stage=="idle" or s.stage=="ascent" then error("safe return: "..(s.reason or s.stage),0) end
            if os.clock()>=expires then error("survey berth timeout",0) end
            pause(.25); s=state()
        until false
    end
    local function samePad(face,u,v,previous)
        -- Confirm on a different tick with a second focal length. Neither
        -- a low-confidence hit nor a nearby, off-centre cross grants descent.
        pause(1.05)
        local hit,b,id=exposure(54)
        if not hit or hit.tick==previous.tick or hit.material~=previous.material
          or not M.registered(hit,b,54,.42) then return false end
        local accepted,why=pcall(api.plutoBerth,"dock")
        if not accepted then log("unsafe_pad",face,u,v,why); return false end
        log("descent",face,u,v,hit.material,"photo="..id)
        return true
    end
    local function survey()
        for _,face in ipairs(faces) do
            log("survey",face)
            if berth(face,0,0) then
                local overview,b,id,why=exposure(76)
                if overview then
                    log("candidate",face,overview.material,"photo="..id)
                    if M.registered(overview,b,76,.42) and samePad(face,0,0,overview) then return true end
                end
                if why~="ambiguous" then
                    -- A wide shot may hide a real cross at the edge or leave
                    -- too few pixels per arm. Cover all nine fixed tiles in a
                    -- narrower FOV even if the overview detected nothing.
                    -- An explicitly multiple overview never chooses a pad.
                    local checked={}
                    for _,cu in ipairs(centers) do for _,cv in ipairs(centers) do
                        local tile,tb,tileFov
                        if cu==0 and cv==0 and overview then tile,tb,tileFov=overview,b,76
                        elseif berth(face,cu,cv) then tile,tb=exposure(44); tileFov=44 end
                        if tile and M.registered(tile,tb,tileFov,3.55) then
                            -- Coarse reticles select only a pre-existing set of
                            -- cells. No image coordinate becomes a flight target.
                            for _,du in ipairs(fine) do for _,dv in ipairs(fine) do
                                local u,v=cu+du,cv+dv
                                local key=(u+limit)*19+v+limit
                                if math.abs(u)<=limit and math.abs(v)<=limit and not checked[key] then
                                    checked[key]=true
                                    if berth(face,u,v) then
                                        local h,fb=exposure(64)
                                        if M.registered(h,fb,64,.42) and samePad(face,u,v,h) then return true end
                                    end
                                end
                            end end
                        end
                    end end
                else log("skipped",face,"multiple markers in overview") end
            else log("skipped",face,"Charon or unsafe geometry") end
        end
        return false
    end
    local function parkWatch()
        local started=deadline(240)
        local first=nil
        while true do
            local s=state()
            if s.stage=="idle" then
                if cutoff() then log("released","manual engine cutoff"); return end
                local p=api.plan()
                local pl,moon=api.inspect("pluto"),api.inspect("charon")
                local d={x=pl.position.x-moon.position.x,y=pl.position.y-moon.position.y,z=pl.position.z-moon.position.z}
                local clear=(p.periapsis or 0)-norm(d)-moon.radius-3
                if p.target==pl.id and clear>=8 and math.abs(p.radialError or math.huge)<2
                    and api.telemetry().up.y>.98 then
                    first=first or os.clock()
                    if os.clock()-first>=3 then break end
                else first=nil end
            end
            if os.clock()>started then error("exterior orbit not verified",0) end
            pause(.4)
        end
        log("orbit","level; exterior Pluto orbit verified; collision avoidance on")
        -- Hardware and a finite battery, not a scripted limitless orbit. Re-check
        -- the observed companion envelope rather than blindly trusting 1 epoch.
        while true do
            if cutoff() then log("released","manual engine cutoff"); return end
            api.panel("both","sun")
            if api.power().charge<300 then log("power_low","orbit keeping no longer guaranteed"); return end
            -- The server compares the live mode/ownership and, only if an
            -- existing mission orbit needs it, increases its radius in the
            -- same tick. Never issue a new setOrbit after a player's cutoff.
            local check=api.plutoBerth("widen").stage
            if check=="released" then log("released","orbit changed by pilot"); return end
            if check=="power_low" or check=="unavailable" then
                log("clearance_limited",check); return
            end
            if check=="expanded" then log("clearance","expanded exterior orbit") end
            pause(5)
        end
    end
    assert(api.isOnboard() and api.power().manufactured,"Run aboard a stock Workshop satellite with an onboard computer.")
    local ok,why=pcall(function()
        api.panel("both","sun")
        if api.power().charge<2500 then error("insufficient departure reserve",0) end
        local r=api.relative("pluto")
        if r.distance>120 or norm(r.velocity)>4 then
            log("transfer","normal powered rendezvous; brake before surface survey")
            api.setAvoidance(true)
            api.fly("rendezvous","pluto")
            transferStarted=true
            repeat
                if cutoff() then log("released","manual engine cutoff"); return end
                api.panel("both","sun")
                if api.power().charge<2300 then error("transfer reserve reached",0) end
                pause(r.distance>8192 and 3 or .25)
                r=api.relative("pluto")
            until r.distance<=120 and norm(r.velocity)<=4
        end
        local found=survey()
        if found then
            local last = "descent"
            local expires=deadline(390)
            while true do
                local s=state()
                if s.stage=="idle" then break end
                if s.stage~=last then
                    if s.stage=="contact" then log("touchdown","measured gap",s.contactGap,"at",s.tick)
                    elseif s.stage=="ascent" then log("ascent",s.reason~="" and s.reason or "departed after surface dwell")
                    elseif s.stage=="park" then log("parking",s.reason) end
                    last=s.stage
                end
                if os.clock()>expires then error("docking cycle timeout",0) end
                pause(.25)
            end
        else
            log("no_marker","no unambiguous accessible cross; no descent")
            api.plutoBerth("park")
        end
        parkWatch()
    end)
    if not ok then
        -- Ctrl+T/queue or vision failure: never leave descent armed.
        local stillHere,manual=pcall(cutoff)
        if stillHere and manual then log("released","manual engine cutoff"); return end
        local alive,s=pcall(state)
        if alive and s.stage~="idle" then pcall(api.plutoBerth,"park")
        elseif alive and transferStarted then
            pcall(function()
                if api.plan().target~=api.inspect("pluto").id then api.fly("freefall") end
            end)
        end
        log("abort",tostring(why))
        error(why,0)
    end
end
return M
