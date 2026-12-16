package kr.bbm.foldflow;

import android.content.Context;
import android.net.Uri;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Deliberately flat, strict whitelist. No package, slot, command, credential or active flag. */
record KitFile(String title, String author, String description, Map<SimRole,Kit.Limits> limits,
               Kit.Link link, Kit.Finish finish, int day, int minute, ZoneId zone,
               boolean usb, boolean wireless, boolean next) {
    static final KitFile SIM = new KitFile("SIM 자동 전환","AutoFlow",
            "데이터·발신 통화·문자 사용량에 맞춰 기본 회선을 바꿔요.",
            Map.of(SimRole.DATA,new Kit.Limits("15","100")), Kit.Link.INDEPENDENT,Kit.Finish.RETURN,
            1,0,SimPolicy.ZONE,false,false,false);
    static final KitFile DEBUG = new KitFile("앱별 디버깅 일시 중지","AutoFlow",
            "선택한 앱을 열면 디버깅을 끄고, 모두 종료하면 이전 설정으로 되돌려요.",
            Map.of(),Kit.Link.INDEPENDENT,Kit.Finish.RETURN,1,0,SimPolicy.ZONE,true,true,false);
    private static final int MAX = 8192;
    private static final String KEY = "kit_shelf_v1";
    KitFile {
        title = clean(title,40);
        author = clean(author,24);
        description = clean(description,110);
        limits = Map.copyOf(limits);
        if (limits.isEmpty()) {
            if (!usb && !wireless || next && !(usb && wireless)) throw new IllegalArgumentException("디버깅 종류를 확인하세요.");
        } else {
            if (usb || wireless || next) throw new IllegalArgumentException("서로 다른 킷의 설정이에요.");
            Kit.sim(new Billing(2,day,minute,zone),limits,link,finish);
        }
    }
    static String clean(String value,int max) {
        if (value == null || value.isBlank() || value.length()>max || value.matches("(?s).*[\\p{Cc}\\p{Cf}].*"))
            throw new IllegalArgumentException("한 줄로 1~"+max+"자까지 입력하세요.");
        return value.trim();
    }
    boolean sim() { return !limits.isEmpty(); }
    KitFile named(String title,String author,String description) {
        return new KitFile(title,author,description,limits,link,finish,day,minute,zone,usb,wireless,next);
    }
    String summary() {
        if (!sim()) return (usb && wireless ? "USB · 무선" : usb ? "USB" : "무선") + " 디버깅 끄기" +
                (next ? "\nShizuku-Next 일시 중지" : "") + "\n대상 앱 모두 종료 시 복원";
        var lines = new ArrayList<String>();
        for (var role : SimRole.values()) if (limits.containsKey(role)) {
            var limit = limits.get(role);
            lines.add(role.label+"   "+limit.main()+role.unit+" → "+limit.other()+role.unit);
        }
        if (limits.size()>1) lines.add(switch(link) {
            case INDEPENDENT -> "항목마다 따로 전환"; case ANY -> "하나라도 도달하면 함께 전환"; case ALL -> "모두 도달하면 함께 전환";
        });
        lines.add(switch(finish) {
            case RETURN -> "보조 한도 도달 시 기본으로 복귀";
            case KEEP -> "보조 한도 도달 시 현재 회선 유지";
            case REPORT -> "보조 한도 도달 시 결과만 표시";
        });
        lines.add(new Billing(2,day,minute,zone).periodLabel());
        return String.join("\n",lines);
    }
    private Map<String,String> fields() {
        var values = new LinkedHashMap<String,String>();
        values.put("format","autoflow.kit.1");
        values.put("kind",sim() ? "sim" : "debug");
        values.put("title",title); values.put("author",author); values.put("description",description);
        if (sim()) {
            values.put("link",link.name()); values.put("finish",finish.name());
            values.put("day",Integer.toString(day)); values.put("minute",Integer.toString(minute)); values.put("zone",zone.getId());
            for (var r : SimRole.values()) if (limits.containsKey(r)) {
                values.put(r.name()+"_main",limits.get(r).main());
                values.put(r.name()+"_other",limits.get(r).other());
            }
        } else {
            values.put("usb",Boolean.toString(usb)); values.put("wireless",Boolean.toString(wireless));
            values.put("next",Boolean.toString(next));
        }
        return values;
    }
    String json() { return new JSONObject(fields()).toString(); }
    static KitFile parse(String json) throws Exception {
        if (json.length()>MAX) throw new IllegalArgumentException();
        var values = new LinkedHashMap<String,String>();
        try (var reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (reader.peek()!=JsonToken.STRING || values.put(key,reader.nextString())!=null)
                    throw new IllegalArgumentException();
            }
            reader.endObject();
            if (reader.peek()!=JsonToken.END_DOCUMENT) throw new IllegalArgumentException();
        }
        boolean sim = "sim".equals(values.get("kind"));
        var limits = new EnumMap<SimRole,Kit.Limits>(SimRole.class);
        for (var r : SimRole.values()) if (values.containsKey(r.name()+"_main"))
            limits.put(r,new Kit.Limits(values.get(r.name()+"_main"),values.get(r.name()+"_other")));
        var result = new KitFile(values.get("title"),values.get("author"),values.get("description"),limits,
                sim ? Kit.Link.valueOf(values.get("link")) : Kit.Link.INDEPENDENT,
                sim ? Kit.Finish.valueOf(values.get("finish")) : Kit.Finish.RETURN,
                sim ? Integer.parseInt(values.get("day")) : 1,sim ? Integer.parseInt(values.get("minute")) : 0,
                sim ? ZoneId.of(values.get("zone")) : SimPolicy.ZONE,
                Boolean.parseBoolean(values.get("usb")), Boolean.parseBoolean(values.get("wireless")),Boolean.parseBoolean(values.get("next")));
        if (!values.equals(result.fields())) throw new IllegalArgumentException();
        return result;
    }
    static KitFile read(Context c,Uri uri) throws Exception {
        if (!"content".equals(uri.getScheme())) throw new IllegalArgumentException();
        try (var in=c.getContentResolver().openInputStream(uri); var bytes=new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            for (int n; (n=in.read(buf))!=-1;) {
                if (n==0 || bytes.size()+n>MAX) throw new IllegalArgumentException();
                bytes.write(buf,0,n);
            }
            return parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString());
        }
    }
    void write(Context c,Uri uri) throws Exception {
        if (!"content".equals(uri.getScheme())) throw new IllegalArgumentException();
        try (var out=c.getContentResolver().openOutputStream(uri,"wt")) { out.write(json().getBytes(StandardCharsets.UTF_8)); }
    }

    static List<KitFile> shelf(Context c) {
        var result = new ArrayList<KitFile>();
        for (var value : c.getSharedPreferences(KEY,0).getAll().values()) {
            try { result.add(parse((String)value)); } catch (Exception invalid) { /* Ignore damaged local entries. */ }
        }
        result.sort(java.util.Comparator.comparing(KitFile::title));
        return result;
    }
    void store(Context c,boolean add) {
        var prefs = c.getSharedPreferences(KEY,0);
        String key = java.util.UUID.nameUUIDFromBytes(json().getBytes(StandardCharsets.UTF_8)).toString();
        if (!add) { prefs.edit().remove(key).apply(); return; }
        if (prefs.contains(key)) throw new IllegalArgumentException("이미 저장한 킷이에요.");
        if (prefs.getAll().size()>=24) throw new IllegalArgumentException("내 킷은 24개까지 보관할 수 있어요.");
        prefs.edit().putString(key,json()).apply();
    }
}
