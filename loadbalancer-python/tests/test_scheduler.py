import unittest
import sys, os
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))
from scheduler import RoundRobinScheduler


class TestRoundRobin(unittest.TestCase):
    def test_distribution(self):
        sched = RoundRobinScheduler(["b1", "b2", "b3"])
        results = [sched.next() for _ in range(300)]
        from collections import Counter
        c = Counter(results)
        self.assertEqual(c["b1"], 100)
        self.assertEqual(c["b2"], 100)
        self.assertEqual(c["b3"], 100)

    def test_empty(self):
        sched = RoundRobinScheduler([])
        self.assertIsNone(sched.next())


if __name__ == "__main__":
    unittest.main()
