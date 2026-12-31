package com.xiaoyu.codexmobile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Built from one thread only. Positions refer to the full history, including paged-out messages. */
final class ArtifactIndex {
    static final int UNASSIGNED=-1;
    static final class Group {
        final String turn;
        final boolean live;
        final List<Integer> indices=new ArrayList<>();
        Group(String turn,boolean live){this.turn=turn;this.live=live;}
    }
    private static final class Turn {
        final Map<String,Integer> replies=new HashMap<>();
        int last=-1,finalCount,finalPosition;
        int owner(String id,boolean live){
            if(!id.isEmpty())return replies.getOrDefault(id,UNASSIGNED);
            if(live)return last;
            if(finalCount==1)return finalPosition;
            return replies.size()==1 ? replies.values().iterator().next() : UNASSIGNED;
        }
    }
    private final Map<String,Turn> turns=new HashMap<>();
    private final Map<Integer,Map<String,Group>> rows=new HashMap<>();
    void item(int pos,String turn,String id,boolean assistant,boolean finalAnswer){
        if(turn.isEmpty())return;
        Turn t=turns.computeIfAbsent(turn,k->new Turn());t.last=pos;
        if(!assistant || id.isEmpty())return;
        t.replies.put(id,pos);
        if(finalAnswer){t.finalCount++;t.finalPosition=pos;}
    }
    void file(String turn,String owner,int idx,boolean live){
        Turn t=turns.get(turn);
        int pos=t==null?UNASSIGNED:t.owner(owner,live);
        if(live && pos==UNASSIGNED)return; // Wait for this turn's matching item, never attach to another turn.
        Map<String,Group> groups=rows.computeIfAbsent(pos,k->new LinkedHashMap<>());
        Group group=groups.computeIfAbsent((live?"live:":"final:")+turn,k->new Group(turn,live));
        group.indices.add(idx);
    }
    Iterable<Group> at(int pos){
        Map<String,Group> groups=rows.get(pos);
        return groups==null?Collections.emptyList():groups.values();
    }
    boolean empty(){return rows.isEmpty();}
}
