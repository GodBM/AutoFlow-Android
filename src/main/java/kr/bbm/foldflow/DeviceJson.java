package kr.bbm.foldflow;

import java.util.HashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

final class DeviceJson {
    static JSONObject snapshot(SimPolicy.Snapshot value) throws JSONException {
        return new JSONObject().put("data", value.data()).put("active", value.active())
                .put("voice", value.voice()).put("sms", value.sms()).put("idle", value.idle())
                .put("sims", new JSONObject(value.sims().entrySet().stream().collect(
                        java.util.stream.Collectors.toMap(entry -> entry.getKey().toString(), Map.Entry::getValue))));
    }

    static SimPolicy.Snapshot snapshot(JSONObject json) throws JSONException {
        JSONObject table = json.getJSONObject("sims");
        Map<Integer, Integer> sims = new HashMap<>();
        for (java.util.Iterator<String> keys = table.keys(); keys.hasNext();) {
            String slot = keys.next();
            sims.put(Integer.parseInt(slot), table.getInt(slot));
        }
        return new SimPolicy.Snapshot(json.getInt("data"), json.getInt("active"), json.getInt("voice"),
                json.getInt("sms"), json.getBoolean("idle"), Map.copyOf(sims));
    }
}
