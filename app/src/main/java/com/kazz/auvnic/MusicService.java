package com.kazz.auvnic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import java.util.ArrayList;
import java.util.Random;

public class MusicService extends Service implements MediaPlayer.OnPreparedListener,
        MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener {

    public static class Song {
        public long id, dur, added;
        public int year, c1, c2;
        public String key, title, artist, album, genre, q;
        public Uri uri;
        public boolean imported, indo;
    }

    static final String A_TOGGLE = "com.kazz.auvnic.TOGGLE";
    static final String A_NEXT = "com.kazz.auvnic.NEXT";
    static final String A_PREV = "com.kazz.auvnic.PREV";
    static final String A_STOP = "com.kazz.auvnic.STOP";
    static final String CH = "auvnic_playback";
    static final int NID = 77;

    static MusicService inst;
    static ArrayList<Song> pendQ;
    static int pendI;
    static boolean shuffle;
    static int repeat;

    MediaPlayer mp;
    ArrayList<Song> queue = new ArrayList<>();
    int idx = -1, failStreak;
    boolean prepared, fg;
    Random rnd = new Random();
    AudioManager am;
    AudioFocusRequest afr;

    AudioManager.OnAudioFocusChangeListener focusL = ch -> {
        if (ch == AudioManager.AUDIOFOCUS_LOSS || ch == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            try {
                if (playingNow()) {
                    mp.pause();
                    refresh();
                }
            } catch (Exception e) { }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        inst = this;
        NotificationChannel c = new NotificationChannel(CH, "Pemutar musik", NotificationManager.IMPORTANCE_LOW);
        c.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(c);
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String a = in != null ? in.getAction() : null;
        refresh();
        if (A_STOP.equals(a)) {
            stopAll();
            return START_NOT_STICKY;
        }
        if (A_TOGGLE.equals(a)) toggle();
        else if (A_NEXT.equals(a)) advance(false);
        else if (A_PREV.equals(a)) prev();
        consumePending();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        try { if (mp != null) mp.release(); } catch (Exception e) { }
        mp = null;
        if (inst == this) inst = null;
        super.onDestroy();
    }

    // ---------- API untuk UI ----------
    static Song cur() {
        MusicService s = inst;
        if (s == null) return null;
        ArrayList<Song> q = s.queue;
        int i = s.idx;
        return (i >= 0 && i < q.size()) ? q.get(i) : null;
    }

    static boolean playing() { return inst != null && inst.playingNow(); }

    static int pos() {
        try {
            MusicService s = inst;
            return (s != null && s.mp != null && s.prepared) ? s.mp.getCurrentPosition() : 0;
        } catch (Exception e) { return 0; }
    }

    static int dur() {
        try {
            MusicService s = inst;
            return (s != null && s.mp != null && s.prepared) ? s.mp.getDuration() : 0;
        } catch (Exception e) { return 0; }
    }

    boolean playingNow() {
        try { return mp != null && prepared && mp.isPlaying(); } catch (Exception e) { return false; }
    }

    void seekTo(int ms) {
        try { if (mp != null && prepared) mp.seekTo(ms); } catch (Exception e) { }
    }

    void consumePending() {
        if (pendQ != null) {
            queue = pendQ;
            idx = pendI;
            pendQ = null;
            failStreak = 0;
            start();
        }
    }

    // ---------- pemutaran ----------
    AudioAttributes attrs() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    void focus() {
        try {
            if (am == null) am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (afr == null) {
                afr = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs())
                        .setOnAudioFocusChangeListener(focusL).build();
            }
            am.requestAudioFocus(afr);
        } catch (Exception e) { }
    }

    void start() {
        if (idx < 0 || idx >= queue.size()) return;
        try {
            if (mp == null) {
                mp = new MediaPlayer();
                mp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
                mp.setOnPreparedListener(this);
                mp.setOnCompletionListener(this);
                mp.setOnErrorListener(this);
            }
            mp.reset();
            mp.setAudioAttributes(attrs());
            prepared = false;
            mp.setDataSource(getApplicationContext(), queue.get(idx).uri);
            mp.prepareAsync();
            refresh();
        } catch (Exception e) {
            onError(mp, 0, 0);
        }
    }

    @Override
    public void onPrepared(MediaPlayer m) {
        prepared = true;
        failStreak = 0;
        focus();
        try { m.start(); } catch (Exception e) { }
        refresh();
    }

    @Override
    public void onCompletion(MediaPlayer m) {
        if (repeat == 2) start();
        else advance(true);
    }

    @Override
    public boolean onError(MediaPlayer m, int what, int extra) {
        prepared = false;
        failStreak++;
        if (queue.size() > 1 && failStreak < queue.size()) advance(false);
        else refresh();
        return true;
    }

    void toggle() {
        try {
            if (mp == null || !prepared) return;
            if (mp.isPlaying()) mp.pause();
            else {
                focus();
                mp.start();
            }
        } catch (Exception e) { }
        refresh();
    }

    void advance(boolean auto) {
        if (queue.isEmpty()) return;
        if (shuffle && queue.size() > 1) {
            int n;
            do { n = rnd.nextInt(queue.size()); } while (n == idx);
            idx = n;
        } else {
            idx++;
            if (idx >= queue.size()) {
                if (repeat == 1 || !auto) idx = 0;
                else {
                    idx = queue.size() - 1;
                    try { if (mp != null && prepared) mp.seekTo(0); } catch (Exception e) { }
                    refresh();
                    return;
                }
            }
        }
        start();
    }

    void prev() {
        try {
            if (mp != null && prepared && mp.getCurrentPosition() > 3000) {
                mp.seekTo(0);
                return;
            }
        } catch (Exception e) { }
        if (queue.isEmpty()) return;
        if (shuffle && queue.size() > 1) {
            int n;
            do { n = rnd.nextInt(queue.size()); } while (n == idx);
            idx = n;
        } else {
            idx--;
            if (idx < 0) idx = queue.size() - 1;
        }
        start();
    }

    void stopAll() {
        try { if (mp != null) mp.release(); } catch (Exception e) { }
        mp = null;
        prepared = false;
        queue = new ArrayList<>();
        idx = -1;
        try { stopForeground(true); } catch (Exception e) { }
        fg = false;
        stopSelf();
    }

    // ---------- notifikasi ----------
    PendingIntent pi(String action, int code) {
        Intent i = new Intent(this, MusicService.class);
        i.setAction(action);
        return PendingIntent.getForegroundService(this, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    Notification.Action act(int res, String title, String action, int code) {
        return new Notification.Action.Builder(Icon.createWithResource(this, res), title, pi(action, code)).build();
    }

    Notification build() {
        Song s = cur();
        boolean pl = playingNow();
        Notification.Builder b = new Notification.Builder(this, CH);
        b.setSmallIcon(android.R.drawable.ic_media_play);
        b.setContentTitle(s != null ? s.title : "auvnic");
        b.setContentText(s != null ? s.artist : "Siap memutar musik");
        b.setShowWhen(false);
        b.setOnlyAlertOnce(true);
        Intent li = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (li != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 0, li,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        b.addAction(act(android.R.drawable.ic_media_previous, "Sebelumnya", A_PREV, 1));
        b.addAction(act(pl ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                pl ? "Jeda" : "Putar", A_TOGGLE, 2));
        b.addAction(act(android.R.drawable.ic_media_next, "Berikutnya", A_NEXT, 3));
        b.addAction(act(android.R.drawable.ic_menu_close_clear_cancel, "Tutup", A_STOP, 4));
        b.setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2));
        return b.build();
    }

    void fgStart() {
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NID, n);
        }
        fg = true;
    }

    void refresh() {
        try {
            if (!fg) fgStart();
            else getSystemService(NotificationManager.class).notify(NID, build());
        } catch (Exception e) { }
    }
 }
