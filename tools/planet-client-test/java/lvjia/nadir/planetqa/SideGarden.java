package lvjia.nadir.planetqa;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetTravel;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.nio.file.Files;
import java.nio.file.Path;

/** A disposable lit garden on Earth's right face. Use an ordinary block item, not an
 * invented plant state. Removing just the flower after frame A gives the client a control.
 * Coordinates from this fixture never select or touch a player save. */
@EventBusSubscriber(modid=Nadir.ID)
public final class SideGarden {
    private static BlockPos flower;
    private static boolean removed, failed;
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) throws Exception {
        if (failed || removed || !"blocks".equals(System.getenv("NADIR_QA_CASE"))
                || !"server".equals(System.getenv("NADIR_QA_ROLE"))) return;
        var dir=Path.of(System.getenv("NADIR_QA_DIR"));
        var actor=event.getServer().getPlayerList().getPlayerByName("NadirActor");
        if(actor==null || actor.tickCount<55) return;
        var level=actor.serverLevel();
        if(flower!=null) {
            if(Files.exists(dir.resolve("blocks-with.done"))) {
                if (!level.getBlockState(flower).is(Blocks.DANDELION))
                    throw new IllegalStateException("live flower vanished before control");
                level.setBlockAndUpdate(flower,Blocks.AIR.defaultBlockState());
                removed=true;
            }
            return;
        }
        try {
            var c=SubLevelContainer.getContainer(level);
            if(c==null) return;
            var earth=Nadir.system(level,c).find(c,Celestial.EARTH);
            if(earth==null || earth.getMassTracker().isInvalid()) return;
            var origin=earth.getPlot().getCenterBlock().east(Celestial.EARTH.width()/2+13);
            for(int y=-5;y<=3;y++) for(int z=-3;z<=3;z++) {
                var p=origin.offset(0,y,z);
                level.setBlockAndUpdate(p,Blocks.SMOOTH_STONE.defaultBlockState());
                for(int x=1;x<=7;x++) level.setBlockAndUpdate(p.east(x),Blocks.AIR.defaultBlockState());
            }
            var turf=origin.east();
            var viewer=origin.offset(1,-4,1);
            level.setBlockAndUpdate(viewer,Blocks.SMOOTH_STONE.defaultBlockState());
            level.setBlockAndUpdate(turf,Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(origin.offset(1,0,1),Blocks.GRASS_BLOCK.defaultBlockState());
            if (GardenSigns.enabled()) GardenSigns.install(level, origin);
            level.setBlockAndUpdate(origin.offset(GardenSigns.enabled()?3:2,1,-1),Blocks.LIGHT.defaultBlockState());
            var stack=new ItemStack(Items.DANDELION);
            var hit=new BlockHitResult(Vec3.atCenterOf(turf).add(.5,0,0),Direction.EAST,turf,false);
            var result=((BlockItem)Items.DANDELION).place(new BlockPlaceContext(level,actor,InteractionHand.MAIN_HAND,stack,hit));
            var target=turf.east();
            if(!result.consumesAction() || !level.getBlockState(target).is(Blocks.DANDELION))
                throw new IllegalStateException("vanilla dandelion item did not plant on +X turf: "+result);
            standOn(actor, earth, viewer);
            flower=target;
            Files.writeString(dir.resolve("blocks-fixture.txt"),flower.getX()+","+flower.getY()+","+flower.getZ());
        } catch(Throwable e) {
            failed=true;e.printStackTrace();Files.writeString(dir.resolve("qa-result.txt"),"FAIL blocks server: "+e);
        }
    }

    static void standOn(ServerPlayer actor, SubLevel earth, BlockPos viewer) {
        var level=actor.serverLevel();
        var pose=earth.logicalPose();var feet=pose.transformPosition(Vec3.atCenterOf(viewer).add(.5+SurfaceWalker.RADIUS+.25,0,0));
        level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,new ChunkPos(BlockPos.containing(feet)),2,actor.getId());
        actor.teleportTo(level,feet.x,feet.y-SurfaceWalker.RADIUS,feet.z,0,0);
        var shift=OrbitalSpace.global(earth,new Vector3d(pose.position())).y-pose.position().y;
        OrbitalSpace.setOffset(actor,Math.rint(shift));
        ((EntityMovementExtension)actor).sable$setTrackingSubLevel(earth);
        actor.setDeltaMovement(Vec3.ZERO);actor.setKnownMovement(Vec3.ZERO);actor.resetFallDistance();actor.hurtMarked=true;
        PlanetTravel.syncFrame(actor);
    }
}
