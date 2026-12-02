package fr.ledvoice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class MainActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 1;
    private static final String PREFERENCES = "led_voice";
    private static final String KEY_DEVICE_IP = "device_ip";
    private static final String KEY_SELECTED_COLOR = "selected_color";
    private static final int COLOR_BACKGROUND = Color.rgb(11, 13, 22);
    private static final int COLOR_SURFACE = Color.rgb(22, 26, 39);
    private static final int COLOR_SURFACE_ALT = Color.rgb(30, 35, 51);
    private static final int COLOR_BORDER = Color.rgb(43, 49, 67);
    private static final int COLOR_TEXT = Color.rgb(244, 245, 250);
    private static final int COLOR_MUTED = Color.rgb(160, 166, 181);
    private static final int COLOR_ACCENT = Color.rgb(155, 115, 255);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService testExecutor = Executors.newSingleThreadExecutor();
    private EditText ipInput;
    private TextView statusView;
    private TextView colorValueView;
    private View colorSwatch;
    private ColorWheelView colorWheel;
    private SeekBar brightnessSlider;

    private final Runnable refreshStatus = new Runnable() {
        @Override
        public void run() {
            SharedPreferences preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE);
            statusView.setText(preferences.getString(VoiceService.KEY_STATUS, "Prêt."));
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildInterface();
        requestPermissionsIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refreshStatus);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshStatus);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        testExecutor.shutdownNow();
        super.onDestroy();
    }

    private void buildInterface() {
        getWindow().setStatusBarColor(COLOR_BACKGROUND);
        getWindow().setNavigationBarColor(COLOR_BACKGROUND);

        int padding = dp(20);
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(COLOR_BACKGROUND);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(padding, padding, padding, padding);
        scrollView.addView(layout);

        TextView title = createText("LED Voice", 30, COLOR_TEXT, true);
        layout.addView(title);

        TextView subtitle = createText(
                "Commande vocale locale pour votre ruban Govee.",
                15,
                COLOR_MUTED,
                false
        );
        layout.addView(subtitle, topMarginParams(dp(5)));

        TextView deviceTag = createText("H612A  ·  CONTRÔLE LOCAL", 11, COLOR_ACCENT, true);
        deviceTag.setGravity(Gravity.CENTER);
        deviceTag.setPadding(dp(13), dp(8), dp(13), dp(8));
        deviceTag.setBackground(roundedBackground(Color.rgb(38, 31, 61), 18, COLOR_BORDER));
        LinearLayout.LayoutParams tagParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tagParams.topMargin = dp(16);
        layout.addView(deviceTag, tagParams);

        LinearLayout statusCard = createCard(layout, "État de l’application", null);
        statusView = createText("Prêt.", 14, COLOR_TEXT, false);
        statusView.setMaxLines(3);
        statusView.setPadding(dp(14), dp(12), dp(14), dp(12));
        statusView.setBackground(roundedBackground(COLOR_SURFACE_ALT, 14, COLOR_BORDER));
        statusCard.addView(statusView, topMarginParams(dp(12)));

        buildColorCard(layout);
        buildConnectionCard(layout);

        setContentView(scrollView);
    }

    private void buildConnectionCard(LinearLayout layout) {
        LinearLayout connectionCard = createCard(
                layout,
                "Connexion au ruban",
                "Le téléphone et la LED doivent être sur le même Wi-Fi."
        );
        ipInput = new EditText(this);
        ipInput.setSingleLine(true);
        ipInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        ipInput.setHint("IP du ruban, par exemple 192.168.1.32");
        ipInput.setTextColor(COLOR_TEXT);
        ipInput.setHintTextColor(COLOR_MUTED);
        ipInput.setTextSize(15);
        ipInput.setPadding(dp(14), dp(13), dp(14), dp(13));
        ipInput.setBackground(roundedBackground(COLOR_SURFACE_ALT, 14, COLOR_BORDER));
        String savedIp = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getString(KEY_DEVICE_IP, "192.168.1.32");
        ipInput.setText(savedIp);
        connectionCard.addView(ipInput, topMarginParams(dp(14)));

        Button startButton = createButton("Démarrer l’écoute", COLOR_ACCENT, Color.WHITE);
        startButton.setOnClickListener(view -> startListening());
        connectionCard.addView(startButton, buttonParams(dp(14)));

        Button testButton = createButton("Tester la LED (rouge)", COLOR_SURFACE_ALT, COLOR_TEXT);
        testButton.setOnClickListener(view -> testLed());
        connectionCard.addView(testButton, buttonParams(dp(8)));

        Button microphoneButton = createButton(
                "Tester le micro",
                COLOR_SURFACE_ALT,
                COLOR_TEXT
        );
        microphoneButton.setOnClickListener(view -> testMicrophone());
        connectionCard.addView(microphoneButton, buttonParams(dp(8)));

        Button stopButton = createButton("Arrêter l’écoute", COLOR_SURFACE_ALT, COLOR_TEXT);
        stopButton.setOnClickListener(view -> stopListening());
        connectionCard.addView(stopButton, buttonParams(dp(8)));
    }

    private void buildColorCard(LinearLayout layout) {
        LinearLayout colorCard = createCard(
                layout,
                "Couleur personnalisée",
                "Choisissez une teinte, ajustez son intensité, puis appliquez-la."
        );
        int initialColor = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getInt(KEY_SELECTED_COLOR, Color.rgb(148, 0, 211));
        colorWheel = new ColorWheelView(this);
        colorWheel.setColor(initialColor);
        colorWheel.setContentDescription(
                "Roue de couleur. Faites glisser pour choisir une teinte et une saturation."
        );
        LinearLayout.LayoutParams wheelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(280)
        );
        wheelParams.topMargin = dp(12);
        colorCard.addView(colorWheel, wheelParams);
        colorWheel.setOnColorChangedListener(this::onColorSelected);

        LinearLayout selectedColorRow = new LinearLayout(this);
        selectedColorRow.setOrientation(LinearLayout.HORIZONTAL);
        selectedColorRow.setGravity(Gravity.CENTER_VERTICAL);
        colorSwatch = new View(this);
        LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        selectedColorRow.addView(colorSwatch, swatchParams);
        colorValueView = createText("", 14, COLOR_TEXT, true);
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1
        );
        valueParams.leftMargin = dp(14);
        selectedColorRow.addView(colorValueView, valueParams);
        colorCard.addView(selectedColorRow, topMarginParams(dp(4)));

        TextView intensityLabel = createText(
                "Intensité · " + Math.round(colorWheel.getBrightness() * 100) + " %",
                13,
                COLOR_MUTED,
                true
        );
        colorCard.addView(intensityLabel, topMarginParams(dp(16)));
        brightnessSlider = new SeekBar(this);
        brightnessSlider.setMax(100);
        brightnessSlider.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        brightnessSlider.setThumbTintList(ColorStateList.valueOf(COLOR_ACCENT));
        brightnessSlider.setProgress(Math.round(colorWheel.getBrightness() * 100));
        colorCard.addView(brightnessSlider, topMarginParams(dp(2)));
        brightnessSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                intensityLabel.setText("Intensité · " + progress + " %");
                colorWheel.setBrightness(progress / 100f);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        updateColorPreview(colorWheel.getSelectedColor());

        Button applyColorButton = createButton(
                "Appliquer au ruban",
                COLOR_ACCENT,
                Color.WHITE
        );
        applyColorButton.setOnClickListener(view -> applySelectedColor());
        colorCard.addView(applyColorButton, buttonParams(dp(14)));
    }

    private LinearLayout createCard(LinearLayout parent, String title, String description) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(roundedBackground(COLOR_SURFACE, 20, COLOR_BORDER));
        card.setElevation(dp(2));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        cardParams.topMargin = dp(18);
        parent.addView(card, cardParams);
        card.addView(createText(title, 18, COLOR_TEXT, true));
        if (description != null) {
            card.addView(createText(description, 13, COLOR_MUTED, false), topMarginParams(dp(6)));
        }
        return card;
    }

    private TextView createText(String text, float size, int color, boolean bold) {
        TextView textView = new TextView(this);
        textView.setText(text);
        textView.setTextSize(size);
        textView.setTextColor(color);
        if (bold) {
            textView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return textView;
    }

    private Button createButton(String text, int backgroundColor, int textColor) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(textColor);
        button.setMinHeight(dp(50));
        button.setBackgroundTintList(ColorStateList.valueOf(backgroundColor));
        return button;
    }

    private GradientDrawable roundedBackground(int color, int radiusDp, int borderColor) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radiusDp));
        background.setStroke(dp(1), borderColor);
        return background;
    }

    private LinearLayout.LayoutParams topMarginParams(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = topMargin;
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams buttonParams(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = topMargin;
        return params;
    }

    private void onColorSelected(int color) {
        updateColorPreview(color);
    }

    private void updateColorPreview(int color) {
        if (colorSwatch == null || colorValueView == null) {
            return;
        }
        colorSwatch.setBackground(roundedBackground(color, 50, COLOR_BORDER));
        colorValueView.setText(String.format(
                Locale.ROOT,
                "RGB  %d · %d · %d",
                Color.red(color),
                Color.green(color),
                Color.blue(color)
        ));
    }

    private void applySelectedColor() {
        String deviceIp = ipInput.getText().toString().trim();
        if (!isValidIpv4(deviceIp)) {
            ipInput.setError("Entre l’adresse IPv4 du ruban.");
            return;
        }
        getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(KEY_DEVICE_IP, deviceIp)
                .putInt(KEY_SELECTED_COLOR, colorWheel.getSelectedColor())
                .apply();

        int color = colorWheel.getSelectedColor();
        statusView.setText("Application de la couleur…");
        testExecutor.execute(() -> {
            try (GoveeLan client = new GoveeLan(deviceIp)) {
                client.setColor(Color.red(color), Color.green(color), Color.blue(color), 0);
                updateStatus("Couleur appliquée au ruban.");
            } catch (IOException | IllegalArgumentException error) {
                updateStatus("Échec de l’application de la couleur : " + error.getMessage());
            }
        });
    }

    private void requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT < 23) {
            return;
        }
        boolean audioMissing = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED;
        boolean notificationsMissing = Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED;
        List<String> missingPermissions = new ArrayList<>();
        if (audioMissing) {
            missingPermissions.add(Manifest.permission.RECORD_AUDIO);
        }
        if (notificationsMissing) {
            missingPermissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!missingPermissions.isEmpty()) {
            requestPermissions(
                    missingPermissions.toArray(new String[0]),
                    REQUEST_PERMISSIONS
            );
        }
    }

    private void startListening() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissionsIfNeeded();
            return;
        }

        String deviceIp = ipInput.getText().toString().trim();
        if (!isValidIpv4(deviceIp)) {
            ipInput.setError("Entre l’adresse IPv4 du ruban.");
            return;
        }
        getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(KEY_DEVICE_IP, deviceIp)
                .apply();

        Intent serviceIntent = new Intent(this, VoiceService.class)
                .setAction(VoiceService.ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        statusView.setText("Démarrage de l’écoute…");
    }

    private void stopListening() {
        Intent serviceIntent = new Intent(this, VoiceService.class)
                .setAction(VoiceService.ACTION_STOP);
        startService(serviceIntent);
        statusView.setText("Arrêt demandé.");
    }

    private void testLed() {
        String deviceIp = ipInput.getText().toString().trim();
        if (!isValidIpv4(deviceIp)) {
            ipInput.setError("Entre l’adresse IPv4 du ruban.");
            return;
        }
        statusView.setText("Test du ruban en cours…");
        testExecutor.execute(() -> {
            try (GoveeLan client = new GoveeLan(deviceIp)) {
                client.turn(true);
                client.setColor(255, 0, 0, 0);
                updateStatus("Test envoyé : ruban allumé en rouge.");
            } catch (IOException | IllegalArgumentException error) {
                updateStatus("Échec du test LED : " + error.getMessage());
            }
        });
    }

    private void testMicrophone() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissionsIfNeeded();
            return;
        }

        startService(new Intent(this, VoiceService.class).setAction(VoiceService.ACTION_STOP));
        statusView.setText("Arrêt de l’écoute ; parle pendant le test du micro…");
        testExecutor.execute(() -> {
            AudioRecord recorder = null;
            try {
                Thread.sleep(700);
                int minimumBuffer = AudioRecord.getMinBufferSize(
                        16000,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                );
                if (minimumBuffer == AudioRecord.ERROR
                        || minimumBuffer == AudioRecord.ERROR_BAD_VALUE) {
                    throw new IOException("Format audio 16 kHz indisponible.");
                }

                int bufferSize = Math.max(minimumBuffer, 2048);
                recorder = new AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        16000,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                );
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    recorder.release();
                    throw new IOException("Android n’a pas pu ouvrir le microphone.");
                }

                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IOException("Android n’a pas démarré la capture du microphone.");
                }
                AudioDeviceInfo routedDevice = recorder.getRoutedDevice();
                String inputName = routedDevice == null
                        ? "microphone inconnu"
                        : routedDevice.getProductName().toString();

                short[] samples = new short[bufferSize / 2];
                long sumSquares = 0;
                long sampleCount = 0;
                int peak = 0;
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (System.nanoTime() < deadline) {
                    int count = recorder.read(
                            samples,
                            0,
                            samples.length,
                            AudioRecord.READ_BLOCKING
                    );
                    if (count < 0) {
                        throw new IOException("Erreur de lecture audio : " + count);
                    }
                    for (int index = 0; index < count; index++) {
                        int sample = samples[index];
                        sumSquares += (long) sample * sample;
                        sampleCount++;
                        peak = Math.max(peak, Math.abs(sample));
                    }
                }
                long rms = sampleCount == 0
                        ? 0
                        : Math.round(Math.sqrt((double) sumSquares / sampleCount));
                updateStatus(
                        "Test micro terminé : RMS " + rms + " | pic " + peak
                                + " | entrée " + inputName + ". Relance l’écoute."
                );
            } catch (IOException | SecurityException | IllegalStateException error) {
                updateStatus("Échec du test micro : " + error.getMessage());
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                updateStatus("Test micro interrompu.");
            } finally {
                if (recorder != null) {
                    if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop();
                    }
                    recorder.release();
                }
            }
        });
    }

    private void updateStatus(String status) {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(VoiceService.KEY_STATUS, status)
                .apply();
        handler.post(() -> {
            if (statusView != null && !isFinishing()) {
                statusView.setText(status);
            }
        });
    }

    private boolean isValidIpv4(String value) {
        String[] octets = value.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3) {
                return false;
            }
            for (int index = 0; index < octet.length(); index++) {
                if (!Character.isDigit(octet.charAt(index))) {
                    return false;
                }
            }
            int valuePart = Integer.parseInt(octet);
            if (valuePart > 255) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_PERMISSIONS) {
            return;
        }
        boolean audioGranted = Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (!audioGranted) {
            Toast.makeText(this, "L’accès au micro est nécessaire.", Toast.LENGTH_LONG).show();
        }
    }
}
