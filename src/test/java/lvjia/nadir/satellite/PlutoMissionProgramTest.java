package lvjia.nadir.satellite;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class PlutoMissionProgramTest {
    private String script(String name) throws Exception {
        try (var stream=getClass().getResourceAsStream(name)) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(),StandardCharsets.UTF_8);
        }
    }
    @Test void movingObservationsAreQueuedBeforeIndependentStationaryConfirmation() throws Exception {
        final var pkg="/data/computercraft/lua/rom/modules/main/orbits/";
        var source="local mission=(function()\n"+script(pkg+"pluto_mission.lua")+"\nend)()\n"
                +"local survey=(function()\n"+script(pkg+"pluto_survey.lua")+"\nend)()\n"
                +script("/pluto-mission-spec.lua");
        var vm=new LuaState();
        CoreLibraries.standardGlobals(vm);
        try(var in=new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))) {
            LuaThread.runMain(vm,LoadState.load(vm,in,"@pluto-mission-spec",vm.globals()));
        }
    }
}
