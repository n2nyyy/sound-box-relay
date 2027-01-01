"""Local ntfy-compatible publish endpoint and Windows speaker for the debug app."""
import argparse
import json
import queue
import re
import subprocess
import threading
import time
from http.server import BaseHTTPRequestHandler, HTTPServer


PAYLOAD = re.compile(r"relay-v1/([0-9]{10})/([a-f0-9-]{36})/([1-9][0-9]{0,6})/(-|09[0-9]{9})")


def decode(body, now):
    match = PAYLOAD.fullmatch(body)
    if not match or not now - 600 < int(match[1]) <= now + 60:
        raise ValueError("Invalid or expired alert")
    pesos, cents = divmod(int(match[3]), 100)
    phrase = f"Demo payment received, {pesos} pesos"
    if cents:
        phrase += f" and {cents} centavos"
    if match[4] != "-":
        phrase += ", from " + " ".join(match[4])
    return match[2], phrase


def speak(alerts):
    for phrase in iter(alerts.get, None):
        command = (
            "Add-Type -AssemblyName System.Speech; "
            "$speaker = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
            "try { $speaker.Speak([Console]::In.ReadToEnd()) } finally { $speaker.Dispose() }"
        )
        try:
            subprocess.run(["powershell.exe", "-NoProfile", "-Command", command],
                           input=phrase, text=True, check=True)
        except (OSError, subprocess.CalledProcessError) as error:
            print(f"Windows speech failed: {error}", flush=True)


def run(port, silent):
    seen = {}
    alerts = queue.Queue()
    if not silent:
        threading.Thread(target=speak, args=(alerts,), daemon=True).start()

    class Receiver(BaseHTTPRequestHandler):
        def do_POST(self):
            if self.path != "/relay-demo":
                self.send_error(404)
                return
            try:
                size = int(self.headers.get("Content-Length", "0"))
                if not 0 < size <= 96:
                    raise ValueError("Invalid length")
                now = int(time.time())
                event, phrase = decode(self.rfile.read(size).decode("ascii"), now)
            except (ValueError, OSError):
                self.send_error(400)
                return
            for old_event in [key for key, expiry in seen.items() if expiry < now]:
                del seen[old_event]
            if event not in seen:
                seen[event] = now + 660
                print(phrase, flush=True)
                if not silent:
                    alerts.put(phrase)
            response = json.dumps({"event": "message", "id": event}).encode("ascii")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(response)))
            self.end_headers()
            self.wfile.write(response)

    with HTTPServer(("127.0.0.1", port), Receiver) as server:
        print(f"Listening at http://127.0.0.1:{server.server_port}/relay-demo", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--silent", action="store_true", help="Print without using the Windows speaker")
    arguments = parser.parse_args()
    try:
        run(arguments.port, arguments.silent)
    except KeyboardInterrupt:
        pass
