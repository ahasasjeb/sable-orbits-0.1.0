package lvjia.nadir.universe;

import org.joml.Vector3d;

/** Continuous translation of an oriented box through a stationary AABB. All 15 separating axes
 * constrain the SAME interval; endpoint overlap or a ray through the centre misses thin blocks. */
final class SweptBoxes {
    private final Vector3d[] axes = new Vector3d[15];
    private final double[] projectedHalf = new double[15], projectedTravel = new double[15];
    private final Vector3d normal = new Vector3d();
    private double enter, exit, penetration;

    SweptBoxes() { for (int i=0; i<axes.length; i++) axes[i] = new Vector3d(); }

    void frame(Vector3d x, Vector3d y, Vector3d z, Vector3d travel) {
        axes[0].set(1,0,0); axes[1].set(0,1,0); axes[2].set(0,0,1);
        y.cross(z,axes[3]); z.cross(x,axes[4]); x.cross(y,axes[5]);
        for (int i=0; i<3; i++) {
            axes[i].cross(x,axes[6+i*3]); axes[i].cross(y,axes[7+i*3]); axes[i].cross(z,axes[8+i*3]);
        }
        for (int i=0; i<axes.length; i++) {
            var axis = axes[i];
            if (axis.lengthSquared() < 1e-22) { axis.zero(); projectedHalf[i]=0; projectedTravel[i]=0; continue; }
            axis.normalize();
            projectedHalf[i] = Math.abs(axis.dot(x)) + Math.abs(axis.dot(y)) + Math.abs(axis.dot(z));
            projectedTravel[i] = axis.dot(travel);
        }
    }

    double hit(double x, double y, double z, double hx, double hy, double hz, double earliest, Vector3d out) {
        enter = Double.NEGATIVE_INFINITY; exit = earliest; penetration = Double.POSITIVE_INFINITY;
        int face = -1, overlapFace = -1;
        double sign = 0, overlapSign = 0;
        for (int i=0; i<axes.length; i++) {
            var a = axes[i];
            if (projectedHalf[i] == 0 && a.lengthSquared() == 0) continue;
            double c = a.dot(x,y,z);
            double r = projectedHalf[i] + Math.abs(a.x)*hx + Math.abs(a.y)*hy + Math.abs(a.z)*hz;
            double gap = r - Math.abs(c), d = projectedTravel[i];
            if (gap < penetration) { penetration=gap; overlapFace=i; overlapSign=Math.copySign(1,c); }
            if (Math.abs(d) < 1e-14) {
                if (gap <= 1e-10) return Double.POSITIVE_INFINITY; // sliding along a face is not an impact
                continue;
            }
            double a0 = (-r-c)/d, a1=(r-c)/d;
            double t0 = Math.min(a0,a1), t1=Math.max(a0,a1);
            if (t0 > enter) { enter=t0; face=i; sign=-Math.copySign(1,d); }
            exit=Math.min(exit,t1);
            if (enter > exit || exit < 0) return Double.POSITIVE_INFINITY;
        }
        if (enter < 0) {
            if (overlapFace < 0 || overlapSign*projectedTravel[overlapFace] >= -1e-12)
                return Double.POSITIVE_INFINITY; // leave existing or receding contacts to Rapier
            normal.set(axes[overlapFace]).mul(overlapSign); enter=0;
        } else if (face >= 0) normal.set(axes[face]).mul(sign);
        else return Double.POSITIVE_INFINITY;
        out.set(normal);
        return enter;
    }
}
