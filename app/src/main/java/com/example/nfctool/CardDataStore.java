package com.example.nfctool;

import android.content.Context;
import android.content.SharedPreferences;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.util.Base64;

import java.nio.charset.StandardCharsets;

/**
 * 卡片数据缓冲区：保存最近一次读取（或手动输入）的 NDEF 消息，
 * 供「写入实体卡」和「HCE 模拟」两种模式使用。
 */
public class CardDataStore {

    private static final String PREF = "card_store";
    private static final String KEY_NDEF = "ndef_b64";
    private static final String KEY_SUMMARY = "summary";

    public static void save(Context ctx, byte[] ndefMessageBytes, String summary) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY_NDEF, Base64.encodeToString(ndefMessageBytes, Base64.NO_WRAP))
                .putString(KEY_SUMMARY, summary)
                .apply();
    }

    /** 返回缓冲区中的 NDEF 消息；若为空返回 null。 */
    public static byte[] getMessage(Context ctx) {
        String b64 = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getString(KEY_NDEF, null);
        if (b64 == null) return null;
        try {
            return Base64.decode(b64, Base64.NO_WRAP);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String getSummary(Context ctx) {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getString(KEY_SUMMARY, "（缓冲区为空）");
    }

    public static boolean hasData(Context ctx) {
        return getMessage(ctx) != null;
    }

    /** 用一段纯文本构造标准 NDEF 文本记录消息。 */
    public static byte[] buildTextMessage(String text) {
        NdefRecord record = NdefRecord.createTextRecord("zh", text);
        return new NdefMessage(record).toByteArray();
    }

    /** 生成默认演示消息。 */
    public static byte[] buildDefaultMessage(Context ctx) {
        return buildTextMessage("你好，这条数据来自「NFC读写器」App");
    }

    static String utf8(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }
}
