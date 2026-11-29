package com.kazz.auvnic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.EditText;
import com.kazz.auvnic.MusicService.Song;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;

public class MainActivity extends Activity {
    static class Btn {
        float x, y, w, h;
        int id;
    }

    static final int RQ_PERM = 7, RQ_POST = 8, RQ_IMPORT = 11;
    MusicView mv;

    String audioPerm() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO"
                : "android.permission.READ_EXTERNAL_STORAGE";
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        getWindow().setNavigationBarColor(0xFF07070C);
        mv = new MusicView(this);
        setContentView(mv);
        askPerm();
        handleIntent(getIntent());
    }

    void askPerm() {
        if (checkSelfPermission(audioPerm()) == PackageManager.PERMISSION_GRANTED) {
            mv.permOk = true;
            mv.scan();
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, RQ_POST);
            }
        } else if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{audioPerm(), "android.permission.POST_NOTIFICATIONS"}, RQ_PERM);
        } else {
            requestPermissions(new String[]{audioPerm()}, RQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] perms, int[] res) {
        super.onRequestPermissionsResult(rc, perms, res);
        if (rc == RQ_PERM) {
            boolean ok = checkSelfPermission(audioPerm()) == PackageManager.PERMISSION_GRANTED;
            mv.permOk = ok;
            if (ok) mv.scan();
            else mv.toast("Izin musik ditolak. Beri izin lewat Pengaturan HP.");
        }
    }

    void openImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, RQ_IMPORT);
        } catch (Exception e) {
            mv.toast("Pemilih file tidak tersedia");
        }
    }

    @Override
    protected void onActivityResult(int rq, int rc, Intent data) {
        super.onActivityResult(rq, rc, data);
        if (rq == RQ_IMPORT && rc == RESULT_OK && data != null) {
            ArrayList<Uri> list = new ArrayList<>();
            ClipData cd = data.getClipData();
            if (cd != null) {
                for (int i = 0; i < cd.getItemCount(); i++) list.add(cd.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                list.add(data.getData());
            }
            for (Uri u : list) {
                try {
                    getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception e) { }
            }
            mv.importUris(list, false);
        }
    }

    void handleIntent(Intent in) {
        if (in == null || in.getAction() == null) return;
        ArrayList<Uri> list = new ArrayList<>();
        String a = in.getAction();
        if (Intent.ACTION_VIEW.equals(a) && in.getData() != null) {
            list.add(in.getData());
        } else if (Intent.ACTION_SEND.equals(a)) {
            Uri u = (Uri) in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) list.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(a)) {
            ArrayList<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) list.addAll(l);
        }
        if (!list.isEmpty()) {
            for (Uri u : list) {
                try {
                    getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception e) { }
            }
            mv.importUris(list, true);
        }
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        handleIntent(in);
    }

    @Override
    public void onBackPressed() {
        if (!mv.back()) moveTaskToBack(true);
    }

    // =====================================================================
    static class MusicView extends View {
        static final int PH_INTRO = 0, PH_APP = 1;
        static final int P_HOME = 0, P_LIB = 1, P_SET = 2, P_PLAY = 3;
        static final String[] CHIPS = {"Semua", "Indonesia", "Dunia", "Dulu", "Sekarang", "Favorit", "Impor"};
        static final int[][] ACC = {{0xFF8B6CFF, 0xFFFF5C9D}, {0xFF3D8BFF, 0xFF22D3EE},
                {0xFF10B981, 0xFFA3E635}, {0xFFF59E0B, 0xFFEF4444}};
        static final String[] ACC_NAME = {"Ungu", "Biru", "Hijau", "Emas"};
        static final int[][] TILE = {{0xFFE11D48, 0xFFF97316}, {0xFF2563EB, 0xFF06B6D4},
                {0xFFB45309, 0xFFEAB308}, {0xFF7C3AED, 0xFFEC4899},
                {0xFFDB2777, 0xFFF43F5E}, {0xFF059669, 0xFF84CC16}};
        static final String[] TILE_NAME = {"Indonesia", "Dunia", "Dulu", "Sekarang", "Favorit", "Impor"};
        static final int TXT2 = 0xFFA9A8C2, WHITE = 0xFFFFFFFF;
        static final Paint.Align LEFT = Paint.Align.LEFT, CENTER = Paint.Align.CENTER, RIGHT = Paint.Align.RIGHT;

        MainActivity act;
        SharedPreferences sp;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        RectF rf = new RectF();
        Rect src = new Rect();
        Typeface tfMed, tfBold, tfLight;

        ArrayList<Song> media = new ArrayList<>(), imp = new ArrayList<>(), all = new ArrayList<>();
        ArrayList<Song> shown = new ArrayList<>(), recent = new ArrayList<>();
        HashSet<String> favs = new HashSet<>();
        HashMap<String, String> region = new HashMap<>();
        int[] cnt = new int[7];
        boolean permOk, scanning;
        boolean islandOn, glass;
        int accent;
        int phase = PH_INTRO, page = P_HOME, retPage = P_HOME, filter;
        String query = "";

        float W, H, u, sbH, navPillTop, miniTop, miniH, contentTop, contentBottom, contentH, maxScroll;
        float t, intro, toastT, vel, slop;
        String toastMsg = "";
        float[] scroll = new float[4];
        long last;

        // sentuhan
        boolean down, dragging, longFired, seeking;
        float dx0, dy0, lx, ly, seekFrac;
        float[] seekRect = new float[4];
        VelocityTracker vt;
        ArrayList<Btn> regs = new ArrayList<>();
        int nb;

        // lagu aktif
        Song curSong;
        String lastKey = "", artKey = "";
        Bitmap artBmp;
        int artCol = 0xFF2A2250;
        float artScale = 0.88f;

        // dynamic island
        float islandA, exF;
        boolean expanded;
        long expandUntil, peekUntil, idleSince;

        // shader cache
        Shader bgSh, glowA, glowB;
        int shAccent = -1;

        Runnable longRun = new Runnable() {
            public void run() {
                if (!down || dragging || seeking) return;
                int id = hit(dx0, dy0);
                Song s = null;
                if (id >= 2000) {
                    if (id - 2000 < recent.size()) s = recent.get(id - 2000);
                } else if (id >= 1000) {
                    if (id - 1000 < shown.size()) s = shown.get(id - 1000);
                }
                if (s != null) {
                    longFired = true;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    songMenu(s);
                }
            }
        };

        MusicView(MainActivity a) {
            super(a);
            act = a;
            sp = a.getSharedPreferences("auvnic", Context.MODE_PRIVATE);
            tfMed = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            tfBold = Typeface.create("sans-serif", Typeface.BOLD);
            tfLight = Typeface.create("sans-serif-light", Typeface.NORMAL);
            islandOn = sp.getBoolean("island", true);
            glass = sp.getBoolean("glass", true);
            accent = sp.getInt("accent", 0);
            favs = new HashSet<>(sp.getStringSet("fav", new HashSet<String>()));
            Set<String> rg = sp.getStringSet("reg", new HashSet<String>());
            for (String e : rg) {
                int k = e.indexOf('|');
                if (k > 0) region.put(e.substring(k + 1), e.substring(0, k));
            }
            loadImported();
        }

        // ---------- util ----------
        static int al(int col, float a) {
            int na = (int) (((col >>> 24) & 255) * Math.max(0f, Math.min(1f, a)));
            return (na << 24) | (col & 0xFFFFFF);
        }

        static int mixc(int a, int b, float f) {
            int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * f);
            int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * f);
            int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * f);
            return 0xFF000000 | (r << 16) | (g << 8) | bl;
        }

        static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

        static float ease(float x) { return x * x * (3f - 2f * x); }

        static String fmt(long ms) {
            long s = ms / 1000;
            return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
        }

        static String clean(String v, String def) {
            if (v == null) return def;
            v = v.trim();
            if (v.isEmpty() || v.equals("<unknown>")) return def;
            return v;
        }

        static void prep(Song s) {
            int h = (s.key.hashCode() & 0x7fffffff) % 360;
            s.c1 = Color.HSVToColor(new float[]{h, 0.62f, 0.92f});
            s.c2 = Color.HSVToColor(new float[]{(h + 45) % 360, 0.78f, 0.52f});
            s.q = (s.title + " " + s.artist + " " + s.album).toLowerCase();
        }

        void toast(String s) {
            toastMsg = s;
            toastT = 2.2f;
        }

        String greeting() {
            long ms = System.currentTimeMillis();
            int hr = (int) (((ms + TimeZone.getDefault().getOffset(ms)) / 3600000L) % 24);
            if (hr < 4) return "Selamat malam";
            if (hr < 11) return "Selamat pagi";
            if (hr < 15) return "Selamat siang";
            if (hr < 18) return "Selamat sore";
            return "Selamat malam";
        }

        // ---------- data lagu ----------
        void scan() {
            if (scanning) return;
            scanning = true;
            new Thread(() -> {
                ArrayList<Song> res = new ArrayList<>();
                Cursor cu = null;
                try {
                    ArrayList<String> cols = new ArrayList<>(Arrays.asList(
                            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.YEAR,
                            MediaStore.Audio.Media.DATE_ADDED));
                    if (Build.VERSION.SDK_INT >= 30) cols.add(MediaStore.Audio.Media.GENRE);
                    cu = act.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            cols.toArray(new String[0]),
                            MediaStore.Audio.Media.IS_MUSIC + "!=0 AND " + MediaStore.Audio.Media.DURATION + ">=30000",
                            null, null);
                    if (cu != null) {
                        int iId = cu.getColumnIndex(MediaStore.Audio.Media._ID);
                        int iTi = cu.getColumnIndex(MediaStore.Audio.Media.TITLE);
                        int iAr = cu.getColumnIndex(MediaStore.Audio.Media.ARTIST);
                        int iAl = cu.getColumnIndex(MediaStore.Audio.Media.ALBUM);
                        int iDu = cu.getColumnIndex(MediaStore.Audio.Media.DURATION);
                        int iYe = cu.getColumnIndex(MediaStore.Audio.Media.YEAR);
                        int iAd = cu.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED);
                        int iGe = Build.VERSION.SDK_INT >= 30 ? cu.getColumnIndex(MediaStore.Audio.Media.GENRE) : -1;
                        while (cu.moveToNext()) {
                            Song s = new Song();
                            s.id = cu.getLong(iId);
                            s.title = clean(cu.getString(iTi), "Tanpa judul");
                            s.artist = clean(cu.getString(iAr), "Artis tidak diketahui");
                            s.album = clean(cu.getString(iAl), "");
                            s.dur = cu.getLong(iDu);
                            s.year = cu.getInt(iYe);
                            s.added = cu.getLong(iAd) * 1000L;
                            s.genre = iGe >= 0 ? cu.getString(iGe) : null;
                            s.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, s.id);
                            s.key = "m" + s.id;
                            prep(s);
                            res.add(s);
                        }
                    }
                } catch (Exception e) {
                } finally {
                    if (cu != null) cu.close();
                }
                final ArrayList<Song> fin = res;
                post(() -> {
                    media.clear();
                    media.addAll(fin);
                    scanning = false;
                    rebuildAll();
                    toast(fin.size() + " lagu ditemukan");
                });
            }).start();
        }

        Song meta(Uri u) {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(act, u);
                Song s = new Song();
                s.uri = u;
                s.imported = true;
                s.key = u.toString();
                String seg = u.getLastPathSegment();
                if (seg == null) seg = "Lagu impor";
                int sl = seg.lastIndexOf('/');
                if (sl >= 0) seg = seg.substring(sl + 1);
                int dt = seg.lastIndexOf('.');
                if (dt > 0) seg = seg.substring(0, dt);
                s.title = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE), seg);
                s.artist = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST), "Artis tidak diketahui");
                s.album = clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM), "");
                s.genre = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
                try {
                    s.dur = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                } catch (Exception e) { s.dur = 0; }
                try {
                    String y = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR);
                    s.year = y == null ? 0 : Integer.parseInt(y.substring(0, Math.min(4, y.length())));
                } catch (Exception e) { s.year = 0; }
                s.added = System.currentTimeMillis();
                prep(s);
                return s;
            } catch (Exception e) {
                return null;
            } finally {
                try { r.release(); } catch (Exception e) { }
            }
        }

        void loadImported() {
            final String saved = sp.getString("imp", "");
            if (saved.isEmpty()) return;
            new Thread(() -> {
                ArrayList<Song> tmp = new ArrayList<>();
                for (String line : saved.split("\n")) {
                    if (line.isEmpty()) continue;
                    Song s = meta(Uri.parse(line));
                    if (s != null) tmp.add(s);
                }
                final ArrayList<Song> fin = tmp;
                post(() -> {
                    imp.addAll(fin);
                    saveImp();
                    rebuildAll();
                });
            }).start();
        }

        void importUris(final ArrayList<Uri> list, final boolean playNow) {
            final HashSet<String> have = new HashSet<>();
            for (Song s : imp) have.add(s.key);
            new Thread(() -> {
                ArrayList<Song> added = new ArrayList<>();
                Song first = null;
                for (Uri u : list) {
                    if (u == null) continue;
                    Song s = meta(u);
                    if (s == null) continue;
                    if (first == null) first = s;
                    if (!have.contains(s.key)) {
                        have.add(s.key);
                        added.add(s);
                    }
                }
                final ArrayList<Song> fin = added;
                final Song fs = first;
                post(() -> {
                    imp.addAll(fin);
                    saveImp();
                    rebuildAll();
                    if (fin.isEmpty() && fs == null) toast("Lagu tidak bisa dibaca");
                    else toast(fin.size() + " lagu diimpor");
                    if (playNow && fs != null) {
                        ArrayList<Song> q = new ArrayList<>();
                        q.add(fs);
                        play(q, 0);
                    }
                });
            }).start();
        }

        void saveImp() {
            StringBuilder sb = new StringBuilder();
            for (Song s : imp) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(s.uri.toString());
            }
            sp.edit().putString("imp", sb.toString()).apply();
        }

        void removeImported(Song s) {
            imp.remove(s);
            saveImp();
            rebuildAll();
            toast("Dihapus dari daftar impor");
        }

        boolean isIndoRaw(Song s) {
            String o = region.get(s.artist.toLowerCase());
            if (o != null) return o.equals("I");
            String g = s.genre == null ? "" : s.genre.toLowerCase();
            return g.contains("indo") || g.contains("dangdut") || g.contains("keroncong")
                    || g.contains("koplo") || g.contains("campursari") || g.contains("melayu");
        }

        boolean match(Song s, int f) {
            switch (f) {
                case 1: return s.indo;
                case 2: return !s.indo;
                case 3: return s.year > 0 && s.year < 2010;
                case 4: return s.year >= 2010;
                case 5: return favs.contains(s.key);
                case 6: return s.imported;
                default: return true;
            }
        }

        void rebuildAll() {
            all.clear();
            all.addAll(media);
            all.addAll(imp);
            Collections.sort(all, (x, y) -> x.title.compareToIgnoreCase(y.title));
            for (Song s : all) s.indo = isIndoRaw(s);
            ArrayList<Song> r = new ArrayList<>(all);
            Collections.sort(r, (x, y) -> Long.compare(y.added, x.added));
            recent = new ArrayList<>(r.subList(0, Math.min(10, r.size())));
            recount();
            rebuildShown();
        }

        void recount() {
            Arrays.fill(cnt, 0);
            for (Song s : all) {
                for (int f = 0; f < 7; f++) if (match(s, f)) cnt[f]++;
            }
        }

        void rebuildShown() {
            shown.clear();
            String q = query.toLowerCase().trim();
            for (Song s : all) {
                if (!match(s, filter)) continue;
                if (!q.isEmpty() && !s.q.contains(q)) continue;
                shown.add(s);
            }
        }

        void toggleFav(Song s) {
            if (!favs.remove(s.key)) favs.add(s.key);
            sp.edit().putStringSet("fav", new HashSet<>(favs)).apply();
            recount();
            rebuildShown();
        }

        void setRegion(Song s, boolean indo) {
            region.put(s.artist.toLowerCase(), indo ? "I" : "W");
            HashSet<String> out = new HashSet<>();
            for (String k : region.keySet()) out.add(region.get(k) + "|" + k);
            sp.edit().putStringSet("reg", out).apply();
            rebuildAll();
            toast(s.artist + " ditandai " + (indo ? "Indonesia" : "Dunia"));
        }

        void songMenu(final Song s) {
            ArrayList<String> items = new ArrayList<>();
            items.add(favs.contains(s.key) ? "Hapus dari favorit" : "Tambah ke favorit");
            items.add("Tandai artis ini: Indonesia");
            items.add("Tandai artis ini: Dunia");
            if (s.imported) items.add("Hapus dari daftar impor");
            new AlertDialog.Builder(act).setTitle(s.title)
                    .setItems(items.toArray(new String[0]), (dlg, which) -> {
                        if (which == 0) toggleFav(s);
                        else if (which == 1) setRegion(s, true);
                        else if (which == 2) setRegion(s, false);
                        else removeImported(s);
                    }).show();
        }

        void askSearch() {
            final EditText et = new EditText(act);
            et.setSingleLine(true);
            et.setHint("Judul, artis, atau album");
            et.setText(query);
            new AlertDialog.Builder(act).setTitle("Cari lagu").setView(et)
                    .setPositiveButton("Cari", (dlg, which) -> {
                        query = et.getText().toString().trim();
                        page = P_LIB;
                        scroll[P_LIB] = 0;
                        rebuildShown();
                    }).setNegativeButton("Batal", null).show();
        }

        void about() {
            new AlertDialog.Builder(act).setTitle("Tentang auvnic")
                    .setMessage("auvnic v1.0\n\nPemutar musik elegan dengan Dynamic Island dan Liquid Glass.\n\n"
                            + "- Memutar lagu di perangkat dan lagu impor\n"
                            + "- Putar di latar belakang dengan kontrol notifikasi\n"
                            + "- Kategori Indonesia, Dunia, Dulu, dan Sekarang\n\n"
                            + "Dibuat oleh KAZZ PROJECT.")
                    .setPositiveButton("Tutup", null).show();
        }

        // ---------- kontrol pemutar ----------
        void play(ArrayList<Song> list, int i) {
            if (list.isEmpty() || i < 0 || i >= list.size()) return;
            MusicService.pendQ = new ArrayList<>(list);
            MusicService.pendI = i;
            if (MusicService.inst != null) {
                MusicService.inst.consumePending();
                MusicService.inst.refresh();
            } else {
                Intent in = new Intent(act, MusicService.class);
                act.startForegroundService(in);
            }
        }

        void toggle() {
            MusicService s = MusicService.inst;
            if (s != null) s.toggle();
        }

        void next() {
            MusicService s = MusicService.inst;
            if (s != null) s.advance(false);
        }

        void prev() {
            MusicService s = MusicService.inst;
            if (s != null) s.prev();
        }

        boolean back() {
            if (phase == PH_INTRO) return true;
            if (page == P_PLAY) {
                page = retPage;
                return true;
            }
            if (page != P_HOME) {
                page = P_HOME;
                return true;
            }
            return false;
        }

        void loadArt(final Song s) {
            artBmp = null;
            artCol = s.c2;
            artKey = s.key;
            new Thread(() -> {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                Bitmap bm = null;
                int col = s.c2;
                try {
                    r.setDataSource(act, s.uri);
                    byte[] b = r.getEmbeddedPicture();
                    if (b != null) {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(b, 0, b.length, o);
                        int sample = 1;
                        while (o.outWidth / sample > 800) sample *= 2;
                        o = new BitmapFactory.Options();
                        o.inSampleSize = sample;
                        bm = BitmapFactory.decodeByteArray(b, 0, b.length, o);
                        if (bm != null) col = avgColor(bm);
                    }
                } catch (Exception e) {
                } finally {
                    try { r.release(); } catch (Exception e) { }
                }
                final Bitmap fb = bm;
                final int fc = col;
                post(() -> {
                    if (s.key.equals(artKey)) {
                        artBmp = fb;
                        artCol = fc;
                    }
                });
            }).start();
        }

        int avgColor(Bitmap b) {
            long r = 0, g = 0, bl = 0;
            int n = 0;
            for (int i = 0; i < 8; i++) {
                for (int j = 0; j < 8; j++) {
                    int px = b.getPixel((int) ((i + 0.5f) * b.getWidth() / 8f), (int) ((j + 0.5f) * b.getHeight() / 8f));
                    r += Color.red(px);
                    g += Color.green(px);
                    bl += Color.blue(px);
                    n++;
                }
            }
            return Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
        }

        // ---------- sentuhan ----------
        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            W = w;
            H = h;
            u = W / 10f;
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            sbH = id > 0 ? getResources().getDimensionPixelSize(id) : u;
            navPillTop = H - 0.4f * u - 1.7f * u;
            miniH = 1.9f * u;
            miniTop = navPillTop - 0.15f * u - miniH;
            slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            shAccent = -1;
        }

        void reg(int id, float x, float y, float w, float h) {
            Btn b;
            if (nb < regs.size()) b = regs.get(nb);
            else {
                b = new Btn();
                regs.add(b);
            }
            nb++;
            b.x = x;
            b.y = y;
            b.w = w;
            b.h = h;
            b.id = id;
        }

        void regClip(int id, float x, float y, float w, float h) {
            float y0 = Math.max(y, contentTop), y1 = Math.min(y + h, contentBottom);
            if (y1 > y0) reg(id, x, y0, w, y1 - y0);
        }

        int hit(float x, float y) {
            for (int i = nb - 1; i >= 0; i--) {
                Btn b = regs.get(i);
                if (x >= b.x && x <= b.x + b.w && y >= b.y && y <= b.y + b.h) return b.id;
            }
            return -1;
        }

        void doSeek(float x) {
            seeking = true;
            seekFrac = clamp01((x - seekRect[0]) / Math.max(1f, seekRect[2]));
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (phase == PH_INTRO) {
                        if (intro > 1f) phase = PH_APP;
                        return true;
                    }
                    down = true;
                    dragging = false;
                    longFired = false;
                    seeking = false;
                    vel = 0;
                    dx0 = x;
                    dy0 = y;
                    lx = x;
                    ly = y;
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain();
                    vt.addMovement(e);
                    if (page == P_PLAY && seekRect[2] > 0 && x >= seekRect[0] - u
                            && x <= seekRect[0] + seekRect[2] + u
                            && y >= seekRect[1] && y <= seekRect[1] + seekRect[3]) {
                        doSeek(x);
                    } else {
                        removeCallbacks(longRun);
                        postDelayed(longRun, 520);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (phase == PH_INTRO) return true;
                    if (vt != null) vt.addMovement(e);
                    if (seeking) {
                        doSeek(x);
                        return true;
                    }
                    if (!dragging && Math.abs(y - dy0) > slop) {
                        dragging = true;
                        removeCallbacks(longRun);
                    }
                    if (dragging && page < 3) scroll[page] -= (y - ly);
                    lx = x;
                    ly = y;
                    return true;
                case MotionEvent.ACTION_UP:
                    if (phase == PH_INTRO) return true;
                    removeCallbacks(longRun);
                    down = false;
                    if (seeking) {
                        seeking = false;
                        MusicService s = MusicService.inst;
                        int d = MusicService.dur();
                        if (s != null && d > 0) s.seekTo((int) (seekFrac * d));
                    } else if (dragging) {
                        if (vt != null) {
                            vt.addMovement(e);
                            vt.computeCurrentVelocity(1000);
                            vel = Math.max(-12000f, Math.min(12000f, -vt.getYVelocity()));
                        }
                    } else if (!longFired) {
                        onTap(hit(x, y));
                    }
                    if (vt != null) {
                        vt.recycle();
                        vt = null;
                    }
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(longRun);
                    down = false;
                    seeking = false;
                    dragging = false;
                    if (vt != null) {
                        vt.recycle();
                        vt = null;
                    }
                    return true;
                default:
                    return true;
            }
        }

        void onTap(int id) {
            if (id < 0) return;
            if (id >= 2000) {
                play(recent, id - 2000);
                return;
            }
            if (id >= 1000) {
                play(shown, id - 1000);
                return;
            }
            if (id >= 11 && id <= 16) {
                filter = id - 10;
                query = "";
                page = P_LIB;
                scroll[P_LIB] = 0;
                rebuildShown();
                return;
            }
            if (id >= 20 && id <= 26) {
                filter = id - 20;
                scroll[P_LIB] = 0;
                rebuildShown();
                return;
            }
            if (id >= 52 && id <= 55) {
                accent = id - 52;
                sp.edit().putInt("accent", accent).apply();
                return;
            }
            switch (id) {
                case 1: page = P_HOME; break;
                case 2: page = P_LIB; break;
                case 3: page = P_SET; break;
                case 4:
                    retPage = page;
                    page = P_PLAY;
                    break;
                case 5: toggle(); break;
                case 6: next(); break;
                case 10:
                    if (all.isEmpty()) toast("Belum ada lagu");
                    else {
                        MusicService.shuffle = true;
                        play(all, (int) (Math.random() * all.size()));
                    }
                    break;
                case 30: askSearch(); break;
                case 31:
                    query = "";
                    rebuildShown();
                    break;
                case 40: act.openImport(); break;
                case 41:
                    if (permOk) scan();
                    else act.askPerm();
                    break;
                case 42: about(); break;
                case 43: act.askPerm(); break;
                case 50:
                    islandOn = !islandOn;
                    sp.edit().putBoolean("island", islandOn).apply();
                    break;
                case 51:
                    glass = !glass;
                    sp.edit().putBoolean("glass", glass).apply();
                    break;
                case 60: page = retPage; break;
                case 61: prev(); break;
                case 62: toggle(); break;
                case 63: next(); break;
                case 64: MusicService.shuffle = !MusicService.shuffle; break;
                case 65: MusicService.repeat = (MusicService.repeat + 1) % 3; break;
                case 66:
                    if (curSong != null) toggleFav(curSong);
                    break;
                case 70:
                    expanded = !expanded;
                    expandUntil = System.currentTimeMillis() + 6000L;
                    break;
                case 71: prev(); expandUntil = System.currentTimeMillis() + 6000L; break;
                case 72: toggle(); expandUntil = System.currentTimeMillis() + 6000L; break;
                case 73: next(); expandUntil = System.currentTimeMillis() + 6000L; break;
                default: break;
            }
        }

        // ---------- helper gambar ----------
        Typeface tf(int st) {
            return st == 1 ? tfMed : st == 2 ? tfBold : st == 3 ? tfLight : Typeface.DEFAULT;
        }

        void txt(Canvas c, String s, float x, float y, float size, int col, Paint.Align al, int st) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(tf(st));
            p.setTextSize(size);
            p.setColor(col);
            p.setTextAlign(al);
            c.drawText(s, x, y, p);
        }

        float tw(String s, float size, int st) {
            p.setTypeface(tf(st));
            p.setTextSize(size);
            return p.measureText(s);
        }

        String fit(String s, float size, int st, float maxW) {
            p.setTypeface(tf(st));
            p.setTextSize(size);
            int n = p.breakText(s, true, maxW, null);
            if (n >= s.length()) return s;
            return s.substring(0, Math.max(0, n - 1)) + "\u2026";
        }

        void marquee(Canvas c, String s, float x, float y, float maxW, float size, int col, int st) {
            float w = tw(s, size, st);
            c.save();
            c.clipRect(x, y - size * 1.1f, x + maxW, y + size * 0.4f);
            if (w <= maxW) {
                txt(c, s, x, y, size, col, LEFT, st);
            } else {
                float gap = u * 1.5f;
                float off = (t * u * 1.2f) % (w + gap);
                txt(c, s, x - off, y, size, col, LEFT, st);
                txt(c, s, x - off + w + gap, y, size, col, LEFT, st);
            }
            c.restore();
        }

        void rrect(Canvas c, float x, float y, float w, float h, float r, int col) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
            rf.set(x, y, x + w, y + h);
            c.drawRoundRect(rf, r, r, p);
        }

        void gradRect(Canvas c, float x, float y, float w, float h, float r, int c0, int c1, boolean vertical) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(x, y, vertical ? x : x + w, vertical ? y + h : y, c0, c1, Shader.TileMode.CLAMP));
            rf.set(x, y, x + w, y + h);
            c.drawRoundRect(rf, r, r, p);
            p.setShader(null);
        }

        void card(Canvas c, float x, float y, float w, float h, float r) {
            float sw = Math.max(1f, u * 0.025f);
            if (glass) {
                gradRect(c, x, y, w, h, r, 0x30FFFFFF, 0x0CFFFFFF, true);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setColor(0x3AFFFFFF);
                rf.set(x, y, x + w, y + h);
                c.drawRoundRect(rf, r, r, p);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(sw * 1.6f);
                p.setColor(0x66FFFFFF);
                c.drawLine(x + r, y + sw, x + w - r, y + sw, p);
            } else {
                rrect(c, x, y, w, h, r, 0xFF1D1B30);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setColor(0x16FFFFFF);
                rf.set(x, y, x + w, y + h);
                c.drawRoundRect(rf, r, r, p);
            }
            p.setStyle(Paint.Style.FILL);
        }

        void pill(Canvas c, String label, int id, float x, float y, float w, float h) {
            gradRect(c, x, y, w, h, h / 2f, ACC[accent][0], ACC[accent][1], false);
            txt(c, label, x + w / 2f, y + h / 2f + h * 0.17f, h * 0.38f, WHITE, CENTER, 2);
            regClip(id, x, y, w, h);
        }

        void stk(float w, int col) {
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(w);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(col);
        }

        void fil(int col) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
        }

        // ---------- ikon ----------
  void iPlay(Canvas c, float cx, float cy, float s, int col) {
            fil(col);
            path.reset();
            path.moveTo(cx - 0.35f * s, cy - 0.5f * s);
            path.lineTo(cx + 0.5f * s, cy);
            path.lineTo(cx - 0.35f * s, cy + 0.5f * s);
            path.close();
            c.drawPath(path, p);
        }

        void iPause(Canvas c, float cx, float cy, float s, int col) {
            fil(col);
            rf.set(cx - 0.38f * s, cy - 0.45f * s, cx - 0.1f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.06f, s * 0.06f, p);
            rf.set(cx + 0.1f * s, cy - 0.45f * s, cx + 0.38f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.06f, s * 0.06f, p);
        }

        void iNext(Canvas c, float cx, float cy, float s, int col) {
            fil(col);
            path.reset();
            path.moveTo(cx - 0.5f * s, cy - 0.45f * s);
            path.lineTo(cx + 0.25f * s, cy);
            path.lineTo(cx - 0.5f * s, cy + 0.45f * s);
            path.close();
            c.drawPath(path, p);
            rf.set(cx + 0.3f * s, cy - 0.45f * s, cx + 0.5f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.05f, s * 0.05f, p);
        }

        void iPrev(Canvas c, float cx, float cy, float s, int col) {
            fil(col);
            path.reset();
            path.moveTo(cx + 0.5f * s, cy - 0.45f * s);
            path.lineTo(cx - 0.25f * s, cy);
            path.lineTo(cx + 0.5f * s, cy + 0.45f * s);
            path.close();
            c.drawPath(path, p);
            rf.set(cx - 0.5f * s, cy - 0.45f * s, cx - 0.3f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.05f, s * 0.05f, p);
        }

        void iHeart(Canvas c, float cx, float cy, float s, int col, boolean filled) {
            path.reset();
            path.moveTo(cx, cy + 0.45f * s);
            path.cubicTo(cx - 0.9f * s, cy - 0.05f * s, cx - 0.5f * s, cy - 0.75f * s, cx, cy - 0.25f * s);
            path.cubicTo(cx + 0.5f * s, cy - 0.75f * s, cx + 0.9f * s, cy - 0.05f * s, cx, cy + 0.45f * s);
            if (filled) fil(col);
            else stk(s * 0.1f, col);
            c.drawPath(path, p);
        }

        void iSearch(Canvas c, float cx, float cy, float s, int col) {
            stk(s * 0.12f, col);
            c.drawCircle(cx - 0.1f * s, cy - 0.1f * s, 0.3f * s, p);
            c.drawLine(cx + 0.12f * s, cy + 0.12f * s, cx + 0.42f * s, cy + 0.42f * s, p);
        }

        void iHome(Canvas c, float cx, float cy, float s, int col) {
            stk(s * 0.1f, col);
            path.reset();
            path.moveTo(cx - 0.5f * s, cy);
            path.lineTo(cx, cy - 0.5f * s);
            path.lineTo(cx + 0.5f * s, cy);
            c.drawPath(path, p);
            rf.set(cx - 0.36f * s, cy - 0.05f * s, cx + 0.36f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.08f, s * 0.08f, p);
        }

        void iLib(Canvas c, float cx, float cy, float s, int col) {
            fil(col);
            rf.set(cx - 0.45f * s, cy - 0.4f * s, cx - 0.25f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.05f, s * 0.05f, p);
            rf.set(cx - 0.1f * s, cy - 0.5f * s, cx + 0.1f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.05f, s * 0.05f, p);
            rf.set(cx + 0.25f * s, cy - 0.3f * s, cx + 0.45f * s, cy + 0.45f * s);
            c.drawRoundRect(rf, s * 0.05f, s * 0.05f, p);
        }

        void iGear(Canvas c, float cx, float cy, float s, int col) {
            stk(s * 0.1f, col);
            c.drawCircle(cx, cy, 0.26f * s, p);
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4.0;
                c.drawLine(cx + (float) Math.cos(a) * 0.38f * s, cy + (float) Math.sin(a) * 0.38f * s,
                        cx + (float) Math.cos(a) * 0.52f * s, cy + (float) Math.sin(a) * 0.52f * s, p);
            }
        }

        void iChev(Canvas c, float cx, float cy, float s, int col) {
            stk(s * 0.12f, col);
            path.reset();
            path.moveTo(cx - 0.4f * s, cy - 0.15f * s);
            path.lineTo(cx, cy + 0.25f * s);
            path.lineTo(cx + 0.4f * s, cy - 0.15f * s);
            c.drawPath(path, p);
        }

        void iRight(Canvas c, float cx, float cy, float s, int col) {
            stk(s * 0.12f, col);
            path.reset();
            path.moveTo(cx - 0.15f * s, cy - 0.4f * s);
            path.lineTo(cx + 0.25f * s, cy);
            path.lineTo(cx - 0.15f * s, cy + 0.4f * s);
            c.drawPath(path, p);
        }

        void iNote(Canvas c, float cx, float cy, float s, int col) {
            fil(col);
            c.drawCircle(cx - 0.25f * s, cy + 0.4f * s, 0.28f * s, p);
            stk(s * 0.1f, col);
            c.drawLine(cx + 0.02f * s, cy + 0.35f * s, cx + 0.02f * s, cy - 0.5f * s, p);
            c.drawLine(cx + 0.02f * s, cy - 0.5f * s, cx + 0.45f * s, cy - 0.3f * s, p);
        }

        void iShuffle(Canvas c, float cx, float cy, float s, int col) {
            stk(s * 0.1f, col);
            path.reset();
            path.moveTo(cx - 0.5f * s, cy - 0.3f * s);
            path.lineTo(cx - 0.15f * s, cy - 0.3f * s);
            path.lineTo(cx + 0.2f * s, cy + 0.3f * s);
            path.lineTo(cx + 0.32f * s, cy + 0.3f * s);
            c.drawPath(path, p);
            path.reset();
            path.moveTo(cx - 0.5f * s, cy + 0.3f * s);
            path.lineTo(cx - 0.15f * s, cy + 0.3f * s);
            path.lineTo(cx + 0.2f * s, cy - 0.3f * s);
            path.lineTo(cx + 0.32f * s, cy - 0.3f * s);
            c.drawPath(path, p);
            fil(col);
            path.reset();
            path.moveTo(cx + 0.3f * s, cy + 0.15f * s);
            path.lineTo(cx + 0.54f * s, cy + 0.3f * s);
            path.lineTo(cx + 0.3f * s, cy + 0.45f * s);
            path.close();
            c.drawPath(path, p);
            path.reset();
            path.moveTo(cx + 0.3f * s, cy - 0.45f * s);
            path.lineTo(cx + 0.54f * s, cy - 0.3f * s);
            path.lineTo(cx + 0.3f * s, cy - 0.15f * s);
            path.close();
            c.drawPath(path, p);
        }

        void iRepeat(Canvas c, float cx, float cy, float s, int col, int mode) {
            stk(s * 0.1f, col);
            rf.set(cx - 0.5f * s, cy - 0.3f * s, cx + 0.5f * s, cy + 0.3f * s);
            c.drawRoundRect(rf, s * 0.2f, s * 0.2f, p);
            fil(col);
            path.reset();
            path.moveTo(cx + 0.08f * s, cy - 0.5f * s);
            path.lineTo(cx + 0.34f * s, cy - 0.3f * s);
            path.lineTo(cx + 0.08f * s, cy - 0.1f * s);
            path.close();
            c.drawPath(path, p);
            if (mode == 2) txt(c, "1", cx, cy + 0.17f * s, 0.5f * s, col, CENTER, 2);
        }

        void eq(Canvas c, float x, float by, float w, float h, int n, int col, boolean play, float a) {
            float bw = w / (n * 2 - 1);
            fil(al(col, a));
            for (int i = 0; i < n; i++) {
                float f = play ? 0.25f + 0.75f * Math.abs((float) Math.sin(t * 5.2f + i * 1.9f)) : 0.25f;
                float bh = h * f;
                rf.set(x + i * 2 * bw, by - bh, x + i * 2 * bw + bw, by);
                c.drawRoundRect(rf, bw / 2f, bw / 2f, p);
            }
        }

        // ---------- latar ----------
        void drawBg(Canvas c) {
            if (shAccent != accent) {
                shAccent = accent;
                bgSh = new LinearGradient(0, 0, 0, H, 0xFF1B1538, 0xFF07070C, Shader.TileMode.CLAMP);
                glowA = new RadialGradient(W * 0.85f, H * 0.12f, W * 0.95f, al(ACC[accent][0], 0.30f), 0x00000000, Shader.TileMode.CLAMP);
                glowB = new RadialGradient(W * 0.1f, H * 0.78f, W * 0.95f, al(ACC[accent][1], 0.18f), 0x00000000, Shader.TileMode.CLAMP);
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(bgSh);
            c.drawRect(0, 0, W, H, p);
            p.setShader(glowA);
            c.drawRect(0, 0, W, H, p);
            p.setShader(glowB);
            c.drawRect(0, 0, W, H, p);
            p.setShader(null);
        }

        // ---------- loop utama ----------
        @Override
        protected void onDraw(Canvas c) {
            long now = System.nanoTime();
            float dt = last == 0 ? 0.016f : Math.min(0.05f, (now - last) / 1e9f);
            last = now;
            t += dt;
            nb = 0;
            if (toastT > 0) toastT -= dt;
            curSong = MusicService.cur();
            boolean playing = MusicService.playing();

            if (phase == PH_INTRO) {
                drawIntro(c, dt);
                postInvalidateOnAnimation();
                return;
            }

            if (curSong != null && !curSong.key.equals(lastKey)) {
                lastKey = curSong.key;
                peekUntil = System.currentTimeMillis() + 3500L;
                loadArt(curSong);
            }
            if (curSong == null) lastKey = "";

            boolean mini = curSong != null && page != P_PLAY;
            contentTop = sbH + (islandOn ? 1.9f * u : 0.3f * u);
            contentBottom = (mini ? miniTop : navPillTop) - 0.1f * u;

            if (page == P_PLAY) {
                drawPlayer(c, dt, playing);
            } else {
                drawBg(c);
                if (!down && Math.abs(vel) > 30f) {
                    scroll[page] += vel * dt;
                    vel -= vel * Math.min(1f, 3.5f * dt);
                } else if (!down) {
                    vel = 0;
                }
                if (scroll[page] < 0) {
                    scroll[page] = 0;
                    vel = 0;
                }
                if (scroll[page] > maxScroll) {
                    scroll[page] = maxScroll;
                    vel = 0;
                }
                c.save();
                c.clipRect(0, contentTop, W, contentBottom);
                if (page == P_HOME) drawHome(c);
                else if (page == P_LIB) drawLib(c);
                else drawSet(c);
                c.restore();
                maxScroll = Math.max(0f, contentH - (contentBottom - contentTop));
                if (mini) drawMini(c, playing);
                drawNav(c);
            }

            drawIsland(c, dt, playing);

            if (toastT > 0) {
                float a = clamp01(toastT * 2f);
                float fs = 0.42f * u;
                float w = tw(toastMsg, fs, 1) + 1.2f * u;
                float ty = (page == P_PLAY ? H - 1.4f * u : navPillTop - 1.9f * u);
                rrect(c, (W - w) / 2f, ty, w, 1.1f * u, 0.55f * u, al(0xEE000000, a));
                txt(c, toastMsg, W / 2f, ty + 0.72f * u, fs, al(WHITE, a), CENTER, 1);
            }
            postInvalidateOnAnimation();
        }

        // ---------- intro ----------
        void drawIntro(Canvas c, float dt) {
            intro += dt;
            float total = 3.9f;
            if (intro >= total) {
                phase = PH_APP;
                return;
            }
            float fade = intro < 0.4f ? intro / 0.4f : (intro > total - 0.6f ? (total - intro) / 0.6f : 1f);
            fade = clamp01(fade);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, H, 0xFF1A1236, 0xFF050509, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
            p.setShader(null);

            float cx = W / 2f, cy = H * 0.38f;
            float pulse = 1f + 0.06f * (float) Math.sin(intro * 3f);
            for (int i = 5; i >= 1; i--) {
                fil(al(ACC[accent][0], 0.05f * fade));
                c.drawCircle(cx, cy, u * (1.2f + i * 0.9f) * pulse, p);
            }
            int n = 9;
            float bw = 0.38f * u, gap = 0.3f * u;
            float totW = n * bw + (n - 1) * gap;
            float grow = ease(clamp01((intro - 0.15f) / 0.9f));
            for (int i = 0; i < n; i++) {
                float env = 1f - Math.abs(i - 4) / 5.5f;
                float hh = u * (0.5f + 2.2f * env * (0.5f + 0.5f * Math.abs((float) Math.sin(intro * 3.6f + i * 0.75f)))) * grow;
                float bx = cx - totW / 2f + i * (bw + gap);
                fil(al(mixc(ACC[accent][0], ACC[accent][1], i / 8f), fade));
                rf.set(bx, cy - hh / 2f, bx + bw, cy + hh / 2f);
                c.drawRoundRect(rf, bw / 2f, bw / 2f, p);
            }

            String nm = "auvnic";
            float sz = 1.8f * u, spc = 0.2f * u;
            p.setTypeface(tfLight);
            p.setTextSize(sz);
            float[] ws = new float[nm.length()];
            float tot = 0;
            for (int i = 0; i < nm.length(); i++) {
                ws[i] = p.measureText(nm.substring(i, i + 1));
                tot += ws[i];
            }
            tot += spc * (nm.length() - 1);
            float x = (W - tot) / 2f, ty = cy + 3.2f * u;
            for (int i = 0; i < nm.length(); i++) {
                float a = clamp01((intro - 1.0f - 0.13f * i) / 0.5f);
                txt(c, nm.substring(i, i + 1), x, ty + (1f - a) * 0.6f * u, sz, al(WHITE, a * fade), LEFT, 3);
                x += ws[i] + spc;
            }
            float a2 = clamp01((intro - 2.1f) / 0.6f) * fade;
            txt(c, "feel the sound", W / 2f, ty + 1.2f * u, 0.45f * u, al(TXT2, a2), CENTER, 0);
            txt(c, "by KAZZ PROJECT", W / 2f, H - 2.0f * u, 0.38f * u, al(TXT2, a2 * 0.7f), CENTER, 0);
        }

        // ---------- baris lagu ----------
        void drawRow(Canvas c, Song s, float y, int id) {
            float x0 = 0.6f * u, rw = W - 1.2f * u, rh = 1.8f * u;
            if (y + rh < contentTop || y > contentBottom) return;
            boolean cur = curSong != null && curSong.key.equals(s.key);
            if (cur) rrect(c, x0 - 0.2f * u, y, rw + 0.4f * u, rh - 0.1f * u, 0.5f * u, al(ACC[accent][0], 0.18f));
            float a = 1.3f * u, ay = y + (rh - a) / 2f - 0.05f * u;
            gradRect(c, x0, ay, a, a, 0.3f * u, s.c1, s.c2, true);
            txt(c, s.title.substring(0, 1).toUpperCase(), x0 + a / 2f, ay + a * 0.67f, a * 0.5f, 0xCCFFFFFF, CENTER, 2);
            float tx = x0 + a + 0.5f * u, tmax = rw - a - 0.5f * u - 1.3f * u;
            txt(c, fit(s.title, 0.5f * u, 1, tmax), tx, y + 0.75f * u, 0.5f * u, cur ? ACC[accent][1] : WHITE, LEFT, 1);
            String sub = s.dur > 0 ? s.artist + " \u00B7 " + fmt(s.dur) : s.artist;
            txt(c, fit(sub, 0.4f * u, 0, tmax), tx, y + 1.3f * u, 0.4f * u, TXT2, LEFT, 0);
            if (cur) eq(c, x0 + rw - 0.8f * u, y + rh / 2f + 0.3f * u, 0.7f * u, 0.7f * u, 3, ACC[accent][1], MusicService.playing(), 1f);
            else if (favs.contains(s.key)) iHeart(c, x0 + rw - 0.5f * u, y + rh / 2f - 0.05f * u, 0.5f * u, ACC[accent][1], true);
            regClip(id, 0, y, W, rh);
        }

        // ---------- beranda ----------
        void drawHome(Canvas c) {
            float x0 = 0.6f * u, cw = W - 1.2f * u;
            float base = contentTop - scroll[P_HOME];
            float y = base;
            txt(c, "auvnic", x0, y + 0.7f * u, 0.55f * u, ACC[accent][1], LEFT, 2);
            iSearch(c, W - 1.3f * u, y + 0.45f * u, 0.9f * u, WHITE);
            regClip(30, W - 2.2f * u, y - 0.1f * u, 1.8f * u, 1.3f * u);
            y += 1.0f * u;
            txt(c, greeting(), x0, y + 1.0f * u, 1.0f * u, WHITE, LEFT, 3);
            txt(c, "Apa yang ingin kamu dengar?", x0, y + 1.75f * u, 0.45f * u, TXT2, LEFT, 0);
            y += 2.4f * u;

            float hh = 3.3f * u;
            card(c, x0, y, cw, hh, 0.9f * u);
            gradRect(c, x0, y, cw, hh, 0.9f * u, al(ACC[accent][0], 0.35f), al(ACC[accent][1], 0.12f), false);
            if (!permOk) {
                txt(c, "Izinkan akses musik", x0 + 0.7f * u, y + 1.15f * u, 0.62f * u, WHITE, LEFT, 2);
                txt(c, "agar auvnic bisa memutar lagu di HP", x0 + 0.7f * u, y + 1.75f * u, 0.4f * u, TXT2, LEFT, 0);
                pill(c, "IZINKAN", 43, x0 + 0.7f * u, y + 2.1f * u, 3.6f * u, 0.85f * u);
            } else if (all.isEmpty()) {
                txt(c, scanning ? "Memindai lagu..." : "Belum ada lagu", x0 + 0.7f * u, y + 1.15f * u, 0.62f * u, WHITE, LEFT, 2);
                txt(c, "Salin lagu ke HP atau impor dari aplikasi lain", x0 + 0.7f * u, y + 1.75f * u, 0.4f * u, TXT2, LEFT, 0);
                pill(c, "IMPOR LAGU", 40, x0 + 0.7f * u, y + 2.1f * u, 4.0f * u, 0.85f * u);
            } else {
                txt(c, "Putar acak", x0 + 0.7f * u, y + 1.15f * u, 0.62f * u, WHITE, LEFT, 2);
                txt(c, all.size() + " lagu di perangkat", x0 + 0.7f * u, y + 1.75f * u, 0.4f * u, TXT2, LEFT, 0);
                pill(c, "ACAK SEMUA", 10, x0 + 0.7f * u, y + 2.1f * u, 4.0f * u, 0.85f * u);
            }
            y += hh + 0.5f * u;

            txt(c, "Jelajahi", x0, y + 0.55f * u, 0.6f * u, WHITE, LEFT, 2);
            y += 1.0f * u;
            float tw2 = (cw - 0.4f * u) / 2f, th = 2.2f * u;
            for (int i = 0; i < 6; i++) {
                float tx = x0 + (i % 2) * (tw2 + 0.4f * u);
                float ty = y + (i / 2) * (th + 0.35f * u);
                if (ty + th >= contentTop && ty <= contentBottom) {
                    gradRect(c, tx, ty, tw2, th, 0.7f * u, TILE[i][0], TILE[i][1], false);
                    c.save();
                    path.reset();
                    rf.set(tx, ty, tx + tw2, ty + th);
                    path.addRoundRect(rf, 0.7f * u, 0.7f * u, Path.Direction.CW);
                    c.clipPath(path);
                    fil(0x22FFFFFF);
                    c.drawCircle(tx + tw2 - 0.4f * u, ty + 0.4f * u, 1.1f * u, p);
                    c.drawCircle(tx + tw2 - 1.6f * u, ty + th, 0.8f * u, p);
                    c.restore();
                    if (glass) {
                        stk(Math.max(1f, u * 0.03f), 0x55FFFFFF);
                        c.drawLine(tx + 0.7f * u, ty + 1.5f, tx + tw2 - 0.7f * u, ty + 1.5f, p);
                    }
                    txt(c, TILE_NAME[i], tx + 0.5f * u, ty + 1.2f * u, 0.58f * u, WHITE, LEFT, 2);
                    txt(c, cnt[i + 1] + " lagu", tx + 0.5f * u, ty + 1.8f * u, 0.38f * u, 0xDDFFFFFF, LEFT, 0);
                    regClip(11 + i, tx, ty, tw2, th);
                }
            }
            y += 3 * (th + 0.35f * u) + 0.2f * u;

            txt(c, "Baru ditambahkan", x0, y + 0.55f * u, 0.6f * u, WHITE, LEFT, 2);
            y += 1.0f * u;
            if (recent.isEmpty()) {
                txt(c, "Lagu yang kamu tambahkan akan muncul di sini", x0, y + 0.6f * u, 0.4f * u, TXT2, LEFT, 0);
                y += 1.2f * u;
            }
            for (int i = 0; i < recent.size(); i++) {
                drawRow(c, recent.get(i), y, 2000 + i);
                y += 1.8f * u;
            }
            y += 0.6f * u;
            contentH = y - base;
        }

        // ---------- pustaka ----------
        void drawLib(Canvas c) {
            float x0 = 0.6f * u;
            float base = contentTop - scroll[P_LIB];
            float y = base;
            txt(c, "Pustaka", x0, y + 1.0f * u, 1.0f * u, WHITE, LEFT, 3);
            iSearch(c, W - 1.3f * u, y + 0.65f * u, 0.9f * u, WHITE);
            regClip(30, W - 2.2f * u, y - 0.1f * u, 1.8f * u, 1.5f * u);
            txt(c, shown.size() + " lagu", x0, y + 1.7f * u, 0.42f * u, TXT2, LEFT, 0);
            y += 2.2f * u;

            float cx = x0, cy = y, ch = 1.0f * u;
            for (int i = 0; i < CHIPS.length; i++) {
                float w = tw(CHIPS[i], 0.4f * u, 1) + 0.9f * u;
                if (cx + w > W - x0) {
                    cx = x0;
                    cy += ch + 0.25f * u;
                }
                if (filter == i) {
                    gradRect(c, cx, cy, w, ch, ch / 2f, ACC[accent][0], ACC[accent][1], false);
                } else {
                    rrect(c, cx, cy, w, ch, ch / 2f, 0x22FFFFFF);
                }
                txt(c, CHIPS[i], cx + w / 2f, cy + ch / 2f + 0.14f * u, 0.4f * u, WHITE, CENTER, 1);
                regClip(20 + i, cx, cy, w, ch);
                cx += w + 0.25f * u;
            }
            y = cy + ch + 0.4f * u;

            if (!query.isEmpty()) {
                String ql = fit("Cari: " + query, 0.4f * u, 1, W - 4.5f * u) + "  \u00D7";
                float w = tw(ql, 0.4f * u, 1) + 0.9f * u;
                rrect(c, x0, y, w, 1.0f * u, 0.5f * u, al(ACC[accent][0], 0.35f));
                txt(c, ql, x0 + w / 2f, y + 0.64f * u, 0.4f * u, WHITE, CENTER, 1);
                regClip(31, x0, y, w, 1.0f * u);
                y += 1.4f * u;
            }

            if (shown.isEmpty()) {
                String m = all.isEmpty() ? (permOk ? "Belum ada lagu di perangkat" : "Beri izin akses musik di Beranda")
                        : "Tidak ada lagu di kategori ini";
                txt(c, m, W / 2f, y + 2.0f * u, 0.45f * u, TXT2, CENTER, 0);
                y += 3.0f * u;
            }
            for (int i = 0; i < shown.size(); i++) {
                drawRow(c, shown.get(i), y, 1000 + i);
                y += 1.8f * u;
            }
            y += 0.6f * u;
            contentH = y - base;
        }

        // ---------- setelan ----------
        float rowSwitch(Canvas c, float y, String title, String s1, String s2, int id, boolean on) {
            float x0 = 0.6f * u, cw = W - 1.2f * u, rh = 2.3f * u;
            card(c, x0, y, cw, rh, 0.7f * u);
            txt(c, title, x0 + 0.6f * u, y + 0.85f * u, 0.5f * u, WHITE, LEFT, 1);
            float av = cw - 0.6f * u - 2.5f * u;
            txt(c, fit(s1, 0.34f * u, 0, av), x0 + 0.6f * u, y + 1.4f * u, 0.34f * u, TXT2, LEFT, 0);
            txt(c, fit(s2, 0.34f * u, 0, av), x0 + 0.6f * u, y + 1.85f * u, 0.34f * u, TXT2, LEFT, 0);
            float sw = 1.5f * u, sh = 0.85f * u, sx = x0 + cw - 0.6f * u - sw, sy = y + (rh - sh) / 2f;
            if (on) gradRect(c, sx, sy, sw, sh, sh / 2f, ACC[accent][0], ACC[accent][1], false);
            else rrect(c, sx, sy, sw, sh, sh / 2f, 0x44FFFFFF);
            fil(WHITE);
            c.drawCircle(on ? sx + sw - sh / 2f : sx + sh / 2f, sy + sh / 2f, sh / 2f - 0.08f * u, p);
            regClip(id, x0, y, cw, rh);
            return y + rh + 0.25f * u;
        }

        float rowNav(Canvas c, float y, String title, String s1, String s2, int id) {
            float x0 = 0.6f * u, cw = W - 1.2f * u, rh = 2.3f * u;
            card(c, x0, y, cw, rh, 0.7f * u);
            txt(c, title, x0 + 0.6f * u, y + 0.85f * u, 0.5f * u, WHITE, LEFT, 1);
            float av = cw - 0.6f * u - 1.4f * u;
            txt(c, fit(s1, 0.34f * u, 0, av), x0 + 0.6f * u, y + 1.4f * u, 0.34f * u, TXT2, LEFT, 0);
            if (s2 != null) txt(c, fit(s2, 0.34f * u, 0, av), x0 + 0.6f * u, y + 1.85f * u, 0.34f * u, TXT2, LEFT, 0);
            iRight(c, x0 + cw - 0.8f * u, y + rh / 2f, 0.7f * u, TXT2);
            regClip(id, x0, y, cw, rh);
            return y + rh + 0.25f * u;
        }

        void drawSet(Canvas c) {
            float x0 = 0.6f * u, cw = W - 1.2f * u;
            float base = contentTop - scroll[P_SET];
            float y = base;
            txt(c, "Pengaturan", x0, y + 1.0f * u, 1.0f * u, WHITE, LEFT, 3);
            y += 1.8f * u;
            y = rowSwitch(c, y, "Dynamic Island", "Pill musik di atas layar", "Hilang bila 5 menit tak memutar", 50, islandOn);
            y = rowSwitch(c, y, "Liquid Glass", "Efek kaca bening di kartu dan bar", "Matikan untuk tampilan solid", 51, glass);

            float ah = 2.6f * u;
            card(c, x0, y, cw, ah, 0.7f * u);
            txt(c, "Warna aksen", x0 + 0.6f * u, y + 0.85f * u, 0.5f * u, WHITE, LEFT, 1);
            for (int i = 0; i < 4; i++) {
                float cxx = x0 + 1.3f * u + i * 1.9f * u, cyy = y + 1.75f * u;
                gradRect(c, cxx - 0.55f * u, cyy - 0.55f * u, 1.1f * u, 1.1f * u, 0.55f * u, ACC[i][0], ACC[i][1], false);
                if (accent == i) {
                    stk(Math.max(2f, u * 0.07f), WHITE);
                    c.drawCircle(cxx, cyy, 0.72f * u, p);
                }
                regClip(52 + i, cxx - 0.8f * u, cyy - 0.8f * u, 1.6f * u, 1.6f * u);
            }
            y += ah + 0.25f * u;

            y = rowNav(c, y, "Impor lagu", "Pilih dari aplikasi lain", "atau bagikan lagu ke auvnic", 40);
            y = rowNav(c, y, "Pindai ulang lagu", "Muat ulang lagu di perangkat", null, 41);
            y = rowNav(c, y, "Tentang auvnic", "Versi dan info pembuat", null, 42);
            txt(c, "auvnic v1.0  \u00B7  KAZZ PROJECT", W / 2f, y + 1.2f * u, 0.38f * u, TXT2, CENTER, 0);
            y += 2.2f * u;
            contentH = y - base;
        }

        // ---------- mini player dan nav ----------
        void drawMini(Canvas c, boolean playing) {
            Song s = curSong;
            float x = 0.4f * u, w = W - 0.8f * u, y = miniTop, h = miniH;
            card(c, x, y, w, h, 0.8f * u);
            float a = 1.2f * u, ay = y + (h - a) / 2f - 0.05f * u;
            gradRect(c, x + 0.35f * u, ay, a, a, 0.3f * u, s.c1, s.c2, true);
            iNote(c, x + 0.35f * u + a / 2f, ay + a / 2f, a * 0.45f, 0xDDFFFFFF);
            float tx = x + 0.35f * u + a + 0.5f * u, tmax = w - (tx - x) - 3.2f * u;
            txt(c, fit(s.title, 0.46f * u, 1, tmax), tx, y + 0.82f * u, 0.46f * u, WHITE, LEFT, 1);
            txt(c, fit(s.artist, 0.36f * u, 0, tmax), tx, y + 1.3f * u, 0.36f * u, TXT2, LEFT, 0);
            float bx = x + w - 2.3f * u, by = y + h / 2f - 0.05f * u;
            gradRect(c, bx - 0.55f * u, by - 0.55f * u, 1.1f * u, 1.1f * u, 0.55f * u, ACC[accent][0], ACC[accent][1], false);
            if (playing) iPause(c, bx, by, 0.55f * u, WHITE);
            else iPlay(c, bx + 0.03f * u, by, 0.55f * u, WHITE);
            iNext(c, x + w - 0.9f * u, by, 0.55f * u, WHITE);
            int d = MusicService.dur();
            float fr = d > 0 ? clamp01(MusicService.pos() / (float) d) : 0f;
            rrect(c, x + 0.8f * u, y + h - 0.2f * u, (w - 1.6f * u) * fr, 0.08f * u, 0.04f * u, ACC[accent][1]);
            reg(4, x, y, w, h);
            reg(5, x + w - 3.0f * u, y, 1.5f * u, h);
            reg(6, x + w - 1.5f * u, y, 1.5f * u, h);
        }

        void drawNav(Canvas c) {
            float x = 0.6f * u, w = W - 1.2f * u, y = navPillTop, h = 1.7f * u;
            card(c, x, y, w, h, h / 2f);
            String[] lab = {"Beranda", "Pustaka", "Setelan"};
            float tw3 = w / 3f;
            for (int i = 0; i < 3; i++) {
                float cx = x + tw3 * i + tw3 / 2f;
                boolean sel = page == i;
                if (sel) gradRect(c, x + tw3 * i + 0.25f * u, y + 0.18f * u, tw3 - 0.5f * u, h - 0.36f * u,
                        (h - 0.36f * u) / 2f, al(ACC[accent][0], 0.5f), al(ACC[accent][1], 0.32f), false);
                int col = sel ? WHITE : TXT2;
                if (i == 0) iHome(c, cx, y + 0.68f * u, 0.62f * u, col);
                else if (i == 1) iLib(c, cx, y + 0.68f * u, 0.62f * u, col);
                else iGear(c, cx, y + 0.68f * u, 0.62f * u, col);
                txt(c, lab[i], cx, y + h - 0.3f * u, 0.32f * u, col, CENTER, 1);
                reg(1 + i, x + tw3 * i, y, tw3, h);
            }
        }

        // ---------- halaman sedang diputar ----------
        void drawPlayer(Canvas c, float dt, boolean playing) {
            Song s = curSong;
            if (s == null) {
                page = P_HOME;
                return;
            }
            int topc = mixc(artCol, 0xFF000000, 0.45f);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, H, topc, 0xFF07070C, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
            p.setShader(null);

            iChev(c, 1.2f * u, sbH + 0.75f * u, 0.9f * u, WHITE);
            reg(60, 0.2f * u, sbH, 2.0f * u, 1.5f * u);
            txt(c, "SEDANG DIPUTAR", W / 2f, sbH + 0.95f * u, 0.36f * u, TXT2, CENTER, 1);

            float ctrlY = H - 3.4f * u;
            float seekY = ctrlY - 3.2f * u;
            float titleY = seekY - 2.3f * u;
            float artTop = sbH + 1.9f * u;
            float S = Math.min(W - 1.6f * u, titleY - 1.2f * u - artTop);
            artScale += ((playing ? 1f : 0.88f) - artScale) * Math.min(1f, dt * 8f);
            float sz = S * artScale, ax = (W - sz) / 2f, ay = artTop + (S - sz) / 2f;
            rrect(c, ax, ay + 0.3f * u, sz, sz, 0.8f * u, 0x33000000);
            if (artBmp != null && s.key.equals(artKey)) {
                int bw = artBmp.getWidth(), bh = artBmp.getHeight(), m = Math.min(bw, bh);
                src.set((bw - m) / 2, (bh - m) / 2, (bw + m) / 2, (bh + m) / 2);
                c.save();
                rf.set(ax, ay, ax + sz, ay + sz);
                path.reset();
                path.addRoundRect(rf, 0.8f * u, 0.8f * u, Path.Direction.CW);
                c.clipPath(path);
                p.setShader(null);
                p.setFilterBitmap(true);
                c.drawBitmap(artBmp, src, rf, p);
                c.restore();
            } else {
                gradRect(c, ax, ay, sz, sz, 0.8f * u, s.c1, s.c2, true);
                iNote(c, W / 2f, ay + sz / 2f, sz * 0.35f, 0xDDFFFFFF);
            }

            float x0 = 0.8f * u;
            marquee(c, s.title, x0, titleY, W - 1.6f * u - 1.9f * u, 0.85f * u, WHITE, 2);
            txt(c, fit(s.artist, 0.5f * u, 0, W - 1.6f * u - 1.9f * u), x0, titleY + 0.95f * u, 0.5f * u, TXT2, LEFT, 0);
            boolean fav = favs.contains(s.key);
            iHeart(c, W - 1.3f * u, titleY - 0.1f * u, 0.85f * u, fav ? ACC[accent][1] : TXT2, fav);
            reg(66, W - 2.3f * u, titleY - 1.0f * u, 2.0f * u, 2.0f * u);

            float x1 = 0.8f * u, x2 = W - 0.8f * u;
            seekRect[0] = x1;
            seekRect[1] = seekY - 0.9f * u;
            seekRect[2] = x2 - x1;
            seekRect[3] = 1.8f * u;
            int d = MusicService.dur(), pos = MusicService.pos();
            float fr = seeking ? seekFrac : (d > 0 ? clamp01(pos / (float) d) : 0f);
            rrect(c, x1, seekY - 0.07f * u, x2 - x1, 0.14f * u, 0.07f * u, 0x33FFFFFF);
            if (fr > 0.001f) gradRect(c, x1, seekY - 0.07f * u, (x2 - x1) * fr, 0.14f * u, 0.07f * u,
                    ACC[accent][0], ACC[accent][1], false);
            fil(WHITE);
            c.drawCircle(x1 + (x2 - x1) * fr, seekY, 0.22f * u, p);
            long shownPos = seeking ? (long) (seekFrac * d) : pos;
            txt(c, fmt(shownPos), x1, seekY + 1.1f * u, 0.38f * u, TXT2, LEFT, 0);
            txt(c, fmt(d), x2, seekY + 1.1f * u, 0.38f * u, TXT2, RIGHT, 0);

            card(c, 0.5f * u, ctrlY - 1.7f * u, W - 1.0f * u, 3.4f * u, 1.2f * u);
            iShuffle(c, 1.5f * u, ctrlY, 0.8f * u, MusicService.shuffle ? ACC[accent][1] : TXT2);
            reg(64, 0.6f * u, ctrlY - 1.2f * u, 1.8f * u, 2.4f * u);
            iPrev(c, W * 0.3f, ctrlY, 1.0f * u, WHITE);
            reg(61, W * 0.3f - 1.0f * u, ctrlY - 1.2f * u, 2.0f * u, 2.4f * u);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(W / 2f - 1.2f * u, ctrlY - 1.2f * u, W / 2f + 1.2f * u, ctrlY + 1.2f * u,
                    ACC[accent][0], ACC[accent][1], Shader.TileMode.CLAMP));
            c.drawCircle(W / 2f, ctrlY, 1.2f * u, p);
            p.setShader(null);
            if (playing) iPause(c, W / 2f, ctrlY, 1.0f * u, WHITE);
            else iPlay(c, W / 2f + 0.05f * u, ctrlY, 1.0f * u, WHITE);
            reg(62, W / 2f - 1.3f * u, ctrlY - 1.3f * u, 2.6f * u, 2.6f * u);
            iNext(c, W * 0.7f, ctrlY, 1.0f * u, WHITE);
            reg(63, W * 0.7f - 1.0f * u, ctrlY - 1.2f * u, 2.0f * u, 2.4f * u);
            iRepeat(c, W - 1.5f * u, ctrlY, 0.8f * u, MusicService.repeat != 0 ? ACC[accent][1] : TXT2, MusicService.repeat);
            reg(65, W - 2.4f * u, ctrlY - 1.2f * u, 1.8f * u, 2.4f * u);
        }

        // ---------- dynamic island ----------
        void drawIsland(Canvas c, float dt, boolean playing) {
            long now = System.currentTimeMillis();
            if (playing) idleSince = 0;
            else if (idleSince == 0) idleSince = now;
            boolean want = islandOn && curSong != null && page != P_PLAY
                    && (playing || now - idleSince < 300000L);
            islandA += ((want ? 1f : 0f) - islandA) * Math.min(1f, dt * 8f);
            if (islandA < 0.02f) {
                if (!want) {
                    expanded = false;
                    exF = 0f;
                }
                return;
            }
            if (expanded && now > expandUntil) expanded = false;
            float tgt = (expanded || now < peekUntil) ? 1f : 0f;
            exF += (tgt - exF) * Math.min(1f, dt * 9f);

            Song s = curSong;
            float wC = W * 0.46f, hC = 1.3f * u, wE = W - 0.8f * u, hE = 3.7f * u;
            float w = wC + (wE - wC) * exF, h = hC + (hE - hC) * exF;
            float x = (W - w) / 2f, y = sbH + 0.15f * u;
            float r = hC / 2f + (1.2f * u - hC / 2f) * exF;
            rrect(c, x, y, w, h, r, al(0xFF000000, islandA));
            if (glass) {
                stk(Math.max(1f, u * 0.03f), al(0x44FFFFFF, islandA));
                rf.set(x, y, x + w, y + h);
                c.drawRoundRect(rf, r, r, p);
                stk(Math.max(1.5f, u * 0.04f), al(0x55FFFFFF, islandA));
                c.drawLine(x + r, y + 1.5f, x + w - r, y + 1.5f, p);
            }

            float a1 = (1f - exF) * islandA;
            if (a1 > 0.04f) {
                float cyC = y + hC / 2f;
                fil(al(s.c1, a1));
                c.drawCircle(x + 0.7f * u, cyC, 0.42f * u, p);
                marquee(c, s.title, x + 1.35f * u, cyC + 0.15f * u, w - 1.35f * u - 1.9f * u, 0.4f * u, al(WHITE, a1), 1);
                eq(c, x + w - 1.5f * u, cyC + 0.3f * u, 0.85f * u, 0.6f * u, 4, ACC[accent][1], playing, a1);
            }
            float a2 = exF * exF * islandA;
            if (a2 > 0.05f) {
                gradRect(c, x + 0.55f * u, y + 0.55f * u, 1.5f * u, 1.5f * u, 0.4f * u, al(s.c1, a2), al(s.c2, a2), true);
                float tx = x + 2.35f * u, tmax = w - 2.35f * u - 2.2f * u;
                marquee(c, s.title, tx, y + 1.15f * u, tmax, 0.5f * u, al(WHITE, a2), 2);
                txt(c, fit(s.artist, 0.36f * u, 0, tmax), tx, y + 1.75f * u, 0.36f * u, al(TXT2, a2), LEFT, 0);
                eq(c, x + w - 1.6f * u, y + 1.8f * u, 0.9f * u, 0.8f * u, 4, ACC[accent][1], playing, a2);
                int d = MusicService.dur();
                float fr = d > 0 ? clamp01(MusicService.pos() / (float) d) : 0f;
                rrect(c, x + 0.6f * u, y + 2.35f * u, w - 1.2f * u, 0.1f * u, 0.05f * u, al(0x33FFFFFF, a2));
                if (fr > 0.002f) rrect(c, x + 0.6f * u, y + 2.35f * u, (w - 1.2f * u) * fr, 0.1f * u, 0.05f * u, al(ACC[accent][1], a2));
                float cy2 = y + 3.05f * u, cx2 = x + w / 2f;
                iPrev(c, cx2 - 1.7f * u, cy2, 0.6f * u, al(WHITE, a2));
                if (playing) iPause(c, cx2, cy2, 0.65f * u, al(WHITE, a2));
                else iPlay(c, cx2 + 0.03f * u, cy2, 0.65f * u, al(WHITE, a2));
                iNext(c, cx2 + 1.7f * u, cy2, 0.6f * u, al(WHITE, a2));
            }
            if (islandA > 0.5f) {
                reg(70, x, y, w, h);
                if (exF > 0.7f) {
                    float cy2 = y + 3.05f * u, cx2 = x + w / 2f;
                    reg(71, cx2 - 2.4f * u, cy2 - 0.6f * u, 1.4f * u, 1.2f * u);
                    reg(72, cx2 - 0.7f * u, cy2 - 0.6f * u, 1.4f * u, 1.2f * u);
                    reg(73, cx2 + 1.0f * u, cy2 - 0.6f * u, 1.4f * u, 1.2f * u);
                }
            }
        }
    }
}
