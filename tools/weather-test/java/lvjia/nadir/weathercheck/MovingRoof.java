package lvjia.nadir.weathercheck;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.weather.PlanetWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3d;

import static lvjia.nadir.weathercheck.WeatherCommands.check;

/** A separate moving/rotated Sable hull and stationary parent-world blocks both intercept the same radial ray. */
final class MovingRoof {
    static void verify(ServerLevel level, PlanetAtlas earth, Vector3d observer) {
        var container = SubLevelContainer.getContainer(level);
        var up = earth.worldUp();
        var roof = new Vector3d(observer).fma(5, up);
        var initial = new Pose3d();
        initial.position().set(roof);
        var hull = (ServerSubLevel)container.allocateNewSubLevel(initial);
        try {
            var plot = hull.getPlot();
            plot.newEmptyChunk(plot.getCenterChunk());
            var center = plot.getCenterBlock();
            for (int x=-2; x<=2; x++) for (int z=-2; z<=2; z++) level.setBlock(center.offset(x,0,z), Blocks.GLASS.defaultBlockState(),18);
            var pose = hull.logicalPose();
            pose.rotationPoint().set(hull.getMassTracker().getCenterOfMass());
            pose.orientation().rotationTo(0,1,0,up.x,up.y,up.z).rotateY(.6);
            move(hull,roof);
            check(PlanetWeather.at(level,earth,1).intensity()==0, "An independent ship leaked rain");
            check(!level.isRainingAt(center.below(2)), "A plot API inside a parked ship reported water rain through its roof");
            move(hull,new Vector3d(roof).add(new Vector3d(up).cross(0,1,0).normalize().mul(20)));
            check(PlanetWeather.at(level,earth,1).intensity()>0, "Stale roof followed the player after the ship moved");
        } finally {
            container.removeSubLevel(hull,SubLevelRemovalReason.REMOVED);
        }
        var r = BlockPos.containing(roof.x,roof.y,roof.z);
        var replaced = new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        for (var p : BlockPos.betweenClosed(r.offset(-1,-1,-1),r.offset(1,1,1))) {
            replaced.put(p.immutable(),level.getBlockState(p));
            level.setBlock(p,Blocks.GLASS.defaultBlockState(),18);
        }
        try {
            check(PlanetWeather.at(level,earth,1).intensity()==0,"Stationary parent-world roof leaked rain");
        } finally {
            replaced.forEach((p,b) -> level.setBlock(p,b,18));
        }
        check(PlanetWeather.at(level,earth,1).intensity()>0,"Removing a stationary roof did not restore rain");
    }

    private static void move(ServerSubLevel hull, Vector3d target) {
        var container = SubLevelContainer.getContainer(hull.getLevel());
        var pose = hull.logicalPose();
        pose.position().set(target);
        container.physicsSystem().getPipeline().teleport(hull,pose.position(),pose.orientation());
        hull.updateLastPose();
        hull.updateBoundingBox();
        hull.forceUpdateGlobalBounds();
    }
}
