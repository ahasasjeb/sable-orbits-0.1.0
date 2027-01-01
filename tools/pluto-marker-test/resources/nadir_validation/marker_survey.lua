-- Test-only rider. It receives case numbers, never pad type/position, block IDs or expected answers.
local ok,err=pcall(function()
  assert(orbit.isOnboard() and orbit.power().manufactured, "not a real blank kit")
  local find=require("orbits.pluto_marker").find
  -- Match the body's translation rather than travelling or descending in the photographic regression.
  -- All scene changes come from the server-side fixture; the camera only knows where Pluto is.
  local v=orbit.inspect('pluto').velocity
  orbit.fly('velocity',v.x,v.y,v.z)
  orbit.attitude('track','pluto')
  os.setComputerLabel('ready')
  while true do
    local _,case=os.pullEvent('qa_pluto_expose')
    local id,why
    for n=1,120 do
      local target=orbit.inspect('pluto')
      local e,t=target.camera.eye,target.opticalCenter
      local x,y,z=t.x-e.x,t.y-e.y,t.z-e.z
      local r=math.sqrt(x*x+y*y+z*z)
      orbit.attitude('point',x/r,y/r,z/r)
      local f=target.camera.forward
      if f.x*x/r+f.y*y/r+f.z*z/r>0.99995 then
        local allowed,value=pcall(orbit.capture,'optical',192,192,38,'pluto')
        if allowed then id=value; break else why=value end
      end
      sleep(.1)
    end
    assert(id,why or 'never settled')
    local frame
    repeat sleep(.05) frame=orbit.photo(id) until frame.progress==100
    local hit,reason=find(orbit,id)
    if hit then
      assert(hit.tick==frame.tick and hit.confidence=='high','not measured')
      os.setComputerLabel(('r%d:%d:%s:%.1f:%.1f'):format(case,id,hit.material,hit.x,hit.y))
    else
      os.setComputerLabel(('r%d:%d:%s'):format(case,id,reason))
    end
  end
end)
if not ok then
  local f=fs.open('/qa-error','w'); if f then f.write(tostring(err)); f.close() end
  os.setComputerLabel('ERROR:'..tostring(err):sub(-24))
end
