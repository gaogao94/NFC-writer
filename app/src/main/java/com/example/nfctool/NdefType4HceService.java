package com.example.nfctool;

import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;

import java.util.Arrays;

/**
 * HCE 卡片模拟服务：把本机模拟成一张 NFC Forum Type 4 标准 NDEF 标签。
 *
 * 另一部手机（安卓/iPhone）或任意 NFC 读卡器贴近本机背面时，
 * 会像读一张普通 NFC 标签一样读到缓冲区里的 NDEF 数据。
 *
 * 协议流程（ISO 7816-4 / NFC Forum Type 4 Tag Operation）：
 *   1. SELECT AID  D2760000850101  → 9000
 *   2. SELECT FILE E103（CC 文件）  → 9000
 *   3. READ BINARY 读取 CC（能力容器，15 字节）
 *   4. SELECT FILE E104（NDEF 文件）→ 9000
 *   5. READ BINARY 读取 NLEN(2 字节) + NDEF 消息
 */
public class NdefType4HceService extends HostApduService {

    private static final byte[] SW_OK = {(byte) 0x90, 0x00};
    private static final byte[] SW_FILE_NOT_FOUND = {(byte) 0x6A, (byte) 0x82};
    private static final byte[] SW_WRONG_PARAMS = {(byte) 0x6B, 0x00};

    private static final byte[] AID_NDEF = {
            (byte) 0xD2, 0x76, 0x00, 0x00, (byte) 0x85, 0x01, 0x01};

    private static final int FILE_NONE = 0;
    private static final int FILE_CC = 1;
    private static final int FILE_NDEF = 2;

    /**
     * CC（Capability Container）文件，15 字节：
     *   CCLEN=000F, MappingVersion=0x20(v2.0), MLe=00FF, MLc=00FF,
     *   NDEF File Control TLV: T=04 L=06 FileID=E104 MaxSize=0800(2KB)
     *   ReadAccess=0x00（可读）, WriteAccess=0xFF（不可写）
     */
    private static final byte[] CC_FILE = {
            0x00, 0x0F,
            0x20,
            0x00, (byte) 0xFF,
            0x00, (byte) 0xFF,
            0x04, 0x06,
            (byte) 0xE1, 0x04,
            0x08, 0x00,
            0x00,
            (byte) 0xFF
    };

    private int selectedFile = FILE_NONE;

    @Override
    public byte[] processCommandApdu(byte[] apdu, Bundle extras) {
        if (apdu == null || apdu.length < 5) return SW_WRONG_PARAMS;

        byte ins = apdu[1];

        // SELECT（CLA=00, INS=A4）
        if (ins == (byte) 0xA4) {
            byte p1 = apdu[2];
            int lc = apdu[4] & 0xFF;

            if (p1 == 0x04) {
                // SELECT by DF name (AID)
                if (lc == AID_NDEF.length && apdu.length >= 5 + lc) {
                    byte[] aid = Arrays.copyOfRange(apdu, 5, 5 + lc);
                    if (Arrays.equals(aid, AID_NDEF)) {
                        selectedFile = FILE_NONE;
                        return SW_OK;
                    }
                }
                return SW_FILE_NOT_FOUND;
            } else if (p1 == 0x00) {
                // SELECT by File ID
                if (lc == 2 && apdu.length >= 7) {
                    int fid = ((apdu[5] & 0xFF) << 8) | (apdu[6] & 0xFF);
                    if (fid == 0xE103) {
                        selectedFile = FILE_CC;
                        return SW_OK;
                    } else if (fid == 0xE104) {
                        selectedFile = FILE_NDEF;
                        return SW_OK;
                    }
                }
                return SW_FILE_NOT_FOUND;
            }
            return SW_FILE_NOT_FOUND;
        }

        // READ BINARY（CLA=00, INS=B0）
        if (ins == (byte) 0xB0) {
            int offset = ((apdu[2] & 0xFF) << 8) | (apdu[3] & 0xFF);
            int le = apdu[4] & 0xFF;
            if (le == 0) le = 256;

            byte[] file;
            if (selectedFile == FILE_CC) {
                file = CC_FILE;
            } else if (selectedFile == FILE_NDEF) {
                file = buildNdefFile();
            } else {
                return SW_FILE_NOT_FOUND;
            }

            if (offset >= file.length) return SW_WRONG_PARAMS;
            int end = Math.min(offset + le, file.length);
            byte[] data = Arrays.copyOfRange(file, offset, end);
            byte[] resp = Arrays.copyOf(data, data.length + 2);
            resp[resp.length - 2] = SW_OK[0];
            resp[resp.length - 1] = SW_OK[1];
            return resp;
        }

        return SW_FILE_NOT_FOUND;
    }

    /** NDEF 文件 = 2 字节 NLEN + NDEF 消息。 */
    private byte[] buildNdefFile() {
        byte[] msg = CardDataStore.getMessage(this);
        if (msg == null) msg = CardDataStore.buildDefaultMessage(this);
        byte[] file = new byte[msg.length + 2];
        file[0] = (byte) ((msg.length >> 8) & 0xFF);
        file[1] = (byte) (msg.length & 0xFF);
        System.arraycopy(msg, 0, file, 2, msg.length);
        return file;
    }

    @Override
    public void onDeactivated(int reason) {
        selectedFile = FILE_NONE;
    }
}
