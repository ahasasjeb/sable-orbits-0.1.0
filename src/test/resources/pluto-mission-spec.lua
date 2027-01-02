-- The production ROM state machines, with clock, camera and flight sensors isolated.
local function run(mode)
    local now,id,transfers,parks,docks,lastStart,lastFov=0,0,0,0,0,0,0
    local stage,face,u,v="idle","up",0,0
    local otherOwner,stopped=false,0
    local pass,arc,phaseAt,shots,responses=0,0,0,0,0
    local pilot,marks,photos,reviewShots=false,{},{},{}
    os={clock=function() return now end}
    local function picture(fov)
        id=id+1
        photos[id]={id=id,tick=math.floor(now*20),progress=100,pass=pass,arc=arc,fov=fov,stage="sample",
            offset=0,depth=24,surfaceSpeed=0,reticleX=0,reticleY=0,reticles={}}
        return photos[id]
    end
    local api={}
    function api.isOnboard() return true end
    function api.power() return {manufactured=true,charge=mode=="low_transit" and transfers>0 and 2200
        or marks.orbit and mode~="park_cut" and 200 or 120000} end
    function api.panel(s,a) assert(s=="both" and a=="sun") end
    function api.setAvoidance(a) assert(a) end
    function api.fly(a,b) assert(a=="rendezvous" and b=="pluto"); transfers=transfers+1 end
    function api.relative() return {distance=transfers>0 and 70 or 32000,velocity={x=transfers>0 and .5 or 27,y=0,z=0}} end
    function api.inspect(name) return {id=name,position={x=name=="pluto" and 0 or 32,y=0,z=0},radius=12} end
    function api.telemetry() return {up={y=1},mode=pilot and "freefall" or "orbit"} end
    function api.plan() return {target="pluto",periapsis=79.9,radialError=0} end
    function api.photo(k) assert(photos[k]);return photos[k] end
    local function status()
        return {stage=stage,lease="run-A",reason="",pass=pass,arc=arc,surveyRadius=72,sampleDue=arc%30==0,contactGap=.005,tick=now*20}
    end
    function api.plutoBerth(action,a,b,c,d)
        if action=="status" and a==nil then return {stage="idle"} end
        if action=="transfer" then transfers=transfers+1;return {stage="transfer",lease="travel-A"} end
        if action=="status" and a=="travel-A" then return {stage=mode=="transit_replaced" and "released" or "transfer"} end
        if action=="stopTransfer" then assert(a=="travel-A");if otherOwner then return {stage="released"} end;stopped=stopped+1;return {stage="cutoff"} end
        if action~="surveyArrive" then
            local token=action=="move" and d or action=="still" and b or a
            assert(token=="run-A","missing generation for "..action)
            if otherOwner then
                if action=="status" then return {stage="released"} end
                error("attempt to commandeer run B: "..action)
            end
        end
        if action=="surveyArrive" then
            assert(a=="travel-A")
            if mode=="duplicate" then stage="survey";otherOwner=true;error("Survey unavailable or released") end
            assert(transfers==1 and stage=="idle" and not pilot); stage="survey"; pass=1
        elseif action=="sample" then
            assert(stage=="survey"); if mode=="busy" then error("queue full") end
            shots=shots+1; local p=picture(34); p.reticles={{face="up",u=0,v=0,x=96,y=96,radius=5}}
            if mode=="cutoff" then pilot=true;stage="idle" end
            if mode=="replaced" then otherOwner=true;stage="survey_done" end
            return p
        elseif action=="move" then
            assert(not pilot and (stage=="survey_done" or stage=="hover")); assert(pass==2 and shots>0)
            stage="hover";face,u,v=a,b,c
        elseif action=="still" then
            assert(stage=="hover" and not pilot); if now-lastStart<2 then return {stage="wait"} end
            local p=picture(a); lastStart=now; lastFov=a
            p.reticles={{face="up",u=mode=="edge" and 8 or 1,v=-1,x=96,y=96,radius=6}}
            reviewShots[#reviewShots+1]=p.tick
            if mode=="bad_stamp" then p.tick=p.tick+1;photos[id]={tick=p.tick-1,progress=100} end
            return p
        elseif action=="dock" then
            assert(stage=="hover" and u==(mode=="edge" and 8 or 1) and v==-1 and lastFov==54)
            assert(photos[id-1].fov==64 and photos[id].tick-photos[id-1].tick>=40)
            docks=docks+1
            if mode=="unsafe" then error("unsupported") end
            stage="descent";phaseAt=now
        elseif action=="widen" then
            assert(marks.orbit and mode=="park_cut"); pilot=true;return {stage="released"}
        elseif action=="park" then assert(not pilot);stage="idle";parks=parks+1
        elseif action~="status" then error("unexpected action "..action) end
        return status()
    end
    local candidates={}
    function candidates.observe(a,k)
        assert(k==id and stage~="hover")
        if mode=="crowded" then return {},"crowded" end
        return mode=="negative" and {} or {{material="diamond"}}
    end
    function candidates.newQueue()
        local q={n=0}
        function q:size() return self.n end
        function q:truncated() return false end
        function q:record(h,p)
            if #h==0 or self.n>0 then return 0 end
            self.n=1;return 1
        end
        function q:pop()
            if self.n==0 then return nil end;self.n=0
            return {face="up",u=mode=="edge" and 6 or 0,v=0,material=mode=="mixed_hint" and "blue_wool" or "diamond"}
        end
        return q
    end
    local detector={find=function(_,k)
        assert(stage=="hover");responses=responses+1
        if mode=="ambiguous" then return nil,"ambiguous" end
        if mode=="changed" and lastFov==54 then return nil,"not_detected" end
        return {x=mode=="off" and 140 or 96,y=96,tick=photos[k].tick,confidence="high",material="diamond"}
    end}
    local function wait(t)
        now=now+t;assert(now<500)
        if stage=="survey" then
            arc=arc+15
            if arc>=360 then
                if pass==1 then pass=2;arc=0 else stage="survey_done";arc=360 end
            end
        elseif stage=="descent" and now-phaseAt>=1 then stage="contact";phaseAt=now
        elseif stage=="contact" and now-phaseAt>=5 then stage="ascent";phaseAt=now
        elseif stage=="ascent" and now-phaseAt>=2 then stage="park";phaseAt=now
        elseif stage=="park" and now-phaseAt>=1 then stage="idle" end
    end
    local ok,err=pcall(mission.run,api,detector,wait,function(msg)
        local phase=msg:match("^PLUTO (%S+)");assert(phase);marks[phase]=true
    end,survey,candidates)
    if mode=="low_transit" then assert(not ok and stopped==1 and parks==0 and docks==0);return end
    if mode=="transit_replaced" then assert(ok and marks.released and stopped==0 and parks==0 and docks==0);return end
    if mode=="duplicate" then assert(not ok and otherOwner and stage=="survey" and parks==0);return end
    if mode=="replaced" then assert(ok and marks.released and otherOwner and parks==0 and docks==0);return end
    if mode=="bad_stamp" then assert(not ok and tostring(err):find("mismatched") and docks==0 and parks==1);return end
    assert(ok,err)
    if mode=="cutoff" then assert(marks.released and not marks.orbit and parks==0 and docks==0);return end
    assert(transfers==1 and marks.orbit)
    if mode=="busy" or mode=="crowded" then assert(marks.survey_incomplete and not marks.no_marker and not marks.review and parks==1)
    elseif mode=="negative" then assert(marks.no_marker and not marks.review and responses==0 and docks==0)
    elseif mode=="park_cut" then assert(docks==1 and marks.released and pilot)
    elseif mode=="normal" or mode=="edge" or mode=="mixed_hint" then assert(docks==1 and marks.touchdown and marks.ascent and marks.review)
    elseif mode=="unsafe" then assert(docks==1 and parks==1 and not marks.touchdown)
    else assert(docks==0 and marks.review and parks==1 and not marks.touchdown) end
end
for _,m in ipairs({"normal","negative","edge","mixed_hint","busy","crowded","off","ambiguous","changed","unsafe","cutoff","park_cut","bad_stamp","duplicate","replaced","transit_replaced","low_transit"}) do run(m) end
