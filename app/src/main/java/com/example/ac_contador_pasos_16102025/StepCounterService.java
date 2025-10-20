package com.example.ac_contador_pasos_16102025;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Log; // agregado: log de estado
import android.widget.Toast; // agregado: confirmación visual

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

public class StepCounterService extends Service implements SensorEventListener {

    public static final String ACTION_STEPS_UPDATE = "com.example.ac_contador_pasos_16102025.ACTION_STEPS_UPDATE";
    public static final String EXTRA_STEPS = "extra_steps";

    private static final String CHANNEL_ID = "step_counter_channel";
    private static final int NOTIFICATION_ID = 1001;

    private SensorManager sensorManager;
    private Sensor accelerometer; // único sensor utilizado
    private HandlerThread sensorThread;
    private Handler sensorHandler;
    private final Runnable heartbeatRunnable = new Runnable() { // agregado: emite latidos periódicos para refrescar UI
        @Override public void run() {
            emitSteps(sessionSteps); // mantiene la UI sincronizada aunque no haya nuevos eventos
            sensorHandler.postDelayed(this, 1000L); // cada 1s
        }
    };

    private int sessionSteps = 0;

    // Parámetros del algoritmo basado en acelerómetro (sin gravedad)
    private static final float STEP_THRESHOLD_HIGH = 1.0f; // cruce superior para contar
    private static final float STEP_THRESHOLD_LOW = 0.2f; // cruce inferior para rearmar
    private static final long STEP_DELAY_MS = 250L; // debounce
    private long lastStepTimestamp = 0L;
    // Filtros para remover gravedad (pasa-altas simple) y suavizar ruido
    private final float[] gravity = new float[]{0f, 0f, 0f}; // estimación de gravedad
    private static final float ALPHA = 0.8f; // constante del filtro (low-pass)
    private float emaMagnitude = 0f; // filtro exponencial para suavizar picos
    private static final float EMA_FACTOR = 0.2f; // peso del filtro exponencial
    private boolean armedBelow = true; // requiere bajar de umbral bajo para volver a contar

    @Override
    public void onCreate() {
        super.onCreate();
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);

        sensorThread = new HandlerThread("StepSensorThread", Thread.NORM_PRIORITY);
        sensorThread.start();
        sensorHandler = new Handler(sensorThread.getLooper());

        // Confirmación de modo acelerómetro
        Log.i("StepCounterService", "Using accelerometer for step detection"); // agregado
        try { Toast.makeText(this, "Using accelerometer for step detection", Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {} // agregado
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification(0));
        registerAccelerometer();
        emitSteps(sessionSteps); // valor inicial 0
        sensorHandler.postDelayed(heartbeatRunnable, 1000L); // agregado: iniciar latidos
        return START_STICKY;
    }

    private void registerAccelerometer() {
        if (accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_FASTEST, sensorHandler);
        }
    }

    @Override
    public void onDestroy() {
        sensorManager.unregisterListener(this);
        try { sensorHandler.removeCallbacksAndMessages(null); } catch (Exception ignored) {} // agregado: limpia callbacks
        sensorThread.quitSafely();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;

        float ax = event.values[0];
        float ay = event.values[1];
        float az = event.values[2];

        // Eliminar gravedad con filtro de primer orden
        gravity[0] = ALPHA * gravity[0] + (1 - ALPHA) * ax; // actualizado
        gravity[1] = ALPHA * gravity[1] + (1 - ALPHA) * ay; // actualizado
        gravity[2] = ALPHA * gravity[2] + (1 - ALPHA) * az; // actualizado
        float lx = ax - gravity[0];
        float ly = ay - gravity[1];
        float lz = az - gravity[2];
        float magnitude = (float) Math.sqrt(lx * lx + ly * ly + lz * lz); // magnitud lineal
        // Suavizado por media exponencial para robustez al caminar/correr
        emaMagnitude = EMA_FACTOR * magnitude + (1 - EMA_FACTOR) * emaMagnitude;

        long now = System.currentTimeMillis();
        // Detección por cruce de umbrales: sube por encima del alto y previamente estuvo por debajo del bajo
        if (armedBelow && emaMagnitude > STEP_THRESHOLD_HIGH && (now - lastStepTimestamp) > STEP_DELAY_MS) {
            lastStepTimestamp = now;
            sessionSteps += 1;
            emitSteps(sessionSteps);
            armedBelow = false; // desarmar hasta pasar por debajo del umbral bajo
            Log.d("StepCounterService", "step ema=" + emaMagnitude); // log de depuración
        }

        // Rearme cuando la señal vuelve a valores bajos
        if (!armedBelow && emaMagnitude < STEP_THRESHOLD_LOW) {
            armedBelow = true;
        }
    }

    private void emitSteps(int steps) {
        // Actualiza notificación
        Notification notification = buildNotification(steps);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify(NOTIFICATION_ID, notification);

        // Envía broadcast
        Intent i = new Intent(ACTION_STEPS_UPDATE);
        i.putExtra(EXTRA_STEPS, steps);
        i.setPackage(getPackageName());
        sendBroadcast(i);

        Log.d("StepCounterService", "Broadcast enviado steps=" + steps);
    }

    private Notification buildNotification(int steps) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, openIntent,
                Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Contador de pasos activo")
                .setContentText("Pasos: " + steps)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Step Counter",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Updates while counting steps");
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(channel);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // no-op
    }
}

