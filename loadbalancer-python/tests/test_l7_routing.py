import unittest
import sys, os, threading, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))
from routing import PathRouter


class TestPathRouter(unittest.TestCase):
    def test_api_route(self):
        router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
        self.assertEqual(router.route("/api/users"), "api")
        self.assertEqual(router.route("/api/"), "api")

    def test_static_route(self):
        router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
        self.assertEqual(router.route("/static/css/style.css"), "static")

    def test_default_route(self):
        router = PathRouter({"/api": "api", "/static": "static"}, default_pool="default")
        self.assertEqual(router.route("/other"), "default")
        self.assertEqual(router.route("/"), "default")


if __name__ == "__main__":
    unittest.main()
