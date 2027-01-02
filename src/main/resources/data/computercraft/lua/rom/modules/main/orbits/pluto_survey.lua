-- Follow the moving ground track, then service a bounded queue of chart tiles.
-- The weak survey detector cannot descend. It can only nominate a known tile.
local M={}
local function closest(hit,cells)
    local choices={}
    for _,r in ipairs(cells) do
        local d=(hit.x-r.x)^2+(hit.y-r.y)^2
        if d<=r.radius*r.radius then choices[#choices+1]={r=r,d=d} end
    end
    table.sort(choices,function(a,b)
        if a.d~=b.d then return a.d<b.d end
        if a.r.u~=b.r.u then return a.r.u<b.r.u end
        return a.r.v<b.r.v
    end)
    return choices
end

function M.run(api,detector,candidates,pause,log,start,registered)
    local lease=start.lease
    local queue=candidates.newQueue()
    local crowded=false
    local exposures=0
    local function state() return api.plutoBerth("status",lease) end
    local function reserve()
        if exposures>=96 or api.power().charge<2600 then
            error("unfinished survey: exposure or energy reserve reached",0)
        end
    end
    local function readyPhoto(shot)
        exposures=exposures+1
        local untilTime=os.clock()+90
        repeat
            local photo=api.photo(shot.id)
            if photo.tick~=shot.tick then error("mismatched exposure",0) end
            if photo.progress==100 then return end
            if os.clock()>=untilTime then error("optical rendering timed out",0) end
            pause(.25)
        until false
    end
    local function move(face,u,v)
        local s=api.plutoBerth("move",face,u,v,lease)
        local untilTime=os.clock()+175
        repeat
            if s.stage=="hover" then return s.reason=="" end
            if s.stage=="released" or s.stage=="park" or s.stage=="idle" or s.stage=="ascent" then error("survey released or parked",0) end
            if os.clock()>=untilTime then error("review berth timeout",0) end
            pause(.25); s=state()
        until false
    end
    local function still(fov)
        local untilTime=os.clock()+35
        repeat
            reserve()
            local s=state()
            if s.stage~="hover" or s.reason~="" then return nil end
            local ok,p=pcall(api.plutoBerth,"still",fov,lease)
            if ok and p.stage=="sample" then
                readyPhoto(p)
                local h,why=detector.find(api,p.id)
                if h and h.tick==p.tick and h.confidence=="high" then return h,p end
                log("unconfirmed",p.id,why or "not resolved"); return nil
            end
            if os.clock()>=untilTime then error("review shutter unavailable",0) end
            pause(.5)
        until false
    end
    local function review(task)
        log("review",task.face,task.u,task.v,task.material)
        if not move(task.face,task.u,task.v) then return false end
        local h,coarse=still(44)
        if not h then return false end -- weak material is a queue hint, never ground truth
        local choices=closest(h,coarse.reticles)
        -- Only visit known cells near this cooperative berth. Parallax of
        -- actual relief can shift a nominal reticle; try at most three.
        for i=1,math.min(3,#choices) do
            local cell=choices[i].r
            if move(cell.face,cell.u,cell.v) then
                local first,b=still(64)
                if first and first.material==h.material and registered(first,b,64,.42) then
                    local other,c=still(54)
                    if other and other.material==first.material and c.id~=b.id and other.tick~=first.tick
                            and registered(other,c,54,.42) then
                        local accepted,why=pcall(api.plutoBerth,"dock",lease)
                        if accepted then log("descent",cell.face,cell.u,cell.v,other.material,"photo="..c.id); return true end
                        log("unsafe_pad",cell.face,cell.u,cell.v,why)
                    end
                end
            end
        end
        return false
    end

    local s=start
    local untilTime=os.clock()+650
    local lastPass,retries,lastRetry,counts=-1,0,-math.huge,{0,0}
    local first,last,gap={},{},{0,0}
    while s.stage=="survey" do
        if os.clock()>=untilTime then error("orbital survey timeout",0) end
        if s.pass~=lastPass then log("survey",s.pass,s.surveyRadius); lastPass=s.pass end
        reserve()
        if s.sampleDue and os.clock()-lastRetry>=1 then
            local ok,p=pcall(api.plutoBerth,"sample",lease)
            if ok and p.stage=="sample" then
                counts[p.pass]=counts[p.pass]+1
                if last[p.pass] then gap[p.pass]=math.max(gap[p.pass],p.arc-last[p.pass]) end
                first[p.pass]=first[p.pass] or p.arc; last[p.pass]=p.arc
                log("sample","pass="..p.pass,"arc="..math.floor(p.arc),"photo="..p.id)
                readyPhoto(p) -- at most one outstanding exposure; flight continues
                local hits,why=candidates.observe(api,p.id)
                if why=="crowded" then crowded=true end
                local n=queue:record(hits,p)
                if n>0 then log("candidate","added="..n,"pending="..queue:size(),"photo="..p.id) end
            elseif not ok then retries=retries+1; lastRetry=os.clock() end
        end
        pause(.5); s=state()
    end
    if s.stage~="survey_done" then error("survey interrupted: "..(s.reason or s.stage),0) end
    log("survey_end","photos="..counts[1].."/"..counts[2],"queue="..queue:size(),"shutter_rejections="..retries)
    local task=queue:pop()
    while task do
        if review(task) then return true end
        log("dismissed",task.face,task.u,task.v)
        task=queue:pop()
    end
    -- Coverage, not just frame count: a large unsampled arc could hide a pad.
    -- This is an assessment of the two tracks, not proof of every terrain pixel.
    if crowded or queue:truncated() then return false,false end
    for i=1,2 do
        if counts[i]<8 or math.max(gap[i],360-last[i]+first[i])>55 then return false,false end
    end
    return false,true
end
return M
