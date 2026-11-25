package com.example.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Opt-in "Always-On Mesh" Foreground Service (Play Policy compliant `dataSync` type).
 * Keeps the local process alive so TCP port 8888 and mDNS discovery stay reachable
 * while the user switches apps, with a transparent ongoing status notification and Stop action.
 */
class P2PMeshForegroundService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            _isRunning.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            serviceScope.launch {
                try {
                    UserPreferencesRepository(applicationContext).setAlwaysOnMeshEnabled(false)
                } catch (_: Exception) {
                } finally {
                    stopSelf()
                }
            }
            return START_NOT_STICKY
        }

        val nickname = intent?.getStringExtra(EXTRA_NICKNAME) ?: "Node"
        val localIp = intent?.getStringExtra(EXTRA_LOCAL_IP) ?: "LAN"
        val notification = buildNotification(nickname, localIp)

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            _isRunning.value = true
        } catch (e: Exception) {
            Log.w("P2PMeshService", "Unable to start foreground mesh service: ${e.message}", e)
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Always-On Local Mesh",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps local P2P E2EE socket reachable for instant message delivery"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(nickname: String, localIp: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, P2PMeshForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("P2P Connect · Mesh Active")
            .setContentText("@$nickname ($localIp) · TCP 8888 E2EE Ready")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPending)
            .addAction(0, "Stop Mesh", stopPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "p2p_mesh_foreground_channel"
        private const val NOTIFICATION_ID = 8888
        private const val ACTION_STOP = "com.example.action.STOP_MESH_SERVICE"
        private const val EXTRA_NICKNAME = "extra_nickname"
        private const val EXTRA_LOCAL_IP = "extra_local_ip"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context, nickname: String, localIp: String) {
            val intent = Intent(context.applicationContext, P2PMeshForegroundService::class.java).apply {
                putExtra(EXTRA_NICKNAME, nickname)
                putExtra(EXTRA_LOCAL_IP, localIp)
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, P2PMeshForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.applicationContext.stopService(intent)
            } catch (_: Exception) {}
            _isRunning.value = false
        }
    }
}
