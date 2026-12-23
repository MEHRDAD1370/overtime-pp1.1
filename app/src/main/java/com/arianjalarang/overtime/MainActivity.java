package com.arianjalarang.overtime;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Notification;
import android.content.BroadcastReceiver;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.print.PrintManager;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import android.provider.Settings;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.File;
import java.io.FileOutputStream;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.PermissionRequest;
import android.webkit.GeolocationPermissions;
import android.Manifest;
import android.content.pm.ServiceInfo;
import android.app.Service;
import org.json.JSONArray;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.content.Context;
import android.content.ContentValues;
import android.provider.MediaStore;
import android.database.Cursor;
import android.os.Build;
import java.io.OutputStream;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.json.JSONArray;

public class MainActivity extends Activity {
  private static final int REQUEST_SAVE_FILE = 501;
  private static final int REQUEST_OPEN_FILE = 502;
  private static final int REQUEST_POST_NOTIFICATIONS = 503;
  private static final int REQUEST_TRACKING_PERMISSIONS = 504;
  private static final int REQUEST_GEOLOCATION = 505;
  private Intent pendingTrackingIntent;
  private PermissionRequest pendingWebPermissionRequest;
  private static final int REQUEST_MICROPHONE = 506;
  private GeolocationPermissions.Callback pendingGeoCallback;
  private String pendingGeoOrigin;
  private static final String REMINDER_CHANNEL = "overtime_reminders";
  private WebView web;
  private ValueCallback<Uri[]> fileChooserCallback;
  private String pendingFileName = "پشتیبان-اضافه-کاری.json";
  private String pendingFileContent = "";

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    createReminderChannel();
    web = new WebView(this);
    setContentView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setGeolocationEnabled(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(true);
    // Required for the offline HTML app to fetch the official calendar over HTTPS.
    s.setAllowUniversalAccessFromFileURLs(true);
    s.setAllowContentAccess(true);
    s.setSupportZoom(false);
    web.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
    web.setWebViewClient(new WebViewClient() {
      @Override public void onPageFinished(WebView view, String url) {
        super.onPageFinished(view, url);
        // Check for a newer release on every app launch. Network failures are
        // handled by the updater and must never terminate the Activity.
        view.evaluateJavascript("window.__checkAndroidUpdateOnLaunch&&window.__checkAndroidUpdateOnLaunch()", null);
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String u = r.getUrl().toString();
        if (u.startsWith("http://") || u.startsWith("https://")) {
          try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception ignored) {}
          return true;
        }
        return false;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onPermissionRequest(PermissionRequest request) {
        runOnUiThread(() -> {
          boolean wantsAudio=false; for(String resource:request.getResources()) if(PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) wantsAudio=true;
          if(!wantsAudio){request.deny();return;}
          if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) request.grant(request.getResources());
          else { pendingWebPermissionRequest=request; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},REQUEST_MICROPHONE); }
        });
      }
      @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) callback.invoke(origin, true, false);
        else { pendingGeoCallback=callback; pendingGeoOrigin=origin; requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},REQUEST_GEOLOCATION); }
      }
      @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
        if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
        fileChooserCallback = callback;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        String[] accepts = params.getAcceptTypes();
        if (accepts != null) {
          for (String type : accepts) {
            if (type != null && type.startsWith("image/")) { intent.setType("image/*"); break; }
            if (type != null && (type.contains("json") || type.contains(".json"))) { intent.setType("application/json"); break; }
          }
        }
        try { startActivityForResult(intent, REQUEST_OPEN_FILE); }
        catch (Exception e) { fileChooserCallback = null; callback.onReceiveValue(null); return false; }
        return true;
      }
    });
    web.loadUrl("file:///android_asset/index.html");
  }

  private void createReminderChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel channel = new NotificationChannel(REMINDER_CHANNEL, "یادآورهای پنل اضافه‌کاری", NotificationManager.IMPORTANCE_HIGH);
      channel.setDescription("اعلان یادآورهای زمان‌بندی‌شده");
      channel.enableVibration(true);
      ((NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(channel);
    }
  }

  private PendingIntent reminderPendingIntent(String id, String title, String body, int flags) {
    Intent intent = new Intent(this, ReminderReceiver.class);
    intent.setAction("com.arianjalarang.overtime.REMINDER." + id);
    intent.putExtra("reminder_id", id); intent.putExtra("reminder_title", title); intent.putExtra("reminder_body", body);
    int requestCode = id == null ? 0 : id.hashCode();
    return PendingIntent.getBroadcast(this, requestCode, intent, flags | PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
  }

  private void scheduleNativeReminder(String id, String title, long atMillis) {
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQUEST_POST_NOTIFICATIONS);
    }
    if (atMillis <= System.currentTimeMillis()) return;
    AlarmManager manager = (AlarmManager)getSystemService(ALARM_SERVICE);
    PendingIntent pi = reminderPendingIntent(id, "یادآور اضافه‌کاری", title, 0);
    if (Build.VERSION.SDK_INT >= 23) manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi);
    else manager.set(AlarmManager.RTC_WAKEUP, atMillis, pi);
  }

  private void cancelNativeReminder(String id) {
    AlarmManager manager = (AlarmManager)getSystemService(ALARM_SERVICE);
    if (manager != null) manager.cancel(reminderPendingIntent(id, "یادآور اضافه‌کاری", "", 0));
  }

  public static class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
      String id = intent.getStringExtra("reminder_id");
      String body = intent.getStringExtra("reminder_body");
      NotificationManager manager = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        NotificationChannel channel = new NotificationChannel("overtime_reminders", "یادآورهای پنل اضافه‌کاری", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("اعلان یادآورهای زمان‌بندی‌شده"); channel.enableVibration(true); manager.createNotificationChannel(channel);
      }
      if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return;
      Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(context, "overtime_reminders") : new Notification.Builder(context);
      builder.setSmallIcon(context.getApplicationInfo().icon).setContentTitle("یادآور اضافه‌کاری").setContentText(body == null ? "زمان یادآوری فرا رسیده است" : body).setStyle(new Notification.BigTextStyle().bigText(body)).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setDefaults(Notification.DEFAULT_ALL);
      manager.notify(id == null ? (int)System.currentTimeMillis() : id.hashCode(), builder.build());
    }
  }

  private void launchTrackingService(){ if(pendingTrackingIntent==null)return; try { if(Build.VERSION.SDK_INT>=26)startForegroundService(pendingTrackingIntent);else startService(pendingTrackingIntent); if(web!=null)web.evaluateJavascript("window.__trackingPermissionResult&&window.__trackingPermissionResult(true)",null); } catch(Exception e){if(web!=null)web.evaluateJavascript("window.__trackingPermissionResult&&window.__trackingPermissionResult(false)",null);} pendingTrackingIntent=null; }

  private void sendUpdateResult(boolean ok, String message, String url) {
    runOnUiThread(() -> {
      if (web == null) return;
      web.evaluateJavascript("window.__appUpdateResult&&window.__appUpdateResult(" + ok + "," + JSONObject.quote(message == null ? "" : message) + "," + (url == null ? "null" : JSONObject.quote(url)) + ")", null);
    });
  }

  private void sendUpdateProgress(String message, int percent) {
    runOnUiThread(() -> {
      if (web == null) return;
      web.evaluateJavascript("window.__appUpdateProgress&&window.__appUpdateProgress("
          + JSONObject.quote(message == null ? "" : message) + "," + percent + ")", null);
    });
  }
  private String currentVersionName() { try { PackageInfo pi=getPackageManager().getPackageInfo(getPackageName(),0); return pi.versionName == null ? "0" : pi.versionName; } catch(Exception e){ return "0"; } }
  private void checkLatestAppRelease() {
    new Thread(() -> {
      HttpURLConnection c=null;
      try {
        String repo=getString(R.string.github_repository).trim();
        if(repo.isEmpty() || repo.equals("OWNER/REPOSITORY") || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) throw new Exception("نشانی مخزن GitHub هنوز در تنظیمات ساخت برنامه تعیین نشده است.");
        URL u=new URL("https://api.github.com/repos/"+repo+"/releases/latest"); c=(HttpURLConnection)u.openConnection(); c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("User-Agent","OvertimePanel-Android");
        if(c.getResponseCode()!=200) throw new Exception("دریافت اطلاعات انتشار GitHub ناموفق بود (HTTP "+c.getResponseCode()+").");
        StringBuilder b=new StringBuilder();try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){String line;while((line=r.readLine())!=null)b.append(line);}
        JSONObject release=new JSONObject(b.toString());String tag=release.optString("tag_name","").replaceFirst("^[vV]","");JSONArray assets=release.optJSONArray("assets");String apk=null;
        if(assets!=null)for(int i=0;i<assets.length();i++){JSONObject a=assets.optJSONObject(i);if(a!=null){String n=a.optString("name","");if(n.toLowerCase().endsWith(".apk")){apk=a.optString("browser_download_url",null);if(n.toLowerCase().contains("universal")||n.equalsIgnoreCase("OvertimePanel.apk"))break;}}}
        if(apk==null)throw new Exception("در آخرین انتشار GitHub فایل APK پیدا نشد.");
        if(compareVersions(tag,currentVersionName())<=0)sendUpdateResult(false,"برنامه به‌روز است؛ نسخه فعلی "+currentVersionName(),null);
        else sendUpdateResult(true,"نسخه جدید "+tag+" موجود است. برای دریافت تأیید کنید.",apk);
      } catch(Exception e){sendUpdateResult(false,e.getMessage()==null?"بررسی نسخه جدید انجام نشد.":e.getMessage(),null);} finally{if(c!=null)c.disconnect();}
    }).start();
  }
  private int compareVersions(String a,String b){try{String[] x=a.split("\\."),y=b.split("\\.");for(int i=0;i<Math.max(x.length,y.length);i++){int p=i<x.length?Integer.parseInt(x[i].replaceAll("[^0-9].*$","")):0;int q=i<y.length?Integer.parseInt(y[i].replaceAll("[^0-9].*$","")):0;if(p!=q)return Integer.compare(p,q);}return 0;}catch(Exception e){return a.compareTo(b);}}
  private void downloadAndInstall(String urlText) {
    new Thread(() -> {
      HttpURLConnection c = null;
      File apk = null;
      try {
        sendUpdateProgress("در حال اتصال به GitHub…", 0);
        URL u = new URL(urlText);
        c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(45000);
        c.setRequestProperty("User-Agent", "OvertimePanel-Android");
        c.setRequestProperty("Accept", "application/vnd.android.package-archive");
        int status = c.getResponseCode();
        if (status != 200) throw new Exception("دانلود APK ناموفق بود (HTTP " + status + ").");
        int total = c.getContentLength();
        File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "updates");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("ساخت پوشه دریافت ممکن نشد.");
        apk = new File(dir, "OvertimePanel-update.apk");
        long received = 0;
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
          byte[] buf = new byte[16384];
          int n;
          while ((n = in.read(buf)) != -1) {
            received += n;
            out.write(buf, 0, n);
            int pct = total > 0 ? (int) Math.min(99, (received * 100L) / total) : -1;
            sendUpdateProgress(total > 0
                ? "در حال دانلود نسخه جدید… " + pct + "٪"
                : "در حال دانلود نسخه جدید… " + (received / 1024) + " کیلوبایت", pct);
          }
          out.flush();
          out.getFD().sync();
        }
        if (!apk.isFile() || apk.length() < 100000) throw new Exception("فایل دریافتی ناقص یا نامعتبر است.");
        PackageManager pm = getPackageManager();
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (archive == null || !getPackageName().equals(archive.packageName)) {
          throw new Exception("فایل دانلودشده متعلق به برنامه پنل اضافه‌کاری نیست.");
        }
        PackageInfo installed = pm.getPackageInfo(getPackageName(), 0);
        long newCode = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
        long oldCode = Build.VERSION.SDK_INT >= 28 ? installed.getLongVersionCode() : installed.versionCode;
        if (newCode <= oldCode) throw new Exception("نسخه دانلودشده جدیدتر از نسخه نصب‌شده نیست.");
        // Android validates the signing certificate again when installation is confirmed.
        Uri installUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apk);
        final Uri finalUri = installUri;
        sendUpdateProgress("دانلود کامل شد؛ در حال آماده‌سازی نصب…", 100);
        runOnUiThread(() -> {
          try {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
              Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                  Uri.parse("package:" + getPackageName()));
              startActivity(settings);
              sendUpdateResult(false, "اجازه نصب از این برنامه فعال نیست. پس از فعال‌سازی، دوباره به‌روزرسانی را انجام دهید.", null);
              return;
            }
            Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            install.setData(finalUri);
            install.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(install);
          } catch (Exception e) {
            sendUpdateResult(false, "اجرای نصب‌کننده اندروید ممکن نشد: " + e.getMessage(), null);
          }
        });
      } catch (Exception e) {
        if (apk != null && apk.exists()) apk.delete();
        sendUpdateResult(false, "خطا در دریافت به‌روزرسانی: "
            + (e.getMessage() == null ? "خطای نامشخص" : e.getMessage()), null);
      } finally {
        if (c != null) c.disconnect();
      }
    }).start();
  }

  private class AndroidBridge {
    @JavascriptInterface public void checkForAppUpdate(){runOnUiThread(()->{if(web!=null)web.evaluateJavascript("window.__appUpdateProgress&&window.__appUpdateProgress('در حال بررسی GitHub Releases…')",null);});checkLatestAppRelease();}
    @JavascriptInterface public void downloadAndInstallAppUpdate(String url){if(url!=null&&(url.startsWith("https://github.com/") || url.startsWith("https://objects.githubusercontent.com/")))downloadAndInstall(url);else sendUpdateResult(false,"نشانی فایل APK معتبر نیست.",null);}
    @JavascriptInterface public void startTracking(String person, String date, String lat, String lon, String radius, String outerLat, String outerLon, String outerRadius) {
      runOnUiThread(() -> {
        try {
          double la=Double.parseDouble(lat), lo=Double.parseDouble(lon), ra=Double.parseDouble(radius);
          double ola=Double.parseDouble(outerLat), olo=Double.parseDouble(outerLon), ora=Double.parseDouble(outerRadius);
          if(person==null||person.trim().isEmpty()||date==null||!date.matches("\\d{4}-\\d{2}-\\d{2}")||ra<30||ra>5000) return;
          pendingTrackingIntent=new Intent(MainActivity.this,TrackingService.class).setAction(TrackingService.ACTION_START).putExtra("person",person).putExtra("date",date).putExtra("lat",la).putExtra("lon",lo).putExtra("radius",ra).putExtra("outerLat",ola).putExtra("outerLon",olo).putExtra("outerRadius",ora);
          java.util.ArrayList<String> missing=new java.util.ArrayList<>();
          if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){missing.add(Manifest.permission.ACCESS_FINE_LOCATION);missing.add(Manifest.permission.ACCESS_COARSE_LOCATION);}
          if(Build.VERSION.SDK_INT>=29 && checkSelfPermission("android.permission.ACTIVITY_RECOGNITION")!=PackageManager.PERMISSION_GRANTED)missing.add("android.permission.ACTIVITY_RECOGNITION");
          if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.POST_NOTIFICATIONS);
          if(!missing.isEmpty()){requestPermissions(missing.toArray(new String[0]),REQUEST_TRACKING_PERMISSIONS);return;}
          launchTrackingService();
        } catch(Exception e) { if(web!=null)web.evaluateJavascript("toast('تنظیمات ردیابی نامعتبر است')",null); }
      });
    }
    @JavascriptInterface public void stopTracking() { runOnUiThread(() -> { Intent i=new Intent(MainActivity.this,TrackingService.class).setAction(TrackingService.ACTION_STOP); try{startService(i);}catch(Exception ignored){} }); }
    @JavascriptInterface public String getTrackingData(String person,String date) {
      try { String key="track_"+person+"_"+date.replace('-','_'); return getSharedPreferences("overtime_tracking",MODE_PRIVATE).getString(key,"{}"); } catch(Exception e){return "{}";}
    }
    @JavascriptInterface public String consumeTrackingEvents() {
      try { android.content.SharedPreferences p=getSharedPreferences("overtime_tracking",MODE_PRIVATE); String raw=p.getString("pending_events","[]"); p.edit().putString("pending_events","[]").apply(); return raw; } catch(Exception e){return "[]";}
    }
    @JavascriptInterface public boolean hasStepCounter() { android.hardware.SensorManager sm=(android.hardware.SensorManager)getSystemService(SENSOR_SERVICE); return sm!=null&&sm.getDefaultSensor(android.hardware.Sensor.TYPE_STEP_COUNTER)!=null; }
    @JavascriptInterface public void updateOvertimeWidget(String overtime, String amount, String accent, String background, String person, String month) {
      try {
        android.content.SharedPreferences prefs = getSharedPreferences("overtime_widget", MODE_PRIVATE);
        prefs.edit().putString("overtime", overtime == null ? "۰:۰۰" : overtime)
          .putString("amount", amount == null ? "۰ ریال" : amount)
          .putString("accent", accent == null ? "#13e0a2" : accent)
          .putString("background", background == null ? "#101c2f" : background)
          .putString("person", person == null ? "" : person)
          .putString("month", month == null ? "" : month).apply();
        Intent update = new Intent(MainActivity.this, OvertimeWidgetProvider.class);
        update.setAction(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        int[] ids = android.appwidget.AppWidgetManager.getInstance(MainActivity.this).getAppWidgetIds(new android.content.ComponentName(MainActivity.this, OvertimeWidgetProvider.class));
        update.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
        sendBroadcast(update);
      } catch (Exception ignored) {}
    }
    @JavascriptInterface public String consumeWidgetAttendance() {
      try {
        android.content.SharedPreferences prefs = getSharedPreferences("overtime_widget", MODE_PRIVATE);
        String queue = prefs.getString("widget_attendance_queue", "[]");
        prefs.edit().putString("widget_attendance_queue", "[]").apply();
        return queue;
      } catch (Exception e) { return "[]"; }
    }
    @JavascriptInterface public void scheduleReminder(String id, String text, String timestamp) {
      try { long at = Long.parseLong(timestamp); runOnUiThread(() -> scheduleNativeReminder(id, text, at)); } catch (Exception ignored) {}
    }
    @JavascriptInterface public void cancelReminder(String id) { runOnUiThread(() -> cancelNativeReminder(id)); }
    @JavascriptInterface public void requestNotificationPermission() {
      runOnUiThread(() -> {
        createReminderChannel();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQUEST_POST_NOTIFICATIONS);
        else if (web != null) web.evaluateJavascript("toast('اعلان‌های گوشی فعال هستند')", null);
      });
    }
    @JavascriptInterface public void requestHolidayYear(String year, String requestId) {
      // Fetch one JSON file per Jalali year from GitHub, then return it to the WebView.
      new Thread(() -> {
        HttpURLConnection connection = null;
        boolean ok = false;
        String body = "";
        try {
          if (year == null || !year.matches("\\d{4}")) throw new IllegalArgumentException("سال شمسی نامعتبر است");
          URL url = new URL(("1405".equals(year)) ? "https://raw.githubusercontent.com/rzpoker/Iran-Calendar-1405/master/IranCalendar1405.json" : "https://raw.githubusercontent.com/iyazdanicharati/IranHollidaysJSON/main/" + year + ".json");
          connection = (HttpURLConnection) url.openConnection();
          connection.setRequestMethod("GET");
          connection.setConnectTimeout(15000);
          connection.setReadTimeout(20000);
          connection.setRequestProperty("Accept", "application/json");
          connection.setRequestProperty("User-Agent", "OvertimeAndroid/2.4");
          int status = connection.getResponseCode();
          InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
          if (stream != null) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
              StringBuilder response = new StringBuilder(); String line;
              while ((line = reader.readLine()) != null) response.append(line);
              body = response.toString();
            }
          }
          ok = status >= 200 && status < 300;
          if (!ok && body.isEmpty()) body = "GitHub JSON HTTP " + status;
        } catch (Exception e) {
          body = e.getMessage() == null ? "خطای شبکه در دریافت فایل تعطیلات از GitHub" : e.getMessage();
        } finally { if (connection != null) connection.disconnect(); }
        final boolean resultOk = ok; final String resultBody = body; final String resultId = requestId == null ? "" : requestId;
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.__holidayApiNativeResult(" + JSONObject.quote(resultId) + "," + resultOk + "," + JSONObject.quote(resultBody) + ")", null); });
      }).start();
    }
    @JavascriptInterface public void saveTextFile(String filename, String content) {
      runOnUiThread(() -> {
        pendingFileName = (filename == null || filename.trim().isEmpty()) ? "پشتیبان-اضافه-کاری.json" : filename;
        if (!pendingFileName.toLowerCase().endsWith(".json")) pendingFileName += ".json";
        pendingFileContent = content == null ? "{}" : content;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, pendingFileName);
        try { startActivityForResult(intent, REQUEST_SAVE_FILE); }
        catch (Exception e) { if (web != null) web.evaluateJavascript("toast('ذخیره فایل انجام نشد؛ دوباره تلاش کنید')", null); }
      });
    }
    @JavascriptInterface public void printPage() {
      runOnUiThread(() -> {
        try {
          PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
          PrintDocumentAdapter adapter = web.createPrintDocumentAdapter("گزارش اضافه‌کاری");
          pm.print("گزارش اضافه‌کاری", adapter, new PrintAttributes.Builder().build());
        } catch (Exception e) {
          if (web != null) web.evaluateJavascript("toast('امکان چاپ در این دستگاه فراهم نشد')", null);
        }
      });
    }
  }

  @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
    super.onRequestPermissionsResult(requestCode,permissions,grantResults);
    if(requestCode==REQUEST_MICROPHONE){if(pendingWebPermissionRequest!=null){if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)pendingWebPermissionRequest.grant(pendingWebPermissionRequest.getResources());else pendingWebPermissionRequest.deny();pendingWebPermissionRequest=null;}}
    if(requestCode==REQUEST_GEOLOCATION){boolean ok=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;if(pendingGeoCallback!=null){pendingGeoCallback.invoke(pendingGeoOrigin,ok,false);pendingGeoCallback=null;pendingGeoOrigin=null;}}
    if(requestCode==REQUEST_TRACKING_PERMISSIONS){boolean loc=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;boolean steps=Build.VERSION.SDK_INT<29||checkSelfPermission("android.permission.ACTIVITY_RECOGNITION")==PackageManager.PERMISSION_GRANTED;boolean notifications=Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;if(loc&&notifications){launchTrackingService();if(!steps&&web!=null)web.evaluateJavascript("toast('موقعیت فعال است؛ شمارش گام‌ها بدون مجوز فعالیت بدنی غیرفعال می‌ماند.')",null);}else if(web!=null)web.evaluateJavascript("window.__trackingPermissionResult&&window.__trackingPermissionResult(false)",null);}
  }

  @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode == REQUEST_SAVE_FILE) {
      if (resultCode == RESULT_OK && data != null && data.getData() != null) {
        try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
          if (out != null) { out.write(pendingFileContent.getBytes(java.nio.charset.StandardCharsets.UTF_8)); out.flush(); }
          if (web != null) web.evaluateJavascript("toast('فایل با موفقیت ذخیره شد ✓')", null);
        } catch (IOException e) { if (web != null) web.evaluateJavascript("toast('خطا در ذخیره فایل')", null); }
      }
      return;
    }
    if (requestCode == REQUEST_OPEN_FILE && fileChooserCallback != null) {
      Uri[] result = null;
      if (resultCode == RESULT_OK && data != null && data.getData() != null) result = new Uri[]{data.getData()};
      fileChooserCallback.onReceiveValue(result);
      fileChooserCallback = null;
    }
  }

  @Override public void onBackPressed() {
    if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
  }
}
