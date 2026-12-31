package id.teleponbt;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    static final UUID ID = UUID.fromString("7a1c9e52-3b4d-4f6a-9c21-5d8e0a7b1f33");
    static final int RATE = 16000;

    BluetoothAdapter bt;
    BluetoothServerSocket server;
    volatile BluetoothSocket socket;
    volatile boolean mute, speaker;
    TextView status;
    LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 80, 40, 40);
        status = new TextView(this);
        status.setTextSize(20);
        root.addView(status);
        button(root, "Muat daftar HP", () -> start());
        button(root, "Speaker nyala/mati", () -> { speaker = !speaker; route(); toast(speaker ? "Speaker nyala" : "Speaker mati"); });
        button(root, "Mikrofon bisu/aktif", () -> { mute = !mute; toast(mute ? "Mikrofon bisu" : "Mikrofon aktif"); });
        button(root, "TUTUP TELEPON", () -> hangUp());
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        root.addView(sv);
        setContentView(root);

        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 31) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        for (int x : r) if (x != PackageManager.PERMISSION_GRANTED) {
            status.setText("Izin mikrofon dan perangkat sekitar harus diizinkan (buka Pengaturan > Aplikasi).");
            return;
        }
        start();
    }

    void button(LinearLayout parent, String text, Runnable action) {
        Button x = new Button(this);
        x.setText(text);
        x.setOnClickListener(v -> action.run());
        parent.addView(x);
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    void say(String s) { runOnUiThread(() -> status.setText(s)); }

    void start() {
        try {
            bt = BluetoothAdapter.getDefaultAdapter();
            if (bt == null || !bt.isEnabled()) { say("Nyalakan Bluetooth, lalu tekan Muat daftar HP."); return; }
            list.removeAllViews();
            for (BluetoothDevice d : bt.getBondedDevices())
                button(list, "Telepon " + d.getName(), () -> call(d));
            if (server == null) listen();
            if (socket == null) say("Siap. Pilih HP tujuan (harus sudah dipasangkan).");
        } catch (SecurityException e) {
            say("Izin Bluetooth belum diberikan.");
        }
    }

    void listen() {
        try {
            server = bt.listenUsingRfcommWithServiceRecord("TeleponBT", ID);
        } catch (IOException e) { say("Gagal menyiapkan penerima panggilan."); return; }
        BluetoothServerSocket s = server;
        new Thread(() -> {
            try {
                while (true) {
                    BluetoothSocket in = s.accept();
                    if (socket != null) { in.close(); continue; }
                    socket = in;
                    runOnUiThread(() -> ring(in));
                }
            } catch (IOException ignored) { }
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
                    s.getOutputStream().write(1);
                    talk(s);
                } catch (IOException e) { end(s); }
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
                    if (s.getInputStream().read() != 1) throw new IOException();
                    talk(s);
                } catch (IOException | SecurityException e) { end(s); }
            }).start();
        } catch (IOException | SecurityException e) { say("Gagal memanggil."); }
    }

    void talk(BluetoothSocket s) {
        say("Tersambung. Silakan bicara.");
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        route();
        new Thread(() -> record(s)).start();
        AudioTrack out = null;
        try {
            int size = Math.max(2048, AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT));
            out = new AudioTrack(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                size, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            out.play();
            DataInputStream in = new DataInputStream(s.getInputStream());
            byte[] buf = new byte[640];
            while (socket == s) {
                in.readFully(buf);
                out.write(buf, 0, buf.length);
            }
        } catch (Exception ignored) {
        } finally {
            if (out != null) out.release();
            end(s);
        }
    }

    void record(BluetoothSocket s) {
        AudioRecord mic = null;
        AcousticEchoCanceler echo = null;
        try {
            int size = Math.max(4096, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT));
            mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            if (AcousticEchoCanceler.isAvailable()) {
                echo = AcousticEchoCanceler.create(mic.getAudioSessionId());
                if (echo != null) echo.setEnabled(true);
            }
            mic.startRecording();
            OutputStream o = s.getOutputStream();
            byte[] buf = new byte[640];
            while (socket == s) {
                int n = mic.read(buf, 0, buf.length);
                if (n <= 0) break;
                if (mute) Arrays.fill(buf, (byte) 0);
                o.write(buf, 0, n);
            }
        } catch (Exception ignored) {
        } finally {
            if (echo != null) echo.release();
            if (mic != null) mic.release();
            end(s);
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
        try { s.close(); } catch (IOException ignored) { }
        if (socket != s) return;
        socket = null;
        ((AudioManager) getSystemService(AUDIO_SERVICE)).setMode(AudioManager.MODE_NORMAL);
        say("Panggilan berakhir.");
    }

    @Override
    protected void onDestroy() {
        hangUp();
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        super.onDestroy();
    }
}
