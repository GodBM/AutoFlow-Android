package kr.bbm.foldflow;

import java.net.URI;
import java.util.Set;

/** Untrusted release metadata can never choose a repository, package, host or signing key. */
final class UpdatePolicy {
    static final String REPO = "GodBM/AutoFlow-Android";
    static final String PACKAGE = "kr.bbm.foldflow";
    static final String CERT = "a8d6b884b684ef2b8457517f17c67461f7d9f2d2d1d8428d92e32e5c123dfbae";
    static final long MAX_APK = 96L*1024*1024;
    static final Set<String> HOSTS = Set.of("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com");
    static boolean trusted(URI uri) {
        return "https".equals(uri.getScheme()) && uri.getHost()!=null && HOSTS.contains(uri.getHost())
                && uri.getRawUserInfo()==null && uri.getRawFragment()==null && (uri.getPort()==-1 || uri.getPort()==443);
    }
    static long version(String value) {
        if (value==null || !value.matches("(?:0|[1-9][0-9]{0,4})(?:\\.(?:0|[1-9][0-9]{0,4})){2}")) return -1;
        long score=0;
        for (var part : value.split("\\.")) score=score*100000+Long.parseLong(part);
        return score;
    }
    static boolean newer(String local,String candidate,boolean preview,boolean beta,boolean draft) {
        return !draft && (!preview || beta) && version(local)>=0 && version(candidate)>version(local);
    }
    static String checksum(String text,String file) {
        var parts = text.trim().split("[ \\t]+");
        if (parts.length!=2 || !parts[0].matches("[0-9a-f]{64}") || !parts[1].equals(file))
            throw new IllegalArgumentException("검증 파일 형식이 달라요.");
        return parts[0];
    }
    static String hex(byte[] bytes) {
        StringBuilder str = new StringBuilder();
        for (byte b : bytes) str.append(Character.forDigit((b & 255) >> 4,16)).append(Character.forDigit(b & 15,16));
        return str.toString();
    }
    static void verify(String expected,String actual,String pkg,long currentCode,long newCode,String installedSigner,String signer) {
        if (!PACKAGE.equals(pkg) || !expected.equals(actual) || newCode<=currentCode ||
                !CERT.equals(installedSigner) || !CERT.equals(signer))
            throw new IllegalArgumentException("패키지, 버전 또는 서명이 일치하지 않아 중단했어요.");
    }
    record Release(String version,boolean beta,long bytes,String digest) {
        Release {
            if (UpdatePolicy.version(version)<0 || bytes<=0 || bytes>MAX_APK || !digest.matches("sha256:[a-f0-9]{64}"))
                throw new IllegalArgumentException("릴리스 검증 정보가 없어요.");
        }
        String filename() { return "AutoFlow-"+version+".apk"; }
        String url() { return "https://github.com/"+REPO+"/releases/download/v"+version+"/"+filename(); }
        String label() { return version + (beta ? " 베타" : ""); }
        boolean verified(String fileHash,String computedHash,long size) {
            return bytes==size && digest.equals("sha256:"+fileHash) && fileHash.equals(computedHash);
        }
    }
}
