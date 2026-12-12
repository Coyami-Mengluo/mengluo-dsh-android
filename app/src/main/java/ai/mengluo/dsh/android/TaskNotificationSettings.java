package ai.mengluo.dsh.android;

import android.app.Activity;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

final class TaskNotificationSettings implements AutoCloseable {
    private final Activity activity;
    private final TaskNotifications notifications;
    private AlertDialog dialog;
    private TextView status;
    private Button test;
    TaskNotificationSettings(Activity activity) { this.activity = activity; notifications = TaskNotifications.get(activity); }
    void show() {
        close(); Ui ui = new Ui(activity);
        LinearLayout content = ui.column(24);
        MaterialSwitch enabled = new MaterialSwitch(activity); enabled.setText("任务结束或需确认时提醒"); enabled.setChecked(notifications.enabled());
        enabled.setTextColor(ui.color(R.color.ink)); enabled.setTag("task-notifications-toggle"); content.addView(enabled);
        content.addView(ui.caption("点通知回到 Harness 查看或确认。通知不显示对话、文件路径或密钥。"));
        ui.gap(content, 12); status = ui.caption(""); status.setTag("task-notifications-status"); content.addView(status);
        content.addView(ui.button("系统通知设置", R.drawable.ic_task_notification, false, () -> notifications.openSettings(activity)));
        test = ui.button("发送测试通知", 0, false, notifications::test); test.setTag("task-notifications-test"); content.addView(test);
        content.addView(ui.caption("应用停止、页面断开或后台受限时，提醒可能无法送达。勿扰模式可能静音。"));
        enabled.setOnCheckedChangeListener((button, checked) -> { notifications.enabled(checked); if (checked) notifications.requestOnce(activity); refresh(); });
        ScrollView scroll = new ScrollView(activity); scroll.addView(content);
        dialog = new MaterialAlertDialogBuilder(activity).setTitle("任务通知").setView(scroll).setPositiveButton("关闭", null).show();
        refresh();
    }
    void refresh() {
        if (dialog == null || !dialog.isShowing()) return;
        status.setText(!notifications.enabled() ? "任务提醒已关闭" : notifications.allowed() ? "系统通知已开启" : "请在系统设置中开启通知");
        test.setEnabled(notifications.enabled() && notifications.allowed());
    }
    @Override public void close() { if (dialog != null) dialog.dismiss(); dialog = null; status = null; test = null; }
}
