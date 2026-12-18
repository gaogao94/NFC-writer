package com.example.nfctool;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Mifare Classic 卡片数据镜像（dump）：保存每个扇区的认证密钥和全部块数据。
 * 通过 JSON 存入 SharedPreferences，供「复制MFC卡」模式使用。
 */
public class MfcDump {

    public String uid;
    public String typeName;
    public int sectorCount;
    public int blockCount;
    /** 每扇区认证成功的密钥（HEX），null = 未认证 */
    public String[] sectorKeys;
    /** 每扇区使用的密钥类型："A" / "B" / null */
    public String[] sectorKeyTypes;
    /** blocks[扇区][扇区内块号] = 16 字节 HEX，null = 未读出 */
    public String[][] blocks;

    public int authenticatedSectors() {
        int n = 0;
        if (sectorKeys != null) {
            for (String k : sectorKeys) if (k != null) n++;
        }
        return n;
    }

    // ---------------- 持久化 ----------------

    private static final String PREF = "card_store";
    private static final String KEY_MFC = "mfc_dump_json";

    public void save(Context ctx) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putString(KEY_MFC, toJson()).apply();
    }

    public static MfcDump load(Context ctx) {
        String json = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getString(KEY_MFC, null);
        if (json == null) return null;
        try {
            return fromJson(json);
        } catch (JSONException e) {
            return null;
        }
    }

    // ---------------- JSON 序列化 ----------------

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("uid", uid);
            o.put("typeName", typeName);
            o.put("sectorCount", sectorCount);
            o.put("blockCount", blockCount);
            JSONArray keys = new JSONArray();
            JSONArray keyTypes = new JSONArray();
            for (int s = 0; s < sectorCount; s++) {
                keys.put(sectorKeys[s] == null ? JSONObject.NULL : sectorKeys[s]);
                keyTypes.put(sectorKeyTypes[s] == null ? JSONObject.NULL : sectorKeyTypes[s]);
            }
            o.put("sectorKeys", keys);
            o.put("sectorKeyTypes", keyTypes);
            JSONArray sectors = new JSONArray();
            for (int s = 0; s < sectorCount; s++) {
                JSONArray sec = new JSONArray();
                if (blocks[s] != null) {
                    for (String b : blocks[s]) {
                        sec.put(b == null ? JSONObject.NULL : b);
                    }
                }
                sectors.put(sec);
            }
            o.put("blocks", sectors);
            return o.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static MfcDump fromJson(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        MfcDump d = new MfcDump();
        d.uid = o.optString("uid");
        d.typeName = o.optString("typeName");
        d.sectorCount = o.getInt("sectorCount");
        d.blockCount = o.getInt("blockCount");
        JSONArray keys = o.getJSONArray("sectorKeys");
        JSONArray keyTypes = o.getJSONArray("sectorKeyTypes");
        d.sectorKeys = new String[d.sectorCount];
        d.sectorKeyTypes = new String[d.sectorCount];
        for (int s = 0; s < d.sectorCount; s++) {
            d.sectorKeys[s] = keys.isNull(s) ? null : keys.getString(s);
            d.sectorKeyTypes[s] = keyTypes.isNull(s) ? null : keyTypes.getString(s);
        }
        JSONArray sectors = o.getJSONArray("blocks");
        d.blocks = new String[d.sectorCount][];
        for (int s = 0; s < d.sectorCount; s++) {
            JSONArray sec = sectors.getJSONArray(s);
            d.blocks[s] = new String[sec.length()];
            for (int b = 0; b < sec.length(); b++) {
                d.blocks[s][b] = sec.isNull(b) ? null : sec.getString(b);
            }
        }
        return d;
    }
}
