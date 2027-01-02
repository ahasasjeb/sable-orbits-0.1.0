-- First-pass observations of a cooperative Minecraft landing marker. A colour patch only
-- creates a task on the finite chart: this module cannot command flight or approve docking.
local M = {}
local max, min, abs, floor = math.max, math.min, math.abs, math.floor
local bytes = unicode and unicode.byte_len or string.len
local MAX_HITS, MAX_TASKS = 8, 8

-- The nearby checker fits a five-cell cross; a moving oblique view may not resolve it.
-- Match the two map colours after shading, tolerating a channel of quantisation either way.
local colour = {}
for k=0,255 do
    local function add(material, r,g,b)
        for dr=-1,1 do for dg=-1,1 do for db=-1,1 do
            colour[(r+dr)*65536+(g+dg)*256+b+db]=material
        end end end
    end
    if k>=43 and k<=219 then add("diamond",floor(92*k/219+.5),k,floor(213*k/219+.5)) end
    if k>=35 and k<=178 then add("blue_wool",floor(51*k/178+.5),floor(76*k/178+.5),k) end
end

-- Tiled RGB8 reads obey the same 4096-pixel / 64-row limits as the strict checker.
function M.observe(camera,id)
    local p=camera.photo(id)
    if p.band~="optical" then return {},"not_optical" end
    if p.progress~=100 then return {},"not_ready" end
    local w,h=p.width,p.height
    if w<1 or h<1 or w>192 or h>192 then return {},"survey_resolution" end
    local mask={}
    local rows=min(64,floor(4096/w))
    for y=0,h-1,rows do
        local n=min(rows,h-y)
        local data=camera.readPixels(id,0,y,w,n)
        assert(type(data)=="string" and bytes(data)==3*w*n,"Invalid survey RGB strip")
        for i=1,3*w*n,3 do
            local r,g,b=data:byte(i,i+2)
            local material=colour[r*65536+g*256+b]
            if material then mask[y*w+(i+2)/3]=material end
        end
    end
    local hits={}
    local function better(a,b)
        if a.score~=b.score then return a.score>b.score end
        if a.y~=b.y then return a.y<b.y end
        return a.x<b.x
    end
    local total,visited=0,0
    for seed=1,w*h do
        local material=mask[seed]
        if material then
            local stack={seed}
            mask[seed]=nil
            local n,sx,sy,xx,xy,yy=0,0,0,0,0,0
            local left,top,right,bottom=w,h,-1,-1
            local function take(i)
                if mask[i]==material then mask[i]=nil; stack[#stack+1]=i end
            end
            while #stack>0 do
                local i=stack[#stack]; stack[#stack]=nil
                local x,y=(i-1)%w,floor((i-1)/w)
                n,sx,sy,xx,xy,yy=n+1,sx+x,sy+y,xx+x*x,xy+x*y,yy+y*y
                left,top,right,bottom=min(left,x),min(top,y),max(right,x),max(bottom,y)
                if x>0 then take(i-1) end
                if x+1<w then take(i+1) end
                if y>0 then take(i-w) end
                if y+1<h then take(i+w) end
                visited=visited+1
                if visited%4096==0 and sleep then sleep(0) end
            end
            if n>=6 and left>0 and top>0 and right<w-1 and bottom<h-1 then
                local x,y=sx/n,sy/n
                local dx,dy,du=xx/n-x*x,yy/n-y*y,xy/n-x*y
                local trace=dx+dy
                local minor=(trace-math.sqrt(max(0,(dx-dy)^2+4*du^2)))/2
                local fill=n/((right-left+1)*(bottom-top+1))
                -- Rule out one-pixel streaks and featureless solid rectangles; do not claim
                -- the remaining blobs are crosses. Resolved, roughly branched blobs rank first.
                if minor>=.25 and fill<.92 then
                    local score=.5*min(1,4*minor/max(1,trace))+
                        .3*max(0,1-abs(fill-.38))+.2*min(1,n/40)
                    local hit={x=x+.5,y=y+.5,id=id,tick=p.tick,material=material,score=score}
                    total=total+1
                    if #hits<MAX_HITS or better(hit,hits[#hits]) then
                        hits[#hits+1]=hit
                        table.sort(hits,better)
                        hits[MAX_HITS+1]=nil
                    end
                end
            end
        end
    end
    if #hits==0 then return hits,"not_detected" end
    return hits,total>MAX_HITS and "crowded" or nil
end

local faces={up=1,down=2,north=3,south=4,west=5,east=6}
local cells={[-6]=0,[0]=1,[6]=2}
local function cell(r)
    local f,u,v=faces[r.face],cells[r.u],cells[r.v]
    if f and u and v and type(r.radius)=="number" and r.radius>0 then return (f-1)*9+3*u+v end
end
local function rank(a) return a.score+min(3,a.seen-1)*.05 end
local function before(a,b)
    local x,y=rank(a),rank(b)
    if x~=y then return x>y end
    if a.firstTick~=b.firstTick then return a.firstTick<b.firstTick end
    return a.key<b.key
end
function M.newQueue()
    local q,items,done={},{},{}
    local latest=-1
    local overflow=false
    function q:size() return #items end
    function q:truncated() return overflow end
    function q:record(hits,shot)
        if shot.tick<=latest then return 0 end
        latest=shot.tick
        for index,hit in ipairs(hits) do
            if index>MAX_HITS then break end
            local best,bestKey,dist=nil,nil,math.huge
            if hit.id==shot.id and hit.tick==shot.tick then
                for _,r in ipairs(shot.reticles) do
                    local key=cell(r)
                    if key then
                        local d=((r.x-hit.x)^2+(r.y-hit.y)^2)/r.radius^2
                        if d<=1 and (d<dist or (d==dist and key<bestKey)) then
                            best,bestKey,dist=r,key,d
                        end
                    end
                end
            end
            if best and not done[bestKey] then
                local item
                for _,v in ipairs(items) do if v.key==bestKey then item=v; break end end
                if not item then
                    item={key=bestKey,face=best.face,u=best.u,v=best.v,firstTick=shot.tick,seen=0,score=-1}
                    items[#items+1]=item
                end
                if item.lastTick~=shot.tick then item.seen=item.seen+1 end
                item.lastTick=shot.tick
                if hit.score>item.score then
                    item.score,item.material,item.photoId,item.pass=hit.score,hit.material,shot.id,shot.pass
                end
            end
        end
        -- Merge one bounded batch, then retain the best eight unresolved chart cells.
        table.sort(items,before)
        if #items>MAX_TASKS then overflow=true end
        for i=#items,MAX_TASKS+1,-1 do items[i]=nil end
        local admitted=0
        for _,item in ipairs(items) do if item.firstTick==shot.tick then admitted=admitted+1 end end
        return admitted
    end
    function q:pop()
        if #items==0 then return nil end
        local item=table.remove(items,1)
        if item then done[item.key]=true end -- at most 54 predefined chart cells
        return item
    end
    return q
end

return M
