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
    @Test void fixedBerthsRequireTwoIndependentCenteredExposures() throws Exception {
        final var pkg = "/data/computercraft/lua/rom/modules/main/orbits/pluto_mission.lua";
        String source;
        try (var mod = getClass().getResourceAsStream(pkg);
             var spec = getClass().getResourceAsStream("/pluto-mission-spec.lua")) {
            assertNotNull(mod); assertNotNull(spec);
            source = "local mission=(function()\n" + new String(mod.readAllBytes(), StandardCharsets.UTF_8)
                    + "\nend)()\n" + new String(spec.readAllBytes(), StandardCharsets.UTF_8);
        }
        var vm=new LuaState();
        CoreLibraries.standardGlobals(vm);
        try(var in = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))) {
            LuaThread.runMain(vm, LoadState.load(vm,in,"@pluto-mission-spec",vm.globals()));
        }
    }
}
