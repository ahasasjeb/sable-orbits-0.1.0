package lvjia.nadir.imaging.scene;

import dev.ryanhcode.sable.companion.math.Pose3d;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import lvjia.nadir.imaging.CameraFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.IdMapper;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.joml.Quaterniond;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

final class MeshEquivalenceTest {
    @Test void fullBlockCullingUsesTheLensInPlotSpace() {
        var pose = new Pose3d();
        pose.position().set(-27400, 193, 144300);
        pose.rotationPoint().set(32000000, 48, -32000000);
        pose.orientation().rotateXYZ(.6, .2, .7);
        pose.scale().set(1.25);
        var plot = new SceneView.Pose(pose);
        var at = new BlockPos(32000000, 48, -32000000);
        for (int face = 0; face < 6; face++) {
            var eye = plot.world(at.getX() + .5 + 130 * SectionFaces.DX[face],
                    at.getY() + .5 + 130 * SectionFaces.DY[face], at.getZ() + .5 + 130 * SectionFaces.DZ[face]);
            var view = new SceneView(eye, new Quaterniond(), 512, 512, 90);
            assertEquals(1 << face, FrozenVolume.facingEye(at, view.localEye(plot)));
        }
    }

    private static final SectionFaces.Tile[] TILES = {
            new SectionFaces.Tile(new BlockAppearance.Material(0x887766,1,false,0),1),
            new SectionFaces.Tile(new BlockAppearance.Material(0x387cce,.36f,false,0),1),
            new SectionFaces.Tile(new BlockAppearance.Material(0x887766,1,false,.6f),1),
            new SectionFaces.Tile(new BlockAppearance.Material(0x387cce,.36f,false,0),.875f),
            new SectionFaces.Tile(new BlockAppearance.Material(0x387cce,.36f,false,0),.25f,.875f)
    };

    @Test void activeLayerTraversalKeepsTheExactFaceRecordsAndOrder() {
        var optimized = new SectionFaces();
        var random = new Random(76);
        var mounted = new Pose3d();
        mounted.position().set(22,30,-80);
        mounted.rotationPoint().set(32000000,-32,-32000000);
        mounted.orientation().rotateXYZ(.7,.3,-.4);
        mounted.scale().set(1.25);
        var pose = new SceneView.Pose(mounted);
        var expected = new ArrayList<CameraFrame.Cube>();
        var actual = new ArrayList<CameraFrame.Cube>();
        for (int round=0; round<80; round++) {
            var reference = new LegacyMesher();
            // Sparse and widely separated layers, plus deliberately overwritten cells.
            int count = round * 43 % 2100;
            for (int j=0;j<count;j++) {
                int x=random.nextInt(16),y=random.nextInt(16),z=random.nextInt(16),face=random.nextInt(6);
                var tile = TILES[random.nextInt(TILES.length)];
                optimized.put(face,x,y,z,tile);
                reference.put(face,x,y,z,tile);
            }
            // Contiguous rectangles exercise greedy merging and its original ordering.
            for(int u=2;u<8;u++)for(int v=3;v<6;v++) {
                int layer=round%2==0?0:15;
                var tile=TILES[round%TILES.length];
                optimized.put(2,u,v,layer,tile);
                reference.put(2,u,v,layer,tile);
            }
            reference.flush(31999984,-48,-32000016,pose,expected);
            optimized.flush(31999984,-48,-32000016,pose,actual);
            assertEquals(expected,actual,"exact ordered records in fixture "+round);
            expected.clear();
            actual.clear();
            optimized.flush(0,0,0,pose,actual);
            assertTrue(actual.isEmpty(),"no stale active layers or tiles");
        }
    }

    @Test void localPaletteNeighborReadsAgreeWithGlobalSectionLookup() {
        var ids = new IdMapper<Integer>();
        for(int i=0;i<12;i++)ids.add(i);
        var random = new Random(206);
        var sections = new Long2ObjectOpenHashMap<PalettedContainer<Integer>>();
        // Real palette storage and negative/large coordinates, plus missing
        // neighbours on the outer boundary and one missing adjacent section.
        int cx=1_000_000,cy=-3,cz=-1_000_000;
        var coordinates = new ArrayList<int[]>();
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++) {
            if(dx==1&&dy==0&&dz==0)continue;
            var p=new PalettedContainer<>(ids,0,PalettedContainer.Strategy.SECTION_STATES);
            for(int i=0;i<4096;i++)p.set(i&15,i>>8,i>>4&15,random.nextInt(12));
            int[] at={cx+dx,cy+dy,cz+dz};
            sections.put(SectionPos.asLong(at[0],at[1],at[2]),p);
            coordinates.add(at);
        }
        for(int[] section:coordinates) {
            var palette=sections.get(SectionPos.asLong(section[0],section[1],section[2]));
            int sx=section[0]<<4,sy=section[1]<<4,sz=section[2]<<4;
            for(int i=0;i<4096;i++)for(int f=0;f<6;f++) {
                int nx=(i&15)+SectionFaces.DX[f],ny=(i>>8)+SectionFaces.DY[f],nz=(i>>4&15)+SectionFaces.DZ[f];
                int x=sx+nx,y=sy+ny,z=sz+nz;
                int expected=global(sections,x,y,z);
                boolean local=FrozenVolume.inSection(nx,ny,nz);
                assertEquals((x>>4)==section[0] && (y>>4)==section[1] && (z>>4)==section[2],local);
                int actual=local?palette.get(nx,ny,nz):global(sections,x,y,z);
                if(expected!=actual)fail("changed neighbour: "+x+","+y+","+z);
            }
        }
    }

    private static int global(Long2ObjectOpenHashMap<PalettedContainer<Integer>> sections,int x,int y,int z) {
        var p=sections.get(SectionPos.asLong(x>>4,y>>4,z>>4));
        return p==null?0:p.get(x&15,y&15,z&15);
    }

    /** Original full-slot traversal, independent of the active-layer mask. */
    private static final class LegacyMesher {
        private final SectionFaces.Tile[][] planes = new SectionFaces.Tile[6][4096];
        void put(int face,int x,int y,int z,SectionFaces.Tile tile) {
            int layer,u,v;
            if(face==0||face==2){layer=z;u=x;v=y;}
            else if(face==1||face==3){layer=x;u=z;v=y;}
            else{layer=y;u=x;v=z;}
            planes[face][layer*256+v*16+u]=tile;
        }
        void flush(int sx,int sy,int sz,SceneView.Pose pose,List<CameraFrame.Cube> out) {
            for(int face=0;face<6;face++) {
                var cells=planes[face];
                for(int i=0;i<4096;i++) {
                    var tile=cells[i];
                    if(tile==null)continue;
                    int layer=i>>8,u=i&15,v=i>>4&15,w=1,h=1;
                    while(u+w<16&&tile.equals(cells[i+w]))w++;
                    if(face>=4||(tile.lower()==0&&tile.height()==1)){
                        more:while(v+h<16){
                            for(int j=0;j<w;j++)if(!tile.equals(cells[i+h*16+j]))break more;
                            h++;
                        }
                    }
                    for(int j=0;j<h;j++)Arrays.fill(cells,i+j*16,i+j*16+w,null);
                    double ht=face<4?h-1+tile.height()-tile.lower():tile.height();
                    double x,y,z,hx,hy,hz;
                    if(face==0||face==2){
                        x=sx+u+w*.5;y=sy+v+tile.lower()+ht*.5;z=sz+layer+.5;
                        hx=w*.5;hy=ht*.5;hz=.5;
                    }else if(face==1||face==3){
                        x=sx+layer+.5;y=sy+v+tile.lower()+ht*.5;z=sz+u+w*.5;
                        hx=.5;hy=ht*.5;hz=w*.5;
                    }else{
                        x=sx+u+w*.5;y=sy+layer+ht*.5;z=sz+v+h*.5;
                        hx=w*.5;hy=ht*.5;hz=h*.5;
                    }
                    var m=tile.material();
                    out.add(new CameraFrame.Cube(pose.world(x,y,z),pose.rotation,pose.half(hx,hy,hz),
                            -1,m.color(),m.luminous(),m.opacity(),1<<face,m.thermal()));
                }
            }
        }
    }
}
