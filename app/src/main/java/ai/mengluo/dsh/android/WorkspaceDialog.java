package ai.mengluo.dsh.android;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.*;

/** Permission entry only. Project selection stays in the official Harness UI. */
final class WorkspaceDialog {
    private final Activity activity;
    private final Engine engine;
    private final Ui ui;
    private final Runnable changed;
    private final Set<AlertDialog> dialogs = new HashSet<>();
    private boolean closed, waitingForPermission;

    WorkspaceDialog(Activity activity, Engine engine, Bundle saved, Runnable changed) {
        this.activity = activity; this.engine = engine; this.changed = changed; ui = new Ui(activity);
        waitingForPermission = saved != null && saved.getBoolean("workspace.permission", false);
    }
    void save(Bundle state) { state.putBoolean("workspace.permission", waitingForPermission); }
    void close() { closed = true; dismiss(); }
    private void dismiss() { for (AlertDialog dialog : new ArrayList<>(dialogs)) dialog.dismiss(); }
    private void show(AlertDialog dialog) { if (closed) return; dialogs.add(dialog); dialog.setOnDismissListener(d -> dialogs.remove(dialog)); dialog.show(); }
    private void toast(String message) { if (!closed) Toast.makeText(activity, message, Toast.LENGTH_LONG).show(); }
    void show() {
        boolean allowed = engine.workspaces.hasAccess();
        LinearLayout content = ui.column(24); content.setTag("storage-settings");
        content.addView(ui.text(allowed ? "已允许所有文件访问" : "尚未授权手机文件访问", 18, true));
        ui.gap(content, 10);
        content.addView(ui.caption("授权后可在 Harness 中打开或新建手机公共目录里的项目。不授权也能使用应用内项目和导入导出功能。"));
        TextView path = ui.caption("手机内部存储：" + engine.workspaces.sharedRoot.getPath());
        path.setTextIsSelectable(true); content.addView(path); ui.gap(content, 12);
        Button permission = ui.button(allowed ? "管理文件权限" : "授权文件访问", R.drawable.ic_workspace, true, this::permissions);
        permission.setTag("storage-permission"); content.addView(permission, new LinearLayout.LayoutParams(-1, -2));
        content.addView(ui.button("复制手机存储路径", 0, false, () -> {
            activity.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("手机存储路径", engine.workspaces.sharedRoot.getPath()));
            toast("路径已复制，可在 Harness 的项目选择器中打开");
        }), new LinearLayout.LayoutParams(-1, -2));
        ui.gap(content, 12);
        content.addView(ui.caption("原项目、聊天和运行环境不变，/workspace 仍指向应用内工作区。"));
        content.addView(ui.caption("代码和插件也能读写公共文件，其他应用的私有数据仍受保护。授权不会开启「完全访问」或获取 Root 权限。"));
        ScrollView scroll = new ScrollView(activity); scroll.addView(content);
        show(new MaterialAlertDialogBuilder(activity).setTitle("手机文件访问").setView(scroll).setPositiveButton("关闭", null).create());
    }
    private void permissions() {
        if (engine.busy || engine.checkingSource) { toast("请等待当前操作完成后调整文件权限"); return; }
        show(new MaterialAlertDialogBuilder(activity).setTitle(engine.workspaces.hasAccess() ? "管理手机文件权限" : "允许访问手机公共文件？")
            .setMessage("开启「所有文件访问」后，Harness 和插件可读写项目以外的公共文件，请只运行可信代码。\n\n更改权限可能导致应用关闭，请先保存文件并结束任务。")
            .setNegativeButton("取消", null).setPositiveButton("去系统设置", (d, which) -> {
                try {
                    waitingForPermission = true; dismiss();
                    activity.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + activity.getPackageName())));
                } catch (ActivityNotFoundException error) {
                    waitingForPermission = false; toast("请在系统设置的特殊应用权限中管理所有文件访问");
                }
            }).create());
    }
    void onResume() {
        if (!waitingForPermission || closed) return;
        waitingForPermission = false; changed.run(); show();
    }
}
