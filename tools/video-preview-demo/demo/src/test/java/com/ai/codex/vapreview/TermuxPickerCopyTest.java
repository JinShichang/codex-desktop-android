package com.ai.codex.vapreview;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import static org.junit.Assert.*;

public class TermuxPickerCopyTest {
    @Test public void stockCopyContainsRealFilesAndNoLiveConfigurationOrLinks()throws Exception{
        String input=System.getenv("CODEX_DEMO_TEST_APK");Assume.assumeTrue(input!=null&&!input.isEmpty());
        Path stage=Files.createTempDirectory(Paths.get(System.getProperty("demoInputs")).getParent(),"termux-copy-test-");
        try(ZipFile apk=new ZipFile(input);InputStream in=apk.getInputStream(apk.getEntry(TermuxPickerCopy.ENTRY))){
            TermuxPickerCopy.extract(in,stage);assertTrue(Files.size(stage.resolve("usr/bin/bash"))==880416);
            assertEquals("b0a4858741eea53f525b76d1e70fd4f1aaa722b4517fefcedf74849d3629160e",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(stage.resolve("usr/etc/inputrc")))));
            assertFalse(Files.exists(stage.resolve("usr/bin/["),LinkOption.NOFOLLOW_LINKS));
            try(var names=Files.list(stage)){assertEquals(List.of("usr"),names.map(p->p.getFileName().toString()).toList());}
        }finally{try(var walk=Files.walk(stage)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
    }
}
