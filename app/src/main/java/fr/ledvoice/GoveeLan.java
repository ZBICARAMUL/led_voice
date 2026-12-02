package fr.ledvoice;

import org.json.JSONObject;
import org.json.JSONException;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

final class GoveeLan implements AutoCloseable {
    private static final int COMMAND_PORT = 4003;
    private final InetAddress deviceAddress;
    private final DatagramSocket socket;

    GoveeLan(String deviceIp) throws IOException {
        deviceAddress = InetAddress.getByName(deviceIp);
        socket = new DatagramSocket();
    }

    synchronized void turn(boolean enabled) throws IOException {
        JSONObject data = new JSONObject();
        put(data, "value", enabled ? 1 : 0);
        send("turn", data);
    }

    synchronized void setBrightness(int value) throws IOException {
        if (value < 0 || value > 100) {
            throw new IllegalArgumentException("La luminosité doit être comprise entre 0 et 100.");
        }
        JSONObject data = new JSONObject();
        put(data, "value", value);
        send("brightness", data);
    }

    synchronized void setColor(int red, int green, int blue, int colorTemperature)
            throws IOException {
        JSONObject color = new JSONObject();
        put(color, "r", red);
        put(color, "g", green);
        put(color, "b", blue);
        JSONObject data = new JSONObject();
        put(data, "color", color);
        put(data, "colorTem", colorTemperature);
        send("colorwc", data);
    }

    private void send(String command, JSONObject data) throws IOException {
        JSONObject commandMessage = new JSONObject();
        put(commandMessage, "cmd", command);
        put(commandMessage, "data", data);
        JSONObject message = new JSONObject();
        put(message, "msg", commandMessage);
        byte[] payload = message.toString().getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(payload, payload.length, deviceAddress, COMMAND_PORT));
    }

    private void put(JSONObject object, String key, Object value) throws IOException {
        try {
            object.put(key, value);
        } catch (JSONException error) {
            throw new IOException("Impossible de préparer la commande Govee.", error);
        }
    }

    @Override
    public synchronized void close() {
        socket.close();
    }
}
