package com.arianjalarang.overtime;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.*;
import android.location.*;
import android.os.*;
import android.Manifest;
import android.util.Log;
import org.json.*;

/** Dual geofence attendance engine. Entry is confirmed after 5 min in Jalarang;
 * exit is confirmed after 5 min outside the whole Arian Saeed group boundary. */
public class TrackingService extends Service implements LocationListener, SensorEventListener {
 public static final String ACTION_START="com.arianjalarang.overtime.TRACK_START", ACTION_STOP="com.arianjalarang.overtime.TRACK_STOP";
 private static final String PREF="overtime_tracking", CHANNEL="overtime_tracking"; private static final int NID=7319; private static final long DWELL=5*60*1000L;
 private LocationManager lm; private SensorManager sm; private Sensor stepSensor;
 private String person="", date="", dataKey="";
 private double inLat,inLon,inRadius,outLat,outLon,outRadius;
 private boolean inner=false, outer=false; private long entryCandidate=0, exitCandidate=0;
 private int steps=0,lastSensor=-1; private JSONArray points=new JSONArray(); private Location lastPoint; private long lastPointAt=0;
 @Override public void onCreate(){super.onCreate(); if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(CHANNEL,"ردیابی حضور در محوطه شرکت",NotificationManager.IMPORTANCE_LOW);((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);}}
 private Notification notification(){Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);return b.setSmallIcon(getApplicationInfo().icon).setContentTitle("ثبت هوشمند تردد فعال است").setContentText("تشخیص حضور در جلارنگ و خروج از محدوده گروه آرین سعید").setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build();}
 @Override public int onStartCommand(Intent i,int flags,int id){
  if(i!=null&&ACTION_STOP.equals(i.getAction())){stopTracking();return START_NOT_STICKY;}
  SharedPreferences p=getSharedPreferences(PREF,MODE_PRIVATE);
  if(i!=null&&ACTION_START.equals(i.getAction())){
   person=i.getStringExtra("person");date=i.getStringExtra("date");inLat=i.getDoubleExtra("lat",0);inLon=i.getDoubleExtra("lon",0);inRadius=i.getDoubleExtra("radius",300);outLat=i.getDoubleExtra("outerLat",inLat);outLon=i.getDoubleExtra("outerLon",inLon);outRadius=i.getDoubleExtra("outerRadius",inRadius);
   if(person==null||date==null){stopSelf();return START_NOT_STICKY;} dataKey="track_"+person+"_"+date.replace('-','_');loadSaved();
   p.edit().putBoolean("tracking_active",true).putString("active_person",person).putString("active_date",date).putLong("inLat",Double.doubleToLongBits(inLat)).putLong("inLon",Double.doubleToLongBits(inLon)).putLong("inRadius",Double.doubleToLongBits(inRadius)).putLong("outLat",Double.doubleToLongBits(outLat)).putLong("outLon",Double.doubleToLongBits(outLon)).putLong("outRadius",Double.doubleToLongBits(outRadius)).apply();
  } else if(i==null){if(!p.getBoolean("tracking_active",false)){stopSelf();return START_NOT_STICKY;}person=p.getString("active_person","");date=p.getString("active_date","");inLat=Double.longBitsToDouble(p.getLong("inLat",0));inLon=Double.longBitsToDouble(p.getLong("inLon",0));inRadius=Double.longBitsToDouble(p.getLong("inRadius",Double.doubleToLongBits(300)));outLat=Double.longBitsToDouble(p.getLong("outLat",Double.doubleToLongBits(inLat)));outLon=Double.longBitsToDouble(p.getLong("outLon",Double.doubleToLongBits(inLon)));outRadius=Double.longBitsToDouble(p.getLong("outRadius",Double.doubleToLongBits(inRadius)));dataKey="track_"+person+"_"+date.replace('-','_');loadSaved();} else {stopSelf();return START_NOT_STICKY;}
  if(Build.VERSION.SDK_INT>=29)startForeground(NID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);else startForeground(NID,notification()); startSensors();return START_STICKY;
 }
 private void loadSaved(){try{JSONObject o=new JSONObject(getSharedPreferences(PREF,MODE_PRIVATE).getString(dataKey,"{}"));points=o.optJSONArray("points");if(points==null)points=new JSONArray();steps=o.optInt("steps",0);}catch(Exception e){points=new JSONArray();steps=0;}lastSensor=-1;lastPoint=null;SharedPreferences p=getSharedPreferences(PREF,MODE_PRIVATE);entryCandidate=p.getLong("entryCandidate",0);exitCandidate=p.getLong("exitCandidate",0);}
 private void startSensors(){if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){stopSelf();return;}try{lm=(LocationManager)getSystemService(LOCATION_SERVICE);String provider=(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED&&lm.isProviderEnabled(LocationManager.GPS_PROVIDER))?LocationManager.GPS_PROVIDER:LocationManager.NETWORK_PROVIDER;lm.requestLocationUpdates(provider,10000,5,this,Looper.getMainLooper());Location l=lm.getLastKnownLocation(provider);if(l!=null)onLocationChanged(l);}catch(Exception e){Log.w("OvertimeTrack","location",e);}sm=(SensorManager)getSystemService(SENSOR_SERVICE);if(sm!=null){stepSensor=sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);if(stepSensor!=null&&(Build.VERSION.SDK_INT<29||checkSelfPermission("android.permission.ACTIVITY_RECOGNITION")==PackageManager.PERMISSION_GRANTED))sm.registerListener(this,stepSensor,SensorManager.SENSOR_DELAY_NORMAL);}}
 private boolean inCircle(Location l,double lat,double lon,double rad){float[] d=new float[1];Location.distanceBetween(lat,lon,l.getLatitude(),l.getLongitude(),d);return d[0]<=rad;}
 @Override public void onLocationChanged(Location l){if(l==null)return;long now=System.currentTimeMillis();boolean good=!l.hasAccuracy()||l.getAccuracy()<=100; if(!good)return;inner=inCircle(l,inLat,inLon,inRadius);outer=inCircle(l,outLat,outLon,outRadius);
  if(inner){exitCandidate=0;if(entryCandidate==0)entryCandidate=now;if(now-entryCandidate>=DWELL){emitEvent("in",entryCandidate);entryCandidate=Long.MIN_VALUE;}}else{entryCandidate=0;if(!outer){if(exitCandidate==0)exitCandidate=now;if(now-exitCandidate>=DWELL){emitEvent("out",exitCandidate);exitCandidate=Long.MIN_VALUE;}}else exitCandidate=0;}
  // GPS path points are retained only inside the Jalarang inner boundary.
  if(inner){boolean far=lastPoint==null||lastPoint.distanceTo(l)>=4f;if(far||now-lastPointAt>=15000){try{JSONObject q=new JSONObject();q.put("lat",l.getLatitude());q.put("lon",l.getLongitude());q.put("ts",now);q.put("accuracy",l.hasAccuracy()?l.getAccuracy():-1);points.put(q);while(points.length()>3000)points.remove(0);lastPoint=new Location(l);lastPointAt=now;saveData();}catch(Exception e){Log.w("OvertimeTrack","point",e);}}} saveState();
 }
 private void emitEvent(String type,long initialTime){try{SharedPreferences p=getSharedPreferences(PREF,MODE_PRIVATE);JSONArray q=new JSONArray(p.getString("pending_events","[]"));JSONObject e=new JSONObject();e.put("person",person);e.put("date",date);e.put("type",type);e.put("timestamp",initialTime);e.put("eventId",person+"_"+date+"_"+type+"_"+initialTime);q.put(e);p.edit().putString("pending_events",q.toString()).apply();}catch(Exception ex){Log.w("OvertimeTrack","event",ex);}}
 private void saveState(){getSharedPreferences(PREF,MODE_PRIVATE).edit().putLong("entryCandidate",entryCandidate).putLong("exitCandidate",exitCandidate).apply();}
 @Override public void onSensorChanged(SensorEvent e){if(e.sensor.getType()!=Sensor.TYPE_STEP_COUNTER||e.values.length==0)return;int v=(int)e.values[0];if(lastSensor<0){lastSensor=v;return;}int d=v-lastSensor;lastSensor=v;if(inner&&d>0&&d<1000){steps+=d;saveData();}}
 private void saveData(){try{JSONObject o=new JSONObject();o.put("person",person);o.put("date",date);o.put("steps",steps);o.put("points",points);o.put("updated",System.currentTimeMillis());getSharedPreferences(PREF,MODE_PRIVATE).edit().putString(dataKey,o.toString()).apply();}catch(Exception e){Log.w("OvertimeTrack","save",e);}}
 @Override public void onAccuracyChanged(Sensor s,int a){} @Override public void onProviderEnabled(String p){} @Override public void onProviderDisabled(String p){} @Override public void onStatusChanged(String p,int s,Bundle b){}
 private void stopTracking(){getSharedPreferences(PREF,MODE_PRIVATE).edit().putBoolean("tracking_active",false).apply();try{if(lm!=null)lm.removeUpdates(this);}catch(Exception ignored){}try{if(sm!=null)sm.unregisterListener(this);}catch(Exception ignored){}if(!dataKey.isEmpty())saveData();stopForeground(true);stopSelf();}
 @Override public void onDestroy(){try{if(lm!=null)lm.removeUpdates(this);}catch(Exception ignored){}try{if(sm!=null)sm.unregisterListener(this);}catch(Exception ignored){}super.onDestroy();}
 @Override public IBinder onBind(Intent i){return null;}
}
