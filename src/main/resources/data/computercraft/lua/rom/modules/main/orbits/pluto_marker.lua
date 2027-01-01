--- Survey painted Minecraft landing pads in completed Nadir optical photographs.
-- Classification uses image data ONLY. Diamond blocks and blue wool are named for
-- the requested map-colour signatures; RGB cannot distinguish another block with
-- the same map colour. This module neither reads world blocks nor commands flight.
local M = {}
local abs, floor, min, max = math.abs, math.floor, math.min, math.max
local byte_len = unicode and unicode.byte_len or string.len
local MAX_PIXELS, MAX_COMPONENTS = 160000, 48

-- CameraFrame applies floor(channel * illumination) to opaque block map colours.
-- Enumerate the exact RGB quantisation intervals, not a permissive cyan/blue HSV box.
local palette = {}
local function addShades(name, red, green, blue)
    for _, channel in ipairs({red, green, blue}) do
        for i=math.ceil(channel*.20),channel do
            local light = i/channel
            local r,g,b = floor(red*light+1e-8),floor(green*light+1e-8),floor(blue*light+1e-8)
            palette[r*65536+g*256+b] = name
        end
    end
end
addShades("diamond", 92,219,213)      -- MapColor.DIAMOND
addShades("blue_wool", 51,76,178)     -- MapColor.COLOR_BLUE

local function hull(points)
    table.sort(points,function(a,b) return a.x<b.x or (a.x==b.x and a.y<b.y) end)
    local out={}
    local function add(p,base)
        while #out>=base+2 do
            local a,b=out[#out-1],out[#out]
            if (b.x-a.x)*(p.y-a.y)>(b.y-a.y)*(p.x-a.x) then break end
            out[#out]=nil
        end
        out[#out+1]=p
    end
    for i=1,#points do add(points[i],0) end
    local base=#out-1
    for i=#points-1,1,-1 do add(points[i],base) end
    out[#out]=nil
    return out
end

-- Fit two intersecting, one-cell-wide strips in the projected voxel grid. Only
-- modestly oblique, resolved views are accepted; an ambiguous survey pass must
-- be rephotographed rather than guessed. Affine shear handles tilted faces.
local function fit(corners,area,at,theta,phi)
    local ux,uy,vx,vy=math.cos(theta),math.sin(theta),math.cos(phi),math.sin(phi)
    local det=ux*vy-uy*vx
    local u0,u1,v0,v1=math.huge,-math.huge,math.huge,-math.huge
    for _,p in ipairs(corners) do
        local u=(p.x*vy-p.y*vx)/det
        local v=(p.y*ux-p.x*uy)/det
        u0,u1,v0,v1=min(u0,u),max(u1,u),min(v0,v),max(v1,v)
    end
    -- Project the half-pixel support, not merely the integer centres.
    local eu=.5*(abs(vy)+abs(vx))/det
    local ev=.5*(abs(ux)+abs(uy))/det
    u0,u1,v0,v1=u0-eu,u1+eu,v0-ev,v1+ev
    local du,dv=u1-u0,v1-v0
    local fraction=area/(du*dv*det)
    if min(du,dv)<12 or fraction>.45 or fraction<.075 then return end
    local ox,oy=u0*ux+v0*vx,u0*uy+v0*vy
    local ax,ay,bx,by=ux*du,uy*du,vx*dv,vy*dv
    local function occupied(u,v) return at(ox+u*ax+v*bx,oy+u*ay+v*by) end

    -- At each of four slices near the tips find the narrow occupied strip. A
    -- square, T, missing tip, disconnected bars or foreground occluder won't
    -- supply two complete similar-width strips on opposite sides of the centre.
    local function bar(across)
        local midSum,widthSum,minMid,maxMid,loWidth,hiWidth=0,0,1,0,1,0
        for k=1,4 do
            local s=({.10,.21,.79,.90})[k]
            local lo,hi,n=41,0,0
            for j=0,39 do
                local t=(j+.5)/40
                if (across and occupied(s,t)) or (not across and occupied(t,s)) then
                    lo,hi,n=min(lo,j),max(hi,j),n+1
                end
            end
            if n<2 or hi-lo+1>n+1 then return end
            local width=(hi-lo+1)/40
            local mid=(lo+hi+1)/80
            if width>.32 or mid<.22 or mid>.78 then return end
            midSum,widthSum=midSum+mid,widthSum+width
            minMid,maxMid=min(minMid,mid),max(maxMid,mid)
            loWidth,hiWidth=min(loWidth,width),max(hiWidth,width)
        end
        local width=widthSum/4
        if maxMid-minMid>max(.06,width*.46) or hiWidth-loWidth>max(.07,width*.55) then return end
        return midSum/4,width
    end
    local vm,wv=bar(true)
    if not vm then return end
    local um,wu=bar(false)
    if not um then return end
    -- Each tip must protrude by ~two cell-widths *beyond* the centre cell.
    -- Pixel-quantisation tolerance is capped; unresolved three-cell crosses are
    -- not promoted to five. The estimates do not assert exact block identities.
    local arms=min(um/wu-.5,(1-um)/wu-.5,vm/wv-.5,(1-vm)/wv-.5)
    if arms<1.62 or min(wu*du,wv*dv)*det<2.5 or not occupied(um,vm) then return end

    -- Compare the entire observed silhouette to the two inferred bars, including
    -- empty diagonal quadrants, not just a central pixel and four coloured tips.
    local both,union=0,0
    for j=0,24 do
        local v=(j+.5)/25
        for i=0,24 do
            local u=(i+.5)/25
            local expected=abs(u-um)<=wu*.5 or abs(v-vm)<=wv*.5
            local seen=occupied(u,v)
            if expected or seen then union=union+1 end
            if expected and seen then both=both+1 end
        end
    end
    local score=both/max(1,union)
    if score<.81 then return end
    return score,ox+um*ax+vm*bx,oy+um*ay+vm*by,arms
end

local function pattern(c,labels,id,w,h)
    local points={}
    for y=c.top,c.bottom do
        local row=c.rows[y]
        if row then
            points[#points+1]={x=row[1]+.5,y=y+.5}
            points[#points+1]={x=row[2]+.5,y=y+.5}
        end
    end
    local corners=hull(points)
    local function at(x,y)
        local ix,iy=floor(x),floor(y)
        return ix>=0 and ix<w and iy>=0 and iy<h and labels[1+ix+iy*w]==-id
    end
    local best
    -- Unordered projected axes; allow any in-plane roll. Vary projection
    -- skew, not just screen-horizontal/vertical or a fixed four-neighbour plus.
    for angle=0,174,6 do
        for skew=-30,30,6 do
            local a,b=math.rad(angle),math.rad(angle+90+skew)
            local score,x,y,arms=fit(corners,c.n,at,a,b)
            if score and (not best or score>best.score) then
                best={x=x,y=y,score=score,armCells=arms,angle=angle,skew=skew}
            end
        end
    end
    if best then
        local a0,s0=best.angle,best.skew
        for da=-3,3 do for ds=-3,3,2 do
            local a,s=a0+da,s0+ds
            local score,x,y,arms=fit(corners,c.n,at,math.rad(a),math.rad(a+90+s))
            if score and score>best.score then best={x=x,y=y,score=score,armCells=arms} end
        end end
        best.angle,best.skew=nil,nil
        best.bbox={left=c.left,top=c.top,right=c.right,bottom=c.bottom}
    end
    return best
end

function M.find(sensor,id)
    local p=sensor.photo(id)
    if p.band~="optical" then return nil,"not_optical" end
    if p.progress~=100 then return nil,"not_ready" end
    local w,h=p.width,p.height
    -- This is the onboard survey detector, not a 6K image editor. The mission
    -- captures bounded previews: no unbounded CC allocation or hidden rescale.
    if w<1 or h<1 or w*h>MAX_PIXELS then return nil,"survey_resolution" end
    local labels={}
    for x0=0,w-1,4096 do
        local rw=min(4096,w-x0)
        local rows=min(64,floor(4096/rw))
        for y0=0,h-1,rows do
            local rh=min(rows,h-y0)
            local data=sensor.readPixels(id,x0,y0,rw,rh)
            assert(type(data)=="string" and byte_len(data)==3*rw*rh,"Invalid survey RGB tile")
            local i=1
            for y=y0,y0+rh-1 do
                for x=x0,x0+rw-1 do
                    local r,g,b=data:byte(i,i+2)
                    labels[1+y*w+x]=palette[r*65536+g*256+b]
                    i=i+3
                end
            end
        end
    end
    local idNum,tested,visited=0,0,0
    local best
    for seed=1,w*h do
        local material=labels[seed]
        if type(material)=="string" then
            idNum=idNum+1
            local stack={seed}
            labels[seed]=-idNum
            local c={n=0,left=w,right=-1,top=h,bottom=-1,rows={}}
            local function push(i)
                if labels[i]==material then stack[#stack+1]=i; labels[i]=-idNum end
            end
            while #stack>0 do
                local i=stack[#stack];stack[#stack]=nil
                local x,y=(i-1)%w,floor((i-1)/w)
                c.n=c.n+1;c.left,c.right=min(c.left,x),max(c.right,x)
                c.top,c.bottom=min(c.top,y),max(c.bottom,y)
                local row=c.rows[y]
                if row then row[1],row[2]=min(row[1],x),max(row[2],x) else c.rows[y]={x,x} end
                if x>0 then push(i-1) end
                if x+1<w then push(i+1) end
                if y>0 then push(i-w) end
                if y+1<h then push(i+w) end
                visited=visited+1
                if visited%4096==0 and sleep then sleep(0) end
            end
            if c.n>=50 and c.left>0 and c.right<w-1 and c.top>0 and c.bottom<h-1
                    and min(c.right-c.left+1,c.bottom-c.top+1)>=10 then
                tested=tested+1
                if tested>MAX_COMPONENTS then return nil,"busy_scene" end
                if sleep then sleep(0) end
                local hit=pattern(c,labels,idNum,w,h)
                if hit then
                    if best then return nil,"ambiguous" end
                    hit.material,hit.tick,hit.confidence=material,p.tick,"high"
                    best=hit
                end
            end
        end
    end
    if not best then return nil,"not_detected" end
    return best
end
return M
