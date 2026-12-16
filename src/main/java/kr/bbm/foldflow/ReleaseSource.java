package kr.bbm.foldflow;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import static kr.bbm.foldflow.UpdatePolicy.*;

/** Public, token-free GitHub release channel. Only known asset names and hosts are used. */
final class ReleaseSource {
    static final String INDEX = "https://api.github.com/repos/"+REPO+"/releases?per_page=50";
    static Release parse(String json,String current,boolean beta) throws Exception {
        var rows = new JSONArray(json);
        Release best = null;
        for (int i=0;i<rows.length();i++) {
            var row = rows.getJSONObject(i);
            String tag = row.getString("tag_name");
            if (!tag.startsWith("v")) continue;
            String name = tag.substring(1);
            boolean preview = row.getBoolean("prerelease");
            if (!newer(current,name,preview,beta,row.getBoolean("draft")) ||
                    best!=null && version(name)<=version(best.version())) continue;
            String apk = "AutoFlow-"+name+".apk";
            var assets = row.getJSONArray("assets");
            boolean checksum = false;
            Release candidate = null;
            for (int n=0;n<assets.length();n++) {
                var asset = assets.getJSONObject(n);
                if (!"uploaded".equals(asset.getString("state"))) continue;
                String file = asset.getString("name");
                if (file.equals(apk+".sha256")) checksum = true;
                if (file.equals(apk)) candidate = new Release(name,preview,asset.getLong("size"),asset.optString("digest"));
            }
            if (checksum && candidate!=null) best = candidate;
        }
        return best;
    }

    static Release latest(String current,boolean beta) throws Exception {
        return parse(text(INDEX,3*1024*1024),current,beta);
    }
    private static String text(String url,int cap) throws Exception {
        var sink = new ByteArrayOutputStream();
        download(url,sink,cap,null);
        return new String(sink.toByteArray(),StandardCharsets.UTF_8);
    }
    static void fetch(Release release,File temp) throws Exception {
        String hash = checksum(text(release.url()+".sha256",512),release.filename());
        var md = MessageDigest.getInstance("SHA-256");
        try (var out = new FileOutputStream(temp)) {
            long size = download(release.url(),out,release.bytes(),md);
            if (!release.verified(hash,hex(md.digest()),size))
                throw new IllegalStateException("파일 크기 또는 SHA-256이 달라 설치하지 않았어요.");
        }
    }
    private static long download(String url, OutputStream dst,long cap,MessageDigest md) throws Exception {
        URI location = URI.create(url);
        for (int hop=0;hop<5;hop++) {
            if (!trusted(location)) throw new IOException();
            var conn=(HttpsURLConnection)location.toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent","AutoFlow-Android-Update");
            conn.setRequestProperty("Accept-Encoding","identity");
            try {
                int code=conn.getResponseCode();
                if (code==301 || code==302 || code==303 || code==307 || code==308) {
                    String next=conn.getHeaderField("Location");
                    if (next==null) throw new IOException();
                    location=location.resolve(next);
                    continue;
                }
                if (code!=200 || conn.getContentLengthLong()>cap) throw new IOException();
                long size=0;
                try (var in=conn.getInputStream()) {
                    byte[] buffer=new byte[32768];
                    for (int n; (n=in.read(buffer))!=-1;) {
                        size+=n;
                        if (Thread.currentThread().isInterrupted() || size>cap) throw new IOException();
                        if (md!=null) md.update(buffer,0,n);
                        dst.write(buffer,0,n);
                    }
                }
                return size;
            } finally { conn.disconnect(); }
        }
        throw new IOException();
    }
}
