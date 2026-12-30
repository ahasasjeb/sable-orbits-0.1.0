package dev.sableorbits.imaging.scene;

import dev.sableorbits.imaging.CameraFrame;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ThermalSceneTest {
    private static final BlockAppearance.Material METAL = new BlockAppearance.Material(0xa9a9a9,1,false);

    @Test void lightAndActualEngineOutputHaveSeparateNormalizedSignals() {
        assertEquals(0,BlockAppearance.fromLight(-1));
        assertEquals(1f/15,BlockAppearance.fromLight(1));
        assertEquals(1,BlockAppearance.fromLight(15));
        assertEquals(.37f,BlockAppearance.fromOutput(37));
        assertEquals(1,BlockAppearance.fromOutput(100));
        var stopped = new BlockAppearance(List.of(BlockAppearance.UNIT), METAL,true,0,0);
        var running = new BlockAppearance(List.of(BlockAppearance.UNIT), METAL,true,
                BlockAppearance.nozzleMask(Direction.NORTH),BlockAppearance.fromOutput(100));
        assertEquals(stopped.material(),running.material(), "heat state does not recolor metal");
        assertEquals(0,stopped.nozzleMaterial().thermal());
        assertEquals(1,running.nozzleMaterial().thermal());
        assertFalse(running.nozzleMaterial().luminous());
    }

    @Test void allSixNozzleFacesMatchTheRendererMaskExactly() {
        var distinct = new HashSet<Integer>();
        for (var face : Direction.values()) {
            int mask = BlockAppearance.nozzleMask(face);
            int index = Integer.numberOfTrailingZeros(mask);
            assertEquals(1,Integer.bitCount(mask));
            assertEquals(face.getStepX(),SectionFaces.DX[index]);
            assertEquals(face.getStepY(),SectionFaces.DY[index]);
            assertEquals(face.getStepZ(),SectionFaces.DZ[index]);
            distinct.add(mask);
        }
        assertEquals(6,distinct.size());
    }

    @Test void greedyMeshingPreservesEmissionAndDoesNotMergeDifferentHeatSignals() {
        var mesh = new SectionFaces();
        var cold = new SectionFaces.Tile(METAL,1);
        var hot = new SectionFaces.Tile(METAL.withThermal(1),1);
        var weak = new SectionFaces.Tile(METAL.withThermal(1f/15),1);
        mesh.put(0,0,1,0,cold);
        mesh.put(0,1,1,0,hot);
        mesh.put(0,2,1,0,hot);
        mesh.put(0,3,1,0,weak);
        var out = new ArrayList<CameraFrame.Cube>();
        mesh.flush(0,0,0,new SceneView.Pose(null),out);
        assertEquals(3,out.size());
        assertEquals(0,out.get(0).thermal());
        assertEquals(1,out.get(1).thermal());
        assertEquals(1,out.get(1).half().x);
        assertEquals(1f/15,out.get(2).thermal());
        for (var c : out) {
            assertEquals(METAL.color(),c.tint());
            assertFalse(c.star());
            assertEquals(1,c.faces());
        }
    }
}
