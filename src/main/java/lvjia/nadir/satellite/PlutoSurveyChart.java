package lvjia.nadir.satellite;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.imaging.SatelliteCamera;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.Direction;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Project finite cooperative berth labels onto one admitted exposure, from
 * chart geometry, not the presence, material or depth of any world block. */
final class PlutoSurveyChart {
    private PlutoSurveyChart() {}
    private static final int[] COARSE={-6,0,6};
    static List<Map<String,Object>> reticles(ServerSubLevel planet, ServerSubLevel ship, int half, double fov,
                                             Direction fineFace, int u0, int v0) {
        var view=ship.logicalPose().orientation();
        var rotation=planet.logicalPose().orientation();
        var eye=SatelliteCamera.eye(ship);
        var origin=Celestial.center(planet,planet.logicalPose()).sub(eye);
        var viewer=rotation.transformInverse(new Vector3d(origin).negate());
        double focal=PlutoSurvey.SIZE*.5/Math.tan(Math.toRadians(fov*.5)), plane=half+.5;
        var result=new ArrayList<Map<String,Object>>();
        var cell=new Vector3d();
        for (var face:Direction.values()) {
            if (fineFace!=null && face!=fineFace) continue;
            var normal=new Vector3d(face.getStepX(),face.getStepY(),face.getStepZ());
            if (viewer.dot(normal)-plane<2) continue; // never label a back face or tangent silhouette
            int count=fineFace==null?3:9;
            for (int i=0;i<count;i++) for (int j=0;j<count;j++) {
                int u=fineFace==null?COARSE[i]:u0+i-4,v=fineFace==null?COARSE[j]:v0+j-4;
                if (Math.abs(u)>PlutoBerth.LIMIT || Math.abs(v)>PlutoBerth.LIMIT) continue;
                cell.set(normal).mul(plane);
                if (face.getAxis()==Direction.Axis.X) cell.z+=u; else cell.x+=u;
                if (face.getAxis()==Direction.Axis.Y) cell.z+=v; else cell.y+=v;
                double separation=viewer.distance(cell);
                if ((viewer.dot(normal)-plane)/separation<.5) continue;
                rotation.transform(cell); view.transformInverse(cell.add(origin));
                if (cell.z>=-1) continue;
                double scale=focal/-cell.z, x=PlutoSurvey.SIZE*.5+cell.x*scale,y=PlutoSurvey.SIZE*.5-cell.y*scale;
                double radius=scale*(fineFace==null?5.8:1.35);
                if (x+radius<0 || x-radius>=PlutoSurvey.SIZE || y+radius<0 || y-radius>=PlutoSurvey.SIZE) continue;
                result.add(Map.of("face",face.getName(),"u",u,"v",v,"x",x,"y",y,"radius",radius));
            }
        }
        return result;
    }
}
