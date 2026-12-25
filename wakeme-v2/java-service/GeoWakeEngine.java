import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WakeMe v2 Java 17 Geo Engine.
 * Provides high-precision Haversine geodesic distance, ETA calculation,
 * arrival zone classification, and polling interval recommendations.
 */
public class GeoWakeEngine {
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;
    private static final long START_EPOCH_MS = System.currentTimeMillis();

    public static void main(String[] args) throws IOException {
        int port = 8085;
        String envPort = System.getenv("GEO_ENGINE_PORT");
        if (envPort != null && !envPort.isBlank()) {
            try {
                port = Integer.parseInt(envPort.trim());
            } catch (NumberFormatException ignored) {
                port = 8085;
            }
        }

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api/geo/health", GeoWakeEngine::handleHealth);
        server.createContext("/api/geo/check", GeoWakeEngine::handleCheck);
        server.createContext("/api/geo/batch", GeoWakeEngine::handleBatch);
        server.setExecutor(null);
        server.start();
        System.out.println("WakeMe Java 17 GeoWakeEngine listening on http://127.0.0.1:" + port);
    }

    private static void handleHealth(HttpExchange exchange) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendCors(exchange, 204, "");
            return;
        }
        long uptimeSeconds = Math.max(0L, (System.currentTimeMillis() - START_EPOCH_MS) / 1000L);
        String json = String.format(
                Locale.US,
                "{\"status\":\"ok\",\"engine\":\"java-17-geowake\",\"javaVersion\":\"%s\",\"uptimeSeconds\":%d,\"timestamp\":\"%s\"}",
                escapeJson(System.getProperty("java.version")),
                uptimeSeconds,
                Instant.now().toString()
        );
        sendCors(exchange, 200, json);
    }

    private static void handleCheck(HttpExchange exchange) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendCors(exchange, 204, "");
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendCors(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }

        String body = readBody(exchange.getRequestBody());
        try {
            double userLat = parseDouble(body, "userLat", Double.NaN);
            double userLon = parseDouble(body, "userLon", Double.NaN);
            double targetLat = parseDouble(body, "targetLat", Double.NaN);
            double targetLon = parseDouble(body, "targetLon", Double.NaN);
            double radiusMeters = parseDouble(body, "radiusMeters", 500.0);
            double accuracyMeters = parseDouble(body, "accuracyMeters", 25.0);
            String transportMode = parseString(body, "transportMode", "BUS");
            String id = parseString(body, "id", "");

            if (!isValidCoord(userLat, userLon) || !isValidCoord(targetLat, targetLon)) {
                sendCors(exchange, 400, "{\"error\":\"Invalid latitude or longitude\"}");
                return;
            }
            sendCors(exchange, 200, evaluateOne(id, userLat, userLon, accuracyMeters, targetLat, targetLon, radiusMeters, transportMode));
        } catch (Exception ex) {
            sendCors(exchange, 400, "{\"error\":\"" + escapeJson(ex.getMessage()) + "\"}");
        }
    }

    private static void handleBatch(HttpExchange exchange) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendCors(exchange, 204, "");
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendCors(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }

        String body = readBody(exchange.getRequestBody());
        double userLat = parseDouble(body, "userLat", Double.NaN);
        double userLon = parseDouble(body, "userLon", Double.NaN);
        double accuracyMeters = parseDouble(body, "accuracyMeters", 25.0);

        if (!isValidCoord(userLat, userLon)) {
            sendCors(exchange, 400, "{\"error\":\"Invalid user coordinates\"}");
            return;
        }

        List<String> targetObjects = extractArrayObjects(body, "targets");
        StringBuilder resultsJson = new StringBuilder();
        resultsJson.append("{\"engine\":\"java-17-geowake\",\"results\":[");
        double nearest = Double.POSITIVE_INFINITY;
        String nearestId = "";
        boolean anyTriggered = false;

        for (int i = 0; i < targetObjects.size(); i++) {
            String obj = targetObjects.get(i);
            String id = parseString(obj, "id", "");
            double targetLat = parseDouble(obj, "targetLat", Double.NaN);
            double targetLon = parseDouble(obj, "targetLon", Double.NaN);
            double radiusMeters = parseDouble(obj, "radiusMeters", 500.0);
            String transportMode = parseString(obj, "transportMode", "BUS");
            if (!isValidCoord(targetLat, targetLon)) {
                continue;
            }
            String evaluated = evaluateOne(id, userLat, userLon, accuracyMeters, targetLat, targetLon, radiusMeters, transportMode);
            if (i > 0 && resultsJson.charAt(resultsJson.length() - 1) != '[') {
                resultsJson.append(',');
            }
            resultsJson.append(evaluated);

            double dist = haversineMeters(userLat, userLon, targetLat, targetLon);
            if (dist < nearest) {
                nearest = dist;
                nearestId = id;
            }
            if (dist <= radiusMeters && accuracyMeters > 0 && accuracyMeters <= Math.max(radiusMeters * 1.2, 250.0)) {
                anyTriggered = true;
            }
        }

        resultsJson.append("],\"nearestId\":\"").append(escapeJson(nearestId)).append("\"");
        resultsJson.append(",\"nearestDistanceMeters\":").append(Double.isFinite(nearest) ? String.format(Locale.US, "%.2f", nearest) : "null");
        resultsJson.append(",\"anyTriggered\":").append(anyTriggered).append("}");
        sendCors(exchange, 200, resultsJson.toString());
    }

    private static String evaluateOne(
            String id,
            double userLat,
            double userLon,
            double accuracyMeters,
            double targetLat,
            double targetLon,
            double radiusMeters,
            String transportMode
    ) {
        double safeRadius = Math.max(50.0, Math.min(25_000.0, radiusMeters));
        double distance = haversineMeters(userLat, userLon, targetLat, targetLon);
        double bearingDeg = initialBearingDegrees(userLat, userLon, targetLat, targetLon);
        double speedMps = speedForMode(transportMode);
        long etaSeconds = (long) Math.max(0.0, Math.round(Math.max(0.0, distance - safeRadius) / speedMps));
        int pollingMs = pollingIntervalForMode(transportMode, distance, safeRadius);

        boolean accurateEnough = Double.isFinite(accuracyMeters) && accuracyMeters > 0
                && accuracyMeters <= Math.max(safeRadius * 1.2, 250.0);
        boolean insideRadius = distance <= safeRadius;
        boolean shouldWake = insideRadius && accurateEnough;

        String status;
        if (shouldWake) {
            status = "INSIDE_RADIUS";
        } else if (insideRadius) {
            status = "POOR_ACCURACY";
        } else if (distance <= safeRadius * 2.5) {
            status = "APPROACHING";
        } else {
            status = "FAR";
        }

        return String.format(
                Locale.US,
                "{\"id\":\"%s\",\"distanceMeters\":%.2f,\"radiusMeters\":%.1f,\"accuracyMeters\":%.1f,"
                        + "\"bearingDegrees\":%.1f,\"etaSeconds\":%d,\"pollingIntervalMs\":%d,"
                        + "\"status\":\"%s\",\"shouldWake\":%b,\"engine\":\"java-17-geowake\"}",
                escapeJson(id), distance, safeRadius, accuracyMeters,
                bearingDeg, etaSeconds, pollingMs, status, shouldWake
        );
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double sinLat = Math.sin(dLat / 2.0);
        double sinLon = Math.sin(dLon / 2.0);
        double a = sinLat * sinLat + Math.cos(rLat1) * Math.cos(rLat2) * sinLon * sinLon;
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return EARTH_RADIUS_METERS * c;
    }

    private static double initialBearingDegrees(double lat1, double lon1, double lat2, double lon2) {
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(rLat2);
        double x = Math.cos(rLat1) * Math.sin(rLat2) - Math.sin(rLat1) * Math.cos(rLat2) * Math.cos(dLon);
        double deg = Math.toDegrees(Math.atan2(y, x));
        return (deg + 360.0) % 360.0;
    }

    private static double speedForMode(String mode) {
        if (mode == null) return 8.0;
        return switch (mode.toUpperCase(Locale.US)) {
            case "WALKING" -> 1.4;
            case "CYCLING" -> 4.5;
            case "BUS" -> 8.5;
            case "CAR" -> 13.5;
            case "TRAIN" -> 20.0;
            default -> 8.0;
        };
    }

    private static int pollingIntervalForMode(String mode, double distance, double radius) {
        if (distance <= radius * 2.5) return 2_000;
        if (mode == null) return 5_000;
        return switch (mode.toUpperCase(Locale.US)) {
            case "TRAIN", "CAR" -> 3_000;
            case "BUS" -> 3_500;
            case "CYCLING", "WALKING" -> 5_000;
            default -> 6_000;
        };
    }

    private static boolean isValidCoord(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon)
                && lat >= -90.0 && lat <= 90.0
                && lon >= -180.0 && lon <= 180.0;
    }

    private static String readBody(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void sendCors(HttpExchange exchange, int status, String json) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization");
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
        exchange.close();
    }

    private static double parseDouble(String json, String key, double fallback) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)");
        Matcher m = p.matcher(json);
        if (m.find()) {
            return Double.parseDouble(m.group(1));
        }
        return fallback;
    }

    private static String parseString(String json, String key, String fallback) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"");
        Matcher m = p.matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
        }
        return fallback;
    }

    private static List<String> extractArrayObjects(String json, String arrayKey) {
        List<String> items = new ArrayList<>();
        Pattern keyPattern = Pattern.compile("\"" + Pattern.quote(arrayKey) + "\"\\s*:\\s*\\[");
        Matcher m = keyPattern.matcher(json);
        if (!m.find()) return items;
        int idx = m.end();
        int depth = 0;
        int objStart = -1;
        while (idx < json.length()) {
            char c = json.charAt(idx);
            if (c == '{') {
                if (depth == 0) objStart = idx;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && objStart >= 0) {
                    items.add(json.substring(objStart, idx + 1));
                    objStart = -1;
                }
            } else if (c == ']' && depth == 0) {
                break;
            }
            idx++;
        }
        return items;
    }

    private static String escapeJson(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
