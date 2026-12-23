package solutions.concilio.campus;

import android.app.*;
import android.app.job.*;
import android.content.*;
import org.json.*;
import java.io.*;
import java.net.*;

/**
 * School messages as phone notifications, with the app closed. Android runs this about every
 * 15 minutes when there is a connection. It holds a key that can only read this person's
 * messages; the school's server refuses it once they sign out.
 */
public final class Messages extends JobService {
    static final String PATH = "solutions.concilio.campus.PATH";
    private static final String STORE = "messages", CHANNEL = "school";
    private static final int JOB = 1;
    static final String FEED = "https://educare-production-e1eb.up.railway.app/api/notification-feed";

    private static SharedPreferences store(Context c) { return c.getSharedPreferences(STORE, MODE_PRIVATE); }

    static synchronized void start(Context c, String url, String token, long after) {
        if (!FEED.equals(url) || token.isEmpty() || after < 0) return;
        if (!token.equals(store(c).getString("token", null))) {
            c.getSystemService(NotificationManager.class).cancelAll();
        }
        store(c).edit().putString("url", FEED).putString("token", token).putLong("after", after).apply();
        NotificationChannel channel = new NotificationChannel(CHANNEL, "School messages", NotificationManager.IMPORTANCE_DEFAULT);
        c.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(JOB, new ComponentName(c, Messages.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60 * 1000L).setPersisted(true).build());
    }

    static synchronized void stop(Context c) {
        store(c).edit().remove("url").remove("token").remove("after").apply();
        c.getSystemService(JobScheduler.class).cancel(JOB);
        c.getSystemService(NotificationManager.class).cancelAll();
    }

    /** True the first time only: a person who said no is not asked at every sign-in. */
    static boolean askOnce(Context c) {
        if (store(c).getBoolean("asked", false)) return false;
        store(c).edit().putBoolean("asked", true).apply();
        return true;
    }

    static void checkNow(Context c) {
        Context app = c.getApplicationContext();
        new Thread(() -> check(app)).start();
    }

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> { check(getApplicationContext()); jobFinished(params, false); }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return false; }

    private static void check(Context c) {
        SharedPreferences store = store(c);
        String url = store.getString("url", null), token = store.getString("token", null);
        if (url != null && !FEED.equals(url)) {
            synchronized (Messages.class) {
                if (url.equals(store.getString("url", null))) stop(c);
            }
            return;
        }
        // With notifications off nothing is fetched, so nothing is counted as shown.
        if (url == null || token == null || !c.getSystemService(NotificationManager.class).areNotificationsEnabled()) return;
        HttpURLConnection request = null;
        try {
            request = (HttpURLConnection) new URL(FEED + "?after=" + store.getLong("after", 0)).openConnection();
            request.setConnectTimeout(15000);
            request.setReadTimeout(15000);
            request.setInstanceFollowRedirects(false);
            request.setRequestProperty("X-Device-Token", token);
            int status = request.getResponseCode();
            if (status == 401) { synchronized (Messages.class) { if (token.equals(store.getString("token", null))) stop(c); } return; }
            if (status != 200) return;
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] part = new byte[8192];
            try (InputStream in = request.getInputStream()) {
                for (int n; (n = in.read(part)) > 0; ) { body.write(part, 0, n); if (body.size() > 262144) return; }
            }
            show(c, token, new JSONObject(body.toString("UTF-8")).getJSONArray("items"));
        } catch (Exception ignored) {
            // No connection or the server is restarting: the next check asks again from the same place.
        } finally { if (request != null) request.disconnect(); }
    }

    private static synchronized void show(Context c, String token, JSONArray items) throws JSONException {
        SharedPreferences store = store(c);
        // Signed out, or someone else signed in, while this was being fetched.
        if (!token.equals(store.getString("token", null))) return;
        long shown = store.getLong("after", 0);
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            long id = item.getLong("id");
            if (id <= shown) continue;
            String text = item.optString("message");
            Intent open = new Intent(c, CampusActivity.class).putExtra(PATH, item.optString("link"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            c.getSystemService(NotificationManager.class).notify((int) id, new Notification.Builder(c, CHANNEL)
                .setSmallIcon(c.getResources().getIdentifier("message", "drawable", c.getPackageName()))
                .setContentTitle(item.getString("title")).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(PendingIntent.getActivity(c, (int) id, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build());
            shown = id;
        }
        store.edit().putLong("after", shown).apply();
    }
}
