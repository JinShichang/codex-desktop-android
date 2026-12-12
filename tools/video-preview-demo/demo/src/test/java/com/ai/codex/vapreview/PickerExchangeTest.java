package com.ai.codex.vapreview;

import static org.junit.Assert.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class PickerExchangeTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private PickPaths paths;private File local,wire,project,readme,src;
    private String shown,start,recent="";
    private PickerExchange exchange;
    @Before public void setup() throws Exception{
        local=temp.newFolder("workspace");wire=temp.newFolder("rpc");paths=new PickPaths(local,null);
        project=paths.createFolder(local,"示例 项目");src=paths.createFolder(project,"src");
        readme=Files.writeString(project.toPath().resolve("README 文件.md"),"original").toFile();
        exchange=new PickerExchange(wire,paths,new PickerExchange.Host(){
            public String recent(){return recent;}public void remember(String path){recent=path;}
            public void show(String id,String op,File folder){shown=op;start=folder.getPath();}
        });
    }
    private String request(String op,JSONObject fields) throws Exception{
        String id=UUID.randomUUID().toString();
        Files.writeString(wire.toPath().resolve("request.json"),fields.put("id",id).put("op",op).put("v",1).toString());exchange.drain();return id;
    }
    private JSONObject result(String id) throws Exception{return new JSONObject(Files.readString(wire.toPath().resolve(id+".json")));}
    @Test public void originalProjectMixedSelectionAndReadback() throws Exception{
        String first=request("project",new JSONObject());assertEquals("project",shown);assertEquals(local.getCanonicalPath(),start);
        exchange.finish(first,List.of(project.getCanonicalPath()));assertEquals(project.getCanonicalPath(),recent);
        assertEquals("folder",result(first).getJSONArray("items").getJSONObject(0).getString("kind"));
        String second=request("refs",new JSONObject().put("start",recent));assertEquals(recent,start);
        exchange.finish(second,List.of(readme.getCanonicalPath(),src.getCanonicalPath()));
        JSONArray items=result(second).getJSONArray("items");assertEquals(2,items.length());
        assertEquals("file",items.getJSONObject(0).getString("kind"));assertEquals(src.getCanonicalPath(),items.getJSONObject(1).getString("path"));
        String nonce=UUID.randomUUID().toString();Path proof=project.toPath().resolve(PickPaths.proofName(nonce));
        Files.writeString(proof,"Codex Demo\n"+nonce+"\n");
        assertTrue(result(request("verify",new JSONObject().put("path",proof.toString()).put("nonce",nonce))).getBoolean("verified"));
    }
    @Test public void cancelOrStaleResultCannotSwitchProjects() throws Exception{
        recent=project.getCanonicalPath();
        String first=request("project",new JSONObject());exchange.cancel();
        assertTrue(result(first).getBoolean("canceled"));assertEquals(recent,project.getCanonicalPath());
        String next=request("refs",new JSONObject());exchange.finish(first,List.of(src.getCanonicalPath()));assertEquals(next,exchange.pending());
        Files.delete(readme.toPath());exchange.finish(next,List.of(src.getCanonicalPath(),readme.getCanonicalPath()));
        assertTrue(result(next).has("error"));assertFalse(result(next).has("items"));
    }
    @Test public void allowedPathsAndFolderCreationStayInsideTheirRoot() throws Exception{
        File outside=temp.newFolder("unrelated");
        Files.createSymbolicLink(local.toPath().resolve("alias"),outside.toPath());
        assertThrows(IOException.class,()->paths.checked(local+"/alias"));
        assertThrows(IOException.class,()->paths.checked(outside.getCanonicalPath()));
        assertThrows(IOException.class,()->paths.createFolder(local,"../elsewhere"));
        assertThrows(IOException.class,()->paths.selection("project",List.of(readme.getCanonicalPath())));
        assertThrows(IOException.class,()->paths.verifyWrite(local.getCanonicalPath(),readme.getCanonicalPath(),UUID.randomUUID().toString()));
    }
}
