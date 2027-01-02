local function ret(face,u,v,x,radius) return {face=face,u=u,v=v,x=x,y=50,radius=radius or 10} end
local function shot(id,t,reticles) return {id=id,tick=t,pass=1,reticles=reticles} end
local function hit(id,t,x,score,mat)
    return {id=id,tick=t,x=x,y=50,score=score,material=mat or "diamond"}
end
local q=candidates.newQueue()
assert(not q:truncated())
local tiles={ret("up",0,0,50),ret("north",6,0,76),ret("up",1,0,34),ret("bogus",0,0,90)}
-- Missing/unknown reticles, off-chart pixels, the right photo but wrong tick or vice versa: no task.
assert(q:record({hit(10,9,50,.9),hit(9,10,50,.9),hit(10,10,34,.9),hit(10,10,90,.9),
    hit(10,10,125,.9)},shot(10,10,tiles))==0)
-- Two blobs seen over one chart cell in one photo contribute one sighting, not two.
assert(q:record({hit(11,14,50,.9),hit(11,14,53,.8),hit(11,14,76,.7,"blue_wool")},
    shot(11,14,tiles))==2 and q:size()==2)
assert(q:record({hit(11,14,50,.95)},shot(11,14,tiles))==0)
assert(q:record({hit(12,24,52,.93)},shot(12,24,tiles))==0 and q:size()==2)
local first=q:pop()
assert(first.face=="up" and first.firstTick==14 and first.seen==2 and first.lastTick==24)
assert(first.photoId==12 and first.material=="diamond")
-- A processed tile does not reappear in later passes. Other tiles at the same local (u,v) stay distinct.
assert(q:record({hit(13,34,50,.94)},shot(13,34,tiles))==0)
assert(q:pop().face=="north" and q:pop()==nil)
local same=shot(14,45,{ret("east",0,0,50),ret("west",0,0,50)})
assert(q:record({hit(14,45,50,.5)},same)==1 and q:pop().face=="west")
-- Saturation retains the strongest eight pending tasks. No unbounded list on noisy surfaces.
q=candidates.newQueue()
local t=0
for _,f in ipairs({"up","down","east","west","north","south"}) do
    for _,u in ipairs({0,-6,6}) do for _,v in ipairs({0,-6,6}) do
        t=t+1
        assert(q:record({hit(t,t,42,t/54)},shot(t,t,{ret(f,u,v,42)}))==1 and q:size()<=8)
    end end
end
assert(q:size()==8 and q:truncated())
for i=0,7 do assert(q:pop().photoId==54-i) end
assert(q:pop()==nil)

-- A busy overview keeps its eight best candidates without claiming a verified cross.
local function preview(pixel)
    local width,height=120,32
    local rows={}
    for y=0,height-1 do
        local row={}
        for x=0,width-1 do row[#row+1]=pixel(x,y) end
        rows[y+1]=table.concat(row)
    end
    return {
        photo=function() return {width=width,height=height,tick=72,band="optical",progress=100} end,
        readPixels=function(id,x,y,w,h)
            assert(id==4 and x==0 and w==width and w*h<=4096 and h<=64)
            return table.concat(rows,"",y+1,y+h)
        end
    }
end
local wool,decoy,background=string.char(51,76,178),string.char(99,200,199),string.char(80,80,80)
local function marks(colour)
    return function(x,y)
        local dx,dy=math.abs(x%12-6),math.abs(y-16)
        return ((dx==0 and dy<=2) or (dy==0 and dx<=2)) and colour or background
    end
end
local hits,why=candidates.observe(preview(marks(wool)),4)
assert(#hits==8 and why=="crowded")
for _,h in ipairs(hits) do assert(h.id==4 and h.tick==72 and h.material=="blue_wool" and not h.confidence) end
hits,why=candidates.observe(preview(marks(decoy)),4)
assert(#hits==0 and why=="not_detected")
local wrong={photo=function() return {width=192,height=192,progress=100,band="infrared"} end}
hits,why=candidates.observe(wrong,4)
assert(#hits==0 and why=="not_optical")
