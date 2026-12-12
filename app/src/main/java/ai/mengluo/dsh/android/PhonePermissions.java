package ai.mengluo.dsh.android;

import android.content.*;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

/** System grants and the optional action-confirmation preference remain user-operated. */
final class PhonePermissions {
    private static java.lang.ref.WeakReference<TextView> guideState = new java.lang.ref.WeakReference<>(null);
    private PhonePermissions() { }
    static void refresh(MainActivity activity) { TextView view = guideState.get(); if (view != null && view.getContext() == activity) view.setText(PhoneControl.get(activity).permissionSummary()); }
    static androidx.appcompat.app.AlertDialog show(MainActivity activity) {
        PhoneControl control = PhoneControl.get(activity); Ui ui = new Ui(activity);
        LinearLayout content = ui.column(24);
        TextView state = ui.text(control.permissionSummary(), 15, false); guideState = new java.lang.ref.WeakReference<>(state); content.addView(state);
        content.addView(ui.caption("授权后，AI 可自动操作普通应用，屏幕文字和截图会进入对话并可能发给模型。整屏截图只遮住本应用浮窗，可能包含通知和键盘。"));
        content.addView(ui.caption("截图全黑时，每个任务最多请求一次屏幕共享，需你确认。仅按需截图，不录音录像，停止任务即结束共享。"));
        content.addView(ui.button("授权无障碍服务", 0, true, () -> {
            try { activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
            catch (ActivityNotFoundException error) { Toast.makeText(activity, "请在系统设置的无障碍服务中选择 MengLuo · 手机操作", Toast.LENGTH_LONG).show(); }
        }));
        content.addView(ui.button("授权跨应用悬浮窗", 0, false, () -> {
            try { activity.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + activity.getPackageName()))); }
            catch (ActivityNotFoundException error) { Toast.makeText(activity, "请在系统设置的特殊应用权限中允许悬浮窗", Toast.LENGTH_LONG).show(); }
        }));
        ui.gap(content, 12);
        MaterialSwitch automatic = new MaterialSwitch(activity); automatic.setText("免逐次确认");
        automatic.setTag("phone-skip-confirmation"); automatic.setTextColor(ui.color(R.color.ink));
        automatic.setFilterTouchesWhenObscured(true); automatic.setChecked(control.skipActionConfirmation()); content.addView(automatic);
        content.addView(ui.caption("默认对敏感或不确定的操作逐次确认，但无法识别所有风险。开启后，发送、删除和购买也无需确认，AI 提问和系统授权仍由你处理。"));
        automatic.setOnCheckedChangeListener((button, checked) -> {
            if (checked == control.skipActionConfirmation()) return;
            if (!checked) { control.skipActionConfirmation(false); return; }
            // A cancelled/dismissed warning must leave the default safety mode unchanged.
            automatic.setChecked(false);
            androidx.appcompat.app.AlertDialog warning = new MaterialAlertDialogBuilder(activity)
                .setTitle("开启免逐次确认？")
                .setMessage("AI 可能误发消息、删除文件或发起购买，操作前不会再询问。可随时点「停止」，但无法撤销已完成的操作。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开启", (dialog, which) -> { control.skipActionConfirmation(true); automatic.setChecked(true); })
                .create();
            warning.setOnShowListener(dialog -> warning.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true));
            warning.show();
        });
        content.addView(ui.caption("切换开关会保存设置并停止当前任务，需重新发起。可随时点「停止」，已完成的操作不会撤销。"));
        content.addView(ui.caption("AI 不操作锁屏、密码框和系统保护界面。"));
        content.addView(ui.button("重新检查状态", 0, false, () -> { control.permissionsChanged(); state.setText(control.permissionSummary()); }));
        ScrollView scroll = new ScrollView(activity); scroll.addView(content);
        return new MaterialAlertDialogBuilder(activity).setTitle("手机操作权限").setView(scroll).setPositiveButton("完成", null).show();
    }
}
