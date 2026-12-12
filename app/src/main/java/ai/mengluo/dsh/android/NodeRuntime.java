package ai.mengluo.dsh.android;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.UUID;

/** The empty key is the original /opt/node, including pre-1.0.3 installations.
 * New archives live beside rootfs, so staging a candidate never changes an active slot. */
final class NodeRuntime {
    private static final String MARKER = ".mengluo-archive-sha256";

    interface Extractor { void extract(File target) throws Exception; }

    static String checkKey(String key) {
        if (!key.isEmpty() && !key.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Node.js 标识无效");
        return key;
    }

    static File directory(File rootfs, String key) throws IOException {
        File dir = key.isEmpty() ? new File(rootfs.getCanonicalFile(), "opt/node")
            : new File(rootfs.getParentFile().getCanonicalFile(), "node-" + checkKey(key));
        if (!dir.getCanonicalFile().equals(dir)) throw new IOException("Node.js 目录无效");
        return dir;
    }

    private static void checkFiles(File dir, String abi) throws IOException {
        RuntimePolicy.requireElf64(RuntimePolicy.inside(dir, "bin/node"), abi);
        if (!RuntimePolicy.inside(dir, "lib/node_modules/npm/bin/npm-cli.js").isFile())
            throw new IOException("缺少 npm，请重新安装运行环境");
    }

    private static boolean matches(File dir, String key) throws IOException {
        File marker = new File(dir, MARKER);
        return Files.isRegularFile(marker.toPath(), LinkOption.NOFOLLOW_LINKS)
            && marker.length() == 64 && key.equals(IO.text(marker));
    }

    static File require(File rootfs, String key, String abi) throws IOException {
        File dir = directory(rootfs, key);
        if (!key.isEmpty() && !matches(dir, key)) throw new IOException("Node.js 安装不完整");
        checkFiles(dir, abi);
        return dir;
    }

    static String prepare(File rootfs, String key, String abi, OperationCancellation cancellation,
                          Extractor extractor) throws Exception {
        cancellation.check();
        if (checkKey(key).isEmpty()) throw new IOException("缺少 Node.js 校验值");
        File base = directory(rootfs, "");
        boolean fresh = !Files.exists(base.toPath(), LinkOption.NOFOLLOW_LINKS);
        if (!fresh && matches(base, key)) {
            checkFiles(base, abi);
            return "";
        }
        File target = fresh ? base : directory(rootfs, key);
        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            require(rootfs, key, abi);
            return key;
        }
        File staging = new File(target.getParentFile(), "node-staging-" + UUID.randomUUID());
        if (!staging.mkdirs()) throw new IOException("无法创建 Node.js 临时目录");
        try {
            extractor.extract(staging);
            checkFiles(staging, abi);
            IO.text(new File(staging, MARKER), key);
            cancellation.check();
            if (!staging.renameTo(target)) throw new IOException("无法保存 Node.js");
            return fresh ? "" : key;
        } finally {
            if (staging.exists()) discard(staging);
        }
    }

    private static void discard(File file) {
        if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) discard(child);
        }
        file.delete();
    }
}
