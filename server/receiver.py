import os, json, secrets, re
from collections import deque
from http.server import BaseHTTPRequestHandler, HTTPServer

write, read = (os.environ["JARVIS_"+k] for k in ("WRITE","READ"))
if write == read or not all(re.fullmatch("[a-zA-Z0-9_-]{32,128}", k) for k in (read,write)):
    raise ValueError("Choose distinct random URL-safe tokens")
events = deque(maxlen=1000)

class Receiver(BaseHTTPRequestHandler):
    timeout = 8

    def reply(self, status, data=b""):
        self.send_response(status)
        self.send_header("Content-Type","application/x-ndjson")
        self.send_header("Cache-Control","no-store")
        self.send_header("Content-Length",str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def authorized(self, key):
        return self.path == "/events" and secrets.compare_digest(
            self.headers.get("Authorization","").encode(), ("Bearer "+key).encode())

    def do_GET(self):
        if not self.authorized(read):
            return self.reply(403)
        self.reply(200,b"".join(events))

    def do_POST(self):
        if not self.authorized(write):
            return self.reply(403)
        try:
            n = int(self.headers.get("Content-Length","0"))
            if not 0 < n <= 1048576:
                return self.reply(413)
            data = self.rfile.read(n)
            rows = data.splitlines()
            if len(data)!=n or not 1<=len(rows)<=100:
                return self.reply(400)
            batch = []
            for row in rows:
                item = json.loads(row)
                if (not isinstance(item,dict) or set(item)!={"time","kind","data"}
                        or type(item["time"]) is not int
                        or not all(isinstance(item[k],str) and len(item[k])<=2048 for k in ("kind","data"))):
                    return self.reply(400)
                batch.append(json.dumps(item,ensure_ascii=False).encode()+b"\n")
        except (ValueError, RecursionError):
            return self.reply(400)
        events.extend(batch)
        self.reply(204)

if __name__=="__main__":
    HTTPServer(("127.0.0.1",8765),Receiver).serve_forever()
