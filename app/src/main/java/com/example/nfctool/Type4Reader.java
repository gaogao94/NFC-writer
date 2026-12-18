package com.example.nfctool;

import android.nfc.Tag;
import android.nfc.tech.IsoDep;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * 通过 ISO-DEP APDU 手动读取 NFC Forum Type 4 标签的 NDEF 数据。
 * 用于读取开启了 HCE 模拟模式的手机（或标准 Type 4 卡片），
 * 即使系统没有自动识别出 NDEF 技术也能读到。
 */
public class Type4Reader {

    private static final byte[] AID_NDEF = {
            (byte) 0xD2, 0x76, 0x00, 0x00, (byte) 0x85, 0x01, 0x01};

    private static boolean isOk(byte[] resp) {
        return resp != null && resp.length >= 2
                && resp[resp.length - 2] == (byte) 0x90
                && resp[resp.length - 1] == (byte) 0x00;
    }

    /** 读取成功返回 NDEF 消息字节，失败返回 null。 */
    public static byte[] read(Tag tag) {
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) return null;
        try {
            iso.connect();
            iso.setTimeout(3000);

            // 1. SELECT NDEF Tag Application (AID D2760000850101)
            byte[] selectAid = new byte[5 + AID_NDEF.length + 1];
            selectAid[0] = 0x00; selectAid[1] = (byte) 0xA4;
            selectAid[2] = 0x04; selectAid[3] = 0x00;
            selectAid[4] = (byte) AID_NDEF.length;
            System.arraycopy(AID_NDEF, 0, selectAid, 5, AID_NDEF.length);
            selectAid[selectAid.length - 1] = 0x00;
            if (!isOk(iso.transceive(selectAid))) return null;

            // 2. SELECT NDEF 文件 (E104)
            byte[] selectFile = {0x00, (byte) 0xA4, 0x00, 0x0C, 0x02,
                    (byte) 0xE1, 0x04, 0x00};
            if (!isOk(iso.transceive(selectFile))) return null;

            // 3. 读前 2 字节得到 NLEN
            byte[] nlenResp = iso.transceive(new byte[]{0x00, (byte) 0xB0, 0x00, 0x00, 0x02});
            if (!isOk(nlenResp) || nlenResp.length < 4) return null;
            int nlen = ((nlenResp[0] & 0xFF) << 8) | (nlenResp[1] & 0xFF);
            if (nlen <= 0 || nlen > 65535) return null;

            // 4. 分块读取 NDEF 数据（单次 Le 最大 255）
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int offset = 2;
            int remaining = nlen;
            while (remaining > 0) {
                int chunk = Math.min(remaining, 250);
                byte[] cmd = {0x00, (byte) 0xB0,
                        (byte) ((offset >> 8) & 0xFF), (byte) (offset & 0xFF),
                        (byte) chunk};
                byte[] resp = iso.transceive(cmd);
                if (!isOk(resp) || resp.length < 2) return null;
                out.write(resp, 0, resp.length - 2);
                offset += resp.length - 2;
                remaining -= resp.length - 2;
            }
            return Arrays.copyOf(out.toByteArray(), Math.min(nlen, out.size()));
        } catch (IOException | SecurityException e) {
            return null;
        } finally {
            try { iso.close(); } catch (Exception ignored) { }
        }
    }
}
