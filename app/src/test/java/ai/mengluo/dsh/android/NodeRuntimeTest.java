package ai.mengluo.dsh.android;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class NodeRuntimeTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private final OperationCancellation cancel = new OperationCancellation(Runnable::run);
    private static final String PIN = "a".repeat(64), ABI = "arm64-v8a";

    private void unpack(File dir) throws IOException {
        File binary = new File(dir, "bin/node");
        assertTrue(binary.getParentFile().mkdirs());
        Files.write(binary.toPath(), new byte[]{127, 'E', 'L', 'F', 2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte)183, 0});
        File npm = new File(dir, "lib/node_modules/npm/bin/npm-cli.js");
        assertTrue(npm.getParentFile().mkdirs());
        IO.text(npm, "npm");
    }
    @Test public void freshThenReuseThenNewPin() throws Exception {
        File root = tmp.newFolder("rootfs");
        assertEquals("", NodeRuntime.prepare(root, PIN, ABI, cancel, this::unpack));
        assertEquals("", NodeRuntime.prepare(root, PIN, ABI, cancel, dir -> fail("downloaded twice")));
        String second = "b".repeat(64);
        assertEquals(second, NodeRuntime.prepare(root, second, ABI, cancel, this::unpack));
        assertEquals(second, NodeRuntime.prepare(root, second, ABI, cancel, dir -> fail("downloaded twice")));
        assertNotEquals(NodeRuntime.require(root, "", ABI), NodeRuntime.require(root, second, ABI));
        assertThrows(IOException.class, () -> NodeRuntime.require(root, second, "x86_64"));
    }
    @Test public void failureOrStopLeavesLegacyFilesAndNoPartialCandidate() throws Exception {
        File root = tmp.newFolder("rootfs");
        File legacy = new File(root, "opt/node/bin/node");
        assertTrue(legacy.getParentFile().mkdirs());
        IO.text(legacy, "old");
        assertThrows(IOException.class, () -> NodeRuntime.prepare(root, PIN, ABI, cancel, dir -> {
            unpack(dir);
            throw new IOException("download interrupted");
        }));
        assertThrows(OperationCancellation.Stopped.class, () ->
            NodeRuntime.prepare(root, PIN, ABI, cancel, dir -> { unpack(dir); cancel.cancel(); }));
        assertArrayEquals(new String[]{"rootfs"}, tmp.getRoot().list());
        assertEquals("old", IO.text(legacy));
        assertEquals(PIN, NodeRuntime.prepare(root, PIN, ABI, new OperationCancellation(Runnable::run), this::unpack));
        assertEquals("old", IO.text(legacy));
    }
    @Test public void invalidOrIncompleteRuntimeNeverActivates() throws Exception {
        File root = tmp.newFolder("rootfs");
        assertThrows(IllegalArgumentException.class, () -> NodeRuntime.directory(root, "../bad"));
        assertThrows(IOException.class, () -> NodeRuntime.prepare(root, PIN, ABI, cancel, dir -> {}));
        assertFalse(new File(root, "opt/node").exists());
        unpack(new File(tmp.getRoot(), "node-" + PIN));
        assertThrows(IOException.class, () -> NodeRuntime.require(root, PIN, ABI));
    }
    @Test public void shortFailureKeepsLogDetailsOffHomeScreen() {
        IOException error = new IOException("/opt/node/bin/node\nnpm error notsup Required: ^24.22.3\n/root/.npm/private");
        assertTrue(Engine.installFailure(error).contains("Node.js"));
        assertFalse(Engine.installFailure(error).contains("/root"));
        assertFalse(Engine.installFailure(new IOException("npm\nprivate")).contains("private"));
    }
}
