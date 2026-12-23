#!/usr/bin/env python3
"""Plays a list of videos on Faro and answers its Previous and Next buttons, like an app with a list.

    scripts/video-list-sender.py <tv address> one.mp4 two.mp4 three.mp4

Ctrl-C stops. To make a test video:
    ffmpeg -f lavfi -i testsrc2=d=60 -f lavfi -i sine=d=60 -pix_fmt yuv420p one.mp4
"""
import http.server
import plistlib
import re
import secrets
import shutil
import socket
import sys
import threading
import time
import uuid

if len(sys.argv) < 3:
    sys.exit(__doc__)
tv, videos = sys.argv[1], sys.argv[2:]
index = 0
wanted = threading.Event()
remote_code = str(secrets.randbits(32))


class Handler(http.server.BaseHTTPRequestHandler):
    """Serves the videos, and takes Faro's commands (DACP)."""

    protocol_version = "HTTP/1.1"

    def do_GET(self):
        if self.path.startswith("/ctrl-int/1/"):
            self.reply(self.obey(self.path.rsplit("/", 1)[1]))
        elif (match := re.fullmatch(r"/(\d+)\.mp4", self.path)) and int(match[1]) < len(videos):
            self.send_video(videos[int(match[1])])
        else:
            self.reply(404)

    def obey(self, name):
        global index
        if self.headers.get("Active-Remote") != remote_code:
            return 403
        step = {"nextitem": 1, "previtem": -1}.get(name, 0)
        if not 0 <= index + step < len(videos):
            print(name, "- no such video")
            return 404
        if step:
            index += step
            wanted.set()
        return 204

    def reply(self, code):
        self.send_response(code)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def send_video(self, path):
        with open(path, "rb") as file:
            size = file.seek(0, 2)
            asked = re.match(r"bytes=(\d+)-", self.headers.get("Range") or "")
            start = min(int(asked[1]), size - 1) if asked else 0
            self.send_response(206 if asked else 200)
            if asked:
                self.send_header("Content-Range", f"bytes {start}-{size - 1}/{size}")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Type", "video/mp4")
            self.send_header("Content-Length", str(size - start))
            self.end_headers()
            file.seek(start)
            try:
                shutil.copyfileobj(file, self.wfile)
            except OSError:
                self.close_connection = True  # the player moved on

    def log_message(self, *_):
        pass


class Server(http.server.ThreadingHTTPServer):
    def handle_error(self, *args):
        if not isinstance(sys.exc_info()[1], OSError):  # the player drops connections when it seeks
            super().handle_error(*args)


connection = socket.create_connection((tv, 7000), 5)
answers = connection.makefile("rb")
address = connection.getsockname()[0]
server = Server((address, 0), Handler)
threading.Thread(target=server.serve_forever, daemon=True).start()
headers = {
    "X-Apple-Session-ID": str(uuid.uuid4()),
    "User-Agent": "VideoListSender",
    # the "@address:port" tells Faro this app takes next and previous
    "DACP-ID": f"{secrets.token_hex(8).upper()}@{address}:{server.server_port}",
    "Active-Remote": remote_code,
}


def request(method, path, body=b""):
    extra = {"Content-Length": len(body)}
    if body:
        extra["Content-Type"] = "application/x-apple-binary-plist"
    lines = [f"{method} {path} HTTP/1.1"] + [f"{k}: {v}" for k, v in {**headers, **extra}.items()]
    connection.sendall("\r\n".join(lines).encode() + b"\r\n\r\n" + body)
    if not answers.readline():
        sys.exit("Faro closed the connection: the video ended, or Back was pressed")
    length = 0
    while (line := answers.readline().strip()):
        name, _, value = line.partition(b":")
        if name.lower() == b"content-length":
            length = int(value)
    return answers.read(length)


def play():
    print("playing", videos[index])
    request("POST", "/play", plistlib.dumps({
        "Content-Location": f"http://{address}:{server.server_port}/{index}.mp4",
        "Start-Position-Seconds": 0.0,
        "uuid": str(uuid.uuid4()),
        "clientProcName": "VideoListSender",
        "clientBundleID": "test.videolistsender",
        # not part of AirPlay: Faro shows it over the video
        "title": videos[index].rsplit("/", 1)[-1],
    }, fmt=plistlib.FMT_BINARY))


try:
    play()
    while True:
        if wanted.is_set():
            wanted.clear()
            play()
        request("GET", "/playback-info")
        time.sleep(0.5)
except KeyboardInterrupt:
    request("POST", "/stop")
