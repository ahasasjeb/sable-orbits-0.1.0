-- A stock kit with only one normal CC computer. The mission is the actual ROM resource.
-- Logging is out-of-band and never changes what the program sees or how it flies.
local f=assert(fs.open('/qa-mission.log','w'))
local output=print
function print(...)
  local arr={...}
  for i=1,select('#',...) do arr[i]=tostring(arr[i]) end
  local s=table.concat(arr,' ')
  f.writeLine(s); f.flush()
  local phase=s:match('^PLUTO%s+([%w_-]+)')
  if phase then
    local photo=s:match('photo=(%d+)')
    os.setComputerLabel('pluto:'..phase:sub(1,17)..(photo and (':'..photo) or ''))
  end
  return output(...)
end
local ok,err=pcall(function()
  assert(orbit.isOnboard() and orbit.power().manufactured)
  return assert(loadfile('/rom/programs/orbits/pluto.lua', nil, _ENV))()
end)
f.writeLine(('returned %s %s'):format(tostring(ok),tostring(err))); f.close()
if not ok or err==false then os.setComputerLabel('ERROR:ROM returned') end
