package com.xiaoyu.codexmobile;

import java.util.*;

public final class ArtifactChecks {
    private static int checks;
    static void expect(ArtifactIndex index,int position,String... expected){
        List<String> seen=new ArrayList<>();
        for(ArtifactIndex.Group group:index.at(position))seen.add(group.turn+"-"+(group.live?"live":"file")+group.indices);
        if(!seen.equals(Arrays.asList(expected)))throw new AssertionError("row "+position+": "+seen);
        checks++;
    }
    public static void main(String[] args){
        ArtifactIndex index=new ArtifactIndex();
        index.item(1,"one","user",false,false);
        index.item(2,"one","reply",true,false);
        index.item(3,"one","second",true,true);
        index.item(4,"two","reply",true,false); // item IDs alone need not be unique across turns
        index.file("one","reply",0,false);index.file("one","second",1,false);
        index.file("one","reply",2,false);index.file("one","",3,false);
        index.file("two","",0,false);index.file("two","reply",1,true);
        index.file("unknown","reply",0,false);index.file("one","missing",4,false);
        index.file("unknown","reply",2,true);
        expect(index,1);expect(index,2,"one-file[0, 2]");expect(index,3,"one-file[1, 3]");
        expect(index,4,"two-file[0]","two-live[1]");
        expect(index,-1,"unknown-file[0]","one-file[4]");
        index.item(1000,"three","new",true,false);
        expect(index,1000);expect(index,2,"one-file[0, 2]");
        index.item(1001,"three","another",true,false);
        index.file("three","",1,false);index.file("three","",2,true);
        expect(index,1001,"three-live[2]");expect(index,-1,"unknown-file[0]","one-file[4]","three-file[1]");
        ArtifactIndex next=new ArtifactIndex();expect(next,2);expect(next,-1);
        System.out.println("Android artifact placement checks passed: "+checks);
    }
}
