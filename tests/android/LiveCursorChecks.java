package com.xiaoyu.codexmobile;

/** Replay a push / recovery overlap in the same order as the event handler. */
public final class LiveCursorChecks {
    private static int count;
    private static final String A="0123456789abcdefab.", B="ff123456789abcdef0.";
    private static void check(boolean test){if(!test)throw new AssertionError("check "+(count+1));count++;}
    private static void step(String before, String after, String name, int expected) {
        check(LiveCursor.action(before,after,name)==expected);
    }
    public static void main(String[] ignored) {
        check(LiveCursor.valid(A+0));check(LiveCursor.valid(A+"999999999999999"));
        for(String invalid:new String[]{null,"",A,A+"00",A+"01",A+"1\n",A+"-1",A+"1.1",A+"1000000000000000",A.toUpperCase()+1,"01.2"})check(!LiveCursor.valid(invalid));
        step("",A+17,"init",LiveCursor.APPLY);step("",A+17,"resumed",LiveCursor.APPLY);
        step("",A+17,"delta",LiveCursor.RESET);step(A+1,A+3,"delta",LiveCursor.RESET);
        step(A+3,A+1,"init",LiveCursor.IGNORE);step(A+3,A+3,"delta",LiveCursor.IGNORE);
        step(A+3,A+3,"resumed",LiveCursor.APPLY);step(A+3,A+7,"init",LiveCursor.APPLY);
        step(A+3,B+2,"delta",LiveCursor.RESET);step(A+3,B+2,"init",LiveCursor.APPLY);
        step(A+3,"","delta",LiveCursor.RESET);step("","","item",LiveCursor.APPLY);
        step(A+9,A+10,"item",LiveCursor.APPLY);step(A+109,A+110,"turn",LiveCursor.APPLY);
        String cursor=A+0;StringBuilder seen=new StringBuilder();
        for(int n:new int[]{1,2,2,3,4,3,1,4,5,6,6,7,5,8,9,10,6,11,12}){
            int result=LiveCursor.action(cursor,A+n,"delta");check(result!=LiveCursor.RESET);
            if(result==LiveCursor.APPLY){cursor=A+n;seen.append((char)('a'+n-1));}
        }
        check("abcdefghijkl".contentEquals(seen));check(cursor.equals(A+12));
        System.out.println("Live cursor assertions passed: "+count);
    }
}
