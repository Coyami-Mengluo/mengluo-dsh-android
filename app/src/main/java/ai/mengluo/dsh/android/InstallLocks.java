package ai.mengluo.dsh.android;

import android.content.res.AssetManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** The signed APK pins selected official dependency graphs. Never reuse a mutable old slot's lock. */
final class InstallLocks {
    static boolean stage(AssetManager assets, File directory, String name, String version, String integrity) throws Exception {
        String prefix = switch (name) {
            case RegistryClient.NAME -> "dsh";
            case "pnpm" -> "pnpm";
            default -> throw new IllegalArgumentException("未知安装包");
        };
        String text;
        try (InputStream in = assets.open("install-locks/" + prefix + "-" + UpdatePolicy.version(version) + ".json")) {
            text = new String(IO.bytes(in), StandardCharsets.UTF_8);
        } catch (FileNotFoundException notBundled) {
            return false;
        }
        JSONObject lock = new JSONObject(text);
        JSONObject packages = lock.getJSONObject("packages");
        JSONObject top = packages.getJSONObject("node_modules/" + name);
        JSONObject root = packages.getJSONObject("");
        if (lock.getInt("lockfileVersion") != 3 || !version.equals(root.getJSONObject("dependencies").getString(name))
            || !version.equals(top.getString("version")) || !integrity.equals(top.getString("integrity")))
            return false;
        IO.text(new File(directory, "package.json"), root.toString());
        IO.text(new File(directory, "package-lock.json"), text);
        return true;
    }
}
