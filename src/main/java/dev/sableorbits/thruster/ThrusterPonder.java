package dev.sableorbits.thruster;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import dev.sableorbits.SableOrbits;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

final class ThrusterPonder implements PonderPlugin {
    @Override
    public String getModId() {
        return SableOrbits.ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.addStoryBoard(Thrusters.LAVA.getId(), "thruster", (scene, util) -> demonstrate(scene, util, false));
        helper.addStoryBoard(Thrusters.CREATIVE.getId(), "creative_thruster", (scene, util) -> demonstrate(scene, util, true));
    }

    private static void demonstrate(SceneBuilder builder, SceneBuildingUtil util, boolean creative) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title(creative ? "creative_thruster" : "thruster", creative ? "Creative thrust" : "Lava propulsion");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(8);
        BlockPos engine = new BlockPos(2, 2, 2);
        Vec3 center = util.vector().centerOf(engine);
        var ship = scene.world().showIndependentSection(util.select().fromTo(2, 1, 2, 4, 2, 4), Direction.DOWN);
        scene.world().configureCenterOfRotation(ship, util.vector().centerOf(3, 1, 3));
        scene.idle(18);
        if (creative) {
            scene.world().toggleRedstonePower(util.select().position(engine.east()));
            scene.overlay().showText(65).text("Use a redstone signal or a rotating shaft. No fuel is needed.")
                    .pointAt(util.vector().centerOf(engine.east()));
        } else {
            scene.world().setKineticSpeed(util.select().fromTo(engine, engine.east(2)), 128);
            scene.overlay().showText(65).text("Connect a shaft at the rear. 128 RPM unlocks full power.")
                    .pointAt(util.vector().centerOf(engine.east()));
            scene.idle(75);
            scene.overlay().showControls(center, Pointing.DOWN, 40).rightClick().withItem(new ItemStack(Items.LAVA_BUCKET));
            scene.overlay().showText(65).text("Pipe in lava or use a lava bucket. Breaking the engine loses the fuel.")
                    .pointAt(center).attachKeyFrame();
        }
        scene.idle(75);
        scene.overlay().showControls(center, Pointing.DOWN, 30).rightClick();
        scene.overlay().showText(65).text("Right-click to set thrust. Higher power produces a longer, bluer flame.")
                .pointAt(center).attachKeyFrame();
        Vec3 tip = center.add(-0.55, 0, 0);
        scene.effects().emitParticles(tip, (level, x, y, z) ->
                level.addParticle(ParticleTypes.FLAME, x, y, z, -0.09, 0, 0), 1, 32);
        scene.idle(32);
        scene.effects().emitParticles(tip, (level, x, y, z) ->
                level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, x, y, z, -0.34, 0, 0), 2, 40);
        scene.idle(45);
        scene.overlay().showText(60).text("Centered thrust moves the body without adding torque.")
                .pointAt(center).attachKeyFrame();
        scene.world().moveSection(ship, new Vec3(1.5, 0, 0), 42);
        scene.idle(70);
        scene.overlay().showText(65).text("Local thrust at an offset nozzle also turns the body.")
                .pointAt(center.add(1.5, 0, 0)).attachKeyFrame();
        scene.world().rotateSection(ship, 0, -105, 0, 60);
        scene.idle(75);
        scene.markAsFinished();
    }
}
