package kr.bbm.foldflow;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

final class ShizukuClient implements AutoCloseable {
    private final Shizuku.UserServiceArgs args;
    private final CompletableFuture<IBinder> ready = new CompletableFuture<>();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) { ready.complete(service); }
        @Override public void onServiceDisconnected(ComponentName name) {
            ready.completeExceptionally(new IllegalStateException("Shizuku 연결이 끊겼습니다."));
        }
    };
    private final IBinder remote;

    static boolean authorized() {
        try {
            return Shizuku.pingBinder() && Shizuku.getUid() == 2000
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException error) {
            return false;
        }
    }

    ShizukuClient(Context context) throws Exception {
        if (!Shizuku.pingBinder()) {
            CompletableFuture<Void> received = new CompletableFuture<>();
            Shizuku.OnBinderReceivedListener listener = () -> received.complete(null);
            Shizuku.addBinderReceivedListenerSticky(listener);
            try {
                received.get(5, TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException unavailable) {
                throw new IllegalStateException("Shizuku가 실행 중인지 확인하세요.", unavailable);
            } finally {
                Shizuku.removeBinderReceivedListener(listener);
            }
        }
        if (!authorized()) throw new IllegalStateException("실행 중인 Shizuku에 연결하고 접근 권한을 허용하세요.");
        args = new Shizuku.UserServiceArgs(new ComponentName(context, SimShellService.class))
                .tag("data-sim").processNameSuffix("sim").version(5).daemon(false);
        try {
            Shizuku.bindUserService(args, connection);
            remote = ready.get(10, TimeUnit.SECONDS);
        } catch (Exception failure) {
            close();
            throw failure;
        }
    }

    private JSONObject request(int code, Consumer<Parcel> write) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SimShellService.INTERFACE);
            write.accept(data);
            if (!remote.transact(code, data, reply, 0))
                throw new IllegalStateException("Shizuku 요청을 실행할 수 없습니다.");
            reply.readException();
            if (reply.readInt() == 0) throw new IllegalStateException(reply.readString());
            return new JSONObject(reply.readString());
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    int readOptions(int mask) throws Exception {
        return request(SimShellService.OPTION_READ, data -> data.writeInt(mask)).getInt("value");
    }

    int setOptions(int mask, int before, int desired) throws Exception {
        return request(SimShellService.OPTION_SET, data -> {
            data.writeInt(mask);
            data.writeInt(before);
            data.writeInt(desired);
        }).getInt("value");
    }

    SimPolicy.Snapshot snapshot() throws Exception {
        return DeviceJson.snapshot(request(SimShellService.SNAPSHOT, ignored -> {}));
    }

    SimPolicy.Usage usage(int main, int share, long cycle) throws Exception {
        JSONObject result = request(SimShellService.USAGE, data -> {
            data.writeInt(main);
            data.writeInt(share);
            data.writeLong(cycle);
        });
        return new SimPolicy.Usage(result.getLong("main"), result.getLong("share"));
    }

    void checkRoles(int mask) throws Exception {
        request(SimShellService.CHECK_ROLES, data -> data.writeInt(mask));
    }

    SimPolicy.Snapshot setDefaults(int main,int share,SimPolicy.Snapshot from,int mask,int target,int voice,int sms) throws Exception {
        JSONObject result = request(SimShellService.SET_DEFAULTS, data -> {
            for (int value : new int[]{main,share,from.data(),from.voice(),from.sms(),mask,target,voice,sms}) data.writeInt(value);
        });
        return result.getBoolean("accepted") ? DeviceJson.snapshot(result.getJSONObject("snapshot")) : null;
    }

    SimPolicy.Snapshot setData(int main, int share, SimPolicy.Snapshot from, int to) throws Exception {
        JSONObject result = request(SimShellService.SWITCH, data -> {
            data.writeInt(main);
            data.writeInt(share);
            data.writeInt(from.data());
            data.writeInt(to);
            data.writeInt(from.voice());
            data.writeInt(from.sms());
        });
        return result.getBoolean("accepted") ? DeviceJson.snapshot(result.getJSONObject("snapshot")) : null;
    }

    @Override public void close() {
        try { Shizuku.unbindUserService(args, connection, true); }
        catch (RuntimeException ignored) { /* The server may already have stopped. */ }
    }
}
