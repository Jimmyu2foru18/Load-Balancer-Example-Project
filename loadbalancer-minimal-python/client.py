import sys
from http.client import HTTPConnection
from collections import Counter


URL = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:9000/"
COUNT = int(sys.argv[2]) if len(sys.argv) > 2 else 3

hostport = URL.split("://")[1].split("/")[0]
host = hostport.split(":")[0]
port = int(hostport.split(":")[1]) if ":" in hostport else 80
path = "/" + "/".join(URL.split("://")[1].split("/")[1:]) if "/" in URL.split("://")[1] else "/"

counts = Counter()
for i in range(COUNT):
    conn = HTTPConnection(host, port, timeout=5)
    try:
        conn.request("GET", path)
        resp = conn.getresponse()
        body = resp.read().decode()
        conn.close()
        backend = "unknown"
        for line in body.splitlines():
            if line.startswith("Backend:"):
                backend = line.split(":", 1)[1].strip()
        counts[backend] += 1
        print(f"[{i+1}/{COUNT}] {resp.status} -> {backend}")
    except Exception as e:
        print(f"[{i+1}/{COUNT}] ERROR: {e}")

print("\nDistribution:")
for backend, count in counts.most_common():
    print(f"  {backend}: {count}")
