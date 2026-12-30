package dev.sableorbits.imaging.scene;

import dev.ryanhcode.sable.companion.math.Pose3d;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class DeviceCameraPoseTest {
    @Test void everyMountingFaceUsesThePhysicalLensAndAnOrthonormalBasis() {
        var pos = new BlockPos(12,87,-45);
        var center = new Vector3d(12.5,87.5,-44.5);
        for (var facing : Direction.values()) {
            var pose = CameraPose.local(pos, facing, 0,0,0,null);
            var outward = new Vector3d(facing.getStepX(),facing.getStepY(),facing.getStepZ());
            assertTrue(outward.equals(pose.rotation().transform(new Vector3d(0,0,-1)),1e-10));
            var up = pose.rotation().transform(new Vector3d(0,1,0));
            var right = pose.rotation().transform(new Vector3d(1,0,0));
            assertEquals(1,up.length(),1e-10);
            assertEquals(1,right.length(),1e-10);
            assertEquals(0,right.dot(up),1e-10);
            assertEquals(0,up.dot(outward),1e-10);
            assertTrue(center.fma(.5+1.0/256,outward,new Vector3d()).equals(pose.eye(),1e-10));
        }
    }

    @Test void localAnglesChangeOnlyTheLensDirection() {
        var zero = CameraPose.local(BlockPos.ZERO, Direction.NORTH,0,0,0,null);
        var yaw = CameraPose.local(BlockPos.ZERO, Direction.NORTH,90,0,0,null);
        var pitch = CameraPose.local(BlockPos.ZERO, Direction.NORTH,0,90,0,null);
        var roll = CameraPose.local(BlockPos.ZERO, Direction.NORTH,0,0,90,null);
        assertEquals(zero.eye(),yaw.eye());
        assertEquals(zero.eye(),pitch.eye());
        assertEquals(zero.eye(),roll.eye());
        assertTrue(yaw.rotation().transform(new Vector3d(0,0,-1)).equals(new Vector3d(1,0,0),1e-10));
        assertTrue(pitch.rotation().transform(new Vector3d(0,0,-1)).equals(new Vector3d(0,1,0),1e-10));
        assertTrue(roll.rotation().transform(new Vector3d(1,0,0)).equals(new Vector3d(0,1,0),1e-10));
        assertThrows(IllegalArgumentException.class,
                () -> CameraPose.local(BlockPos.ZERO,Direction.NORTH,Double.NaN,0,0,null));
        assertThrows(IllegalArgumentException.class,
                () -> CameraPose.local(BlockPos.ZERO,Direction.NORTH,0,Double.POSITIVE_INFINITY,0,null));
    }

    @Test void sableMountUsesFrozenStoragePivotScaleAndWorldOrientation() {
        var pos = new BlockPos(27_000_012, 32, -27_000_005);
        var local = CameraPose.local(pos,Direction.EAST,12,28,7,null);
        var body = new Pose3d();
        body.position().set(30,72,14);
        body.rotationPoint().set(27_000_000,31,-27_000_001);
        body.orientation().rotateXYZ(.3,1.4,.1);
        body.scale().set(1.5);
        var expected = body.transformPosition(new Vector3d(local.eye()));
        var expectedRotation = new Quaterniond(body.orientation()).mul(local.rotation()).normalize();
        var mounted = CameraPose.local(pos, Direction.EAST,12,28,7,body);
        body.position().zero();
        body.rotationPoint().zero();
        body.orientation().identity();
        body.scale().set(1);
        assertTrue(expected.equals(mounted.eye(),1e-9));
        assertTrue(expectedRotation.equals(mounted.rotation(),1e-10));
    }

    @Test void ordinarySkyLightingUsesFrozenDayAngleWeatherAndDimension() {
        var eye = new Vector3d(22,77,-90);
        var day = SceneLighting.forEnvironment(true,0x78a7ff,0xc0d8ff,0,0,0,0,eye);
        var night = SceneLighting.forEnvironment(true,0x78a7ff,0xc0d8ff,Math.PI,0,0,0,eye);
        var east = SceneLighting.forEnvironment(true,0x78a7ff,0xc0d8ff,Math.PI*1.5,0,0,0,eye);
        var storm = SceneLighting.forEnvironment(true,0x78a7ff,0xc0d8ff,0,1,1,0,eye);
        var cavern = SceneLighting.forEnvironment(false,0x78a7ff,0x330808,0,0,0,.1,eye);
        assertTrue(day.light().sub(eye,new Vector3d()).normalize().equals(new Vector3d(0,1,0),1e-10));
        assertTrue(night.light().sub(eye,new Vector3d()).normalize().equals(new Vector3d(0,-1,0),1e-10));
        assertTrue(east.light().sub(eye,new Vector3d()).normalize().equals(new Vector3d(1,0,0),1e-10));
        assertEquals(0x78a7ff, day.background().zenith());
        assertTrue(day.background().zenith()>night.background().zenith());
        assertTrue(day.background().ambient()>night.background().ambient());
        assertTrue(day.background().diffuse()>storm.background().diffuse());
        assertFalse(storm.background().daylightDiscs());
        assertFalse(cavern.background().space());
        assertFalse(cavern.background().daylightDiscs());
        assertEquals(0x330808,cavern.background().nadir());
        assertEquals(0,cavern.background().diffuse());
    }
}
