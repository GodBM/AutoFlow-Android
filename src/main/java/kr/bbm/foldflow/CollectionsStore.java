package kr.bbm.foldflow;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Membership uses stable shortcut IDs. A shortcut may belong to multiple groups. */
final class CollectionsStore {
    record Group(String id, String name, Set<String> members) {}
    private final SharedPreferences prefs;
    private final List<Group> groups = new ArrayList<>();
    private final Set<String> stars;

    CollectionsStore(Context context) {
        prefs = context.getSharedPreferences("fold_flow", Context.MODE_PRIVATE);
        stars = new HashSet<>(prefs.getStringSet("favorites", Set.of()));
        try {
            JSONArray data = new JSONArray(prefs.getString("shortcut_groups", "[]"));
            for (int i = 0; i < data.length(); i++) {
                var json = data.getJSONObject(i);
                var ids = json.getJSONArray("ids");
                var members = new HashSet<String>();
                for (int j = 0; j < ids.length(); j++) members.add(ids.getString(j));
                groups.add(new Group(json.getString("id"), json.getString("name"), members));
            }
        } catch (org.json.JSONException error) { throw new IllegalStateException("그룹 정보를 읽을 수 없습니다.", error); }
    }

    List<Group> all() { return List.copyOf(groups); }
    Group find(String id) { return groups.stream().filter(g -> g.id().equals(id)).findFirst().orElse(null); }
    boolean starred(String id) { return stars.contains(id); }
    void star(String id, boolean value) {
        if (value) stars.add(id); else stars.remove(id);
        prefs.edit().putStringSet("favorites", new HashSet<>(stars)).apply();
    }

    Group save(Group group, String name, Set<String> members) {
        if (name.isBlank() || name.length() > 40) throw new IllegalArgumentException("그룹 이름은 1~40자로 입력하세요.");
        for (var other : groups)
            if (other != group && name.equalsIgnoreCase(other.name())) throw new IllegalArgumentException("이미 있는 그룹 이름입니다.");
        var replacement = new Group(group == null ? UUID.randomUUID().toString() : group.id(), name, new HashSet<>(members));
        if (group == null) groups.add(replacement); else groups.set(groups.indexOf(group), replacement);
        persist();
        return replacement;
    }

    Set<String> groupsOf(String id) {
        var result = new HashSet<String>();
        for (var group : groups) if (group.members().contains(id)) result.add(group.id());
        return Set.copyOf(result);
    }
    void membership(String id, Set<String> selected) {
        for (Group group : groups) {
            if (selected.contains(group.id())) group.members().add(id); else group.members().remove(id);
        }
        persist();
    }

    private void persist() { prefs.edit().putString("shortcut_groups", encode(groups)).apply(); }
    static String encode(List<Group> groups) {
        JSONArray data = new JSONArray();
        try {
            for (var group : groups) data.put(new JSONObject().put("id", group.id()).put("name", group.name())
                    .put("ids", new JSONArray(group.members())));
        } catch (org.json.JSONException error) { throw new IllegalStateException(error); }
        return data.toString();
    }
}
