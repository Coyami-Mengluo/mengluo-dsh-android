package ai.mengluo.dsh.android;

import java.io.File;
import java.io.IOException;
import java.io.DataInputStream;
import java.io.FileInputStream;
import java.net.URI;
import java.util.regex.Pattern;

/** Pure validation shared by the Android runtime and JVM regression tests. */
public final class RuntimePolicy {
    private RuntimePolicy() {}
    public static final String HARNESS_VERSION = "0.1.7-rc.2";
    // dpkg configuration and maintainer scripts also need ldconfig/start-stop-daemon in sbin.
    static final String GUEST_PATH = "/opt/node/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";
    private static final Pattern VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[A-Za-z0-9.-]+)?");
    private static final Pattern PHONE_TOKEN = Pattern.compile("(?i)(ML_PHONE_TOKEN[\"']?\\s*[:=]\\s*[\"']?)[^\\s,;\"'<>]+");
    private static final Pattern URL_TOKEN = Pattern.compile("(?i)([?&#]token=)[^\\s&#\"'<>]+");
    private static final Pattern BEARER = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/-]+=*");
    // Match the key suffix directly. Scanning arbitrary prefixes repeatedly is quadratic on long lines.
    private static final Pattern API_KEY = Pattern.compile("(?i)((?:api[_-]?key|access_token|refresh_token|_authToken)[\"']?\\s*[:=]\\s*[\"']?)[^\\s,;\"'<>]+");
    private static final Pattern URL_AUTH = Pattern.compile("(?i)(https?://)[^\\s/@:]+:[^\\s/@]+@");
    private static final Pattern SECRET_KEY = Pattern.compile("sk-[A-Za-z0-9_-]{12,}");
    public static String exactVersion(String value) {
        if (!VERSION.matcher(value).matches()) throw new IllegalArgumentException("请输入完整版本号");
        return value;
    }
    public static File inside(File root, String relative) throws IOException {
        if (relative == null || relative.indexOf('\0') >= 0 || relative.indexOf('\\') >= 0 || relative.startsWith("/"))
            throw new IOException("拒绝无效路径");
        File canonicalRoot = root.getCanonicalFile();
        File file = new File(root, relative).getCanonicalFile();
        if (!file.toPath().startsWith(canonicalRoot.toPath())) throw new IOException("拒绝工作区外路径");
        return file;
    }
    public static boolean trustedPage(String candidate, String ready) {
        try {
            URI url = new URI(candidate), base = new URI(ready);
            return "http".equals(url.getScheme()) && "127.0.0.1".equals(url.getHost())
                && url.getPort() > 0 && url.getPort() == base.getPort() && url.getUserInfo() == null;
        } catch (Exception ignored) { return false; }
    }
    public static String redact(String text) {
        text = PHONE_TOKEN.matcher(text).replaceAll("$1[REDACTED]");
        text = URL_TOKEN.matcher(text).replaceAll("$1[REDACTED]");
        text = BEARER.matcher(text).replaceAll("$1[REDACTED]");
        text = API_KEY.matcher(text).replaceAll("$1[REDACTED]");
        text = URL_AUTH.matcher(text).replaceAll("$1[REDACTED]@");
        return SECRET_KEY.matcher(text).replaceAll("[REDACTED]");
    }
    public static String quote(String text) { return "'" + text.replace("'", "'\"'\"'") + "'"; }
    static void requireElf64(File file, String abi) throws IOException {
        int machine;
        if ("arm64-v8a".equals(abi)) machine = 183;
        else if ("x86_64".equals(abi)) machine = 62;
        else throw new IOException("不支持的运行架构：" + abi);
        byte[] header = new byte[20];
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) { input.readFully(header); }
        int actual = (header[18] & 255) | ((header[19] & 255) << 8);
        if (header[0] != 127 || header[1] != 'E' || header[2] != 'L' || header[3] != 'F'
            || header[4] != 2 || header[5] != 1 || actual != machine)
            throw new IOException("运行环境架构不匹配（需要 " + abi + "）：" + file.getName());
    }
}
