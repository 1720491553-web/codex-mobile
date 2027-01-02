package com.xiaoyu.codexmobile;

public final class EffortChecks {
    private static int checks;
    private static void check(boolean result) {
        if (!result) throw new AssertionError("Effort check " + (checks+1));
        checks++;
    }
    public static void main(String[] args) {
        EffortStops stops = new EffortStops();
        String[] levels = {"low","medium","high","xhigh","max","ultra","persistent"};
        stops.bind(levels);
        check(stops.regular==6 && stops.persistent==6);
        for (int i=0;i<6;i++) {
            stops.begin(2);
            float x=stops.stop(i,.82f);
            check(stops.move(x,.82f,0)==i && !stops.holding());
            check(stops.release(i,5000)==i);
        }
        stops.begin(2);
        check(stops.move(1,.82f,20)==2);
        check(stops.release(2,20+EffortStops.HOLD_MS-1)==2);
        stops.begin(0);
        check(stops.move(1,.82f,0)==0);
        check(stops.thumb(0,.82f,1200)==0);
        check(stops.release(0,EffortStops.HOLD_MS)==6);
        stops.begin(5);
        check(stops.move(1,.82f,100)==5);
        check(stops.thumb(.82f,.82f,100)==.82f);
        float near = stops.thumb(.82f,.82f,300);
        check(near>.82f && near<1 && stops.thumb(.82f,.82f,700)>=near);
        check(stops.release(5,701)==5 && stops.thumb(.82f,.82f,702)==.82f);
        stops.begin(5);
        stops.move(1,.82f,50);
        check(stops.thumb(1,.82f,400)==1);
        check(stops.move(.50f,.82f,450)==3 && stops.thumb(.5f,.82f,500)==.5f);
        check(stops.release(3,2000)==3);
        stops.begin(6);
        check(stops.move(1,.82f,0)==6 && !stops.holding());
        check(stops.move(.1f,.82f,100)==1);
        check(stops.release(1,200)==1);
        stops.begin(3);
        stops.move(0,.82f,0);
        check(stops.move(.99f,.82f,100)==5);
        check(stops.move(.9f,.82f,400)==5 && stops.holding());
        check(stops.move(.8f,.82f,700)==5 && !stops.holding());
        stops.move(1,.82f,800);
        check(stops.progress(1500)<1);
        check(stops.release(5,1500)==3);
        stops.begin(-1);
        check(stops.move(1,.82f,1)==-1 && stops.release(-1,2)==-1);
        stops.bind(new String[]{"low","medium","high"});
        stops.begin(-1);
        check(stops.persistent==-1 && stops.regular==3);
        check(stops.move(1,1,4)==2 && !stops.holding());
        check(stops.stop(1,1)==.5f);
        stops.bind(new String[]{"high"});
        stops.begin(-1);
        check(stops.move(.97f,1,500)==0);
        System.out.println("Effort checks passed: " + checks);
    }
}
