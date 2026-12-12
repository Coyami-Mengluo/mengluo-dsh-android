package ai.mengluo.dsh.android;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Use the bundled PRoot's optional syscall filtering only after a real guest probe.
 * The probe never runs a user command and never inherits the phone bridge credentials. */
final class ProotAcceleration {
    private Boolean supported;
    private static final String NODE = "/opt/node/bin/node";
    private static final String PROBE =
        "const fs=require('node:fs'), cp=require('node:child_process');" +
        "if(process.platform!=='linux'||process.arch!=='arm64'||!fs.statSync('/opt/node/bin/node').isFile()" +
        "||cp.execFileSync('/bin/sh',['-c','printf ready']).toString()!=='ready')process.exit(1);";

    synchronized boolean enabled(ProcessBuilder builder, String executable, File cache) {
        if (!"arm64-v8a".equals(BuildConfig.RUNTIME_ABI) || !NODE.equals(executable)) return false;
        if (supported == null) supported = probe(builder, cache);
        return supported;
    }

    synchronized void disable() { supported = false; }

    private boolean probe(ProcessBuilder source, File cache) {
        List<String> command = new ArrayList<>(source.command());
        command.addAll(List.of(NODE, "-e", PROBE));
        ProcessBuilder builder = new ProcessBuilder(command).directory(source.directory()).redirectErrorStream(true);
        builder.environment().putAll(source.environment());
        builder.environment().remove("PROOT_NO_SECCOMP");
        Process child = null;
        try {
            child = RuntimeProcesses.launch(builder, cache);
            if (!child.waitFor(5, TimeUnit.SECONDS)) {
                RuntimeProcesses.stopAndWait(child, 2);
                return false;
            }
            return child.exitValue() == 0;
        } catch (IOException unavailable) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (child != null && child.isAlive()) RuntimeProcesses.stop(child);
        }
    }
}
