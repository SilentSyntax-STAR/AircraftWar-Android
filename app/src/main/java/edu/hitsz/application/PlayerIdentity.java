package edu.hitsz.application;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** A server-issued private token and public friend code, scoped to the selected server. */
public final class PlayerIdentity {
    private final SharedPreferences prefs;
    private final NetworkClient network;
    private final Map<String, List<NetworkClient.Reply>> pending = new HashMap<>();
    public PlayerIdentity(SharedPreferences prefs, NetworkClient network) { this.prefs = prefs; this.network = network; }
    public JSONObject get(String base) {
        try { return new JSONObject(prefs.getString("identity." + base, "{}")); }
        catch (JSONException e) { return new JSONObject(); }
    }
    public String token(String base) { return get(base).optString("token"); }
    public void forget(String base) { prefs.edit().remove("identity." + base).apply(); }
    public void ensure(String base, String name, NetworkClient.Reply reply) {
        JSONObject current = get(base);
        if (!current.optString("token").isEmpty()) { reply.accept(current, null); return; }
        if (pending.containsKey(base)) { pending.get(base).add(reply); return; }
        pending.put(base, new ArrayList<>(Collections.singletonList(reply)));
        network.request(base, "/api/players", NetworkClient.json("name", name), (data, error) -> {
            if (error == null && (data.optString("id").isEmpty() || data.optString("token").isEmpty())) error = "服务器未返回玩家身份";
            if (error == null) prefs.edit().putString("identity." + base, data.toString()).apply();
            List<NetworkClient.Reply> callbacks = pending.remove(base);
            for (NetworkClient.Reply callback : callbacks) callback.accept(data, error);
        });
    }
}
