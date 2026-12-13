package com.ai.codex.termux;

import java.io.IOException;
import java.util.regex.*;

/** Reviewed inventories share the base packages. Only refresh Codex and its APT hook. */
final class TermuxCliUpdate {
    private static final String V4 = "5597a4fe1ffaeb412f7887a16bb148c6d25f1a149b0219883ce744639b7437f8";
    private static final String V5 = "2797cdd37ac152bc09e29ae793b274fb4917a9cfb364552f93f7499f5f0aa718";
    private static final String V6 = "1bd87e9197a7f1962fa6f66ac64b291b967431ffd197ca8d251a81f9bbfa4ce8";
    private static final String V9 = "d1d8245d6de4a4c7d869caeb74d18fb137b8ad0ba36b1195b7f9af98df232048";
    static final String STATUS="usr/var/lib/dpkg/status";
    static boolean supports(String from,String to){
        boolean older = V4.equals(from) || V5.equals(from);
        return (older && V6.equals(to)) || ((older || V6.equals(from)) && V9.equals(to));
    }
    static boolean changed(String name){
        return STATUS.equals(name) || "usr/bin/codex".equals(name)
                || "usr/bin/codex-code-mode-host".equals(name)
                || "usr/libexec/codex/relocate_packages.py".equals(name);
    }
    private static final Pattern RECORD=Pattern.compile("(?m)^Package: codex\r?$[^\\u0000]*?(?=\n\r?\n|\\z)");
    static String mergeStatus(String installed,String stock)throws IOException{
        Matcher old=RECORD.matcher(installed),fresh=RECORD.matcher(stock);
        if(!fresh.find())throw new IOException("Missing new codex package status");
        String next=fresh.group();if(fresh.find())throw new IOException("Duplicate new codex status");
        if(!old.find())return installed.stripTrailing()+"\n\n"+next+"\n";
        int start=old.start(),end=old.end();if(old.find())throw new IOException("Duplicate installed codex status");
        return installed.substring(0,start)+next+installed.substring(end);
    }
}
