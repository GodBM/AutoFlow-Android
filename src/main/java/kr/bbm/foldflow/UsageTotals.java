package kr.bbm.foldflow;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.CallLog.Calls;
import android.provider.Telephony.Sms;
import android.telecom.PhoneAccountHandle;
import android.telephony.TelephonyManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;

/** Outgoing device history only. No address, body, contact or per-event persistence. */
final class UsageTotals {
    static String[] permissions(boolean calls) {
        return calls ? new String[]{Manifest.permission.READ_CALL_LOG,Manifest.permission.READ_PHONE_STATE}
                : new String[]{Manifest.permission.READ_SMS};
    }
    static boolean granted(Context context, boolean calls) {
        for (var p : permissions(calls)) if (context.checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    static long[] count(Context context, SimPolicy.Lines lines, boolean calls, long start, long end) {
        if (!granted(context,calls)) throw new IllegalStateException((calls ? "통화 기록과 전화" : "SMS") +
                " 읽기 권한을 확인하세요. 설치 방식에 따라 허용할 수 없어요.");
        int one = lines.subId(1), two = lines.subId(2);
        lines.verifyPair(two,one);
        var totals = new long[3];
        var accounts = new HashMap<PhoneAccountHandle,Integer>();
        var manager = context.getSystemService(TelephonyManager.class);
        var uri = calls ? Calls.CONTENT_URI : Sms.Sent.CONTENT_URI;
        String[] columns = calls ? new String[]{Calls.PHONE_ACCOUNT_COMPONENT_NAME,Calls.PHONE_ACCOUNT_ID,Calls.DURATION}
                : new String[]{Sms.SUBSCRIPTION_ID};
        String date = calls ? Calls.DATE : Sms.DATE;
        String filter = date + " >= ? AND " + date + " <= ?" + (calls ? " AND " + Calls.TYPE + "=" + Calls.OUTGOING_TYPE : "");
        String[] args = {Long.toString(start * 1000L), Long.toString(end)};
        try (var rows = context.getContentResolver().query(uri,columns,filter,args,null)) {
            if (rows == null) throw new IllegalStateException();
            while (rows.moveToNext()) {
                for (int i=0;i<columns.length;i++) if (rows.isNull(i)) throw new IllegalStateException();
                int sub;
                if (calls) {
                    var component = ComponentName.unflattenFromString(rows.getString(0));
                    if (component == null || manager == null) throw new IllegalStateException();
                    var handle = new PhoneAccountHandle(component,rows.getString(1));
                    sub = accounts.computeIfAbsent(handle, manager::getSubscriptionId);
                } else sub = rows.getInt(0);
                int slot = sub==one ? 1 : sub==two ? 2 : 0;
                long amount = calls ? rows.getLong(2) : 1;
                if (slot==0 || amount < 0) throw new IllegalStateException();
                totals[slot] = Math.addExact(totals[slot],amount);
            }
        } catch (RuntimeException failed) {
            throw new IllegalStateException((calls ? "통화" : "문자") + " 기록의 회선을 구분할 수 없어 보류했어요.");
        }
        return totals;
    }
    static String number(long raw, boolean calls) {
        return calls ? BigDecimal.valueOf(raw).divide(BigDecimal.valueOf(60),6,RoundingMode.DOWN).stripTrailingZeros().toPlainString()
                : Long.toString(raw);
    }
}
