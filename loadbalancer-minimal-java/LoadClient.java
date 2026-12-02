import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;


public class LoadClient {
    public static void main(String[] args) throws Exception {
        String urlStr = args.length > 0 ? args[0] : "http://localhost:9000/";
        int count = args.length > 1 ? Integer.parseInt(args[1]) : 3;

        URL url = new URL(urlStr);
        Map<String, Integer> counts = new HashMap<>();

        for (int i = 0; i < count; i++) {
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            try {
                conn.getInputStream().readAllBytes();
                String backend = conn.getHeaderField("X-Backend-Id");
                counts.merge(backend == null ? "unknown" : backend, 1, Integer::sum);
                System.out.println("[" + (i + 1) + "/" + count + "] " + conn.getResponseCode() + " -> " + backend);
            } catch (Exception e) {
                System.out.println("[" + (i + 1) + "/" + count + "] ERROR: " + e.getMessage());
            } finally {
                conn.disconnect();
            }
        }

        System.out.println("\nDistribution:");
        counts.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .forEach(e -> System.out.println("  " + e.getKey() + ": " + e.getValue()));
    }
}
