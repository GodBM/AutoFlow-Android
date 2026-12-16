package kr.bbm.foldflow;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import android.telephony.SubscriptionManager;
import java.util.Map;

/** Strictly local reads. Only logical subscription IDs, no IMSI or phone permissions. */
final class LocalSim {
    static boolean granted(Context context) {
        return context.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean available(Context context) {
        return Build.VERSION.SDK_INT >= 34 && granted(context);
    }

    static SimPolicy.Lines lines() {
        if (Build.VERSION.SDK_INT < 34) throw new IllegalStateException("앱 단독 조회는 Android 14 이상에서 지원해요.");
        var lines = new SimPolicy.Lines(SubscriptionManager.getDefaultDataSubscriptionId(),
                SubscriptionManager.getDefaultVoiceSubscriptionId(), SubscriptionManager.getDefaultSmsSubscriptionId(),
                Map.of(1, SubscriptionManager.getSubscriptionId(0), 2, SubscriptionManager.getSubscriptionId(1)));
        lines.verifyPair(lines.subId(2), lines.subId(1));
        return lines;
    }

    static SimPolicy.Usage read(Context context, SimPolicy.Lines before, long month) throws Exception {
        if (!granted(context) || Process.myUid() != context.getApplicationInfo().uid || Process.myUid() < 10000)
            throw new IllegalStateException("앱의 시스템 통계 읽기 권한을 확인하세요.");
        var bytes = NetworkUsage.read(before.subId(2), before.subId(1), month);
        if (!before.equals(lines())) throw new IllegalStateException("조회 중 회선 상태가 바뀌었어요.");
        return bytes;
    }
}
