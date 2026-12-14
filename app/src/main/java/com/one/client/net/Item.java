package com.one.client.net;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 列表项的统一视图模型 */
public class Item {

    public String id;
    public String title;
    public String cover;
    public String subtitle;
    public String extra;

    public static Item fromActor(JSONObject o, OneClient client) {
        Item i = new Item();
        i.id = o.optString("id");
        i.title = o.optString("main_name", o.optString("name"));
        i.cover = client.absoluteUrl(o.optString("thumb", o.optString("thumbnail")));
        i.subtitle = o.optString("japanese_name", "");
        int score = o.optInt("score", 0);
        if (score > 0) i.extra = String.valueOf(score);
        return i;
    }

    public static Item fromArticle(JSONObject o, OneClient client) {
        Item i = new Item();
        i.id = o.optString("id");
        i.title = o.optString("title", o.optString("video_name"));
        i.cover = client.absoluteUrl(o.optString("thumb", o.optString("thumbnail")));
        i.subtitle = o.optString("published_at", "");
        int like = o.optInt("like_number", 0);
        if (like > 0) i.extra = "♥ " + like;
        return i;
    }

    public static List<Item> list(JSONArray arr, boolean actor, OneClient client) {
        List<Item> out = new ArrayList<>();
        if (arr == null) return out;
        for (int k = 0; k < arr.length(); k++) {
            JSONObject o = arr.optJSONObject(k);
            if (o == null) continue;
            out.add(actor ? fromActor(o, client) : fromArticle(o, client));
        }
        return out;
    }
}
