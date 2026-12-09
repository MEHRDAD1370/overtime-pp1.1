package com.arianjalarang.overtime;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.Manifest;
import android.content.pm.ServiceInfo;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;

public class TrackingService extends Service implements LocationListener, SensorEventListener {
  public static final String ACTION_START="com.arianjalarang.overtime.TRACK_START";
  public static final String ACTION_STOP="com.arianjalarang.overtime.TRACK_STOP";
  private static final String CHANNEL="overtime_tracking";
  private static final int NOTIFICATION_ID=7319;
  private LocationManager locationManager;
  private SensorManager sensorManager;
  private Sensor stepSensor;
  private String person="", date="", dataKey="";
  private double centerLat, centerLon, radius;
  private JSONArray points=new JSONArray();
  private int totalSteps=0, lastSensorValue=-1;
  private boolean lastInside=false;
  private Location lastSaved;
  private long lastSavedAt=0;

  @Override public void onCreate(){super.onCreate();createChannel();}
  private void createChannel(){if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(CHANNEL,"ردیابی حضور در محوطه شرکت",NotificationManager.IMPORTANCE_LOW);c.setDescription("اعلان دائمی هنگام ثبت مسیر و گام‌ها");((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);}}
  private Notification notification(){Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);return b.setSmallIcon(getApplicationInfo().icon).setContentTitle("ردیابی حضور فعال است").setContentText("ثبت مسیر و گام‌ها فقط در محدوده تعریف‌شده شرکت").setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build();}
  @Override public int onStartCommand(Intent intent,int flags,int startId){
    if(intent!=null && ACTION_STOP.equals(intent.getAction())){stopTracking();return START_NOT_STICKY;}
    if(intent!=null && ACTION_START.equals(intent.getAction())){
      String p=intent.getStringExtra("person"),d=intent.getStringExtra("date");
      if(p!=null&&d!=null){
        boolean same=p.equals(person)&&d.equals(date)&&!dataKey.isEmpty();
        person=p;date=d;centerLat=intent.getDoubleExtra("lat",0);centerLon=intent.getDoubleExtra("lon",0);radius=intent.getDoubleExtra("radius",300);
        dataKey="track_"+person+"_"+date.replace('-','_');
        if(!same)loadSaved();
      }
    } else if(intent==null) {
      android.content.SharedPreferences prefs=getSharedPreferences("overtime_tracking",MODE_PRIVATE);
      if(!prefs.getBoolean("tracking_active",false)){stopSelf();return START_NOT_STICKY;}
      person=prefs.getString("active_person","");date=prefs.getString("active_date","");centerLat=Double.longBitsToDouble(prefs.getLong("active_lat",0));centerLon=Double.longBitsToDouble(prefs.getLong("active_lon",0));radius=Double.longBitsToDouble(prefs.getLong("active_radius",Double.doubleToLongBits(300)));
      dataKey="track_"+person+"_"+date.replace('-','_');loadSaved();
    } else if(person.isEmpty()) { stopSelf(); return START_NOT_STICKY; }
    getSharedPreferences("overtime_tracking",MODE_PRIVATE).edit().putBoolean("tracking_active",true).putString("active_person",person).putString("active_date",date).putLong("active_lat",Double.doubleToLongBits(centerLat)).putLong("active_lon",Double.doubleToLongBits(centerLon)).putLong("active_radius",Double.doubleToLongBits(radius)).apply();
    if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);else startForeground(NOTIFICATION_ID,notification());
    beginSensors();return START_STICKY;
  }
  private void loadSaved(){try{String raw=getSharedPreferences("overtime_tracking",MODE_PRIVATE).getString(dataKey,"{}");JSONObject o=new JSONObject(raw);points=o.optJSONArray("points");if(points==null)points=new JSONArray();totalSteps=o.optInt("steps",0);}catch(Exception e){points=new JSONArray();totalSteps=0;}lastSensorValue=-1;lastSaved=null;}
  private void beginSensors(){
    if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){stopSelf();return;}
    try{locationManager=(LocationManager)getSystemService(LOCATION_SERVICE);if(locationManager!=null){boolean fine=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;String provider=(fine&&locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER))?LocationManager.GPS_PROVIDER:LocationManager.NETWORK_PROVIDER;locationManager.requestLocationUpdates(provider,fine?10000:15000,fine?4:8,this,Looper.getMainLooper());Location l=null;try{l=locationManager.getLastKnownLocation(provider);}catch(Exception ignored){}if(l==null&&fine){try{l=locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);}catch(Exception ignored){}}if(l!=null)onLocationChanged(l);}}catch(Exception e){Log.w("OvertimeTrack","location",e);}
    sensorManager=(SensorManager)getSystemService(SENSOR_SERVICE);if(sensorManager!=null){stepSensor=sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);if(stepSensor!=null && (Build.VERSION.SDK_INT<29 || checkSelfPermission("android.permission.ACTIVITY_RECOGNITION")==PackageManager.PERMISSION_GRANTED))sensorManager.registerListener(this,stepSensor,SensorManager.SENSOR_DELAY_NORMAL);}
  }
  private boolean inside(Location l){float[] result=new float[1];Location.distanceBetween(centerLat,centerLon,l.getLatitude(),l.getLongitude(),result);return result[0]<=radius;}
  @Override public void onLocationChanged(Location l){if(l==null)return;lastInside=inside(l);if(!lastInside)return;long now=System.currentTimeMillis();boolean far=lastSaved==null||lastSaved.distanceTo(l)>=4.0f;if(far||now-lastSavedAt>=15000){try{JSONObject p=new JSONObject();p.put("lat",l.getLatitude());p.put("lon",l.getLongitude());p.put("ts",now);p.put("accuracy",l.hasAccuracy()?l.getAccuracy():-1);points.put(p);while(points.length()>3000)points.remove(0);lastSaved=new Location(l);lastSavedAt=now;saveData();}catch(Exception e){Log.w("OvertimeTrack","save point",e);}}}
  @Override public void onSensorChanged(SensorEvent e){if(e.sensor.getType()!=Sensor.TYPE_STEP_COUNTER||e.values.length==0)return;int v=(int)e.values[0];if(lastSensorValue<0){lastSensorValue=v;return;}int delta=v-lastSensorValue;lastSensorValue=v;if(lastInside&&delta>0&&delta<1000){totalSteps+=delta;saveData();}}
  private void saveData(){try{JSONObject o=new JSONObject();o.put("person",person);o.put("date",date);o.put("steps",totalSteps);o.put("points",points);o.put("updated",System.currentTimeMillis());getSharedPreferences("overtime_tracking",MODE_PRIVATE).edit().putString(dataKey,o.toString()).apply();}catch(Exception e){Log.w("OvertimeTrack","persist",e);}}
  @Override public void onAccuracyChanged(Sensor s,int a){}
  @Override public void onProviderEnabled(String p){}
  @Override public void onProviderDisabled(String p){}
  @Override public void onStatusChanged(String p,int s,Bundle b){}
  private void stopTracking(){getSharedPreferences("overtime_tracking",MODE_PRIVATE).edit().putBoolean("tracking_active",false).apply();try{if(locationManager!=null)locationManager.removeUpdates(this);}catch(Exception ignored){}try{if(sensorManager!=null)sensorManager.unregisterListener(this);}catch(Exception ignored){}if(!dataKey.isEmpty())saveData();stopForeground(true);stopSelf();}
  @Override public void onDestroy(){try{if(locationManager!=null)locationManager.removeUpdates(this);}catch(Exception ignored){}try{if(sensorManager!=null)sensorManager.unregisterListener(this);}catch(Exception ignored){}super.onDestroy();}
  @Override public IBinder onBind(Intent i){return null;}
}
