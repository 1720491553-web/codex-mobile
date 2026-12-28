package com.xiaoyu.codexmobile;

import java.util.regex.Pattern;

/** A single, ordered sequence shared by the event stream and bounded recovery reads. */
final class LiveCursor {
    static final int APPLY=1, IGNORE=0, RESET=-1;
    private static final Pattern FORMAT=Pattern.compile("[a-f0-9]{18}[.](0|[1-9][0-9]{0,14})");
    static boolean valid(String s){return s!=null && FORMAT.matcher(s).matches();}
    static int action(String cursor,String next,String event){
        boolean init="init".equals(event), resumed="resumed".equals(event);
        if(!valid(next))return valid(cursor) && !init ? RESET : APPLY; // legacy, unnumbered stream
        if(!valid(cursor))return init || resumed ? APPLY : RESET;
        if(!next.regionMatches(0,cursor,0,19))return init ? APPLY : RESET;
        long d=Long.parseLong(next.substring(19))-Long.parseLong(cursor.substring(19));
        if(d<0 || d==0 && !resumed && !init)return IGNORE;
        if(d>1 && !init)return RESET;
        return APPLY;
    }
    private LiveCursor(){}
}
