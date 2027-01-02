-- Real CC pilot. Only the fault/restore events come from the test rig.
local ok,err=pcall(function()
  assert(orbit.isOnboard() and orbit.power().manufactured)
  local report=assert(fs.open("/qa-cutoff.log","w"))
  local function note(x) report.writeLine(x); report.flush() end
  local function released(action,reason)
    local accepts,message=pcall(orbit.plutoBerth,action,"up",0,0)
    assert(not accepts and tostring(message):find(reason,1,true),action.." recovered released controls")
  end
  local function normalPark()
    assert(orbit.plutoBerth("select","up",0,0).stage~="idle")
    orbit.plutoBerth("park")
    local deadline=os.clock()+35
    repeat assert(os.clock()<deadline,"parking timeout"); sleep(.1) until orbit.plutoBerth("status").stage=="idle"
    assert(orbit.telemetry().mode=="orbit" and orbit.plan().target==orbit.inspect("pluto").id)
    local protected=orbit.plutoBerth("widen").stage
    assert(protected=="unchanged" or protected=="expanded","authorized guard rejected")
    note("authorized parked guard: "..protected)
  end
  -- Interrupt the moving survey itself. An explicit take-control command must
  -- also revoke the new shutter/arrival operations, without spending energy.
  local transfer=orbit.plutoBerth("transfer").lease
  assert(orbit.plutoBerth("status",transfer).stage=="transfer")
  orbit.fly("coast")
  assert(orbit.plutoBerth("stopTransfer",transfer).stage=="released" and orbit.telemetry().mode=="coast")
  local retry=orbit.plutoBerth("transfer").lease
  assert(retry~=transfer and orbit.plutoBerth("stopTransfer",transfer).stage=="released")
  assert(orbit.plutoBerth("status",retry).stage=="transfer")
  assert(orbit.plutoBerth("stopTransfer",retry).stage=="cutoff" and orbit.telemetry().mode=="freefall")
  orbit.fly("coast")
  note("a released transit cannot cut pilot coast or a new transfer")
  local handoff=orbit.plutoBerth("transfer").lease
  local first=orbit.plutoBerth("surveyArrive",handoff)
  assert(first.stage=="survey" and type(first.lease)=="string")
  assert(not pcall(orbit.plutoBerth,"survey"),"second tab replaced active survey")
  sleep(.25)
  orbit.fly("freefall")
  assert(orbit.plutoBerth("status").stage=="idle" and orbit.telemetry().mode=="freefall")
  for _,args in ipairs({{"sample"},{"still",44},{"move","up",0,0},{"surveyArrive"}}) do
    assert(not pcall(orbit.plutoBerth,table.unpack(args)),"stale "..args[1].." accepted")
  end
  assert(orbit.plutoBerth("widen").stage=="released" and orbit.telemetry().mode=="freefall")
  note("revoked moving survey; stale sample/still/move/arrive denied")
  orbit.fly("coast")
  local second=orbit.plutoBerth("survey")
  assert(second.lease~=first.lease and orbit.plutoBerth("status",second.lease).stage=="survey")
  assert(orbit.plutoBerth("status",first.lease).stage=="released")
  for _,args in ipairs({{"park",first.lease},{"sample",first.lease},{"still",44,first.lease},
      {"dock",first.lease},{"move","up",0,0,first.lease}}) do
    assert(not pcall(orbit.plutoBerth,table.unpack(args)),"old lease acquired "..args[1])
  end
  assert(orbit.plutoBerth("status",second.lease).stage=="survey")
  orbit.fly("freefall")
  note("fresh owner retained after stale park, shutter, move and dock")
  normalPark()
  orbit.fly("freefall")
  assert(orbit.plutoBerth("widen").stage=="released" and orbit.telemetry().mode=="freefall")
  released("arrive","Rendezvous released"); released("move","Survey released")
  note("park/freefall then stale widen, arrive and move did not rearm")
  normalPark()
  local t=orbit.telemetry()
  orbit.setOrbit("pluto",t.radius,t.phase,t.inclination,t.node,.001)
  assert(orbit.plutoBerth("widen").stage=="released" and orbit.telemetry().mode=="orbit")
  note("same target, pilot-owned parking orbit preserved")
  orbit.fly("freefall"); orbit.fly("rendezvous","pluto",1)
  assert(orbit.plutoBerth("arrive","up",0,0).stage~="idle")
  note("live Pluto rendezvous granted arrival")
  assert(orbit.plutoBerth("move","up",1,-1).stage~="idle")
  os.setComputerLabel("arm_dc_fault"); os.pullEvent("qa_dc_fault")
  local p=orbit.power()
  assert(p.charge==0,"expected a genuinely empty bus"); note("bus J before cutoff: "..p.charge)
  assert(orbit.plutoBerth("status").stage~="idle","survey already stopped")
  orbit.fly("freefall")
  assert(orbit.telemetry().mode=="freefall" and orbit.plutoBerth("status").stage=="idle","cutoff failed")
  local reacquired,why=pcall(orbit.plutoBerth,"move","up",0,0)
  assert(not reacquired and tostring(why):find("Survey released",1,true),"stale move reacquired")
  released("arrive","Rendezvous released")
  assert(orbit.plutoBerth("widen").stage=="released" and orbit.telemetry().mode=="freefall")
  note("active empty-bus cutoff succeeded; stale move/arrive/widen rejected")
  local pilot,battery=pcall(orbit.fly,"coast")
  assert(not pilot and tostring(battery):find("Battery low",1,true),"wrong authority after cutoff")
  os.setComputerLabel("cutoff_verified"); os.pullEvent("qa_dc_restore")
  orbit.fly("coast")
  assert(orbit.telemetry().mode=="coast" and orbit.plutoBerth("status").stage=="idle","pilot locked")
  note("pilot resumed ordinary paid coast with restored power");report.close()
  os.setComputerLabel("pilot_verified")
end)
if not ok then
  local f=fs.open('/qa-error','w'); if f then f.write(tostring(err)); f.close() end
  os.setComputerLabel('ERROR:'..tostring(err):sub(-24))
end
