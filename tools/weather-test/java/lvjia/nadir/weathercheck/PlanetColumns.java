package lvjia.nadir.weathercheck;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.*;
import lvjia.nadir.world.weather.PlanetWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.joml.Vector3d;

import java.util.EnumMap;
import java.util.List;
import java.util.UUID;

import static lvjia.nadir.universe.Celestial.*;
import static lvjia.nadir.world.weather.PlanetWeather.Precipitation.*;
import static lvjia.nadir.weathercheck.WeatherCommands.check;

final class PlanetColumns {
    private static final EnumMap<Celestial, List<CloudLayer.View>> CLEAR_DECKS = new EnumMap<>(Celestial.class);
    private static final Celestial[] VISIT = {EARTH, MOON, MERCURY, MARS, PLUTO, TITAN, VENUS, JUPITER, SATURN, URANUS, NEPTUNE};

    private static ServerSubLevel body(ServerLevel level, Celestial type) {
        var container = SubLevelContainer.getContainer(level);
        var result = Nadir.system(level, container).find(container, type);
        check(result != null, "Missing persistent body " + type);
        return result;
    }

    static void prepare(ServerLevel level) {
        var earth = body(level, EARTH);
        var center = earth.getPlot().getCenterBlock();
        var registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        var warm = registry.getHolderOrThrow(Biomes.PLAINS);
        var cold = registry.getHolderOrThrow(Biomes.SNOWY_PLAINS);
        var dry = registry.getHolderOrThrow(Biomes.DESERT);
        var sampler = level.getChunkSource().randomState().sampler();
        // Seed-independent observer stations: populate real 4x4x4 biome palettes in the current plot only.
        for (var holder : earth.getPlot().getLoadedChunks()) {
            var chunk = holder.getChunk();
            for (int i = 0; i < chunk.getSectionsCount(); i++) {
                var section = chunk.getSection(i);
                var before = section.getBiomes();
                section.fillBiomesFromNoise((x, y, z, ignored) -> {
                    int a = QuartPos.toBlock(x) - center.getX(), b = QuartPos.toBlock(y) - center.getY(), c = QuartPos.toBlock(z) - center.getZ();
                    if ((Math.abs(a) < 12 ? 1 : 0) + (Math.abs(b) < 12 ? 1 : 0) + (Math.abs(c) < 12 ? 1 : 0) >= 2) {
                        return switch (SurfaceFrame.at(a,b,c).up) {
                            case EAST, SOUTH -> warm;
                            case WEST, UP -> cold;
                            case DOWN, NORTH -> dry;
                        };
                    }
                    return before.get(x & 3, y & 3, z & 3);
                }, sampler, chunk.getPos().x*4, chunk.getSectionYFromSectionIndex(i)*4, chunk.getPos().z*4);
            }
        }
        for (var frame : SurfaceFrame.values()) {
            var pad = center.relative(frame.up, EARTH.width()/2);
            for (int a=-2;a<=2;a++) for (int b=-2;b<=2;b++) {
                var column = pad.relative(frame.east, a).relative(frame.south, b);
                level.setBlock(column, Blocks.STONE.defaultBlockState(), 18);
                for (int h=1;h<=22;h++) level.setBlock(column.relative(frame.up, h), Blocks.AIR.defaultBlockState(), 18);
            }
        }
    }

    private static Vector3d world(ServerSubLevel body, BlockPos local) {
        return body.logicalPose().transformPosition(new Vector3d(local.getX()+.5,local.getY()+.5,local.getZ()+.5));
    }

    static void sample(ServerLevel level, boolean rain, boolean storm) {
        var earth = body(level, EARTH);
        for (var frame : SurfaceFrame.values()) {
            var p = earth.getPlot().getCenterBlock().relative(frame.up, EARTH.width()/2+2);
            var w = world(earth,p);
            var atlas = PlanetAtlas.near(level,w.x,w.y,w.z);
            check(atlas != null && atlas.body()==earth, "World frame did not resolve Earth/"+frame);
            var expected = !rain ? NONE : switch (frame.up) {
                case EAST, SOUTH -> RAIN;
                case WEST, UP -> SNOW;
                case DOWN, NORTH -> NONE;
            };
            var result = PlanetWeather.at(level,atlas,1);
            check(result.precipitation()==expected && (result.intensity()>0)==(expected!=NONE), "Exposed "+frame+" expected "+expected+" got "+result);
            check((result.thunder()>0)==(storm && expected!=NONE), "Earth thunder in unsupported biome: "+frame);
            var observer = FakePlayerFactory.get(level, new GameProfile(new UUID(121L,frame.ordinal()), "observer"+frame.ordinal()));
            observer.setPos(w.x,w.y,w.z);
            check(observer.isInWaterOrRain()==(expected==RAIN) && level.isRainingAt(p)==(expected==RAIN), "Player or plot wetness "+frame+" "+result);
            var roof = p.relative(frame.up,4);
            for (int a=-2;a<=2;a++) for (int b=-2;b<=2;b++) level.setBlock(roof.relative(frame.east,a).relative(frame.south,b),Blocks.GLASS.defaultBlockState(),18);
            check(PlanetWeather.at(level,atlas,1).intensity()==0 && !observer.isInWaterOrRain() && !level.isRainingAt(p), "Glass roof leaked on "+frame);
            for (int a=-2;a<=2;a++) for (int b=-2;b<=2;b++) level.setBlock(roof.relative(frame.east,a).relative(frame.south,b),Blocks.AIR.defaultBlockState(),18);
            if (rain && !storm && frame == SurfaceFrame.RIGHT) MovingRoof.verify(level,atlas,w);
        }
        if (rain && !storm) naturalSites(level,earth);
        for (var type : VISIT) {
            if (type==EARTH) continue;
            var body = body(level,type);
            var p = body.getPlot().getCenterBlock().above(type.width()/2 + 1);
            var w = world(body,p);
            var atlas = PlanetAtlas.near(level,w.x,w.y,w.z);
            check(atlas!=null && atlas.body()==body,"Missed body "+type);
            var s = PlanetWeather.at(level,atlas,1);
            boolean permanent = type==VENUS || Atmosphere.giant(type);
            check(s.permanentClouds()==permanent, "Permanent climate changed: "+type+" "+s);
            check((s.precipitation()!=NONE)==(rain && type==TITAN) && (s.intensity()>0)==(rain && type==TITAN),"Unsupported precipitation: "+type+" "+s);
            if (type==TITAN && rain) check(s.precipitation()==METHANE,"Titan made water");
            check(!level.isRainingAt(p) && !level.isRainingAt(BlockPos.containing(w.x,w.y,w.z)), "Non-Earth counts as water rain: "+type);
            check((s.thunder()>0)==(storm && Atmosphere.giant(type)),"Wrong storm: "+type+" "+s);
            int lit = 0;
            for (long t=level.getGameTime(); t<level.getGameTime()+1200; t++) {
                float flash = s.thunder()*PlanetWeather.flash(type,Direction.UP,t);
                check(flash>=0 && flash<=1,"Unbounded flash: "+type);
                if (flash>0) lit++;
            }
            check(lit<120 && (lit>0)==(storm && Atmosphere.giant(type)),"No/disallowed/unbounded flash cadence: "+type+" count="+lit);
            if (Atmosphere.giant(type)) {
                var deep = new Vector3d(0,type.solidRadius()+1,0);
                check(PlanetWeather.atLocal(level,atlas,deep,1).thunder()==0,"Storm inside deep giant interior: "+type);
            }
            if (permanent) {
                // Fix pose/phase as at a camera exposure: weather should not replace these shared optical layers.
                var decks = CloudLayer.visible(type,true,new Vector3d(0,type.width(),0),1234);
                check(!decks.isEmpty() && decks.stream().anyMatch(d -> d.opacity() >= .9f), "No persistent thick deck on "+type);
                var before = CLEAR_DECKS.putIfAbsent(type, decks);
                check(before==null || decks.equals(before), "Permanent camera cloud deck changed with command: "+type);
            }
            if (storm && (type==MOON || type==MARS)) verifyDryDaylight(level,body);
        }
        if (storm) {
            for (var type : new Celestial[]{EARTH,VENUS,MARS}) ShutterChecks.expose(level,body(level,type),type);
            var p=earth.getPlot().getCenterBlock().east(EARTH.width()/2+2);
            var w=world(earth,p);
            var at=PlanetAtlas.near(level,w.x,w.y,w.z);
            int loadedBefore=level.getChunkSource().getLoadedChunksCount();
            for(int i=0;i<128;i++) PlanetWeather.at(level,at,1);
            long start=System.nanoTime();
            int observed=0;
            for(int i=0;i<512;i++) if(PlanetWeather.at(level,at,1).precipitation()==RAIN) observed++;
            double us=(System.nanoTime()-start)/512_000.0;
            check(observed==512 && level.getChunkSource().getLoadedChunksCount()==loadedBefore,"Rain probes changed the world");
            LogUtils.getLogger().info("WEATHER_PROBE samples=512 usPerWarmColumn={} loadedBeforeAndAfter={}",us,loadedBefore);
        }
        check(PlanetWeather.at(level,null,1).intensity()==0 && !level.isRainingAt(new BlockPos(178912,149,-193747)), "Deep space caught rain");
        int loaded=level.getChunkSource().getLoadedChunksCount();
        for (int i=0;i<128;i++) check(!level.isRainingAt(new BlockPos(952345+32*i,127,123456)),"Vacuum got water rain");
        check(level.getChunkSource().getLoadedChunksCount()==loaded,"Weather lookup generated chunks");
        LogUtils.getLogger().info("WEATHER_SURFACES faces=6 players=6 bodies={} rain={} thunder={}",VISIT.length,rain,storm);
    }

    private static void naturalSites(ServerLevel level,ServerSubLevel earth) {
        var center=earth.getPlot().getCenterBlock();
        var biomes=new java.util.HashSet<String>();
        int tested=0;
        for (var f : SurfaceFrame.values()) for (int a : new int[]{-29,31}) for (int b : new int[]{-27,33}) {
            var top=center.relative(f.up,EARTH.width()/2+21).relative(f.east,a).relative(f.south,b);
            var ground=PlanetTravel.top(level,top,f.up,61);
            if (ground==null) continue;
            // These positions were neither re-biomed nor edited by the six centre stations.
            var holder=level.getBiome(ground);
            var player=ground.relative(f.up,1);
            var p=player.subtract(center);
            var kind=holder.value().getPrecipitationAt(EarthTerrain.climatePosition(f.up,p.getX(),p.getY(),p.getZ()));
            var w=world(earth,player);
            var here=PlanetAtlas.near(level,w.x,w.y,w.z);
            check(here!=null,"Natural site above atmosphere: "+ground);
            var observed=PlanetWeather.at(level,here,1).precipitation();
            check(observed.name().equals(kind.name()),"Natural biome at "+f+" "+holder+" should give "+kind+", got "+observed);
            biomes.add(holder.unwrapKey().orElseThrow().location().toString());
            tested++;
        }
        check(tested>=12 && !biomes.contains("minecraft:the_void"),"Did not test genuine generated biomes");
        LogUtils.getLogger().info("WEATHER_NATURAL sites={} biomes={}",tested,biomes);
    }

    private static void verifyDryDaylight(ServerLevel level,ServerSubLevel body) {
        var center = body.getPlot().getCenterBlock();
        for (var face:Direction.values()) {
            var p=center.relative(face,2);
            int wet=PlanetDaylight.skyDarken(level,p);
            boolean stormDay=PlanetDaylight.isDay(level,p);
            // Same instant and same physical pose: isolate the global weather fields from planetary rotation.
            float rain=level.getRainLevel(1), thunder=level.getThunderLevel(1);
            level.setRainLevel(0);level.setThunderLevel(0);
            int dry=PlanetDaylight.skyDarken(level,p);
            boolean clearDay=PlanetDaylight.isDay(level,p);
            level.setRainLevel(rain);level.setThunderLevel(thunder);
            check(dry==wet && stormDay==clearDay,"Airless plot daylight leaked storm: "+face+" "+wet+"/"+dry);
        }
    }
}
