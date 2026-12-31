package lvjia.nadir.satellite;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class TelescopeProgramTest {
    @Test void defersOccultedTargetsAndResumesAfterStorageRunsOut() throws Exception {
        String program;
        try (var stream = getClass().getResourceAsStream("/data/computercraft/lua/rom/programs/orbits/telescope.lua")) {
            assertNotNull(stream);
            program = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String source = "local telescope = function(...)\n" + program + "\nend\n" + """
                local disk, queue, free = {}, "/telescope/queue.txt", 0
                local tick, id, target = 0, 0
                local function noop() end
                print = noop
                sleep = function(dt) tick=tick+dt end
                os = {clock=function() return tick end}
                term = {getSize=function() return 51,19 end,clear=noop,setCursorPos=noop,blit=noop}
                fs = {
                    exists=function(path) return disk[path]~=nil end,makeDir=noop,
                    getFreeSpace=function() return free end,
                    open=function(path,mode)
                        if mode~="r" then disk[path]="" end
                        return {close=noop,readAll=function() return disk[path] end,
                            write=function(s) disk[path]=disk[path]..s end}
                    end
                }
                orbit = {
                    isOnboard=function() return true end,
                    power=function() return {eclipse=true} end,
                    inspect=function(name) return {type=name,surface={}} end,
                    relative=function(name) return {visible=name~="mars" or tick>=5} end,
                    attitude=function(mode,name)
                        assert(mode=="level" or mode=="track")
                        target=name
                    end,
                    telescope=function(name,size)
                        assert(name==target and size==512)
                        if tick<.5 then error("Telescope not aligned") end
                        id=id+1
                        return id
                    end,
                    photo=function(n)
                        assert(n==id)
                        return {progress=100,width=512,height=512,bytes=4,id=id,tick=90+id,
                                chunks=2,telescope={pixels=85000},fov=.003,preview={"abc"}}
                    end,
                    readPhoto=function(n,i) return i==1 and "AB" or "CD" end
                }
                telescope("add","mars","neptune")
                assert(id==0 and disk[queue]=="mars\\nneptune")
                local wait = sleep
                sleep = function() error("Terminated",0) end
                local ok, why = pcall(telescope,"run")
                assert(not ok and why=="Terminated" and not target and id==0)
                assert(disk[queue]=="mars\\nneptune")
                sleep = wait
                assert(not pcall(telescope,"run"))
                assert(id==1 and disk[queue]=="mars\\nneptune" and not target)
                free=1000
                telescope("run")
                assert(id==3 and disk[queue]=="" and not target)
                assert(disk["/telescope/neptune-92-2.png"]=="ABCD")
                assert(disk["/telescope/mars-93-3.png"]=="ABCD")
                telescope("add","venus")
                telescope("clear")
                assert(id==3 and disk[queue]=="" and disk["/telescope/mars-93-3.png"]=="ABCD")
                """;
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        LuaThread.runMain(lua, LoadState.load(lua, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
                "@telescope", lua.globals()));
    }
}
