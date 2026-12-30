package dev.sableorbits.satellite;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class SurveyProgramTest {
    private void run(String scenario) throws Exception {
        String program;
        try (var stream = getClass().getResourceAsStream("/data/computercraft/lua/rom/programs/orbits/survey.lua")) {
            assertNotNull(stream);
            program = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        String source = "local survey = function(...)\n" + program + "\nend\n" + """
                local elapsed, inspections, points, tracks, captures, photos = 0, 0, 0, 0, 0, 0
                local messages = {}
                local function record(s) if s then messages[#messages+1] = s end end
                print = record
                write = record
                local function noop() end
                term = {clear=noop,setCursorPos=noop,getSize=function() return 51,19 end,blit=noop}
                os = {clock=function() return elapsed end}
                sleep = function(seconds) elapsed = elapsed + seconds end
                local function v(x,y,z) return {x=x,y=y,z=z} end
                local function snapshot(tick, yaw, pitch, kind)
                    return {type=kind or 'earth',position=v(50,50,-1000),opticalCenter=v(4,5,-994),
                        camera={tick=tick,eye=v(4,5,6),right=v(math.cos(yaw),0,math.sin(yaw)),
                        forward=v(math.sin(yaw)*math.cos(pitch), math.sin(pitch), -math.cos(yaw)*math.cos(pitch)),
                        up=v(-math.sin(yaw)*math.sin(pitch),math.cos(pitch), math.cos(yaw)*math.sin(pitch)),
                        spin=v(0,0,0)}}
                end
                orbit = {
                    attitude=function(mode, x,y,z)
                        if mode == 'point' then
                            points = points+1
                            -- This is the true lens-to-optical-centre vector, not the COM-to-COM vector.
                            assert(x == 0 and y == 0 and z == -1)
                        elseif mode == 'track' then tracks = tracks+1 else error(mode) end
                    end,
                    photo=function(id)
                        photos=photos+1
                        assert(id==41)
                        return {progress=100,preview={'0'},bytes=55,chunks=1}
                    end
                }
                """ + scenario;
        LuaThread.runMain(lua, LoadState.load(lua, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
                "@survey", lua.globals()));
    }

    @Test
    void narrowViewRejectsHorizontalAndVerticalErrorDuplicateTicksAndDrift() throws Exception {
        run("""
                local samples = {
                  {0,.02,0}, {2,0,.0007}, {4,0,0}, {4,0,0},
                  {6,.0008,0}, {8,0,0}, {10,0,0}, {12,0,0}, {14,0,0}, {16,0,0}, {18,0,0}
                }
                orbit.inspect=function(name)
                    inspections=inspections+1
                    assert(name=='earth')
                    local s=assert(samples[inspections])
                    return snapshot(s[1],s[2],s[3])
                end
                orbit.capture=function(b,w,h,f,target)
                    captures=captures+1
                    assert(target=='earth' and b=='depth' and w==640 and h==360 and f==1)
                    if captures==1 then
                        assert(inspections==8 and photos==0, 'premature exposure')
                        error('Camera target not centered')
                    end
                    assert(inspections==11 and photos==0, 'shutter drift must reset stability')
                    return 41
                end
                survey('earth','depth','640','360','1')
                assert(captures==2 and photos==1 and points==1 and tracks==1)
                """);
    }

    @Test
    void wideViewAcceptsSmallErrorButNarrowViewTimesOutWithoutExposure() throws Exception {
        run("""
                orbit.inspect=function()
                    inspections=inspections+1
                    return snapshot(inspections*2,.02,0)
                end
                orbit.capture=function(b,w,h,f,target)
                    captures=captures+1
                    assert(f==60 and inspections==3 and target=='earth')
                    return 41
                end
                survey('earth','optical','640','360','60')
                assert(captures==1 and points==1 and tracks==1)
                inspections=0
                local ok, why=pcall(survey,'earth','optical','640','360','1')
                assert(not ok and why:find('视场内稳定对准',1,true))
                assert(captures==1 and tracks==2 and inspections>20)
                """);
    }

    @Test
    void malformedParametersDoNotTouchFlightControlsAndOtherShutterErrorsAreNotRetried() throws Exception {
        run("""
                orbit.inspect=function()
                    inspections=inspections+1
                    return snapshot(inspections*2,0,0)
                end
                orbit.capture=function()
                    captures=captures+1
                    error('Battery low')
                end
                for _,args in ipairs({{'unknown','640','360','60'}, {'optical','oops','360','60'},
                    {'optical','640.5','360','60'}, {'optical','640','0','60'}, {'optical','640','360','.5'},
                    {'optical','640','360','151'}}) do
                    assert(not pcall(survey,'earth',table.unpack(args)))
                end
                assert(inspections==0 and points==0 and tracks==0 and captures==0)
                local ok, why=pcall(survey,'earth')
                assert(not ok and why:find('Battery low',1,true))
                assert(inspections==3 and points==1 and captures==1 and tracks==1 and photos==0)
                """);
    }

    @Test
    void solarSurveyReportsUncertainObservationOnlyAfterCompletedOpticalPhoto() throws Exception {
        run("""
                orbit.inspect=function()
                    inspections=inspections+1
                    return snapshot(inspections*2,0,0,'sun')
                end
                orbit.capture=function(b,w,h,f,target)
                    captures=captures+1
                    assert(b=='optical' and target=='sun')
                    return 41
                end
                require=function(module)
                    assert(module=='orbits.sun' and captures==1 and photos==1 and tracks==1)
                    return {find=function(api,id)
                        assert(api==orbit and id==41)
                        return {x=10.5,y=20.5,confidence='limited',clipped=true}
                    end}
                end
                survey('sun')
                assert(messages[#messages-1]:find('10.5',1,true))
                assert(messages[#messages]:find('亮区中心可能偏离',1,true))
                """);
    }
}
