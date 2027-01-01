package com.xiaoyu.codexmobile;

import android.app.*;
import android.content.Intent;
import android.os.*;

// Only coarse activity states are allowed on the lock screen.
public final class ProgressService extends Service {
    private static final String CHANNEL = "task-progress";
    private static final int ID = 51;
    private final Handler ui = new Handler(Looper.getMainLooper());
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String state = intent == null ? null : intent.getStringExtra("state");
        if (state == null) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "任务进度", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        boolean end = state.equals("已完成") || state.equals("失败") || state.equals("已断开") || state.equals("已拒绝");
        Notification notice = new Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Codex 远程").setContentText(state)
            .setContentIntent(PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE))
            .setOnlyAlertOnce(true).setOngoing(!end).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(0,0,!end && !state.equals("等待确认")).build();
        startForeground(ID,notice);
        ui.removeCallbacksAndMessages(null);
        if (end) ui.postDelayed(() -> {stopForeground(STOP_FOREGROUND_DETACH);stopSelf(startId);}, 1200);
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){ui.removeCallbacksAndMessages(null);super.onDestroy();}
}
