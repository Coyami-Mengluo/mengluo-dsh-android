package ai.mengluo.dsh.android;

import android.content.Context;
import android.content.ContextWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Offline upgrade from the public 1.0.2 ARM64 runtime. Only the isolated probe UID may run it. */
@RunWith(AndroidJUnit4.class)
public class NodeUpgradeTest {
    private static final String UBUNTU = "7b2dced6dd56ad5e4a813fa25c8de307b655fdabc6ea9213175a92c48dabb048";
    private static final String ORIGINAL = "d28c8a5bf0a808f0ed434a1dce8c54ae98f0371c0bd86ac58abc613f73e6643f";
    private static final String UPGRADE = "b6f6681e3560e4d61ffbcd6686e25640624276f4b6b28015647bbeee0fb9a5a8";
    private static final String NODE = "/opt/node/bin/node";
    private static final String NPM = "/opt/node/lib/node_modules/npm/bin/npm-cli.js";

    @Test public void bundledLocksAreExactAndUnknownVersionsFallBack() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir = Files.createTempDirectory(app.getCacheDir().toPath(), "test-lock-").toFile();
        String version = "0.3.0-alpha.1";
        String integrity = "sha512-qP2c/OmG7lcDSorLEEegSpOmoHqdGMRdhjAV72BeW32e8u5hI2dHiO2Hy6L2SahTsvVT4QK6x9vmWruiUmj97g==";
        assertFalse(InstallLocks.stage(app.getAssets(), dir, RegistryClient.NAME, "99.0.0", integrity));
        assertFalse(InstallLocks.stage(app.getAssets(), dir, RegistryClient.NAME, version, "sha512-changed"));
        assertEquals(0, dir.list().length);
        assertTrue(InstallLocks.stage(app.getAssets(), dir, RegistryClient.NAME, version, integrity));
        JSONObject root = new JSONObject(IO.text(new File(dir, "package.json")));
        assertEquals(version, root.getJSONObject("dependencies").getString(RegistryClient.NAME));
        assertTrue(new File(dir, "package-lock.json").length() > 1000);
    }

    @Test public void existingInstallUpgradesNodeAndRollsBackOffline() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Assume.assumeTrue("ai.mengluo.dsh.android.phoneprobe".equals(app.getPackageName()));
        Assume.assumeTrue("arm64-v8a".equals(BuildConfig.RUNTIME_ABI));
        File archives = new File(app.getFilesDir(), "node-upgrade");
        File area = Files.createTempDirectory(app.getCacheDir().toPath(), "node-upgrade-").toFile();
        Context isolated = new ContextWrapper(app) {
            @Override public File getFilesDir() { File f = new File(area, "files"); f.mkdirs(); return f; }
            @Override public File getCacheDir() { File f = new File(area, "cache"); f.mkdirs(); return f; }
        };
        Engine engine = new Engine(isolated);
        boolean benchmark = "true".equals(InstrumentationRegistry.getArguments().getString("benchmark"));
        try {
            File ubuntu = new File(archives, "arm64-v8a-ubuntu-base.tgz");
            File original = new File(archives, "arm64-v8a-node-linux.tgz");
            ArchiveInstaller.verify(ubuntu, UBUNTU); ArchiveInstaller.verify(original, ORIGINAL);
            long started = System.nanoTime();
            ArchiveInstaller.extract(ubuntu, engine.rootfs, 0, ignored -> {});
            if (benchmark) elapsed("ubuntu_extract", started);
            ArchiveInstaller.extract(original, new File(engine.rootfs, "opt/node"), 1, ignored -> {});
            RuntimeStore.Slot old = new RuntimeStore.Slot("0.2.1-rc.2", "/opt/harness", RegistryClient.PNPM_VERSION, "");
            fixturePackage(engine, old);
            // Real schema 3 records written by 1.0.2 have no nodeKey.
            JSONObject oldJson = old.json(); oldJson.remove("nodeKey");
            IO.atomicText(new File(engine.rootfs.getParentFile(), "state.json"), new JSONObject()
                .put("schema", 3).put("abi", BuildConfig.RUNTIME_ABI).put("active", oldJson).toString());
            File project = new File(engine.workspace, "keep.txt"), profile = new File(engine.profile, "keep.txt");
            File guest = new File(engine.rootfs, "root/keep.txt");
            IO.text(project, "workspace"); IO.text(profile, "profile"); IO.text(guest, "guest");
            File cached = new File(isolated.getCacheDir(), "arm64-v8a-node-linux.tgz");
            Files.copy(new File(archives, "node-v24.24.0-linux-arm64.tar.gz").toPath(), cached.toPath());
            ArchiveInstaller.verify(cached, UPGRADE);
            started = System.nanoTime();
            String key = prepare(engine);
            if (benchmark) elapsed("node_upgrade", started);
            assertEquals(UPGRADE, key);
            assertEquals("", engine.versions.active().nodeKey);
            assertEquals(old.path, engine.versions.active().path);
            expect(engine, null, "v24.19.0", NODE, "-v");
            expect(engine, null, "11.17.0", NODE, NPM, "--version");
            expect(engine, key, "v24.24.0", NODE, "-v");
            expect(engine, key, "11.21.3", NODE, NPM, "--version");

            // Exercise npm's actual engine check with the reported requirement, without registry traffic.
            File check = new File(engine.rootfs, "opt/engine-probe"); assertTrue(check.mkdir());
            IO.text(new File(check, "package.json"), new JSONObject().put("name", "engine-probe")
                .put("version", "0.3.0-alpha.1").put("engines", new JSONObject().put("node", "^24.22.3 || >=26.13.1")).toString());
            List<String> command = List.of(NODE, NPM, "install", "--prefix", "/opt/engine-probe", "--offline",
                "--engine-strict", "--package-lock-only", "--ignore-scripts", "--no-fund", "--no-audit", "--no-update-notifier");
            String rejected = run(engine, null, command, false);
            assertTrue(rejected, rejected.contains("EBADENGINE"));
            run(engine, key, command, true);
            assertTrue(new File(check, "package-lock.json").isFile());
            // Resolve the APK's exact graph in the real Linux guest, with networking disabled for npm.
            File pinned = new File(engine.rootfs, "opt/lock-probe"); assertTrue(pinned.mkdir());
            String published = "sha512-qP2c/OmG7lcDSorLEEegSpOmoHqdGMRdhjAV72BeW32e8u5hI2dHiO2Hy6L2SahTsvVT4QK6x9vmWruiUmj97g==";
            assertTrue(InstallLocks.stage(app.getAssets(), pinned, RegistryClient.NAME, "0.3.0-alpha.1", published));
            try (InputStream input = app.getAssets().open("runtime-verify.mjs")) {
                Files.copy(input, new File(pinned, "verify.mjs").toPath());
            }
            run(engine, key, List.of(NODE, "/opt/lock-probe/verify.mjs", "/opt/lock-probe", "0.3.0-alpha.1", published), true);
            run(engine, key, List.of(NODE, NPM, "ci", "--prefix", "/opt/lock-probe", "--offline", "--dry-run",
                "--engine-strict", "--omit=dev", "--ignore-scripts", "--no-fund", "--no-audit", "--no-update-notifier"), true);

            RuntimeStore.Slot next = new RuntimeStore.Slot("0.3.0-alpha.1", "/opt/harness-slots/next", RegistryClient.PNPM_VERSION, key);
            fixturePackage(engine, next); engine.versions.activate(next);
            RuntimeStore reopened = new RuntimeStore(engine.rootfs);
            assertEquals(key, reopened.active().nodeKey); assertEquals("", reopened.previous().nodeKey);
            assertEquals(next.path, reopened.active().path); assertEquals(old.path, reopened.previous().path);
            // Reopening an already prepared runtime must not need the archive or fetch it again.
            Files.deleteIfExists(cached.toPath());
            assertEquals(key, prepare(engine)); assertFalse(cached.exists());
            expect(engine, null, "v24.24.0", "node", "-v");
            expect(engine, null, next.version + " v24.24.0", "dsh");
            reopened.activate(reopened.previous());
            assertEquals(old.path, engine.versions.active().path);
            assertEquals(key, engine.versions.previous().nodeKey);
            assertEquals(key, prepare(engine)); assertFalse(cached.exists());
            expect(engine, null, "v24.19.0", "node", "-v");
            expect(engine, null, old.version + " v24.19.0", "dsh");
            String webHash = InstrumentationRegistry.getArguments().getString("harnessArchiveSha256");
            if (webHash != null) {
                File bundle = new File(archives, "harness-linux-arm64.tgz");
                ArchiveInstaller.verify(bundle, webHash);
                RuntimeStore.Slot web = new RuntimeStore.Slot(next.version, "/opt/harness-slots/web", next.pnpm, key);
                File directory = new File(engine.rootfs, web.path.substring(1));
                assertTrue(directory.mkdir());
                started = System.nanoTime();
                ArchiveInstaller.extract(bundle, directory, 0, ignored -> {});
                if (benchmark) elapsed("test_bundle_extract", started);
                assertTrue(engine.versions.valid(web));
                assertTrue(run(engine, key, List.of(NODE, "--expose-internals", web.cli(), "--version"), true).contains(web.version));
                engine.versions.activate(web);
                engine.versions.activate(old);
                // Exercise the production isolated web readiness check before reactivating this slot.
                started = System.nanoTime();
                engine.rollback();
                long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(150);
                while (engine.busy && System.nanoTime() < end) Thread.sleep(200);
                assertFalse(engine.busy);
                assertEquals(engine.logs(), web.path, engine.versions.active().path);
                if (benchmark) {
                    elapsed("smoke", started);
                    for (int i = 0; i < 4; i++) {
                        started = System.nanoTime();
                        engine.start();
                        long timeout = started + TimeUnit.SECONDS.toNanos(130);
                        while (engine.busy && System.nanoTime() < timeout) Thread.sleep(10);
                        assertNotNull(engine.logs(), engine.readyUrl);
                        elapsed("start_" + i, started);
                        engine.stop();
                        Thread.sleep(1500);
                    }
                }
            }
            assertEquals("workspace", IO.text(project)); assertEquals("profile", IO.text(profile)); assertEquals("guest", IO.text(guest));
        } finally {
            engine.stop();
            assertTrue(area.getCanonicalFile().toPath().startsWith(app.getCacheDir().getCanonicalFile().toPath()));
            // No FOLLOW_LINKS: remove only this test's disposable private rootfs and files.
            Files.walkFileTree(area.toPath(), new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                    Files.delete(path); return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                    if (error != null) throw error;
                    Files.delete(dir); return FileVisitResult.CONTINUE;
                }
            });
        }
    }

    private void elapsed(String phase, long started) {
        android.os.Bundle report = new android.os.Bundle();
        report.putLong(phase + "_ms", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        InstrumentationRegistry.getInstrumentation().sendStatus(2, report);
    }

    private String prepare(Engine engine) throws Exception {
        return engine.prepareRuntime(DownloadSource.OFFICIAL, ignored -> {}, new OperationCancellation(Runnable::run));
    }

    private void fixturePackage(Engine engine, RuntimeStore.Slot slot) throws Exception {
        File cli = new File(engine.rootfs, slot.cli().substring(1)); assertTrue(cli.getParentFile().mkdirs());
        IO.text(new File(cli.getParentFile().getParentFile(), "package.json"),
            new JSONObject().put("name", RegistryClient.NAME).put("version", slot.version).toString());
        IO.text(cli, "console.log('" + slot.version + "', process.version)");
    }

    private void expect(Engine engine, String key, String expected, String... args) throws Exception {
        String output = run(engine, key, List.of(args), true);
        assertTrue(output, java.util.Arrays.asList(output.split("\\r?\\n")).contains(expected));
    }

    private String run(Engine engine, String key, List<String> command, boolean success) throws Exception {
        Process child = key == null ? engine.spawn(command, null, engine.workspace, engine.profile, false)
            : engine.spawn(command, null, engine.workspace, engine.profile, false, List.of(), key);
        FutureTask<String> output = new FutureTask<>(() -> {
            try (InputStream in = child.getInputStream()) { return new String(IO.bytes(in), StandardCharsets.UTF_8); }
        });
        new Thread(output, "node-upgrade-output").start();
        try {
            assertTrue(command.toString(), child.waitFor(90, TimeUnit.SECONDS));
            String text = output.get(10, TimeUnit.SECONDS);
            assertEquals(command + "\n" + text, success, child.exitValue() == 0);
            return text;
        } finally { if (child.isAlive()) RuntimeProcesses.stopAndWait(child, 3); }
    }
}
