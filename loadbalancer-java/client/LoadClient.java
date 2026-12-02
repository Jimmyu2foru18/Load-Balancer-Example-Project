import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;


public class LoadClient {
    public static void main(String[] args) throws Exception {
        String urlStr = null;
        int count = 30;
        boolean insecure = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--url": urlStr = args[++i]; break;
                case "--count": count = Integer.parseInt(args[++i]); break;
                case "--insecure": insecure = true; break;
            }
        }
        if (urlStr == null) { System.err.println("Usage: --url <url> --count <n> [--insecure]"); System.exit(1); }

        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < count; i++) {
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            if (insecure && url.getProtocol().equals("https")) {
                HttpsURLConnection hconn = (HttpsURLConnection) conn;
                hconn.setSSLSocketFactory(HttpsURLConnection.getDefaultSSLSocketFactory());
                hconn.setHostnameVerifier((hostname, session) -> true);
                conn = hconn;
            }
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
