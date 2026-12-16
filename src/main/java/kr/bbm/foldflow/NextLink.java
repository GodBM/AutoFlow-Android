package kr.bbm.foldflow;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import rikka.shizuku.Shizuku;

/** Optional, explicit integration with the signed Next manager's authenticated Intents API. */
final class NextLink {
    static final String TITLE = "Shizuku-Next";
    private static final String PACKAGE = "moe.shizuku.privileged.api";
    private static final String SIGNER = "06360bb800d1a117c3a22c91a58e638bcd37281cb4d644fcfac5d7238c654293";
    private static final String ALIAS = "autoflow.next.v1";
    private static final String STORE = "AndroidKeyStore";

    static boolean supported(Context c) {
        byte[] hash = new byte[32];
        for (int i = 0; i < hash.length; i++)
            hash[i] = (byte) Integer.parseInt(SIGNER.substring(i*2, i*2+2), 16);
        return c.getPackageManager().hasSigningCertificate(PACKAGE, hash, PackageManager.CERT_INPUT_SHA256);
    }
    static boolean configured(Context c) {
        return c.getSharedPreferences(ALIAS, 0).contains("cipher");
    }
    private static KeyStore store() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        return store;
    }
    static void save(Context c, String value) throws Exception {
        if (!supported(c)) throw new IllegalStateException("Shizuku-Next 배포 서명을 확인하세요.");
        if (value.isBlank() || value.length() > 1024) throw new IllegalArgumentException("인증 토큰을 확인하세요.");
        SecretKey key = (SecretKey) store().getKey(ALIAS, null);
        if (key == null) {
            KeyGenerator keys = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
            keys.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key = keys.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] sealed = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        if (!c.getSharedPreferences(ALIAS, 0).edit()
                .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .putString("cipher", Base64.encodeToString(sealed, Base64.NO_WRAP)).commit())
            throw new IllegalStateException("연동을 저장할 수 없어요.");
    }
    static void clear(Context c) throws Exception {
        store().deleteEntry(ALIAS);
        c.getSharedPreferences(ALIAS, 0).edit().clear().apply();
    }
    static boolean running() {
        try { return Shizuku.pingBinder(); } catch (RuntimeException ignored) { return false; }
    }
    static void request(Context c, boolean start) throws Exception {
        if (!supported(c) || !configured(c)) throw new IllegalStateException("단축어의 더보기 → 필요한 권한에서 Shizuku-Next 연동을 확인하세요.");
        try {
            var prefs = c.getSharedPreferences(ALIAS, 0);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, store().getKey(ALIAS, null),
                    new GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)));
            var token = new String(cipher.doFinal(Base64.decode(prefs.getString("cipher", ""), Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
            c.sendBroadcast(new Intent(PACKAGE + (start ? ".START" : ".STOP"))
                    .setClassName(PACKAGE, "moe.shizuku.manager.receiver.Manual" + (start ? "Start" : "Stop") + "Receiver")
                    .putExtra("auth", token));
        } catch (Exception ignored) {
            throw new IllegalStateException("Shizuku-Next 연동 토큰을 다시 등록하세요.");
        }
    }
}
