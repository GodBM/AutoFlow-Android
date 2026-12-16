package kr.bbm.foldflow;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

final class RuleStore {
    static final String KEY = "automation_rules_v1";
    private final SharedPreferences prefs;
    private String cached;
    private List<AutomationRule> decoded;

    RuleStore(Context context) {
        prefs = context.getSharedPreferences("fold_flow", 0);
        synchronized (RuleStore.class) {
            if (prefs.contains(KEY)) return; // [] is also a completed migration.
            try {
                var library = new ArrayList<>(new ShortcutStore(context).library());
                var rules = new ArrayList<AutomationRule>();
                var watches = prefs.getStringSet(AppWatch.IDS, Set.of());
                for (int i = 0; i < library.size(); i++) {
                    var s = library.get(i);
                    String pkg = watches.contains(s.id()) ? prefs.getString("app_open/" + s.id() + "/pkg", "") : "";
                    var rule = AutomationRule.legacy(s.id(), s.trigger(), pkg);
                    if (rule != null) rules.add(rule);
                    library.set(i, s.configured(null));
                }
                save(rules, library);
            } catch (Exception error) {
                throw new IllegalStateException("기존 자동화를 옮길 수 없어요.", error);
            }
        }
    }

    synchronized List<AutomationRule> all() {
        String raw = prefs.getString(KEY, "[]");
        if (raw.equals(cached)) return decoded;
        try {
            decoded = decode(new JSONArray(raw));
            cached = raw;
            return decoded;
        } catch (Exception error) { throw new IllegalStateException("자동화를 읽지 못했어요.", error); }
    }

    List<AutomationRule> linked(String id) {
        var result = new ArrayList<AutomationRule>();
        for (var r : all()) if (id.equals(r.shortcutId())) result.add(r);
        return result;
    }

    AutomationRule find(String id) {
        for (var r : all()) if (r.id().equals(id)) return r;
        throw new IllegalStateException("자동화를 찾을 수 없어요.");
    }

    static List<AutomationRule> decode(JSONArray items) throws Exception {
        var list = new ArrayList<AutomationRule>();
        for (int i = 0; i < items.length(); i++) {
            var o = items.getJSONObject(i);
            var packages = new ArrayList<String>();
            if (o.has("packages")) {
                var selected = o.getJSONArray("packages");
                for (int n=0; n<selected.length(); n++) packages.add(selected.getString(n));
            } else if (!o.optString("pkg").isEmpty()) packages.add(o.getString("pkg"));
            list.add(new AutomationRule(o.getString("id"), o.getString("shortcut"),
                    o.has("trigger") ? ShortcutStore.trigger(o.getJSONObject("trigger")) : null, packages));
        }
        return List.copyOf(list);
    }

    static JSONArray encode(List<AutomationRule> rules) throws Exception {
        var items = new JSONArray();
        for (var rule : rules) {
            var o = new JSONObject().put("id", rule.id()).put("shortcut", rule.shortcutId());
            if (rule.app()) {
                o.put("pkg", rule.pkg());
                if (rule.packages().size() > 1) o.put("packages", new JSONArray(rule.packages()));
            }
            else o.put("trigger", ShortcutStore.encodeTrigger(rule.trigger()));
            items.put(o);
        }
        return items;
    }

    void save(List<AutomationRule> rules, List<ShortcutStore.Shortcut> library) throws Exception {
        var edit = prefs.edit().putString(KEY, encode(rules).toString());
        if (library != null) edit.putString(ShortcutStore.LIBRARY, ShortcutStore.encodeLibrary(library));
        if (!edit.commit()) throw new IllegalStateException("자동화를 저장하지 못했어요.");
    }
}
