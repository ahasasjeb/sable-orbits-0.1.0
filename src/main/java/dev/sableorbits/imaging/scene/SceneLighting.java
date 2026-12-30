package dev.sableorbits.imaging.scene;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.imaging.CameraFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.joml.Vector3d;

/** Frozen environment lighting. A dedicated server has biome colours, time and weather, not client shaders. */
record SceneLighting(CameraFrame.Background background, Vector3d light) {
    static SceneLighting capture(ServerLevel level, ServerSubLevelContainer container, Vector3d eye, Vector3d sun) {
        if (SableOrbits.isSpace(level)) {
            return new SceneLighting(CameraFrame.Background.SPACE, sun == null ? new Vector3d() : new Vector3d(sun));
        }
        var dim = level.dimensionType();
        var effects = dim.effectsLocation();
        boolean hasSky = dim.hasSkyLight() && !dim.hasCeiling();
        boolean nether = effects.getNamespace().equals("minecraft") && effects.getPath().equals("the_nether");
        boolean end = effects.getNamespace().equals("minecraft") && effects.getPath().equals("the_end");
        int sky = 0x78a7ff, fog = hasSky ? 0xc0d8ff : nether ? 0x330808 : end ? 0xa080a0 : 0x151020;
        var pos = BlockPos.containing(eye.x, eye.y, eye.z);
        var cp = new ChunkPos(pos);
        // The biome is sampled only if the actual parent-space camera chunk is loaded.
        // A flying ship does not create chunks merely to find the sky colour.
        var chunk = container != null && container.inBounds(cp) ? null
                : level.getChunkSource().getChunkNow(cp.x, cp.z);
        if (chunk != null) {
            int y = Math.clamp(pos.getY(), level.getMinBuildHeight(), level.getMaxBuildHeight()-1);
            var biome = chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(y),
                    QuartPos.fromBlock(pos.getZ())).value();
            sky = biome.getSkyColor();
            fog = biome.getFogColor();
        }
        if (!hasSky && end) fog = brightness(fog, .15);
        return forEnvironment(hasSky, sky, fog, level.getSunAngle(1), level.getRainLevel(1),
                level.getThunderLevel(1), dim.ambientLight(), eye);
    }

    static SceneLighting forEnvironment(boolean hasSky, int sky, int fog, double sunAngle, double rain, double thunder,
                                        double dimensionAmbient, Vector3d eye) {
        if (!hasSky) {
            return new SceneLighting(new CameraFrame.Background(false, fog, fog, fog,
                    Math.clamp(.18 + dimensionAmbient, .18, 1), 0, false), new Vector3d(eye));
        }
        // Vanilla starts sunrise in the east (+X), with the noon sun overhead.
        var direction = new Vector3d(-Math.sin(sunAngle), Math.cos(sunAngle), 0);
        var light = new Vector3d(eye).fma(1e8, direction);
        double day = Math.clamp(direction.y * 2 + .5, 0, 1);
        double wet = Math.clamp(rain, 0, 1), storm = Math.clamp(thunder, 0, 1);
        int horizon = brightness(fog, .13 + day*.87);
        int zenith = brightness(sky, .06 + day*.94);
        // Rain desaturates and thunder darkens both sky and terrain.
        horizon = blend(horizon, brightness(0x7d8792, .2 + .6*day), wet*.8);
        zenith = blend(zenith, brightness(0x838d9b, .2 + .6*day), wet*.8);
        horizon = brightness(horizon, 1 - storm*.65);
        zenith = brightness(zenith, 1 - storm*.65);
        double diffuse = .65*day*(1-.6*wet)*(1-.5*storm);
        double ambient = Math.clamp(.10 + .25*day*(1-.6*storm) + dimensionAmbient, 0, 1-diffuse);
        var bg = new CameraFrame.Background(false, zenith, horizon, brightness(horizon,.65),
                ambient, diffuse, wet < .8 && storm < .8);
        return new SceneLighting(bg, light);
    }

    private static int brightness(int rgb, double gain) {
        return (int)((rgb>>16&255)*gain)<<16 | (int)((rgb>>8&255)*gain)<<8 | (int)((rgb&255)*gain);
    }
    private static int blend(int a, int b, double t) {
        int result = 0;
        for (int shift=0;shift<=16;shift+=8) {
            int x = a>>shift&255, y = b>>shift&255;
            result |= Math.clamp((int)Math.round(x+(y-x)*t), 0,255)<<shift;
        }
        return result;
    }
}
