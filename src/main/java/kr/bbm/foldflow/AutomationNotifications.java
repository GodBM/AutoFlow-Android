package kr.bbm.foldflow;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Independent channels for completed runs, idle monitoring, and recovery of temporary changes. */
final class AutomationNotifications {
    static final String RUNS = "automation_runs";
    static final String WATCH = "app_watch";
    static final String HOLD = "temporary_settings";
    static final String PIN = "pin_watch";
    static final String SHOW = "notify_runs";
    static final String OPEN = "kr.bbm.foldflow.SHOW_AUTOMATIONS";

    static void register(Context context) {
        var manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannels(java.util.List.of(
                new NotificationChannel(RUNS, "자동화 실행 알림", NotificationManager.IMPORTANCE_DEFAULT),
                new NotificationChannel(WATCH, "자동화 감지 상태", NotificationManager.IMPORTANCE_LOW),
                new NotificationChannel(HOLD, "설정 유지 및 복원", NotificationManager.IMPORTANCE_LOW)));
    }

    static boolean allowed(Context context, String id) {
        var manager = context.getSystemService(NotificationManager.class);
        var channel = manager.getNotificationChannel(id);
        return manager.areNotificationsEnabled() &&
                (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void completed(Context context, String id, ShortcutStore.Shortcut shortcut) {
        // Never expose variables, app targets or settings on the lock screen.
        try {
            var prefs = context.getSharedPreferences("fold_flow",0);
            if (!LibraryActions.notify(prefs.getBoolean(SHOW, false), prefs.getBoolean(SHOW + "/" + shortcut.id(), true))) return;
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return;
            register(context);
            if (!allowed(context, RUNS)) return;
            var intent = new Intent(context, MainActivity.class).setAction(OPEN)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            var open = PendingIntent.getActivity(context,7142,intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            var note = new Notification.Builder(context, RUNS)
                    .setSmallIcon(R.drawable.ic_notification).setContentTitle("자동화 실행 완료")
                    .setContentText(shortcut.title()).setAutoCancel(true)
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).build();
            context.getSystemService(NotificationManager.class).notify(id,7142,note);
        } catch (RuntimeException unavailable) {
            // A notification failure must never cause a completed automation to run twice.
        }
    }
}
