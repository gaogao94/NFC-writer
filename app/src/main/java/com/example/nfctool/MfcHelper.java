package com.example.nfctool;

import android.content.Context;
import android.content.SharedPreferences;

import android.nfc.Tag;
import android.nfc.tech.MifareClassic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mifare Classic 扇区级读写：
 *  - dump()：用内置常见密钥字典 + 用户自定义密钥逐扇区认证，读出全部块数据
 *  - writeDump()：把 dump 写入目标卡（复制到 CUID 等 UID 可写复制卡）
 *
 * 注意：加密扇区（密钥不在字典中）无法读取，手机端无解。
 */
public class MfcHelper {

    /** 常见默认/弱密钥字典 */
    private static final String[] BUILTIN_KEYS = {
            "FFFFFFFFFFFF", // 出厂默认
            "A0A1A2A3A4A5", // MAD 密钥
            "B0B1B2B3B4B5",
            "D3F7D3F7D3F7", // NDEF 公开密钥
            "000000000000",
            "AABBCCDDEEFF",
            "1A982C7E459A",
            "714C5C886E97",
            "587EE5F9350F",
            "A0478CC39091",
            "533CB6C723F6",
            "8FD0A4F256E9",
    };

    private static final String PREF = "card_store";
    private static final String PREFS_CUSTOM_KEYS = "mfc_custom_keys";

    // ---------------- 密钥管理 ----------------

    public static boolean addCustomKey(Context ctx, String hex) {
        String k = hex == null ? "" : hex.trim().toUpperCase(Locale.US);
        if (!k.matches("[0-9A-F]{12}")) return false;
        SharedPreferences p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        Set<String> set = new HashSet<>(p.getStringSet(PREFS_CUSTOM_KEYS, new HashSet<>()));
        set.add(k);
        p.edit().putStringSet(PREFS_CUSTOM_KEYS, set).apply();
        return true;
    }

    public static List<byte[]> allKeys(Context ctx) {
        List<byte[]> keys = new ArrayList<>();
        for (String h : BUILTIN_KEYS) keys.add(hexToBytes(h));
        Set<String> custom = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getStringSet(PREFS_CUSTOM_KEYS, new HashSet<>());
        for (String h : custom) keys.add(hexToBytes(h));
        return keys;
    }

    // ---------------- 读取（dump） ----------------

    public static MfcDump dump(Context ctx, Tag tag) throws IOException {
        MifareClassic mc = MifareClassic.get(tag);
        if (mc == null) return null;
        mc.connect();
        try {
            MfcDump d = new MfcDump();
            d.uid = bytesToHex(tag.getId());
            d.sectorCount = mc.getSectorCount();
            d.blockCount = mc.getBlockCount();
            d.typeName = typeName(mc.getType()) + " / " + mc.getSize() + "B";
            d.sectorKeys = new String[d.sectorCount];
            d.sectorKeyTypes = new String[d.sectorCount];
            d.blocks = new String[d.sectorCount][];

            List<byte[]> keys = allKeys(ctx);
            for (int s = 0; s < d.sectorCount; s++) {
                int blocksInSector = mc.getBlockCountInSector(s);
                d.blocks[s] = new String[blocksInSector];

                boolean authed = false;
                // 先试 KeyA，再试 KeyB
                for (byte[] key : keys) {
                    try {
                        if (mc.authenticateSectorWithKeyA(s, key)) {
                            d.sectorKeys[s] = bytesToHex(key);
                            d.sectorKeyTypes[s] = "A";
                            authed = true;
                            break;
                        }
                    } catch (IOException e) {
                        reconnect(mc);
                    } catch (SecurityException ignored) { }
                }
                if (!authed) {
                    for (byte[] key : keys) {
                        try {
                            if (mc.authenticateSectorWithKeyB(s, key)) {
                                d.sectorKeys[s] = bytesToHex(key);
                                d.sectorKeyTypes[s] = "B";
                                authed = true;
                                break;
                            }
                        } catch (IOException e) {
                            reconnect(mc);
                        } catch (SecurityException ignored) { }
                    }
                }
                if (!authed) continue; // 加密扇区，跳过

                int firstBlock = mc.sectorToBlock(s);
                for (int b = 0; b < blocksInSector; b++) {
                    try {
                        d.blocks[s][b] = bytesToHex(mc.readBlock(firstBlock + b));
                    } catch (IOException e) {
                        d.blocks[s][b] = null;
                        reconnect(mc);
                        // 重新认证，保证后续块可读
                        try {
                            byte[] key = hexToBytes(d.sectorKeys[s]);
                            if ("B".equals(d.sectorKeyTypes[s])) {
                                mc.authenticateSectorWithKeyB(s, key);
                            } else {
                                mc.authenticateSectorWithKeyA(s, key);
                            }
                        } catch (Exception ignored) { }
                    }
                }
            }
            return d;
        } finally {
            try { mc.close(); } catch (Exception ignored) { }
        }
    }

    // ---------------- 写入（复制到目标卡） ----------------

    public static String writeDump(Tag tag, MfcDump d) {
        MifareClassic mc = MifareClassic.get(tag);
        if (mc == null) return "❌ 目标不是 Mifare Classic 卡";

        StringBuilder log = new StringBuilder();
        int ok = 0, fail = 0, skipped = 0;
        try {
            mc.connect();
            int targetSectors = Math.min(d.sectorCount, mc.getSectorCount());
            if (mc.getSectorCount() < d.sectorCount) {
                log.append("⚠ 目标卡容量较小，只写入前 ").append(targetSectors).append(" 个扇区\n");
            }

            for (int s = 0; s < targetSectors; s++) {
                if (d.sectorKeys[s] == null) {
                    skipped += d.blocks[s].length;
                    log.append("扇区 ").append(s).append("：跳过（源卡该扇区未认证）\n");
                    continue;
                }
                byte[] key = hexToBytes(d.sectorKeys[s]);
                boolean authed;
                try {
                    authed = mc.authenticateSectorWithKeyA(s, key)
                            || mc.authenticateSectorWithKeyB(s, key);
                } catch (IOException e) {
                    reconnect(mc);
                    authed = false;
                    try {
                        authed = mc.authenticateSectorWithKeyA(s, key)
                                || mc.authenticateSectorWithKeyB(s, key);
                    } catch (Exception ignored) { }
                }
                if (!authed) {
                    fail += d.blocks[s].length;
                    log.append("扇区 ").append(s).append("：认证失败（目标卡密钥不同？）\n");
                    continue;
                }

                int firstBlock = mc.sectorToBlock(s);
                int blocksInSector = Math.min(d.blocks[s].length, mc.getBlockCountInSector(s));
                for (int b = 0; b < blocksInSector; b++) {
                    String data = d.blocks[s][b];
                    if (data == null) { skipped++; continue; }
                    int blockIndex = firstBlock + b;
                    try {
                        mc.writeBlock(blockIndex, hexToBytes(data));
                        ok++;
                    } catch (Exception e) {
                        fail++;
                        log.append("块 ").append(blockIndex).append(" 写入失败");
                        if (blockIndex == 0) {
                            log.append("（0块含UID，仅 CUID 等 UID 可写复制卡能写）");
                        }
                        log.append('\n');
                        try {
                            reconnect(mc);
                            mc.authenticateSectorWithKeyA(s, key);
                        } catch (Exception ignored) { }
                    }
                }
            }
        } catch (IOException e) {
            return "❌ 卡片连接失败: " + e.getMessage() + "\n（写入过程中请不要移动卡片）";
        } finally {
            try { mc.close(); } catch (Exception ignored) { }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(fail == 0 ? "✅ 复制完成\n" : "⚠ 复制结束（有失败块）\n");
        sb.append("成功 ").append(ok).append(" 块");
        if (fail > 0) sb.append("，失败 ").append(fail).append(" 块");
        if (skipped > 0) sb.append("，跳过 ").append(skipped).append(" 块");
        sb.append("\n目标卡 UID: ").append(bytesToHex(tag.getId())).append("\n\n");
        sb.append(log);
        return sb.toString();
    }

    // ---------------- 工具 ----------------

    private static void reconnect(MifareClassic mc) throws IOException {
        try { mc.close(); } catch (Exception ignored) { }
        mc.connect();
    }

    private static String typeName(int type) {
        switch (type) {
            case MifareClassic.TYPE_CLASSIC: return "Mifare Classic";
            case MifareClassic.TYPE_PLUS: return "Mifare Plus";
            case MifareClassic.TYPE_PRO: return "Mifare Pro";
            default: return "Mifare 未知类型";
        }
    }

    public static String bytesToHex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02X", b));
        return sb.toString();
    }

    public static byte[] hexToBytes(String hex) {
        int len = hex.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
