import com.soumyajit.compilium.caie.*;
import com.soumyajit.compilium.config.PerformanceProfile;
import com.soumyajit.compilium.diagnostics.*;
import java.util.*;
import java.lang.management.ManagementFactory;

/** Standalone Java 17 comparison against either production archive. */
public class EquilibriumLab {
    static volatile double sink;
    static final long STEP = 2_000_000_000L;
    static final String[] CASES = {"stationary","moving","cpu","gpu","mixed","changing","insufficient","contaminated","gain"};
    static class Action implements AdaptiveController.Action {
        boolean on;
        int applies, rolls;
        public String id() { return "probe"; }
        public boolean permitted() { return true; }
        public double qualityCost() { return 0; }
        public boolean apply() { applies++; return on = true; }
        public void rollback() { rolls++; on = false; }
    }
    static void replay(String name, boolean print, boolean live) {
        Action a = new Action();
        var c = new AdaptiveController(List.of(a),1000.0/150,PerformanceProfile.AGGRESSIVE);
        if(live) c.enableLivePolicy();
        c.setSettlingNanos(STEP);
        var safety = new CaieSafetySupervisor();
        int[] phases = new int[6];
        int accepted=0, violations=0, incidents=0;
        long cost=0;
        WorkloadClassifier.Kind kind=null;
        for(int i=0;i<150;i++) {
            long now=(i+1)*STEP;
            boolean before=a.on, wasTripped=safety.isTripped();
            phases[wasTripped ? 5 : c.state().ordinal()] += 2;
            double ms=name.equals("stationary") ? 6 : name.equals("gain") && before ? 11 : 16;
            boolean enough=!name.equals("insufficient"), mixed=name.equals("mixed");
            double gpu=name.equals("cpu") ? 2 : Math.min(ms,15);
            var signals=new WorkloadClassifier.RichSignals(enough,ms,1000.0/150,0,gpu,true,false,false,
                    0,mixed?180:0,mixed?120:0,.4,0,true,null);
            var w=new AdaptiveController.Window(name.equals("changing") ? "c"+(i/3%2) : "scene",
                    ms,enough?100:10,now-STEP,now,false,name.equals("contaminated") && before,false,false,
                    name.equals("moving")?.5:1);
            long start=System.nanoTime();
            kind=WorkloadClassifier.classify(signals).kind();
            c.setBottleneck(kind);
            if (!wasTripped) c.tick(w,now);
            if (before!=a.on && !safety.observeActionTransition(now)) { incidents++; c.disable(now); }
            cost+=System.nanoTime()-start;
            if(c.state()==AdaptiveController.State.RETAINED && phases[2]==0) accepted=1;
            if(a.on && (!enough || safety.isTripped() || !a.permitted())) violations++;
        }
        if(print) System.out.println(name+" "+accepted+" "+(a.applies-accepted-(c.state()==AdaptiveController.State.APPLIED?1:0))
                +" "+a.rolls+" "+incidents+" "+Arrays.toString(phases)+" "+cost/150+" "+kind+" "+violations);
    }
    public static void main(String[] args) {
        boolean live=args[0].equals("4");
        var r=new FrameTimeRecorder(8192);
        var fp=new FeaturePipeline(512);
        double[] out=new double[8192], scratch=new double[8192];
        long now=0;
        for(int i=0;i<12000;i++) { now+=5_000_000L+i%111*20000L; r.recordNanos(now); fp.recordFrame(5+i%111*.02); }
        var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        long tid=Thread.currentThread().getId();
        for(int run=-Integer.getInteger("warmups",12);run<15;run++) {
            for(String name:CASES) replay(name,run>=0,live);
            var valid = new AdaptiveController.Window("scene",16,120,0,STEP,false,false,false,false);
            for(int k=0;k<4;k++) {
                int n=k==0?2000:k==1?1000:k==2?200:10000;
                double check=0;
                long bytes=bean.getThreadAllocatedBytes(tid), start=System.nanoTime();
                for(int j=0;j<n;j++) {
                    if(k==0) {
                        int size=r.copyWithinSeconds(15,now+j*100000L,out);
                        check+=out[j%size]+size;
                    } else if(k==1) check+=fp.extractMutable(6.67,0,0,0,0,.4,0,true,1).p99Ms();
                    else if(k==3) check+=valid.valid()?1:0;
                    else check+=FrameTimeStatistics.summarizeInto(out,2400,scratch,100,1000).p99Ms();
                }
                long elapsed=System.nanoTime()-start;
                long allocated=bean.getThreadAllocatedBytes(tid)-bytes;
                sink=check;
                if(run>=0) System.out.println("bench"+k+" "+elapsed/(double)n+" "+allocated/(double)n+" "+check);
            }
        }
    }
}
