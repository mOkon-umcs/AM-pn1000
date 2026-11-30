package com.example.myapplication

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.os.postDelayed
import com.example.myapplication.StepsNotifications.GOAL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TrackerState(val running: Boolean = false, val steps: Int = 0)

class StepService: Service() {

    inner class StepBinder : Binder(){
        fun getService(): StepService = this@StepService
    }

    private val binder = StepBinder()

    override fun onBind(intent: Intent?): IBinder = binder

    private lateinit var repository: StepRepository


    companion object {
        private const val CHANNEL_ID = "steps_service_channel"
        private const val NOTIFICATION_ID = 2
        const val EXTRA_STEPS = "steps"
        private const val TICK_MS = 2000L
        const val ACTION_STOP = "com.example.myapplication.STOP"

        fun start(context: Context, steps: Int){
            val intent = Intent(context, StepService::class.java)
                .putExtra(EXTRA_STEPS, steps)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context){
            context.stopService(Intent(context, StepService::class.java))
        }
    }

    private val _state = MutableStateFlow(TrackerState())
    val state: StateFlow<TrackerState> = _state.asStateFlow()
    private var tickJob: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @RequiresApi(Build.VERSION_CODES.O)
    fun addSteps(count: Int){
        val newState = _state.updateAndGet { it.copy(steps = it.steps + count) }
        onStepsChanged(newState.steps)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun onStepsChanged(steps: Int){
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(steps))
        serviceScope.launch { repository.saveToday(steps) }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onCreate() {
        super.onCreate()
        repository = StepRepository.get(this)
        val channel = NotificationChannel(CHANNEL_ID, "Krokomierz w tle", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP){
            stopTracking()
            return START_NOT_STICKY
        }
        val initial = intent?.getIntExtra(EXTRA_STEPS,0) ?: 0
        _state.value = TrackerState(running = true, steps = initial)
        startForeground(NOTIFICATION_ID, buildNotification(initial))

        tickJob?.cancel()
        tickJob = serviceScope.launch {
            while(isActive){
                delay(TICK_MS)
                addSteps(1)
            }
        }

        return START_NOT_STICKY
    }

    private fun stopTracking(){
        tickJob?.cancel()
        _state.update { it.copy(running = false) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        tickJob?.cancel()
        serviceScope.cancel()
    }

    private fun buildNotification(steps: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Krokomierz")
            .setContentText(
                if(steps >= StepsNotifications.GOAL) "Cel osiągnięty: $steps kroków!!"
                else "Kroki: $steps z ${StepsNotifications.GOAL}"
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

}