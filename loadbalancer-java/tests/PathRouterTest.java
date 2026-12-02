import com.example.loadbalancer.PathRouter;
import java.util.Map;


public class PathRouterTest {
    public static void main(String[] args) {
        PathRouter r = new PathRouter(Map.of("/api","api","/static","static"), "default");
        check("api", r.route("/api/users"));
        check("api", r.route("/api/"));
        check("static", r.route("/static/css/style.css"));
        check("default", r.route("/other"));
        check("default", r.route("/"));
        System.out.println("PathRouterTest PASSED");
    }

    static void check(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
