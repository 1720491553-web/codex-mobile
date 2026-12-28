package com.xiaoyu.codexmobile;
import java.util.Arrays;
import java.util.HashSet;

/** Exercise only local identifiers. No Android device, network, bridge or task submission. */
public final class PendingChecks {
    private static int count;
    private static void check(boolean test){if(!test)throw new AssertionError("check "+(count+1));count++;}
    public static void main(String[] ignored){
        String a="a".repeat(32), b="b".repeat(32), c="c".repeat(32), d="d".repeat(32);
        PendingTasks tasks=new PendingTasks(new HashSet<>(Arrays.asList("bad","short/ignored")),a,"alpha");
        check(a.equals(tasks.lookup("alpha")));check(tasks.lookup("beta")==null);
        check(!tasks.begin(b,"alpha",null));check(tasks.markUncertain(a));check(!tasks.markUncertain(a));
        check(tasks.begin(b,"beta",null));check(!tasks.begin(c,"beta",a));check(!tasks.confirm(a,"beta"));
        check(tasks.confirm(b,"beta"));check(tasks.isUncertain(a));check(!tasks.isUncertain(b));
        check(!tasks.begin(c,"beta",b));check(tasks.begin(c,"alpha",a));check(!tasks.finish(a));
        check(!tasks.confirm(a,"alpha"));check(!tasks.markUncertain(a));check(c.equals(tasks.lookup("alpha")));
        check(tasks.begin(d,"",null));check(d.equals(tasks.forStatus("new")));check(c.equals(tasks.forStatus("alpha")));
        check(!tasks.confirm(d,"alpha"));check(tasks.confirm(d,"new"));check(tasks.lookup("")==null);
        check(tasks.finish(b));check(!tasks.begin("malformed","beta",null));check(!tasks.begin(c,"other",null));
        PendingTasks restored=new PendingTasks(tasks.snapshot(),"","");
        check(c.equals(restored.forStatus("alpha")));check(d.equals(restored.forStatus("new")));
        check(!restored.begin(a,"new",null));check(restored.finish(c));check(restored.lookup("alpha")==null);
        check(d.equals(restored.lookup("new")));check(!restored.begin(b,"new",d));
        System.out.println("Pending task assertions passed: "+count);
    }
}
