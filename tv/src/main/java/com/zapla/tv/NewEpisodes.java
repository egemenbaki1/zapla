package com.zapla.tv;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Yeni bölüm denetimi: izlenen dizilerin kataloğu 6 saatte bir (ağ varken) yenilenir; daha önce olmayan bölüm
 * çıkarsa "yeni" olarak işaretlenir. Sedir'in rafında "Yeni bölüm" kartı olarak görünür, Zapla'da da
 * dizi kartında rozet çıkar. Bölüm izlenince işaret kalkar.
 */
public class NewEpisodes extends JobService {
    private static final int JOB = 4411;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(JOB) != null) return;
        js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, NewEpisodes.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(6 * 3600_000L)
                .setPersisted(true)
                .build());
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("newep", Context.MODE_PRIVATE); }

    /** Bu bölüm yeni mi (henüz izlenmedi)? */
    static boolean isNew(Context c, Catalog.Episode e) {
        return e != null && prefs(c).getBoolean(Catalog.pathOf(e.page), false);
    }

    /** İzlenen bölümün işaretini kaldırır. */
    static void seen(Context c, String page) {
        if (page != null) prefs(c).edit().remove(Catalog.pathOf(page)).apply();
    }

    /** Ağ işi: izlenen dizilerin kataloğunu yeniler; yeni bölüm sayısını döndürür. */
    static int check(Context c) {
        int found = 0;
        for (Catalog.Series old : Catalog.all(c)) {
            Catalog.Progress pr = Catalog.progress(c, old);
            if (pr.latest == null) continue;   // izlenmeyen dizilere bakma
            List<Catalog.Episode> before = old.all();
            if (before.isEmpty()) continue;
            Set<String> known = new HashSet<>();
            for (Catalog.Episode e : before) known.add(Catalog.pathOf(e.page));
            Catalog.Episode last = before.get(before.size() - 1);
            Catalog.Series now = Catalog.refresh(c, last.page, old.name);
            if (now == null) continue;
            SharedPreferences.Editor ed = prefs(c).edit();
            for (Catalog.Episode e : now.all()) {
                if (known.contains(Catalog.pathOf(e.page))) continue;
                ed.putBoolean(Catalog.pathOf(e.page), true);
                found++;
                android.util.Log.i("Zapla", "yeni bölüm: " + now.name + " " + e.code());
            }
            ed.apply();
        }
        return found;
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try { check(getApplicationContext()); } catch (Exception e) { android.util.Log.w("Zapla", "yeni bölüm denetimi", e); }
            jobFinished(p, false);
        }, "yeni-bolum").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return true; }
}
