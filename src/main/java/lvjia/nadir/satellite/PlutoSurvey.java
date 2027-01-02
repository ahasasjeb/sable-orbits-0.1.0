package lvjia.nadir.satellite;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Two powered, continuous great-circle ground tracks in Pluto's rotating chart.
 * Only measured angular travel counts. Outputs requested velocity, never position. */
final class PlutoSurvey {
    static final int SIZE=192, FOV=34, CADENCE=80;
    static final double SPEED=4.2;
    private static final double TAU=2*Math.PI, STEP=Math.toRadians(14);
    private final Vector3d seam=new Vector3d(), one=new Vector3d(), two=new Vector3d();
    private final Vector3d lastView=new Vector3d(), radial=new Vector3d(), side=new Vector3d();
    private int pass, frames;
    private double arc, previous, projectedSpeed;
    private long lastShot=Long.MIN_VALUE;
    private boolean done;

    PlutoSurvey(Vector3dc initial) {
        // Start the common node on the nearest chart axis. The two remaining
        // axes give distinct, perpendicular rings, including all six faces.
        double x=Math.abs(initial.x()), y=Math.abs(initial.y()), z=Math.abs(initial.z());
        if (x>=y && x>=z) {
            seam.set(Math.copySign(1,initial.x()),0,0); one.set(0,1,0); two.set(0,0,1);
        } else if (y>=z) {
            seam.set(0,Math.copySign(1,initial.y()),0); one.set(1,0,0); two.set(0,0,1);
        } else {
            seam.set(0,0,Math.copySign(1,initial.z())); one.set(1,0,0); two.set(0,1,0);
        }
    }

    void velocity(Vector3dc pos, Vector3dc velocity, double radius, Vector3d out) {
        double n=pos.length();
        if (!(n>0)) { out.zero(); return; }
        radial.set(pos).div(n);
        if (pass==0 || done) {
            double cos=Math.clamp(radial.dot(seam),-1,1);
            double angle=Math.acos(cos);
            side.set(seam).fma(-cos,radial);
            out.set(radial).mul(Math.clamp(.9*(radius-n),-3,4));
            // Always gain the exterior clearance before turning. The initial
            // node is the nearest signed axis (<55 degrees); no diameter chords.
            if (n>radius-2 && side.lengthSquared()>1e-10)
                out.add(side.normalize(Math.min(SPEED,angle*radius*.8)));
            if (!done && Math.abs(n-radius)<1 && angle<.018 && velocity.length()<1.5) {
                pass=1; previous=Math.atan2(pos.dot(one),pos.dot(seam)); arc=0;
            }
            return;
        }
        Vector3dc along=pass==1?one:two, normal=pass==1?two:one;
        double x=pos.dot(seam), y=pos.dot(along), rho=Math.hypot(x,y);
        if (rho<1) { out.set(radial).mul(2); return; }
        double theta=Math.atan2(y,x), delta=Math.IEEEremainder(theta-previous,TAU);
        previous=theta;
        // A discontinuity isn't traversal. Every normal native substep is tiny.
        if (Math.abs(delta)<.3) arc=Math.max(0,arc+delta);
        double c=x/rho,s=y/rho;
        side.set(seam).mul(-s).fma(c,along);
        projectedSpeed=side.dot(velocity);
        double correction=Math.clamp((radius-rho)*.9,-2,2);
        out.set(side).mul(SPEED).fma(correction*c,seam).fma(correction*s,along)
                .fma(Math.clamp(-pos.dot(normal)*.9,-2,2),normal);
        if (arc>=TAU) {
            if (pass==1) { pass=2; arc=0; previous=Math.atan2(pos.dot(two),x); }
            else { done=true; }
        }
    }

    int pass() { return pass; }
    int frames() { return frames; }
    boolean done() { return done; }
    double degrees() { return Math.min(360,Math.toDegrees(arc)); }
    boolean due(long tick, Vector3dc view, double alignment) {
        if (pass==0 || done || projectedSpeed<SPEED*.68 || alignment<.998 || frames>=64) return false;
        if (lastShot==Long.MIN_VALUE) return true;
        return tick>=lastShot+CADENCE && view.dot(lastView)<Math.cos(STEP);
    }
    void exposed(long tick, Vector3dc view) { frames++; lastShot=tick; lastView.set(view); }
}
