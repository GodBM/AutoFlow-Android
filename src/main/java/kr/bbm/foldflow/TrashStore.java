package kr.bbm.foldflow;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import static kr.bbm.foldflow.CollectionsStore.Group;

/** All mutations run on Automations.IO. The library, memberships and trash use one editor commit. */
final class TrashStore {
    private static final String PREFIX = "trash_v1/";
    private static final String AUTO = "trash_auto", START = "trash_auto_start";
    private static final int JOB = 150130;
    private final Context app;
    private final SharedPreferences prefs;

    record Entry(String key, String type, String name, long time, int icon) {}
    TrashStore(Context c) {
        app = c.getApplicationContext();
        prefs = app.getSharedPreferences("fold_flow",0);
    }
    TrashPolicy policy() {
        return new TrashPolicy(prefs.getBoolean(AUTO,true),prefs.getLong(START,0));
    }
    void automatic(boolean auto) throws Exception {
        if (auto == policy().automatic()) return;
        purgeExpired();
        write(prefs.edit().putBoolean(AUTO,auto).putLong(START,System.currentTimeMillis()));
    }

    private List<Entry> entries() {
        var result = new ArrayList<Entry>();
        for (var pair : prefs.getAll().entrySet()) {
            if (!pair.getKey().startsWith(PREFIX)) continue;
            try {
                var o = new JSONObject((String)pair.getValue());
                int icon = switch (o.getString("type")) {
                    case "그룹" -> R.drawable.ic_folder;
                    case "자동화" -> R.drawable.ic_bolt;
                    default -> ShortcutIcon.IMAGES[o.optInt("icon",0)];
                };
                result.add(new Entry(pair.getKey(),o.getString("type"),o.getString("name"),o.getLong("time"),icon));
            } catch (Exception invalid) {
                // Never discard unrecognized data on a version downgrade.
                android.util.Log.w("AutoFlow","휴지통 항목을 읽을 수 없습니다.");
            }
        }
        result.sort(Comparator.comparingLong(Entry::time).reversed());
        return result;
    }
    List<Entry> visible() {
        long now = System.currentTimeMillis();
        var policy = policy();
        var list = entries();
        list.removeIf(item -> policy.expired(item.time(),now));
        return list;
    }
    void purgeExpired() {
        long now = System.currentTimeMillis();
        var policy = policy();
        if (!policy.automatic()) return;
        var edit = prefs.edit();
        for (var item : entries()) if (policy.expired(item.time(),now)) edit.remove(item.key());
        edit.apply();
    }
    void schedule() {
        try {
            var scheduler = app.getSystemService(JobScheduler.class);
            var policy = policy();
            long when = Long.MAX_VALUE;
            if (policy.automatic()) for (var item : entries()) when = Math.min(when,policy.deadline(item.time()));
            if (when == Long.MAX_VALUE) {
                if (scheduler.getPendingJob(JOB) != null) scheduler.cancel(JOB);
                return;
            }
            long delay = Math.max(1000,when-System.currentTimeMillis());
            scheduler.schedule(new JobInfo.Builder(JOB,new ComponentName(app,TrashJob.class))
                    .setPersisted(true).setMinimumLatency(delay).setOverrideDeadline(delay+3600000).build());
        } catch (RuntimeException ignored) { /* A foreground check also enforces expiration. */ }
    }

    private void write(SharedPreferences.Editor edit) throws Exception {
        if (!edit.commit()) throw new IllegalStateException("휴지통을 저장할 수 없어요.");
        schedule();
    }
    private JSONObject entry(String type, String title, int position) throws Exception {
        return new JSONObject().put("type",type).put("name",title).put("position",position)
                .put("time",System.currentTimeMillis());
    }
    private String put(SharedPreferences.Editor edit, JSONObject o) {
        String key = PREFIX + UUID.randomUUID();
        edit.putString(key,o.toString());
        return key;
    }

    private static JSONObject rules(JSONObject o, List<AutomationRule> all, List<AutomationRule> linked) throws Exception {
        var positions = new JSONArray();
        for (var r : linked) positions.put(all.indexOf(r));
        return o.put("rules",RuleStore.encode(linked)).put("positions",positions);
    }

    List<String> removeRule(AutomationRule rule, String title) throws Exception {
        var automation = new Automations(app);
        var all = automation.rules.all();
        if (automation.sim.pending(rule.shortcutId())) throw new IllegalStateException("이전 회선 전환을 먼저 확인하세요.");
        var rest = AutomationRule.replace(all,rule,null,0);
        var edit = prefs.edit().putString(RuleStore.KEY,RuleStore.encode(rest).toString());
        var key = put(edit,rules(entry("자동화",title,all.indexOf(rule)),all,List.of(rule)));
        automation.stop(rule);
        write(edit);
        return List.of(key);
    }

    List<String> removeGroup(Group group) throws Exception {
        var groups = new ArrayList<>(new CollectionsStore(app).all());
        int at = groups.indexOf(group);
        if (at < 0) throw new IllegalStateException("그룹을 다시 확인하세요.");
        groups.remove(at);
        var edit = prefs.edit().putString("shortcut_groups",CollectionsStore.encode(groups));
        var key = put(edit,entry("그룹",group.name(),at).put("id",group.id()).put("members",new JSONArray(group.members())));
        write(edit);
        return List.of(key);
    }

    private static boolean owned(String key, String id) {
        return key.equals("icon/"+id) || key.equals("tone/"+id) || key.equals("observed/"+id) || key.startsWith("period/"+id+"/") || key.equals("panels/"+id) || key.equals(AutomationNotifications.PIN+"/"+id)
                || key.equals(AutomationNotifications.SHOW+"/"+id) || key.equals("sim_record_"+id)
                || key.equals("month/"+id) || key.startsWith("mark/"+id+"/");
    }

    List<String> removeCards(Set<String> ids) throws Exception {
        var automation = new Automations(app);
        var cards = new ShortcutStore(app).library();
        var all = automation.rules.all();
        var rest = new ArrayList<>(all);
        var library = new ArrayList<>(cards);
        var collections = new CollectionsStore(app);
        var groups = collections.all();
        var stars = new HashSet<>(prefs.getStringSet("favorites",Set.of()));
        var access = Automations.access(prefs);
        var values = prefs.getAll();
        var keys = new ArrayList<String>();
        var edit = prefs.edit();
        for (int index=0; index<cards.size(); index++) {
            var s = cards.get(index);
            var id = s.id();
            if (!ids.contains(id)) continue;
            if (automation.sim.pending(id)) throw new IllegalStateException("이전 전환을 확인한 후 삭제하세요.");
            var linked = automation.rules.linked(id);
            var metadata = new JSONObject();
            for (var value : values.entrySet()) if (owned(value.getKey(),id)) {
                metadata.put(value.getKey(),value.getValue());
                edit.remove(value.getKey());
            }
            var item = entry("단축어",s.title(),index).put("card",ShortcutStore.encodeLibrary(List.of(s)))
                    .put("icon",ShortcutIcon.index(prefs,s)).put("enabled",access.allows(id))
                    .put("star",stars.remove(id)).put("groups",new JSONArray(collections.groupsOf(id)))
                    .put("metadata",metadata);
            keys.add(put(edit,rules(item,all,linked)));
            for (var g : groups) g.members().remove(id);
            access = access.withEnabled(id,true);
            rest.removeAll(linked);
            library.remove(s);
        }
        if (keys.size() != ids.size()) throw new IllegalStateException("목록을 다시 확인하세요.");
        edit.putString(ShortcutStore.LIBRARY,ShortcutStore.encodeLibrary(library))
                .putString(RuleStore.KEY,RuleStore.encode(rest).toString())
                .putStringSet(ShortcutAccess.KEY,access.paused()).putStringSet("favorites",stars)
                .putString("shortcut_groups",CollectionsStore.encode(groups));
        for (var rule : all) if (ids.contains(rule.shortcutId())) automation.stop(rule);
        write(edit);
        for (var id : ids) {
            try { Tiles.remove(app,id); }
            catch (RuntimeException ignored) { /* The library no longer contains this shortcut. */ }
            new HomePins(app).disconnect(id,true);
        }
        return keys;
    }

    private static Set<String> strings(JSONArray array) throws Exception {
        var ids = new HashSet<String>();
        for (int i=0; i<array.length(); i++) ids.add(array.getString(i));
        return ids;
    }
    private JSONObject read(String key) throws Exception {
        if (!key.startsWith(PREFIX) || !prefs.contains(key)) throw new IllegalStateException("이미 처리된 항목이에요.");
        var item = new JSONObject(prefs.getString(key,""));
        if (policy().expired(item.getLong("time"),System.currentTimeMillis()))
            throw new IllegalStateException("보관 기간이 만료됐어요.");
        return item;
    }

    void erase(List<String> keys) throws Exception {
        var edit = prefs.edit();
        for (var key : keys) if (key.startsWith(PREFIX)) edit.remove(key);
        write(edit);
    }

    private record SavedRule(AutomationRule rule, int at) {}
    boolean restore(List<String> keys) throws Exception {
        var library = new ArrayList<>(new ShortcutStore(app).library());
        var groups = new ArrayList<>(new CollectionsStore(app).all());
        var access = Automations.access(prefs);
        var stars = new HashSet<>(prefs.getStringSet("favorites",Set.of()));
        var rules = new RuleStore(app).all();
        var insertions = new ArrayList<SavedRule>();
        var edit = prefs.edit();
        for (var key : keys) {
            var o = read(key);
            int position = o.getInt("position");
            switch (o.getString("type")) {
                case "그룹" -> {
                    String name = o.getString("name");
                    for (var g : groups) if (g.name().equalsIgnoreCase(name))
                        throw new IllegalStateException("같은 이름의 그룹이 있어요. 먼저 이름을 변경하세요.");
                    var members = strings(o.getJSONArray("members"));
                    members.removeIf(id -> library.stream().noneMatch(s -> s.id().equals(id)));
                    TrashPolicy.insert(groups,new Group(o.getString("id"),name,members),position);
                }
                case "단축어" -> {
                    var s = ShortcutStore.decodeLibrary(o.getString("card")).get(0);
                    String id = s.id();
                    if (library.stream().anyMatch(v -> v.id().equals(id))) throw new IllegalStateException("이미 있는 단축어예요.");
                    TrashPolicy.insert(library,s,position);
                    if (o.getBoolean("star")) stars.add(id);
                    access = access.withEnabled(id,o.getBoolean("enabled"));
                    var joined = strings(o.getJSONArray("groups"));
                    for (var group : groups) if (joined.contains(group.id())) group.members().add(id);
                    var metadata = o.getJSONObject("metadata");
                    for (var it=metadata.keys(); it.hasNext();) {
                        var name = it.next();
                        if (!owned(name,id)) throw new IllegalStateException("복원할 설정이 올바르지 않아요.");
                        if (name.startsWith("icon/") || name.startsWith("tone/") || name.startsWith("panels/")) edit.putInt(name,metadata.getInt(name));
                        else if (name.startsWith("sim_record_")) edit.putString(name,metadata.getString(name));
                        else if (name.startsWith("observed/") || name.startsWith("period/") || name.startsWith("month/") || name.startsWith("mark/")) edit.putLong(name,metadata.getLong(name));
                        else edit.putBoolean(name,metadata.getBoolean(name));
                    }
                }
                case "자동화" -> { /* Its shortcut must still exist when the rule is restored. */ }
                default -> throw new IllegalStateException("지원하지 않는 항목이에요.");
            }
            if (o.has("rules")) {
                var saved = RuleStore.decode(o.getJSONArray("rules"));
                for (int i=0; i<saved.size(); i++) insertions.add(new SavedRule(saved.get(i),o.getJSONArray("positions").getInt(i)));
            }
            edit.remove(key);
        }
        insertions.sort(Comparator.comparingInt(SavedRule::at));
        for (var saved : insertions) {
            var r = saved.rule();
            var parent = library.stream().filter(s -> s.id().equals(r.shortcutId())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("연결할 단축어를 먼저 복원하세요."));
            r.validate(parent.steps());
            rules = AutomationRule.replace(rules,null,r,saved.at());
        }
        // Neither enabled IDs nor app detection permissions are archived.
        write(edit.putString(ShortcutStore.LIBRARY,ShortcutStore.encodeLibrary(library))
                .putString(RuleStore.KEY,RuleStore.encode(rules).toString())
                .putStringSet(ShortcutAccess.KEY,access.paused()).putStringSet("favorites",stars)
                .putString("shortcut_groups",CollectionsStore.encode(groups)));
        return !insertions.isEmpty();
    }
}
