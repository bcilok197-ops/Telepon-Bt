package id.teleponbt;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    static final UUID ID = UUID.fromString("7a1c9e52-3b4d-4f6a-9c21-5d8e0a7b1f33");
    static final int RATE = 16000;
    static final int BG = Color.parseColor("#0B1220");
    static final int CARD = Color.parseColor("#16213A");
    static final int GREEN = Color.parseColor("#22C55E");
    static final int RED = Color.parseColor("#EF4444");
    static final int MUTED = Color.parseColor("#94A3B8");

    BluetoothAdapter bt;
    BluetoothServerSocket server;
    volatile BluetoothSocket socket;
    volatile boolean mute, speaker;
    BluetoothDevice tujuanSms;
    TextView status, labelSms;
    LinearLayout list, chatBox;
    EditText input;
    ScrollView chatScroll;

    GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(36, 70, 36, 30);

        TextView title = new TextView(this);
        title.setText("Siap 86");
        title.setTextColor(Color.WHITE);
        title.setTextSize(30);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(GREEN);
        status.setTextSize(15);
        status.setPadding(0, 6, 0, 18);
        root.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.addView(smallBtn("Speaker", () -> { speaker = !speaker; route(); toast(speaker ? "Speaker nyala" : "Speaker mati"); }));
        row.addView(smallBtn("Bisu", () -> { mute = !mute; toast(mute ? "Mikrofon bisu" : "Mikrofon aktif"); }));
        Button end = smallBtn("Tutup", () -> hangUp());
        end.setBackground(bg(RED, 30));
        row.addView(end);
        root.addView(row);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        labelSms = new TextView(this);
        labelSms.setText("SMS: pencet tombol SMS di kontak dulu");
        labelSms.setTextColor(MUTED);
        labelSms.setPadding(0, 14, 0, 6);
        root.addView(labelSms);

        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatScroll = new ScrollView(this);
        chatScroll.addView(chatBox);
        root.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout sendRow = new LinearLayout(this);
        input = new EditText(this);
        input.setHint("Tulis pesan...");
        input.setHintTextColor(MUTED);
        input.setTextColor(Color.WHITE);
        input.setBackground(bg(CARD, 40));
        input.setPadding(36, 24, 36, 24);
        sendRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        Button kirim = new Button(this);
        kirim.setText("Kirim");
        kirim.setTextColor(Color.WHITE);
        kirim.setBackground(bg(GREEN, 40));
        kirim.setOnClickListener(v -> sendSms());
        sendRow.addView(kirim);
        root.addView(sendRow);
        setContentView(root);

        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 31) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        requestPermissions(need.toArray(new String[0]), 1);
    }

    Button smallBtn(String text, Runnable action) {
        Button x = new Button(this);
        x.setText(text);
        x.setTextColor(Color.WHITE);
        x.setBackground(bg(CARD, 30));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        p.setMargins(0, 0, 14, 14);
        x.setLayoutParams(p);
        x.setOnClickListener(v -> action.run());
        return x;
    }

    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        for (int x : r) if (x != PackageManager.PERMISSION_GRANTED) {
            status.setText("Izin mikrofon dan perangkat sekitar harus diizinkan.");
            return;
        }
        start();
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    void say(String s) { runOnUiThread(() -> status.setText(s)); }

    void bubble(String text, boolean mine) {
        runOnUiThread(() -> {
            TextView t = new TextView(this);
            t.setText(text);
            t.setTextColor(Color.WHITE);
            t.setTextSize(16);
            t.setPadding(30, 20, 30, 20);
            t.setBackground(bg(mine ? GREEN : CARD, 36));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.gravity = mine ? Gravity.END : Gravity.START;
            p.setMargins(0, 6, 0, 6);
            t.setLayoutParams(p);
            chatBox.addView(t);
            chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    void start() {
        try {
            bt = BluetoothAdapter.getDefaultAdapter();
            if (bt == null || !bt.isEnabled()) { say("Nyalakan Bluetooth dulu."); return; }
            list.removeAllViews();
            for (BluetoothDevice d : bt.getBondedDevices()) list.addView(card(d));
            if (server == null) listen();
            if (socket == null) say("● Siap menerima panggilan");
        } catch (SecurityException e) { say("Izin Bluetooth belum diberikan."); }
    }

    View card(BluetoothDevice d) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(bg(CARD, 36));
        c.setPadding(30, 24, 24, 24);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.setMargins(0, 0, 0, 16);
        c.setLayoutParams(cp);

        TextView avatar = new TextView(this);
        String name = d.getName() == null ? "HP" : d.getName();
        avatar.setText(name.substring(0, 1).toUpperCase());
        avatar.setTextColor(Color.WHITE);
        avatar.setTextSize(20);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(bg(GREEN, 60));
        c.addView(avatar, new LinearLayout.LayoutParams(110, 110));

        TextView n = new TextView(this);
        n.setText(name);
        n.setTextColor(Color.WHITE);
        n.setTextSize(18);
        n.setPadding(26, 0, 10, 0);
        c.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));

        Button sms = new Button(this);
        sms.setText("SMS");
        sms.setTextColor(Color.WHITE);
        sms.setBackground(bg(BG, 30));
        sms.setOnClickListener(v -> {
            tujuanSms = d;
            labelSms.setText("SMS ke: " + name);
            input.requestFocus();
        });
        c.addView(sms);

        Button call = new Button(this);
        call.setText("Telepon");
        call.setTextColor(Color.WHITE);
        call.setBackground(bg(GREEN, 30));
        call.setOnClickListener(v -> call(d));
        c.addView(call);
        return c;
    }

    void listen() {
        try { server = bt.listenUsingRfcommWithServiceRecord("TeleponBT", ID); }
        catch (IOException e) { say("Gagal menyiapkan penerima."); return; }
        BluetoothServerSocket s = server;
        new Thread(() -> {
            try {
                while (true) {
                    BluetoothSocket in = s.accept();
                    new Thread(() -> handle(in)).start();
                }
            } catch (IOException ignored) { }
        }).start();
    }

    void handle(BluetoothSocket s) {
        try {
            int type = s.getInputStream().read();
            if (type == 'M') {
                String msg = new DataInputStream(s.getInputStream()).readUTF();
                String from = s.getRemoteDevice().getName();
                bubble((from == null ? "Teman" : from) + ": " + msg, false);
                s.close();
            } else if (type == 'C') {
                if (socket != null) { s.getOutputStream().write(0); s.close(); return; }
                socket = s;
                runOnUiThread(() -> ring(s));
            } else s.close();
        } catch (IOException | SecurityException ignored) {
            try { s.close(); } catch (IOException e) { }
        }
    }

    void sendSms() {
        String msg = input.getText().toString().trim();
        if (tujuanSms == null) { toast("Pilih kontak SMS dulu"); return; }
        if (msg.isEmpty()) return;
        input.setText("");
        bubble(msg, true);
        BluetoothDevice d = tujuanSms;
        new Thread(() -> {
            try {
                BluetoothSocket s = d.createRfcommSocketToServiceRecord(ID);
                s.connect();
                OutputStream o = s.getOutputStream();
                o.write('M');
                new DataOutputStream(o).writeUTF(msg);
                o.flush();
                Thread.sleep(300);
                s.close();
            } catch (Exception e) { say("SMS gagal terkirim: " + e.getMessage()); }
        }).start();
    }

    void ring(BluetoothSocket s) {
        Ringtone tone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
        if (tone != null) tone.play();
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Panggilan masuk")
            .setCancelable(false)
            .setPositiveButton("Angkat", (d, w) -> new Thread(() -> {
                try {
                    OutputStream o = s.getOutputStream();
                    o.write(1); o.flush();
                    talk(s);
                } catch (IOException e) { say("Gagal angkat."); end(s); }
            }).start())
            .setNegativeButton("Tolak", (d, w) -> end(s))
            .create();
        dialog.setOnDismissListener(d -> { if (tone != null) tone.stop(); });
        dialog.show();
    }

    void call(BluetoothDevice d) {
        if (socket != null) { toast("Tutup telepon dulu"); return; }
        try {
            BluetoothSocket s = d.createRfcommSocketToServiceRecord(ID);
            socket = s;
            say("Memanggil...");
            new Thread(() -> {
                try {
                    s.connect();
                    OutputStream o = s.getOutputStream();
                    o.write('C'); o.flush();
                    if (s.getInputStream().read() != 1) throw new IOException("Ditolak");
                    talk(s);
                } catch (IOException | SecurityException e) { say("Gagal memanggil: " + e.getMessage()); end(s); }
            }).start();
        } catch (IOException | SecurityException e) { say("Gagal memanggil."); }
    }

    void talk(BluetoothSocket s) {
        say("● Tersambung, silakan bicara");
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        route();
        new Thread(() -> record(s)).start();
        AudioTrack out = null;
        try {
            int size = Math.max(4096, AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT));
            out = new AudioTrack(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                size, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            out.play();
            InputStream in = s.getInputStream();
            byte[] buf = new byte[640];
            int n;
            while (socket == s && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            if (socket == s) say("Panggilan berakhir.");
        } finally {
            if (out != null) { try { out.stop(); } catch (Exception ignored) {} out.release(); }
            end(s);
        }
    }

    void record(BluetoothSocket s) {
        AudioRecord mic = null;
        try {
            int size = Math.max(4096, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT));
            mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) {
                mic.release();
                mic = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            }
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) { say("Mikrofon gagal nyala, cek izinnya."); return; }
            mic.startRecording();
            OutputStream o = s.getOutputStream();
            byte[] buf = new byte[640];
            while (socket == s) {
                int n = mic.read(buf, 0, buf.length);
                if (n <= 0) continue;
                if (mute) Arrays.fill(buf, 0, n, (byte) 0);
                o.write(buf, 0, n); o.flush();
            }
        } catch (Exception e) {
            if (socket == s) say("Mikrofon error: " + e.getMessage());
        } finally {
            if (mic != null) { try { mic.stop(); } catch (Exception ignored) {} mic.release(); }
        }
    }

    void route() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 31) {
            int want = speaker ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER : AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices())
                if (d.getType() == want) am.setCommunicationDevice(d);
        } else am.setSpeakerphoneOn(speaker);
    }

    void hangUp() { BluetoothSocket s = socket; if (s != null) end(s); }

    synchronized void end(BluetoothSocket s) {
        if (socket != s) { try { s.close(); } catch (IOException ignored) {} return; }
        socket = null;
        try { s.close(); } catch (IOException ignored) { }
        ((AudioManager) getSystemService(AUDIO_SERVICE)).setMode(AudioManager.MODE_NORMAL);
        say("● Siap menerima panggilan");
    }

    @Override
    protected void onDestroy() {
        hangUp();
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        super.onDestroy();
    }
}
