package com.example.nfctool;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.MifareClassic;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

public class MainActivity extends Activity implements NfcAdapter.ReaderCallback {

    private static final int MODE_READ = 0;
    private static final int MODE_WRITE_NDEF = 1;
    private static final int MODE_EMULATE = 2;
    private static final int MODE_MFC_CLONE = 3;

    private NfcAdapter nfcAdapter;
    private int mode = MODE_READ;

    private TextView tvStatus, tvResult, tvBuffer;
    private Button btnRead, btnWrite, btnEmulate, btnMfc;
    private EditText etText, etKey;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvResult = findViewById(R.id.tvResult);
        tvBuffer = findViewById(R.id.tvBuffer);
        btnRead = findViewById(R.id.btnRead);
        btnWrite = findViewById(R.id.btnWrite);
        btnEmulate = findViewById(R.id.btnEmulate);
        btnMfc = findViewById(R.id.btnMfc);
        etText = findViewById(R.id.etText);
        etKey = findViewById(R.id.etKey);
        Button btnUseText = findViewById(R.id.btnUseText);
        Button btnAddKey = findViewById(R.id.btnAddKey);
        Button btnNfcSettings = findViewById(R.id.btnNfcSettings);

        btnRead.setOnClickListener(v -> setMode(MODE_READ));
        btnWrite.setOnClickListener(v -> setMode(MODE_WRITE_NDEF));
        btnEmulate.setOnClickListener(v -> setMode(MODE_EMULATE));
        btnMfc.setOnClickListener(v -> setMode(MODE_MFC_CLONE));
        btnNfcSettings.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)));
        btnUseText.setOnClickListener(v -> {
            String text = etText.getText().toString().trim();
            if (text.isEmpty()) {
                toast("请先输入文本内容");
                return;
            }
            CardDataStore.save(this, CardDataStore.buildTextMessage(text),
                    "自定义文本: " + text);
            refreshBuffer();
            toast("已存入 NDEF 缓冲区");
        });
        btnAddKey.setOnClickListener(v -> {
            String key = etKey.getText().toString().trim();
            if (MfcHelper.addCustomKey(this, key)) {
                toast("密钥已加入密钥库：" + key.toUpperCase(Locale.US));
                etKey.setText("");
            } else {
                toast("密钥格式不对：需要 12 位十六进制，如 FFFFFFFFFFFF");
            }
        });

        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        if (nfcAdapter == null) {
            tvStatus.setText("⚠ 本机不支持 NFC，App 无法工作");
            btnRead.setEnabled(false);
            btnWrite.setEnabled(false);
            btnEmulate.setEnabled(false);
            btnMfc.setEnabled(false);
            return;
        }
        setMode(MODE_READ);
        refreshBuffer();
    }

    private void setMode(int m) {
        mode = m;
        styleButtons();
        if (nfcAdapter == null) return;

        if (mode == MODE_EMULATE) {
            nfcAdapter.disableReaderMode(this);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            tvStatus.setText("📡 模拟模式已开启\n保持本界面常亮，把本机背面贴近另一部手机，\n对方即可像读普通 NFC 卡一样读到 NDEF 缓冲区数据。");
            tvResult.setText("当前模拟的数据：\n" + CardDataStore.getSummary(this));
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (mode == MODE_READ) {
                tvStatus.setText("🔍 读卡模式\n贴近卡片：NDEF 卡直接解析；Mifare Classic 卡自动用密钥库逐扇区读取。");
            } else if (mode == MODE_WRITE_NDEF) {
                tvStatus.setText("✏️ 写入 NDEF 卡模式\n贴近 NTAG 贴纸/空白 NDEF 卡，写入 NDEF 缓冲区内容。");
            } else {
                tvStatus.setText("💾 复制 MFC 卡模式\n贴近 CUID 等 UID 可写复制卡，把缓冲区的 Mifare Classic 数据（含 0 块和密钥块）写入目标卡。\n⚠ 会覆盖目标卡全部数据，请勿对在用卡操作。");
            }
        }
    }

    private void styleButtons() {
        int on = Color.parseColor("#1565C0");
        int off = Color.parseColor("#90A4AE");
        btnRead.setBackgroundColor(mode == MODE_READ ? on : off);
        btnWrite.setBackgroundColor(mode == MODE_WRITE_NDEF ? on : off);
        btnEmulate.setBackgroundColor(mode == MODE_EMULATE ? on : off);
        btnMfc.setBackgroundColor(mode == MODE_MFC_CLONE ? on : off);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfcAdapter != null && mode != MODE_EMULATE) {
            Bundle options = new Bundle();
            options.putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250);
            nfcAdapter.enableReaderMode(this, this,
                    NfcAdapter.FLAG_READER_NFC_A
                            | NfcAdapter.FLAG_READER_NFC_B
                            | NfcAdapter.FLAG_READER_NFC_F
                            | NfcAdapter.FLAG_READER_NFC_V,
                    options);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfcAdapter != null) nfcAdapter.disableReaderMode(this);
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        try {
            switch (mode) {
                case MODE_READ: doRead(tag); break;
                case MODE_WRITE_NDEF: doWriteNdef(tag); break;
                case MODE_MFC_CLONE: doMfcClone(tag); break;
            }
        } catch (Exception e) {
            showResult("操作出错: " + e.getMessage(), false);
        }
    }

    // ---------------- 读卡 ----------------

    private void doRead(Tag tag) {
        StringBuilder sb = new StringBuilder();
        sb.append("UID: ").append(hex(tag.getId())).append('\n');
        sb.append("技术类型: ").append(joinTech(tag.getTechList())).append('\n');

        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            readNdef(tag, ndef, sb);
            return;
        }

        // Mifare Classic：逐扇区读取
        if (MifareClassic.get(tag) != null) {
            readMfc(tag, sb);
            return;
        }

        // Type 4 标签（可能是处于 HCE 模拟模式的手机）
        byte[] type4 = Type4Reader.read(tag);
        if (type4 != null) {
            sb.append("检测到 Type 4 标签（可能是模拟模式的手机）\n");
            try {
                sb.append('\n').append(describeRecords(new NdefMessage(type4)));
                CardDataStore.save(this, type4, sb.toString());
                runOnUiThread(() -> {
                    tvStatus.setText("✅ 读取成功，数据已存入 NDEF 缓冲区");
                    tvResult.setText(sb.toString());
                    refreshBuffer();
                });
            } catch (Exception e) {
                sb.append("\nNDEF 解析失败，原始数据: ").append(hex(type4));
                showResult(sb.toString(), false);
            }
            return;
        }

        sb.append("\n该卡不支持 NDEF，也不是 Mifare Classic（可能是 CPU 卡，无法读取）");
        showResult(sb.toString(), false);
    }

    private void readNdef(Tag tag, Ndef ndef, StringBuilder sb) {
        try {
            ndef.connect();
            sb.append("NDEF 类型: ").append(ndef.getType()).append('\n');
            sb.append("容量: ").append(ndef.getMaxSize()).append(" 字节, 可写: ")
                    .append(ndef.isWritable() ? "是" : "否").append('\n');
            NdefMessage msg = ndef.getNdefMessage();
            ndef.close();
            if (msg != null) {
                byte[] ndefBytes = msg.toByteArray();
                sb.append('\n').append(describeRecords(msg));
                CardDataStore.save(this, ndefBytes, sb.toString());
                runOnUiThread(() -> {
                    tvStatus.setText("✅ 读取成功，数据已存入 NDEF 缓冲区\n可切到「写入NDEF卡」或「模拟卡片」模式");
                    tvResult.setText(sb.toString());
                    refreshBuffer();
                });
            } else {
                sb.append("\n（卡内无 NDEF 数据）");
                showResult(sb.toString(), false);
            }
        } catch (Exception e) {
            sb.append("\n读取 NDEF 失败: ").append(e.getMessage());
            showResult(sb.toString(), false);
        }
    }

    private void readMfc(Tag tag, StringBuilder sb) {
        MfcDump dump;
        try {
            dump = MfcHelper.dump(this, tag);
        } catch (IOException e) {
            sb.append("\n读取失败（卡片移开了？）: ").append(e.getMessage());
            showResult(sb.toString(), false);
            return;
        }
        if (dump == null) {
            sb.append("\n本机 NFC 芯片不支持 Mifare Classic 操作");
            showResult(sb.toString(), false);
            return;
        }

        sb.append("卡片类型: ").append(dump.typeName).append('\n');
        sb.append("扇区: ").append(dump.sectorCount).append(" 个，成功认证 ")
                .append(dump.authenticatedSectors()).append(" 个\n\n");
        for (int s = 0; s < dump.sectorCount; s++) {
            sb.append("── 扇区 ").append(s).append(" ──\n");
            if (dump.sectorKeys[s] == null) {
                sb.append("  ✗ 密钥认证失败（加密扇区）\n");
                continue;
            }
            sb.append("  密钥").append(dump.sectorKeyTypes[s]).append(": ")
                    .append(dump.sectorKeys[s]).append('\n');
            int firstBlock = s * (dump.blockCount / dump.sectorCount); // 仅用于显示
            for (int b = 0; b < dump.blocks[s].length; b++) {
                sb.append("  块 ").append(firstBlock + b).append(": ")
                        .append(dump.blocks[s][b] == null ? "（读取失败）" : dump.blocks[s][b])
                        .append('\n');
            }
        }

        if (dump.authenticatedSectors() > 0) {
            dump.save(this);
            runOnUiThread(() -> {
                tvStatus.setText("✅ Mifare Classic 读取完成，已存入 MFC 缓冲区\n"
                        + dump.authenticatedSectors() + "/" + dump.sectorCount
                        + " 扇区认证成功，可切到「复制MFC卡」模式");
                tvResult.setText(sb.toString());
                refreshBuffer();
            });
        } else {
            sb.append("\n所有扇区都无法认证：这是加密卡，密钥不在内置字典中。\n"
                    + "如果你知道密钥，可在下方「自定义密钥」处添加后重新读卡。");
            showResult(sb.toString(), false);
        }
    }

    // ---------------- 写入 NDEF 卡 ----------------

    private void doWriteNdef(Tag tag) {
        // 安全保护：Mifare Classic 卡不允许在此模式格式化（会清空原数据）
        for (String tech : tag.getTechList()) {
            if (tech.equals(MifareClassic.class.getName())) {
                showResult("⚠ 这是 Mifare Classic 卡！\n格式化成 NDEF 会永久清空原有数据（门禁卡会变砖）。\n"
                        + "如果要复制 Mifare Classic 数据，请改用「复制MFC卡」模式。", false);
                return;
            }
        }

        byte[] data = CardDataStore.getMessage(this);
        if (data == null) {
            showResult("NDEF 缓冲区为空！\n请先在「读卡」模式读一张 NDEF 卡，\n或在下方输入文本后点击「存入缓冲区」。", false);
            return;
        }
        NdefMessage msg;
        try {
            msg = new NdefMessage(data);
        } catch (Exception e) {
            showResult("缓冲区数据损坏，请重新读卡", false);
            return;
        }

        String uid = hex(tag.getId());
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            try {
                ndef.connect();
                if (!ndef.isWritable()) {
                    showResult("❌ 该卡不可写（已被锁定）\nUID: " + uid, false);
                } else if (ndef.getMaxSize() < msg.getByteArrayLength()) {
                    showResult("❌ 卡片容量不足：需要 " + msg.getByteArrayLength()
                            + " 字节，卡片仅有 " + ndef.getMaxSize() + " 字节", false);
                } else {
                    ndef.writeNdefMessage(msg);
                    showResult("✅ 写入成功！\nUID: " + uid + "\n已写入 "
                            + msg.getByteArrayLength() + " 字节", true);
                }
                ndef.close();
            } catch (Exception e) {
                showResult("❌ 写入失败: " + e.getMessage()
                        + "\n（写入过程中请不要移动卡片）", false);
            }
            return;
        }

        NdefFormatable fmt = NdefFormatable.get(tag);
        if (fmt != null) {
            try {
                fmt.connect();
                fmt.format(msg);
                fmt.close();
                showResult("✅ 格式化并写入成功！\nUID: " + uid, true);
            } catch (Exception e) {
                showResult("❌ 格式化写入失败: " + e.getMessage(), false);
            }
        } else {
            showResult("❌ 该卡不支持 NDEF 写入", false);
        }
    }

    // ---------------- 复制 Mifare Classic 卡 ----------------

    private void doMfcClone(Tag tag) {
        MfcDump dump = MfcDump.load(this);
        if (dump == null) {
            showResult("MFC 缓冲区为空！\n请先在「读卡」模式读取一张 Mifare Classic 卡。", false);
            return;
        }
        showResult(MfcHelper.writeDump(tag, dump), true);
    }

    // ---------------- 工具 ----------------

    private void showResult(String text, boolean refresh) {
        runOnUiThread(() -> {
            tvResult.setText(text);
            if (refresh) refreshBuffer();
        });
    }

    private void refreshBuffer() {
        StringBuilder sb = new StringBuilder("缓冲区内容：\n");
        sb.append("· NDEF: ").append(CardDataStore.getSummary(this));
        MfcDump dump = MfcDump.load(this);
        if (dump != null) {
            sb.append("\n· MFC: UID ").append(dump.uid)
                    .append("（").append(dump.typeName).append("，")
                    .append(dump.authenticatedSectors()).append("/")
                    .append(dump.sectorCount).append(" 扇区已认证）");
        } else {
            sb.append("\n· MFC: （空）");
        }
        tvBuffer.setText(sb.toString());
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private static String hex(byte[] bytes) {
        if (bytes == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02X", b));
        return sb.toString();
    }

    private static String joinTech(String[] techs) {
        StringBuilder sb = new StringBuilder();
        for (String t : techs) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(t.substring(t.lastIndexOf('.') + 1));
        }
        return sb.toString();
    }

    private static String describeRecords(NdefMessage msg) {
        StringBuilder sb = new StringBuilder();
        NdefRecord[] records = msg.getRecords();
        sb.append("NDEF 记录数: ").append(records.length).append('\n');
        for (int i = 0; i < records.length; i++) {
            NdefRecord r = records[i];
            sb.append("── 记录 ").append(i + 1).append(" ──\n");
            sb.append("TNF: ").append(r.getTnf())
                    .append(", 类型: ").append(CardDataStore.utf8(r.getType())).append('\n');
            sb.append("内容: ").append(recordPayloadText(r)).append('\n');
        }
        return sb.toString();
    }

    private static String recordPayloadText(NdefRecord r) {
        byte[] payload = r.getPayload();
        if (payload == null || payload.length == 0) return "（空）";
        if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN
                && Arrays.equals(r.getType(), NdefRecord.RTD_TEXT)) {
            try {
                int status = payload[0] & 0xFF;
                boolean utf16 = (status & 0x80) != 0;
                int langLen = status & 0x3F;
                byte[] textBytes = Arrays.copyOfRange(payload, 1 + langLen, payload.length);
                return utf16
                        ? new String(textBytes, StandardCharsets.UTF_16)
                        : new String(textBytes, StandardCharsets.UTF_8);
            } catch (Exception ignored) { }
        }
        if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN
                && Arrays.equals(r.getType(), NdefRecord.RTD_URI)) {
            try { return r.toUri().toString(); } catch (Exception ignored) { }
        }
        String utf8 = new String(payload, StandardCharsets.UTF_8);
        for (char c : utf8.toCharArray()) {
            if (Character.isISOControl(c)) {
                return "0x" + hex(payload);
            }
        }
        return utf8;
    }
}
