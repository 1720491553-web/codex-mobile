package com.xiaoyu.codexmobile;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** UI-thread ledger. Persist identifiers only. Never replay a task when a network or a screen changes. */
final class PendingTasks {
    static final String KEY="pendingByThread";
    private final Map<String,String> owners=new LinkedHashMap<>();
    private final Set<String> uncertain=new HashSet<>();
    PendingTasks(Set<String> rows,String oldRequest,String oldOwner){
        if(rows!=null)for(String row:rows){
            if(row!=null && row.length()>=33 && row.charAt(32)=='/')restore(row.substring(0,32),row.substring(33));
        }
        restore(oldRequest,oldOwner);
    }
    private void restore(String id,String owner){
        if(valid(id,owner) && !owners.containsKey(id) && lookup(owner)==null)owners.put(id,owner);
    }
    private static boolean valid(String id,String owner){
        return id!=null && id.matches("[0-9a-f]{32}") && owner!=null && owner.length()<=512 && !owner.contains("\n") && !owner.contains("\r");
    }
    Set<String> snapshot(){
        Set<String> rows=new HashSet<>();
        for(Map.Entry<String,String> e:owners.entrySet())rows.add(e.getKey()+"/"+e.getValue());
        return rows;
    }
    String lookup(String owner){
        for(Map.Entry<String,String> e:owners.entrySet())if(e.getValue().equals(owner))return e.getKey();
        return null;
    }
    String forStatus(String current){
        String id=lookup(current);
        return id!=null?id:lookup(""); // a first message may acquire a thread ID before its HTTP response arrives
    }
    boolean begin(String id,String owner,String replace){
        if(!valid(id,owner)||owners.containsKey(id))return false;
        String existing=lookup(owner);
        if(replace==null){if(existing!=null || owners.size()>=512)return false;}
        else if(!replace.equals(existing)||!uncertain.contains(replace))return false;
        if(replace!=null)finish(replace);
        owners.put(id,owner);return true;
    }
    boolean isUncertain(String id){return uncertain.contains(id);}
    boolean markUncertain(String id){return owners.containsKey(id) && uncertain.add(id);}
    boolean confirm(String id,String owner){
        if(!owners.containsKey(id) || !valid(id,owner))return false;
        String old=owners.get(id);
        if(!old.equals(owner)){
            if(!old.isEmpty()||lookup(owner)!=null)return false;
            owners.put(id,owner);
        }
        uncertain.remove(id);return true;
    }
    boolean finish(String id){uncertain.remove(id);return owners.remove(id)!=null;}
}
