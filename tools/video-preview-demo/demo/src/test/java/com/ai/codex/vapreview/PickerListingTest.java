package com.ai.codex.vapreview;

import java.io.File;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PickerListingTest {
    private final File root=new File("workspace").getAbsoluteFile();
    private PickerTree.Entry item(File parent,String name,boolean folder,long size,long modified){return new PickerTree.Entry(new File(parent,name),folder,size,modified);}
    private List<String> ordered(List<PickerTree.Entry> entries,PickerOrder.Key k,boolean reverse){
        return entries.stream().sorted(new PickerOrder(k,reverse).comparator()).map(e->e.file().getName()).toList();
    }
    @Test public void ordersByActualMetadataWithDirectoriesFirstInBothDirections(){
        var entries=List.of(item(root,"red",true,99,5),item(root,"blue",true,2,20),
            item(root,"a.PNG",false,30,10),item(root,"b.txt",false,10,90),item(root,"z.mp4",false,20,50));
        assertEquals(List.of("blue","red","a.PNG","b.txt","z.mp4"),ordered(entries,PickerOrder.Key.NAME,false));
        assertEquals(List.of("blue","red","b.txt","z.mp4","a.PNG"),ordered(entries,PickerOrder.Key.SIZE,false));
        assertEquals(List.of("red","blue","a.PNG","z.mp4","b.txt"),ordered(entries,PickerOrder.Key.DATE,false));
        assertEquals(List.of("blue","red","b.txt","z.mp4","a.PNG"),ordered(entries,PickerOrder.Key.DATE,true));
        assertEquals(List.of("blue","red","z.mp4","a.PNG","b.txt"),ordered(entries,PickerOrder.Key.TYPE,false));
        assertEquals(List.of("red","blue","b.txt","a.PNG","z.mp4"),ordered(entries,PickerOrder.Key.TYPE,true));
    }
    @Test public void filterKeepsOnlyMatchingRowsAndAncestorsWithoutOpeningOtherFolders(){
        PickerTree t=new PickerTree();t.reset(root);
        var a=item(root,"release",true,0,0);var b=item(root,"archive",true,0,0);
        var inner=item(a.file(),"arm64",true,0,0);var leaf=item(inner.file(),"测试.APK",false,5,90);
        t.loaded(root,List.of(a,b),PickerOrder.DEFAULT,null);t.loaded(a.file(),List.of(inner),PickerOrder.DEFAULT,null);
        t.loaded(inner.file(),List.of(leaf,item(inner.file(),"notes.md",false,5,5)),PickerOrder.DEFAULT,null);
        t.toggle(a.file());t.toggle(inner.file());
        for(String query:List.of("*.apk","试.Ap","??.apk")){
            List<File> visible=t.view(new PickerFilter(query),f->PickerOrder.DEFAULT,f->fail("Unexpected read "+f))
                .stream().map(r->r.item().file()).toList();
            assertEquals(List.of(root,a.file(),inner.file(),leaf.file()),visible);
        }
        var no=t.view(new PickerFilter(".mp3"),f->PickerOrder.DEFAULT,f->fail());assertEquals("没有匹配的项目",no.get(1).note());
        assertEquals(6,t.view(new PickerFilter(""),f->PickerOrder.DEFAULT,f->fail()).size());
    }
}
