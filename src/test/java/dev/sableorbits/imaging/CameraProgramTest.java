package dev.sableorbits.imaging;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class CameraProgramTest {
    @Test
    void usesOnlyConnectedCameraAndPreservesBinaryPhotoBytes() throws Exception {
        String program;
        try (var stream = getClass().getResourceAsStream("/data/computercraft/lua/rom/programs/orbits/camera.lua")) {
            assertNotNull(stream);
            program = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        String source = "local run = function(...)\n" + program + "\nend\n" + """
                local calls, polls, chunks, closed, rows = 0,0,0,false,0
                local raw = string.char(0,195,169,255,128,10)
                local saved = ''
                local function noop() end
                print,write,sleep=noop,noop,noop
                local cam = {
                    getID=function() return '#cam-12' end,
                    capture=function(b,w,h,f,y,p,r)
                        calls=calls+1
                        assert(b=='depth' and w==128 and h==72 and f==45 and y==90 and p==-10 and r==180)
                        return 5
                    end,
                    photo=function(id)
                        polls=polls+1
                        assert(id==5)
                        if polls==1 then return {progress=0} end
                        return {progress=100, bytes=6, chunks=2, preview={'123456','abcdef','234567'}}
                    end,
                    readPhoto=function(id,i)
                        assert(id==5 and i==chunks+1)
                        chunks=chunks+1
                        return raw:sub(3*i-2,3*i)
                    end
                }
                peripheral={wrap=function(name) return name=='camera_0' and cam or name=='modem_0' and {} end,
                    hasType=function(name,kind) assert(kind=='orbit_camera') return name=='camera_0' end}
                shell={resolve=function(p) assert(p=='shot.png') return '/shot.png' end}
                fs={exists=function(p) assert(p=='/shot.png') return false end,
                    getDir=function(p) assert(p=='/shot.png') return '/' end,getFreeSpace=function() return 20 end,
                    open=function(p,mode)
                        assert(p=='/shot.png' and mode=='wb')
                        return {write=function(data) saved=saved..data end,close=function() closed=true end}
                    end,delete=function() error('Unexpected delete') end}
                term={clear=noop,getSize=function() return 4,3 end,setCursorPos=noop,
                    blit=function(text,fg,bg) rows=rows+1 assert(#text==4 and fg==bg and #bg==4) end}
                assert(not pcall(run,'#cam-12')) -- a persistent device ID is not a connected peripheral name
                assert(not pcall(run,'modem_0'))
                assert(not pcall(run,'camera_0','depth','oops'))
                assert(calls==0)
                run('camera_0','depth','128','72','45','90','-10','180','shot.png')
                assert(calls==1 and polls==2 and chunks==2 and saved==raw and closed and rows==2)
                """;
        LuaThread.runMain(lua, LoadState.load(lua, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
                "@camera-program", lua.globals()));
    }
}
