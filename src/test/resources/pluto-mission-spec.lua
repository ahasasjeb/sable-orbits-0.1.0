-- This isolates the real ROM state machine. No mock is installed in the game.
local function run(mode)
    local now,id,docked,parks,transfers,phaseAt=0,0,0,0,0,0
    local stage,last,marks,fovs="idle",nil,{},{}
    local api={}
    os={clock=function() return now end}
    function api.isOnboard() return true end
    function api.power() return {manufactured=true,charge=marks.orbit and mode~="park_cut" and 200 or 120000} end
    function api.panel(s,a) assert(s=="both" and a=="sun") end
    function api.setAvoidance(a) assert(a) end
    function api.fly(a,b) assert(a=="rendezvous" and b=="pluto"); transfers=transfers+1 end
    function api.relative() return {distance=transfers>0 and 70 or 32000,
        velocity={x=transfers>0 and .5 or 27,y=0,z=0}} end
    function api.inspect(name) return {id=name,position={x=name=="pluto" and 0 or 32,y=0,z=0},radius=12} end
    local manual=false
    function api.telemetry() return {up={y=1},mode=manual and "freefall" or "orbit"} end
    function api.plan() return {target="pluto",periapsis=79.9,radialError=0} end
    function api.plutoBerth(action,face,u,v)
        if action=="select" or action=="arrive" or action=="move" then
            if action=="arrive" then assert(transfers==1) end
            assert(not manual, "released survey rearmed")
            if action=="move" then assert(stage~="idle","lost lease") end
            assert(math.abs(u)<=9 and math.abs(v)<=9)
            stage="hover";last={face,u,v}
        elseif action=="dock" then
            assert(last[1]=="up" and last[2]==(mode=="edge" and 7 or 0) and last[3]==0 and fovs[id]~=fovs[id-1])
            docked=docked+1
            if mode=="unsafe" then error("blocked by terrain") end
            stage="descent";phaseAt=now
        elseif action=="widen" then
            assert(marks.orbit and mode=="park_cut")
            manual=true -- another onboard command cut power *after* the Lua pre-check
            return {stage="released"} -- native conditional check must not re-arm
        elseif action=="park" then stage="idle";parks=parks+1
        elseif action~="status" then error("unexpected API") end
        return {stage=stage,reason="",reticleX=0,reticleY=0,depth=24,offset=0,surfaceSpeed=0,tick=now*20,contactGap=.005}
    end
    function api.capture(b,w,h,fov)
        assert(stage=="hover" and b=="optical" and w==192 and h==w)
        id=id+1;fovs[id]=fov
        if mode=="cutoff" then manual=true;stage="idle" end
        return id
    end
    function api.photo(k) assert(k==id);return {progress=100} end
    local detections=0
    local detector={find=function(_,k)
        assert(k==id)
        if last[1]~="up" or last[3]~=0 or mode=="negative" then return nil,"not_detected" end
        if mode=="edge" then
            if fovs[id]==44 and last[2]==6 then return {x=106,y=96,confidence="high",material="diamond",tick=k} end
            if last[2]==7 then return {x=96,y=96,confidence="high",material="diamond",tick=k} end
            return nil,"not_detected" -- full-face overview missed this pad
        elseif last[2]~=0 then return nil,"not_detected" end
        if mode=="obscured" then return nil,"ambiguous" end
        detections=detections+1
        if mode=="changed" and detections%2==0 then return nil,"not_detected" end
        return {x=mode=="off" and 301 or 96,y=96,confidence="high",material="blue_wool",tick=k}
    end}
    local wait=function(t)
        now=now+t;assert(now<2000)
        if docked>0 and (mode=="normal" or mode=="edge" or mode=="park_cut") then
            if stage=="descent" and now-phaseAt>=1 then stage="contact";phaseAt=now
            elseif stage=="contact" and now-phaseAt>=5 then stage="ascent";phaseAt=now
            elseif stage=="ascent" and now-phaseAt>=2 then stage="park";phaseAt=now
            elseif stage=="park" and now-phaseAt>=1 then stage="idle" end
        end
    end
    mission.run(api,detector,wait,function(msg)
        local phase=msg:match("^PLUTO (%S+)");assert(phase);marks[phase]=true
    end)
    if mode=="cutoff" then assert(marks.released and not marks.orbit and docked==0 and parks==0);return end
    assert(transfers==1 and marks.orbit)
    if mode=="park_cut" then assert(marks.released and docked==1 and manual)
    elseif mode=="normal" or mode=="edge" then assert(docked==1 and marks.touchdown and marks.ascent and not marks.no_marker)
    elseif mode=="unsafe" then assert(docked>0 and not marks.touchdown and parks==1)
    else assert(docked==0 and not marks.touchdown and marks.no_marker and parks==1) end
end
for _,m in ipairs({"normal","negative","off","obscured","changed","unsafe","edge","cutoff","park_cut"}) do run(m) end
