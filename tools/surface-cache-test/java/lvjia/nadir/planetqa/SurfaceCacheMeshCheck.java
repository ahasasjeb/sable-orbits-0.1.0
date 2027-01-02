package lvjia.nadir.planetqa;

import com.mojang.blaze3d.vertex.*;
import com.sun.management.ThreadMXBean;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.lwjgl.system.MemoryUtil;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
/** Optional benchmark: real, resource-baked, six-face block meshes in a controlled region. */
public final class SurfaceCacheMeshCheck {
    static boolean done;
    static final BlockPos CENTER = new BlockPos(8,24,8);
    static final ThreadMXBean MX = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    static final class Patch implements BlockAndTintGetter, SurfaceFrame.View {
        final SurfaceFrame frame;
        final BlockState[] cells = new BlockState[512];
        final ArrayList<BlockPos> rendered = new ArrayList<>();
        Patch(SurfaceFrame frame) {
            this.frame = frame;
            BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState(), stone = Blocks.STONE.defaultBlockState(), dirt = Blocks.DIRT.defaultBlockState();
            BlockState[] surface = {grass, grass, grass, stone, grass, stone, dirt, grass, Blocks.DIRT_PATH.defaultBlockState()};
            BlockState air = Blocks.AIR.defaultBlockState();
            BlockState[] plants = {air, Blocks.DANDELION.defaultBlockState(), air, Blocks.OAK_SLAB.defaultBlockState(),
                    Blocks.SHORT_GRASS.defaultBlockState(), air, Blocks.OAK_STAIRS.defaultBlockState(), air,
                    Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS,3), air, Blocks.FERN.defaultBlockState(),
                    air, air, Blocks.OAK_TRAPDOOR.defaultBlockState(), air, air};
            for (int h=0;h<2;h++) for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
                int n=h*256+16*z+x;
                cells[n]=h==0 ? surface[(7*x+3*z)%surface.length] : plants[(x+3*z)%plants.length];
                if(!cells[n].isAir()) rendered.add(frame.offset(CENTER,x-8,h,z-8));
            }
        }
        @Override public SurfaceFrame sableOrbits$surfaceFrame(BlockPos pos) {return frame;}
        @Override public BlockState getBlockState(BlockPos p) {
            int x=p.getX()-CENTER.getX(), y=p.getY()-CENTER.getY(), z=p.getZ()-CENTER.getZ();
            int h=SurfaceFrame.component(frame.up,x,y,z), u=8+SurfaceFrame.component(frame.east,x,y,z), v=8+SurfaceFrame.component(frame.south,x,y,z);
            return h>=0 && h<2 && u>=0 && u<16 && v>=0 && v<16 ? cells[h*256+16*v+u] : Blocks.AIR.defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos p) {return getBlockState(p).getFluidState();}
        @Override public BlockEntity getBlockEntity(BlockPos p) {return null;}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public int getBlockTint(BlockPos p,ColorResolver resolver){return 0x8dbb62;}
        @Override public float getShade(Direction d, boolean shade) {return !shade?1 : switch(d){case UP -> 1;case DOWN -> .5f;case EAST, WEST -> .6f;default -> .8f;};}
        @Override public LevelLightEngine getLightEngine(){throw new IllegalStateException("fixture uses explicit light");}
        @Override public int getBrightness(LightLayer light,BlockPos p){return light==LightLayer.SKY?15:0;}
        @Override public int getRawBrightness(BlockPos p,int darken){return 15-darken;}
    }
    static final int CAP=512*1024;
    static void mesh(Minecraft mc,Patch patch,ByteBufferBuilder store, MessageDigest digest) {
        var renderer=mc.getBlockRenderer();
        var rng=RandomSource.create(1156);
        var stack=new PoseStack();
        // Match the production chunk-compiler's per-block model/layer/lighting path. One buffer is enough to record each emitted vertex in order.
        var buffer=new BufferBuilder(store,VertexFormat.Mode.QUADS,DefaultVertexFormat.BLOCK);
        ModelBlockRenderer.enableCaching();
        try {
            for (var p:patch.rendered) {
                var state=patch.getBlockState(p);
                var model=renderer.getBlockModel(state);
                var data=model.getModelData(patch,p,state,ModelData.EMPTY);
                rng.setSeed(state.getSeed(p));
                for(RenderType layer:model.getRenderTypes(state,rng,data)) {
                    stack.pushPose();
                    stack.translate(p.getX(),p.getY(),p.getZ());
                    renderer.renderBatched(state,p,patch,stack,buffer,true,rng,data,layer);
                    stack.popPose();
                }
            }
        } finally {ModelBlockRenderer.clearCache();}
        try(var mesh=buffer.buildOrThrow()) {
            if (digest!=null) {
                var vertices=mesh.vertexBuffer();
                if(vertices.remaining()>CAP)throw new AssertionError("uninitialised padding beyond reservation");
                digest.update(vertices); // includes stable zero padding and every byte of the block vertex format
                System.out.printf(Locale.ROOT,"SURFACE_MESH_GEOMETRY face=%s blocks=%d vertices=%d sha256=%s%n",
                        patch.frame,patch.rendered.size(),mesh.drawState().vertexCount(),HexFormat.of().formatHex(digest.digest()));
            }
        }
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if (done || !Boolean.getBoolean("nadir.surfaceCacheBench")) return;
        var mc=Minecraft.getInstance();
        if(!(mc.screen instanceof TitleScreen) || mc.getOverlay()!=null)return;
        done=true;
        try(var store=new ByteBufferBuilder(CAP)) {
            // BLOCK has one byte of unused padding per vertex. Initialize backing storage before the first upload-free mesh.
            MemoryUtil.memSet(store.reserve(CAP),0,CAP);
            try(var clear=store.build()) {}
            var digest=MessageDigest.getInstance("SHA-256");
            var faces=Arrays.stream(SurfaceFrame.values()).map(Patch::new).toList();
            for(var f:faces) mesh(mc,f,store,digest);
            // Let both the flat and radial paths finish tiered compilation before sampling.
            int repeats=4;
            for(int w=-48;w<12;w++)for(int j=0;j<2;j++){
                var p=faces.get((w+j&1)==0?SurfaceFrame.RIGHT.ordinal():SurfaceFrame.TOP.ordinal());
                long start=System.nanoTime(), alloc=MX.getCurrentThreadAllocatedBytes();for(int i=0;i<repeats;i++)mesh(mc,p,store,null);
                long elapsed=System.nanoTime()-start, bytes=MX.getCurrentThreadAllocatedBytes()-alloc;
                if(w>=0)System.out.printf(Locale.ROOT,"SURFACE_MESH_TIME face=%s rep=%d us=%.2f bytes=%d%n",p.frame,w,elapsed/(1e3*repeats),bytes/repeats);
            }
            Files.writeString(Path.of("surface-cache-mesh-pass.txt"), "PASS\n");
            System.out.println("SURFACE_MESH_PASS");
        } catch(Throwable problem){problem.printStackTrace();System.out.println("SURFACE_MESH_FAIL "+problem);}
        mc.stop();
    }
}
