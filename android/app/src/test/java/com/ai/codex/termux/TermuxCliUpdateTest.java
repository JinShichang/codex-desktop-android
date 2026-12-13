package com.ai.codex.termux;

import static org.junit.Assert.*;
import org.junit.Test;

public class TermuxCliUpdateTest {
    @Test public void upgradeKeepsInstalledToolsAndRefreshesPackageHook() {
        String target = "1bd87e9197a7f1962fa6f66ac64b291b967431ffd197ca8d251a81f9bbfa4ce8";
        assertTrue(TermuxCliUpdate.supports("5597a4fe1ffaeb412f7887a16bb148c6d25f1a149b0219883ce744639b7437f8", target));
        assertTrue(TermuxCliUpdate.supports("2797cdd37ac152bc09e29ae793b274fb4917a9cfb364552f93f7499f5f0aa718", target));
        assertFalse(TermuxCliUpdate.supports("unknown", target));
        String latest = "d1d8245d6de4a4c7d869caeb74d18fb137b8ad0ba36b1195b7f9af98df232048";
        assertTrue(TermuxCliUpdate.supports(target, latest));
        assertFalse(TermuxCliUpdate.supports(latest, target));
        assertFalse(TermuxCliUpdate.supports("unknown", latest));
        assertTrue(TermuxCliUpdate.changed("usr/libexec/codex/relocate_packages.py"));
        assertFalse(TermuxCliUpdate.changed("usr/bin/java"));
        assertFalse(TermuxCliUpdate.changed("usr/etc/apt/sources.list"));
    }
    @Test public void onlyCodexRecordChangesEvenWithSimilarlyNamedPackage() throws Exception {
        String a="Package: personal-tool\nVersion: 99\nDescription: mine\n more\n\n";
        String b="Package: codex-addon\nVersion: 5\n";
        String original="Package: codex\nVersion: 0.174.0\nStatus: install ok installed";
        String replacement=original.replace("0.174.0","0.177.1");
        String result=TermuxCliUpdate.mergeStatus(a+original+"\n\n"+b,replacement+"\n\nPackage: other\n");
        assertEquals(a+replacement+"\n\n"+b,result);
        assertEquals(result,TermuxCliUpdate.mergeStatus(result,replacement+"\n\nPackage: other\n"));
    }
}
