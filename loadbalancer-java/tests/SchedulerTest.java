import com.example.loadbalancer.RoundRobinScheduler;
import java.util.*;
import java.util.stream.Collectors;


public class SchedulerTest {
    public static void main(String[] args) {
        RoundRobinScheduler s = new RoundRobinScheduler(Arrays.asList("b1","b2","b3"));
        Map<String,Integer> c = new HashMap<>();
        for (int i = 0; i < 300; i++) {
            String b = s.next();
            c.merge(b, 1, Integer::sum);
        }
        System.out.println("Distribution: " + c);
        assert c.get("b1") == 100 : "b1=" + c.get("b1");
        assert c.get("b2") == 100 : "b2=" + c.get("b2");
        assert c.get("b3") == 100 : "b3=" + c.get("b3");

        RoundRobinScheduler empty = new RoundRobinScheduler(Collections.emptyList());
        assert empty.next() == null : "empty should return null";

        System.out.println("SchedulerTest PASSED");
    }
}
