package dev.physicalcamera;

import java.util.Arrays;
import java.util.Comparator;

final class ZoomCamFit {
    private static final int[] MOVING = {2,10,15,20,24,26};
    private static final double[] FIELDS = {0,5,10,15,20,21.5};
    private record Vertex(double[] position,double score) {}

    static double cost(double[] reference, double target, double[] offsets) {
        double[] gaps = reference.clone();
        double penalty = 0;
        for (int i=0; i<offsets.length; i++) {
            int j = MOVING[i];
            gaps[j] += offsets[i];
            if (gaps[j]<.40) penalty += 3000*Math.pow(.40-gaps[j],2)+20;
            penalty += .018*offsets[i]*offsets[i];
        }
        if (penalty > 15) return penalty+20;
        var layout = Z24120Prescription.fromGaps(gaps,Double.POSITIVE_INFINITY,4);
        double focalError = (layout.focal()-target)/target;
        double loss = penalty + 40000*focalError*focalError;
        var field = new PhysicalZoomImaging.Aim(layout.surfaces(550),layout.sensorZ());
        for (double height : FIELDS) {
            if (!field.centre(-height)) return loss+100;
            var chief=field.finish();
            if (chief == null) return loss+100;
            int count=0;
            double x=0,y=0,r2=0;
            for (int i=0; i<24; i++) {
                double angle=i*2.399963229728653;
                double radius=Math.sqrt((i+.5)/24)*layout.stopRadius()*.96;
                if (!field.pupil(radius*Math.cos(angle),radius*Math.sin(angle))) continue;
                var ray=field.finish();
                if (ray==null) continue;
                double dx=(ray.ax()-chief.ax())*target*100,dy=ray.ay()*target*100;
                x+=dx;y+=dy;r2+=dx*dx+dy*dy;count++;
            }
            if (count<12) loss+=2+2*(12-count);
            if (count!=0) loss+=(r2-(x*x+y*y)/count)/count/FIELDS.length;
        }
        return loss;
    }

    private static Vertex evaluate(double[] reference, double target, double[] offsets) {
        return new Vertex(offsets,cost(reference,target,offsets));
    }

    static Vertex solve(double[] reference, double target, double[] initial) {
        int n=initial.length;
        Vertex[] simplex=new Vertex[n+1];
        simplex[0]=evaluate(reference,target,initial);
        for(int i=0;i<n;i++) {
            var row=initial.clone();
            row[i]+=.3;
            simplex[i+1]=evaluate(reference,target,row);
        }
        for(int iter=0;iter<550;iter++) {
            Arrays.sort(simplex,Comparator.comparingDouble(Vertex::score));
            var worst=simplex[n];
            if (worst.score-simplex[0].score<1e-8) return simplex[0];
            var center=new double[n];
            for (int i=0;i<n;i++) for(int j=0;j<n;j++) center[j]+=simplex[i].position[j]/n;
            var reflected=evaluate(reference,target,project(center,worst.position,-1));
            if (reflected.score<simplex[0].score) {
                var extended=evaluate(reference,target,project(center,worst.position,-2));
                simplex[n]=extended.score<reflected.score?extended:reflected;
            } else if (reflected.score<simplex[n-1].score) {
                simplex[n]=reflected;
            } else {
                var contracted=evaluate(reference,target,project(center,worst.position,reflected.score<worst.score?-.5:.5));
                if (contracted.score<Math.min(reflected.score,worst.score)) simplex[n]=contracted;
                else for(int i=1;i<=n;i++) simplex[i]=evaluate(reference,target,project(simplex[0].position,simplex[i].position,.5));
            }
        }
        return Arrays.stream(simplex).min(Comparator.comparingDouble(Vertex::score)).orElseThrow();
    }

    private static double[] project(double[] from, double[] towards, double fraction) {
        var result=new double[from.length];
        for(int i=0;i<result.length;i++) result[i]=from[i]+fraction*(towards[i]-from[i]);
        return result;
    }

    public static void main(String[] args) {
        double[] previous = new double[MOVING.length];
        for(double mark : new double[]{28,35,45,55,67,80,95,108}) {
            double[] reference=Z24120Prescription.zoomGaps(mark);
            double target=Z24120Prescription.fromGaps(reference,Double.POSITIVE_INFINITY,4).focal();
            var initial=solve(reference,target,new double[MOVING.length]);
            var continued=solve(reference,target,previous);
            var best=initial.score<continued.score?initial:continued;
            previous=best.position;
            System.out.printf("%3.0f %.3f -> %.3f %s%n",mark,cost(reference,target,new double[MOVING.length]),
                    best.score,Arrays.toString(best.position));
        }
    }
}
