package com.example.ac_contador_pasos_16102025;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.google.android.material.chip.Chip; // agregado: chips de UI
import com.google.android.material.textfield.TextInputEditText; // agregado: entradas de texto
import android.text.Editable; // agregado: para TextWatcher
import android.text.TextWatcher; // agregado: para reaccionar a cambios de texto
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.progressindicator.CircularProgressIndicator;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_ACTIVITY_RECOGNITION = 100;

    private CircularProgressIndicator ringProgress;
    private TextView txtSteps;
    private TextView txtKm;
    private TextView txtKcal;
    private TextView txtPace;
    private ProgressBar batteryBar;
    private TextView txtEnergyPct;
    // Hidratación
    private TextInputEditText inHydroGoal; // agregado
    private ProgressBar hydroBar; // agregado
    private TextView txtHydroPct; // agregado
    private Chip chAdd250, chAdd500, chAdd1000; // agregado
    private int currentHydroMl = 0; // agregado
    // Nutrición
    private TextInputEditText inKcalGoal; // agregado
    private TextInputEditText inKcalNow; // agregado
    private ProgressBar nutriBar; // agregado
    private TextView txtNutriPct; // agregado

    private int currentSteps = 0;
    private long lastUpdateMs = 0L;
    // trackers para cálculo de ritmo dinámico
    private int currentStepsAtLastUpdate = 0;
    private long lastUpdateMsForPace = 0L;

    private final BroadcastReceiver stepsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Log.d("MainActivity", "onReceive action=" + intent.getAction());
            if (StepCounterService.ACTION_STEPS_UPDATE.equals(intent.getAction())) {
                int steps = intent.getIntExtra(StepCounterService.EXTRA_STEPS, 0);
                updateSteps(steps);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mainRoot), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ringProgress = findViewById(R.id.ringProgress);
        txtSteps = findViewById(R.id.txtSteps);
        txtKm = findViewById(R.id.txtKm);
        txtKcal = findViewById(R.id.txtKcal);
        txtPace = findViewById(R.id.txtPace);
        batteryBar = findViewById(R.id.batteryBar);
        // representar fracciones: escalamos la barra a 0..2000 para que 1% cada 20 pasos sea visible
        // (multiplicador 20 -> cada paso reduce 1 unidad en la barra)
        try { batteryBar.setMax(2000); batteryBar.setProgress(2000); } catch (Exception ignored) {}
        txtEnergyPct = findViewById(R.id.txtEnergyPct);
        txtEnergyPct.setText("100.0%");
        // referencias hidratación
        inHydroGoal = findViewById(R.id.inHydroGoal); // agregado
        hydroBar = findViewById(R.id.hydroBar); // agregado
        txtHydroPct = findViewById(R.id.txtHydroPct); // agregado
        chAdd250 = findViewById(R.id.chAdd250); // agregado
        chAdd500 = findViewById(R.id.chAdd500); // agregado
        chAdd1000 = findViewById(R.id.chAdd1000); // agregado
        // referencias nutrición
        inKcalGoal = findViewById(R.id.inKcalGoal); // agregado
        inKcalNow = findViewById(R.id.inKcalNow); // agregado
        nutriBar = findViewById(R.id.nutriBar); // agregado
        txtNutriPct = findViewById(R.id.txtNutriPct); // agregado

        ensureActivityRecognitionPermissionThenStart();

        // Estado inicial de barras (0%) // agregado
        applyHydrationProgress(); // agregado
        applyNutritionProgress(); // agregado

        // Listeners hidratación // agregado
        if (chAdd250 != null) chAdd250.setOnClickListener(v -> { currentHydroMl += 250; applyHydrationProgress(); }); // agregado
        if (chAdd500 != null) chAdd500.setOnClickListener(v -> { currentHydroMl += 500; applyHydrationProgress(); }); // agregado
        if (chAdd1000 != null) chAdd1000.setOnClickListener(v -> { currentHydroMl += 1000; applyHydrationProgress(); }); // agregado
        if (inHydroGoal != null) inHydroGoal.addTextChangedListener(new TextWatcher() { // agregado
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { applyHydrationProgress(); }
        });

        // Listeners nutrición // agregado
        TextWatcher nutritionWatcher = new TextWatcher() { // agregado
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { applyNutritionProgress(); }
        };
        if (inKcalGoal != null) inKcalGoal.addTextChangedListener(nutritionWatcher); // agregado
        if (inKcalNow != null) inKcalNow.addTextChangedListener(nutritionWatcher); // agregado
    }

    private void ensureActivityRecognitionPermissionThenStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACTIVITY_RECOGNITION}, REQ_ACTIVITY_RECOGNITION);
                return;
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
                return;
            }
        }
        startStepService();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_ACTIVITY_RECOGNITION || requestCode == 101) {
            ensureActivityRecognitionPermissionThenStart();
        }
    }

    private void startStepService() {
        Intent service = new Intent(this, StepCounterService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, service);
        } else {
            startService(service);
        }
    }

    @Override
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(StepCounterService.ACTION_STEPS_UPDATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stepsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stepsReceiver, filter);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(stepsReceiver); } catch (Exception ignored) {} // agregado: evita crash si ya no estaba registrado
    }

    private void updateSteps(int steps) {
        currentSteps = steps;
        txtSteps.setText(String.valueOf(steps));
        int goal = ringProgress.getMax();
        ringProgress.setProgress(Math.min(steps, goal));

        // simple estimates
        float kilometers = steps * 0.0008f; // ~0.8m stride
        txtKm.setText(String.format("%.2f", kilometers));

        int kcal = Math.round(steps * 0.04f); // very rough estimate
        txtKcal.setText(String.valueOf(kcal));

        long now = System.currentTimeMillis();
        if (lastUpdateMs > 0) {
            float minutes = (now - lastUpdateMs) / 60000f;
            if (minutes > 0.001f) {
                // dynamic pace: steps per minute computed from delta steps / delta time
                int deltaSteps = steps - this.currentStepsAtLastUpdate;
                float deltaMinutes = (now - this.lastUpdateMsForPace) / 60000f;
                if (deltaMinutes <= 0f) deltaMinutes = 1f / 60f; // fallback very small
                int spm = Math.round(deltaSteps / deltaMinutes);
                txtPace.setText(spm + " spm");
            }
        }
        // update pace trackers
        this.currentStepsAtLastUpdate = steps;
        this.lastUpdateMsForPace = now;
        lastUpdateMs = now;

        // energy: 1% por cada 20 pasos -> 0.05% por paso. Usamos float para mostrar decimales
        float energyFloat = Math.max(0f, 100f - (steps / 20f));
        if (energyFloat > 100f) energyFloat = 100f;
        // la barra tiene max 2000 => multiplicador 20 (0.05% por unidad), así cada paso cambia 1 unidad
        int scaled = Math.round(energyFloat * 20f);
        batteryBar.setProgress(scaled);
        txtEnergyPct.setText(String.format(Locale.getDefault(), "%.1f%%", energyFloat));
    }

    private final long appStartMs = System.currentTimeMillis();

    // =========================
    // Hidratación // agregado
    // =========================
    private void applyHydrationProgress() { // agregado
        int goal = safeParseInt(inHydroGoal != null ? inHydroGoal.getText() : null, 2500); // agregado
        if (goal <= 0) goal = 1; // agregado
        int pct = Math.min(100, currentHydroMl * 100 / goal); // agregado
        if (hydroBar != null) hydroBar.setProgress(pct); // agregado
        if (txtHydroPct != null) txtHydroPct.setText(pct + "%"); // agregado
    }

    // =========================
    // Nutrición // agregado
    // =========================
    private void applyNutritionProgress() { // agregado
        int goal = safeParseInt(inKcalGoal != null ? inKcalGoal.getText() : null, 2200); // agregado
        int now = safeParseInt(inKcalNow != null ? inKcalNow.getText() : null, 0); // agregado
        if (goal <= 0) goal = 1; // agregado
        int pct = Math.max(0, Math.min(100, now * 100 / goal)); // agregado
        if (nutriBar != null) nutriBar.setProgress(pct); // agregado
        if (txtNutriPct != null) txtNutriPct.setText(pct + "%"); // agregado
    }

    private int safeParseInt(CharSequence cs, int fallback) { // agregado
        try { return Integer.parseInt(cs == null ? "" : cs.toString().trim()); } catch (Exception e) { return fallback; }
    }
}