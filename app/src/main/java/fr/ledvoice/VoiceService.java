package fr.ledvoice;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.AutomaticGainControl;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONObject;
import org.json.JSONException;
import org.json.JSONArray;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class VoiceService extends Service {
    public static final String ACTION_START = "fr.ledvoice.action.START";
    public static final String ACTION_STOP = "fr.ledvoice.action.STOP";
    public static final String KEY_STATUS = "status";

    private static final String PREFERENCES = "led_voice";
    private static final String KEY_DEVICE_IP = "device_ip";
    private static final String CHANNEL_ID = "voice_listener";
    private static final int NOTIFICATION_ID = 42;
    private static final int SAMPLE_RATE = 16000;
    private static final int AUDIO_BUFFER_SECONDS = 2;
    private static final float SOFTWARE_AUDIO_GAIN = 30.0f;
    private static final float MAX_AMPLIFIED_PEAK = 30000.0f;
    private static final String TAG = "VoiceService";

    private final ExecutorService modelExecutor = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService effectExecutor =
            Executors.newSingleThreadScheduledExecutor();

    private AudioRecord audioRecord;
    private Thread audioThread;
    private AutomaticGainControl automaticGainControl;
    private Model model;
    private Recognizer recognizer;
    private GoveeLan govee;
    private PowerManager.WakeLock wakeLock;
    private ScheduledFuture<?> breathingTask;
    private int brightness = 100;
    private int previousBrightness = 100;
    private int lastEffectBrightness = -1;
    private long breathingStartedAt;
    private volatile boolean starting;
    private volatile boolean stopping;
    private float audioGain = SOFTWARE_AUDIO_GAIN;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopListening(true);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (starting || audioRecord != null) {
            return START_STICKY;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            setStatus("Autorise le micro puis relance l’écoute.");
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        starting = true;
        stopping = false;
        startForegroundCompat(buildNotification("Préparation du modèle vocal…"));
        acquireWakeLock();
        setStatus("Préparation du modèle vocal…");
        modelExecutor.execute(() -> prepareAndListen(startId));
        return START_STICKY;
    }

    private void prepareAndListen(int startId) {
        try {
            String deviceIp = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                    .getString(KEY_DEVICE_IP, "192.168.1.32");
            govee = new GoveeLan(deviceIp);
            File modelDirectory = unpackModel();
            if (stopping) {
                return;
            }
            model = new Model(modelDirectory.getAbsolutePath());
            if (stopping) {
                model.close();
                model = null;
                return;
            }
            JSONArray grammar = new JSONArray();
            for (String phrase : VoiceCommandParser.grammar()) {
                grammar.put(phrase);
            }
            recognizer = new Recognizer(model, SAMPLE_RATE, grammar.toString());
            startAudioCapture();
            if (stopping) {
                stopAudioCapture();
                recognizer.close();
                recognizer = null;
                model.close();
                model = null;
                return;
            }
            starting = false;
            setStatus("Écoute active — dis une commande.");
            updateNotification("Écoute vocale active");
        } catch (IOException | SecurityException error) {
            starting = false;
            stopListening(false);
            setStatus("Erreur : " + error.getMessage());
            stopSelf(startId);
        }
    }

    private void startAudioCapture() throws IOException {
        int minimumBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        if (minimumBufferSize == AudioRecord.ERROR
                || minimumBufferSize == AudioRecord.ERROR_BAD_VALUE) {
            throw new IOException("Format audio 16 kHz indisponible.");
        }

        int bufferSize = Math.max(
                minimumBufferSize * 4,
                SAMPLE_RATE * AUDIO_BUFFER_SECONDS * 2
        );
        audioRecord = new AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
        );
        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release();
            audioRecord = null;
            throw new IOException("Android n’a pas pu ouvrir le microphone.");
        }
        enableAudioProcessing();
        if (stopping) {
            stopAudioCapture();
            return;
        }

        audioRecord.startRecording();
        if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            stopAudioCapture();
            throw new IOException("Android n’a pas démarré la capture du microphone.");
        }
        AudioDeviceInfo routedDevice = audioRecord.getRoutedDevice();
        String inputName = routedDevice == null
                ? "microphone inconnu"
                : routedDevice.getProductName().toString();
        Log.i(TAG, "Entrée audio: " + inputName);
        setStatus("Écoute active — micro : " + inputName + ".");
        AudioRecord recorder = audioRecord;
        audioThread = new Thread(() -> readAudio(recorder), "LED Voice recognizer");
        audioThread.start();
    }

    private void enableAudioProcessing() {
        int audioSessionId = audioRecord.getAudioSessionId();
        if (AutomaticGainControl.isAvailable()) {
            try {
                automaticGainControl = AutomaticGainControl.create(audioSessionId);
                if (automaticGainControl != null
                        && automaticGainControl.setEnabled(true) == AudioEffect.SUCCESS) {
                    audioGain = 1.0f;
                    Log.i(TAG, "Contrôle automatique du gain activé.");
                } else {
                    Log.w(TAG, "AGC indisponible ; utilisation du gain logiciel.");
                }
            } catch (IllegalArgumentException | IllegalStateException error) {
                Log.w(TAG, "Impossible d’activer l’AGC ; utilisation du gain logiciel.", error);
            }
        } else {
            Log.i(TAG, "AGC non disponible ; utilisation du gain logiciel.");
        }

    }

    private void readAudio(AudioRecord recorder) {
        short[] samples = new short[SAMPLE_RATE / 5];
        long nextLevelLog = System.nanoTime();
        try {
            while (!stopping && !Thread.currentThread().isInterrupted()) {
                int count = recorder.read(samples, 0, samples.length, AudioRecord.READ_BLOCKING);
                if (count < 0) {
                    throw new IOException("Erreur de lecture audio : " + count);
                }
                if (count == 0) {
                    continue;
                }

                long sumSquares = 0;
                int peak = 0;
                for (int index = 0; index < count; index++) {
                    int sample = samples[index];
                    sumSquares += (long) sample * sample;
                    peak = Math.max(peak, Math.abs(sample));
                }
                float gain = peak == 0
                        ? audioGain
                        : Math.min(audioGain, Math.max(1.0f, MAX_AMPLIFIED_PEAK / peak));
                for (int index = 0; index < count; index++) {
                    int amplified = Math.round(samples[index] * gain);
                    samples[index] = (short) Math.max(
                            Short.MIN_VALUE,
                            Math.min(Short.MAX_VALUE, amplified)
                    );
                }
                if (System.nanoTime() >= nextLevelLog) {
                    long rms = Math.round(Math.sqrt((double) sumSquares / count));
                    Log.i(TAG, "Niveau micro RMS=" + rms + " pic=" + peak + " gain=" + gain);
                    nextLevelLog = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                }

                if (recognizer.acceptWaveForm(samples, count)) {
                    onResult(recognizer.getResult());
                } else {
                    onPartialResult(recognizer.getPartialResult());
                }
            }
        } catch (IOException | IllegalStateException error) {
            if (!stopping) {
                setStatus("Erreur micro : " + error.getMessage());
                stopSelf();
            }
        }
    }

    private void stopAudioCapture() {
        AudioRecord recorder = audioRecord;
        audioRecord = null;
        Thread thread = audioThread;
        audioThread = null;

        if (recorder != null) {
            if (automaticGainControl != null) {
                automaticGainControl.release();
                automaticGainControl = null;
            }
            if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop();
            }
            if (thread != null && thread != Thread.currentThread()) {
                thread.interrupt();
                try {
                    thread.join();
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            }
            recorder.release();
        }
    }

    private File unpackModel() throws IOException {
        File modelDirectory = new File(getFilesDir(), "vosk-model-small-fr-0.22");
        File readyMarker = new File(modelDirectory, ".ready");
        if (readyMarker.isFile()) {
            return modelDirectory;
        }
        deleteRecursively(modelDirectory);
        if (!modelDirectory.mkdirs() && !modelDirectory.isDirectory()) {
            throw new IOException("Impossible de préparer le dossier du modèle vocal.");
        }

        String prefix = "vosk-model-small-fr-0.22/";
        String canonicalRoot = modelDirectory.getCanonicalPath() + File.separator;
        try (InputStream asset = getAssets().open("vosk-model-small-fr-0.22.zip");
             ZipInputStream zip = new ZipInputStream(asset)) {
            ZipEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = zip.getNextEntry()) != null) {
                String entryName = entry.getName();
                if (!entryName.startsWith(prefix)) {
                    throw new IOException("Archive du modèle vocal invalide.");
                }
                String relativePath = entryName.substring(prefix.length());
                if (relativePath.isEmpty()) {
                    continue;
                }
                File output = new File(modelDirectory, relativePath);
                String canonicalOutput = output.getCanonicalPath();
                if (!canonicalOutput.startsWith(canonicalRoot)) {
                    throw new IOException("Chemin inattendu dans l’archive du modèle.");
                }
                if (entry.isDirectory()) {
                    if (!output.mkdirs() && !output.isDirectory()) {
                        throw new IOException("Impossible de créer le dossier du modèle vocal.");
                    }
                } else {
                    File parent = output.getParentFile();
                    if (parent == null || (!parent.mkdirs() && !parent.isDirectory())) {
                        throw new IOException("Impossible d’écrire le modèle vocal.");
                    }
                    try (FileOutputStream stream = new FileOutputStream(output)) {
                        int count;
                        while ((count = zip.read(buffer)) != -1) {
                            stream.write(buffer, 0, count);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
        if (!new File(modelDirectory, "am/final.mdl").isFile()
                || !new File(modelDirectory, "conf/model.conf").isFile()) {
            deleteRecursively(modelDirectory);
            throw new IOException("Le modèle français est incomplet.");
        }
        if (!readyMarker.createNewFile()) {
            throw new IOException("Impossible de terminer l’installation du modèle vocal.");
        }
        return modelDirectory;
    }

    private void deleteRecursively(File file) throws IOException {
        if (!file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        if (!file.delete()) {
            throw new IOException("Impossible de nettoyer le modèle vocal incomplet.");
        }
    }

    private void handleTranscript(String transcript) {
        if (stopping || govee == null) {
            return;
        }
        VoiceCommandParser.Command command = VoiceCommandParser.parse(transcript);
        setStatus("Entendu : " + transcript);
        try {
            switch (command.type) {
                case TURN_ON:
                    stopBreathing(true);
                    govee.turn(true);
                    setStatus("Entendu : " + transcript + " — ruban allumé.");
                    break;
                case TURN_OFF:
                    stopBreathing(true);
                    govee.turn(false);
                    setStatus("Entendu : " + transcript + " — ruban éteint.");
                    break;
                case COLOR:
                    stopBreathing(true);
                    setColor(command.colorName);
                    setStatus("Entendu : " + transcript + " — couleur " + command.colorName + ".");
                    break;
                case SET_BRIGHTNESS:
                    stopBreathing(true);
                    brightness = command.value;
                    govee.setBrightness(brightness);
                    setStatus("Luminosité : " + brightness + " %.");
                    break;
                case INCREASE_BRIGHTNESS:
                case DECREASE_BRIGHTNESS:
                    stopBreathing(true);
                    int change = command.type == VoiceCommandParser.Type.INCREASE_BRIGHTNESS
                            ? command.value : -command.value;
                    brightness = Math.max(0, Math.min(100, brightness + change));
                    govee.setBrightness(brightness);
                    setStatus("Luminosité : " + brightness + " %.");
                    break;
                case BREATHING:
                    startBreathing();
                    break;
                case STOP_BREATHING:
                case MODE_NORMAL:
                    stopBreathing(true);
                    setStatus("Mode normal activé.");
                    break;
                case MODE_MUSIC:
                    stopBreathing(true);
                    setStatus("Le mode musique n’est pas commandable par l’API LAN du ruban.");
                    break;
                case UNKNOWN:
                default:
                    setStatus("Commande non reconnue : " + transcript);
                    break;
            }
        } catch (IOException | IllegalArgumentException error) {
            setStatus("Erreur de commande : " + error.getMessage());
        }
    }

    private void setColor(String colorName) throws IOException {
        switch (colorName) {
            case "violet":
                govee.setColor(148, 0, 211, 0);
                return;
            case "rouge":
                govee.setColor(255, 0, 0, 0);
                return;
            case "bleu":
                govee.setColor(0, 0, 255, 0);
                return;
            case "vert":
                govee.setColor(0, 255, 0, 0);
                return;
            case "orange":
                govee.setColor(255, 165, 0, 0);
                return;
            case "blanc":
                govee.setColor(255, 255, 255, 4500);
                return;
            case "rose":
                govee.setColor(255, 105, 180, 0);
                return;
            case "cyan":
                govee.setColor(0, 255, 255, 0);
                return;
            default:
                throw new IllegalArgumentException("Couleur inconnue : " + colorName);
        }
    }

    private void startBreathing() throws IOException {
        if (breathingTask != null && !breathingTask.isDone()) {
            setStatus("La respiration violette est déjà active.");
            return;
        }
        previousBrightness = brightness;
        brightness = 0;
        govee.setColor(148, 0, 211, 0);
        govee.setBrightness(0);
        breathingStartedAt = System.nanoTime();
        lastEffectBrightness = 0;
        breathingTask = effectExecutor.scheduleAtFixedRate(
                this::updateBreathing,
                50,
                50,
                TimeUnit.MILLISECONDS
        );
        setStatus("Respiration violette activée.");
    }

    private void updateBreathing() {
        long elapsed = System.nanoTime() - breathingStartedAt;
        double phase = elapsed / 4_000_000_000.0;
        int nextBrightness = (int) Math.round(40 * (1 - Math.cos(2 * Math.PI * phase)) / 2);
        if (nextBrightness == lastEffectBrightness || govee == null) {
            return;
        }
        try {
            govee.setBrightness(nextBrightness);
            lastEffectBrightness = nextBrightness;
        } catch (IOException error) {
            setStatus("Erreur pendant la respiration violette : " + error.getMessage());
            if (breathingTask != null) {
                breathingTask.cancel(false);
                breathingTask = null;
            }
        }
    }

    private void stopBreathing(boolean restoreBrightness) throws IOException {
        if (breathingTask == null) {
            return;
        }
        breathingTask.cancel(false);
        breathingTask = null;
        if (restoreBrightness) {
            brightness = previousBrightness;
            if (govee != null) {
                govee.setBrightness(brightness);
            }
        }
    }

    private void setStatus(String status) {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(KEY_STATUS, status)
                .apply();
    }

    private void acquireWakeLock() {
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager == null) {
            return;
        }
        wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ledvoice:voice-listener"
        );
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private Notification buildNotification(String message) {
        Intent stopIntent = new Intent(this, VoiceService.class).setAction(ACTION_STOP);
        int pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            pendingIntentFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this,
                1,
                stopIntent,
                pendingIntentFlags
        );
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("LED Voice")
                .setContentText(message)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Arrêter", stopPendingIntent)
                .build();
    }

    private void updateNotification(String message) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(message));
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Écoute vocale LED",
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription("Indique que l’écoute vocale locale est active.");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    private void stopListening(boolean showStatus) {
        stopping = true;
        starting = false;
        try {
            stopBreathing(false);
        } catch (IOException error) {
            setStatus("Arrêt avec erreur : " + error.getMessage());
        }
        stopAudioCapture();
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }
        if (govee != null) {
            govee.close();
            govee = null;
        }
        if (model != null) {
            model.close();
            model = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        stopForeground(true);
        if (showStatus) {
            setStatus("Écoute arrêtée.");
        }
    }

    @Override
    public void onDestroy() {
        stopListening(false);
        modelExecutor.shutdownNow();
        effectExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public void onResult(String hypothesis) {
        handleHypothesis(hypothesis);
    }

    public void onFinalResult(String hypothesis) {
        handleHypothesis(hypothesis);
    }

    public void onPartialResult(String hypothesis) {
        if (stopping || hypothesis == null) {
            return;
        }
        try {
            String partial = new JSONObject(hypothesis).optString("partial", "").trim();
            if (!partial.isEmpty()) {
                setStatus("Je reconnais : " + partial);
            }
        } catch (JSONException error) {
            setStatus("Résultat vocal invalide : " + error.getMessage());
        }
    }

    public void onError(Exception error) {
        if (!stopping) {
            setStatus("Erreur micro : " + error.getMessage());
            stopSelf();
        }
    }

    public void onTimeout() {
        if (!stopping) {
            setStatus("Écoute active — dis une commande.");
        }
    }

    private void handleHypothesis(String hypothesis) {
        if (stopping || hypothesis == null || hypothesis.trim().isEmpty()) {
            return;
        }
        try {
            JSONObject result = new JSONObject(hypothesis);
            String transcript = result.optString("text", "").trim();
            if (!transcript.isEmpty()) {
                String selectedTranscript = transcript;
                modelExecutor.execute(() -> handleTranscript(selectedTranscript));
            }
        } catch (JSONException | RejectedExecutionException error) {
            setStatus("Résultat vocal invalide : " + error.getMessage());
        }
    }
}
