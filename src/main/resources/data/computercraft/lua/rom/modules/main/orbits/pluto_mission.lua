-- Standalone stock-kit expedition: travel, orbital imaging, cooperative docking and parking.
local M = {}
local size = 192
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

function M.run(api, detector, wait, output, survey, candidates)
    local function log(phase, ...)
        local parts={"PLUTO",phase}
        for i=1,select("#",...) do parts[#parts+1]=tostring(select(i,...)) end
        output(table.concat(parts," "))
    end
    local function pause(t) wait(t) end
    local lease,transit
    local function state() return api.plutoBerth("status",lease) end
    local function deadline(s) return os.clock()+s end
    local function cutoff()
        return api.telemetry().mode=="freefall"
    end
    local function parkWatch()
        local started=deadline(240)
        local first=nil
        while true do
            local s=state()
            if s.stage=="released" then log("released","flight changed by pilot"); return end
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
            local check=api.plutoBerth("widen",lease).stage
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
        local prior=api.plutoBerth("status")
        if prior.stage~="idle" then error("another Pluto mission is already active",0) end
        api.panel("both","sun")
        if api.power().charge<2500 then error("insufficient departure reserve",0) end
        local r=api.relative("pluto")
        if r.distance>120 or norm(r.velocity)>4 then
            log("transfer","normal powered rendezvous; brake before surface survey")
            transit=assert(api.plutoBerth("transfer").lease,"missing transfer lease")
            repeat
                if cutoff() then log("released","manual engine cutoff"); return end
                if api.plutoBerth("status",transit).stage~="transfer" then log("released","flight changed by pilot"); return end
                api.panel("both","sun")
                if api.power().charge<2300 then error("transfer reserve reached",0) end
                pause(r.distance>8192 and 3 or .25)
                r=api.relative("pluto")
            until r.distance<=120 and norm(r.velocity)<=4
        end
        local start=transit and api.plutoBerth("surveyArrive",transit) or api.plutoBerth("survey")
        transit=nil
        lease=assert(start.lease,"missing survey lease")
        local found,covered=survey.run(api,detector,candidates,pause,log,start,M.registered)
        if found then
            local last = "descent"
            local expires=deadline(390)
            while true do
                local s=state()
                if s.stage=="released" then log("released","flight changed by pilot"); return end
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
            if covered then log("no_marker","no verified pad in the sampled views; no descent")
            else log("survey_incomplete","coverage or candidate budget incomplete; no descent") end
            api.plutoBerth("park",lease)
        end
        parkWatch()
    end)
    if not ok then
        -- Ctrl+T/queue or vision failure: never leave descent armed.
        local stillHere,manual=pcall(cutoff)
        if stillHere and manual then log("released","manual engine cutoff"); return end
        if transit then pcall(api.plutoBerth,"stopTransfer",transit) end
        if lease then
            local alive,s=pcall(state)
            if alive and s.stage=="released" then log("released","flight changed by pilot"); return end
            if alive and s.stage~="idle" then pcall(api.plutoBerth,"park",lease) end
        end
        -- No controller means no authority: never countermand a later pilot order.
        log("abort",tostring(why))
        error(why,0)
    end
end
return M
