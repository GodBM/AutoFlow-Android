package kr.bbm.foldflow;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static kr.bbm.foldflow.UpdatePolicy.*;

/** Self updates never require a GitHub token, Shizuku, shell, storage permission or a public file. */
public final class UpdateJob extends JobService {
    static final String OPEN = "kr.bbm.foldflow.UPDATES";
    static final String CHANNEL = "app_updates";
    private static final int JOB = 150119;
    private static final String ID = "session";
    static final java.util.concurrent.ExecutorService IO = Executors.newSingleThreadExecutor();
    private Future<?> work;
    static volatile java.lang.ref.WeakReference<MainActivity> foreground = new java.lang.ref.WeakReference<>(null);
    static volatile Intent confirmation;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("updates_v1",0); }
    static int mode(Context c) { return prefs(c).getInt("mode",0); }
    static boolean beta(Context c) { return prefs(c).getBoolean("beta",false); }
    static boolean trustedInstaller(Context c) { return c.getPackageManager().canRequestPackageInstalls(); }

    static String installed(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName; }
        catch (Exception e) { return ""; }
    }

    static void schedule(Context c) {
        var scheduler=c.getSystemService(JobScheduler.class);
        if (mode(c)==0) { scheduler.cancel(JOB); return; }
        if (scheduler.getPendingJob(JOB)!=null) return;
        var info=new JobInfo.Builder(JOB,new ComponentName(c,UpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresBatteryNotLow(true)
                .setPeriodic(TimeUnit.HOURS.toMillis(12)).setPersisted(true).build();
        if (scheduler.schedule(info)!=JobScheduler.RESULT_SUCCESS)
            throw new IllegalStateException("자동 확인을 예약하지 못했어요.");
    }
    static void configure(Context c,int mode,boolean beta) {
        prefs(c).edit().putInt("mode",mode).putBoolean("beta",beta).remove("denied").apply();
        try { schedule(c); }
        catch (RuntimeException e) { prefs(c).edit().putInt("mode",0).apply(); throw e; }
    }
    static String status(Context c) { return prefs(c).getString("message","아직 확인하지 않았어요."); }
    static void status(Context c,String text) {
        prefs(c).edit().putString("message",text).apply();
    }
    static void restart(Context c) {
        var p=prefs(c);
        if (p.contains(ID) && installed(c).equals(p.getString("target",""))) {
            p.edit().remove(ID).remove("target").remove("denied").putString("message",installed(c)+" 버전으로 업데이트했어요.").apply();
            c.getSystemService(NotificationManager.class).cancel(JOB);
        }
        try { if (mode(c)!=0) schedule(c); } catch (RuntimeException ignored) { status(c,"자동 확인 예약을 다시 설정하세요."); }
    }

    static void channel(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,"앱 업데이트",NotificationManager.IMPORTANCE_DEFAULT));
    }
    private static void notifyUser(Context c,String message,Intent approval) {
        channel(c);
        if (Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                !=PackageManager.PERMISSION_GRANTED || !AutomationNotifications.allowed(c,CHANNEL)) return;
        Intent open = approval!=null ? approval : new Intent(c,MainActivity.class).setAction(OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        var tap = PendingIntent.getActivity(c,JOB,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(NotificationManager.class).notify(JOB,new Notification.Builder(c,CHANNEL)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle("AutoFlow 업데이트").setContentText(message)
                .setAutoCancel(true).setContentIntent(tap).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (mode(this)==0) return false;
        work=IO.submit(() -> {
            try {
                var found = check(this);
                if (mode(this)==0 || found==null || Thread.currentThread().isInterrupted() || found.beta() && !beta(this)) return;
                if (mode(this)==2 && trustedInstaller(this) && foreground.get()==null &&
                        !found.version().equals(prefs(this).getString("denied","")) &&
                        !pending(this) && !held(this) && AutomationNotifications.allowed(this,CHANNEL)) {
                    install(this,found,true);
                } else if (!pending(this)) notifyUser(this,found.label()+" 버전을 설치할 수 있어요.",null);
            } catch (Exception e) {
                if (!Thread.currentThread().isInterrupted()) status(this,"업데이트 확인 또는 설치를 마치지 못했어요. 설정에서 다시 확인하세요.");
            } finally { jobFinished(params,false); }
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        if (work!=null) work.cancel(true);
        return false;
    }

    static Release check(Context c) throws Exception {
        var release = ReleaseSource.latest(installed(c),beta(c));
        String when = new java.text.SimpleDateFormat("MM.dd HH:mm",java.util.Locale.KOREA).format(new java.util.Date());
        if (!pending(c)) status(c,when+" · "+(release==null ? "새 업데이트가 없어요." : release.label()+" 사용 가능"));
        return release;
    }
    static boolean pending(Context c) {
        var p=prefs(c);
        int id=p.getInt(ID,-1);
        if (id<0) return false;
        if (c.getPackageManager().getPackageInstaller().getSessionInfo(id)!=null) return true;
        confirmation=null;
        p.edit().remove(ID).apply();
        return false;
    }
    static void cancel(Context c) {
        var p=prefs(c);
        int id=p.getInt(ID,-1);
        if (id<0) return;
        try { c.getPackageManager().getPackageInstaller().abandonSession(id); }
        catch (RuntimeException error) { if (pending(c)) throw error; }
        confirmation=null;
        p.edit().putString("denied",p.getString("target","")).remove(ID).remove("target")
                .putString("message","설치를 취소했어요.").apply();
        c.getSystemService(NotificationManager.class).cancel(JOB);
    }
    private static boolean held(Context c) {
        if (new SettingHold(c).active()) return true;
        for (var pair : c.getSharedPreferences("fold_flow",0).getAll().entrySet())
            if (pair.getKey().startsWith("sim_record_") && pair.getValue().toString().contains("\"pending\"")) return true;
        return false;
    }

    private static String signer(PackageInfo info) throws Exception {
        var certs = info.signingInfo.getApkContentsSigners();
        if (certs.length!=1) throw new SecurityException();
        return hex(MessageDigest.getInstance("SHA-256").digest(certs[0].toByteArray()));
    }
    static void install(Context c,Release release,boolean automatic) throws Exception {
        var pm=c.getPackageManager();
        if (pending(c) || held(c)) throw new IllegalStateException("대기 중인 설치, 설정 복원 또는 회선 전환을 먼저 확인하세요.");
        if (!trustedInstaller(c)) throw new IllegalStateException("AutoFlow의 앱 설치 허용이 필요해요.");
        var file=new File(c.getCacheDir(),"version-check.apk");
        try {
            ReleaseSource.fetch(release,file);
            var from=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
            var to=pm.getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
            if (to==null || to.applicationInfo==null || to.applicationInfo.minSdkVersion>Build.VERSION.SDK_INT ||
                    (to.applicationInfo.flags & ApplicationInfo.FLAG_DEBUGGABLE)!=0 ||
                    !newer(from.versionName,release.version(),release.beta(),beta(c),false)) throw new SecurityException();
            verify(release.version(),to.versionName,to.packageName,from.getLongVersionCode(),to.getLongVersionCode(),signer(from),signer(to));
            var installer=pm.getPackageInstaller();
            var params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(PACKAGE);
            params.setSize(file.length());
            if (Build.VERSION.SDK_INT>=31) params.setRequireUserAction(automatic ?
                    PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED : PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            int id=installer.createSession(params);
            boolean committed=false;
            try (var session=installer.openSession(id)) {
                try (var in=new FileInputStream(file);var out=session.openWrite("base.apk",0,file.length())) {
                    byte[] buffer=new byte[32768];
                    for (int count; (count=in.read(buffer))!=-1;) out.write(buffer,0,count);
                    session.fsync(out);
                }
                if (Thread.currentThread().isInterrupted() || held(c) || !trustedInstaller(c) ||
                        (automatic && (mode(c)!=2 || foreground.get()!=null)) || (release.beta() && !beta(c)))
                    throw new IllegalStateException("기기 상태 또는 업데이트 설정이 바뀌어 설치를 보류했어요.");
                var callback=new Intent(c,Result.class).setAction(OPEN+"."+id);
                var result=PendingIntent.getBroadcast(c,id,callback,PendingIntent.FLAG_UPDATE_CURRENT |
                        (Build.VERSION.SDK_INT>=31 ? PendingIntent.FLAG_MUTABLE : 0));
                if (!prefs(c).edit().putInt(ID,id).putString("target",release.version()).putBoolean("automatic",automatic)
                        .putString("message","Android에서 설치 확인 중").commit()) throw new java.io.IOException();
                session.commit(result.getIntentSender());
                committed=true;
            } finally {
                if (!committed) {
                    prefs(c).edit().remove(ID).apply();
                    try { installer.abandonSession(id); } catch (RuntimeException ignored) {}
                }
            }
        } finally { if (file.exists() && !file.delete()) file.deleteOnExit(); }
    }

    public static final class Result extends BroadcastReceiver {
        @SuppressWarnings("deprecation")
        @Override public void onReceive(Context c,Intent intent) {
            var p=prefs(c);
            int id=p.getInt(ID,-1);
            if (id<0 || !(OPEN+"."+id).equals(intent.getAction()) || intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)!=id) return;
            int code=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
            String target=p.getString("target","");
            if (code==PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm=intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm==null) return;
                confirmation=confirm;
                String message=target+" 설치를 Android에서 승인해 주세요.";
                status(c,message);
                var activity=foreground.get();
                if (activity!=null && !p.getBoolean("automatic",true) && activity.confirmUpdate(confirm)) return;
                notifyUser(c,message,confirm);
                return;
            }
            confirmation=null;
            var edit=p.edit().remove(ID).remove("target");
            c.getSystemService(NotificationManager.class).cancel(JOB);
            if (code!=PackageInstaller.STATUS_SUCCESS) edit.putString("denied",target);
            edit.putString("message",code==PackageInstaller.STATUS_SUCCESS ? target+" 버전으로 업데이트했어요." :
                    code==PackageInstaller.STATUS_FAILURE_ABORTED ? "설치를 취소했어요." : "설치가 완료되지 않았어요. 설치 권한과 기기 정책을 확인하세요.").apply();
        }
    }
}
