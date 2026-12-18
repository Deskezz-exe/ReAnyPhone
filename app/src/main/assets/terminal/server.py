"""A terminal in the browser for one program: python3 server.py --port N --token T --root DIR -- program args.

Runs the program in a pseudo-terminal and serves xterm.js from DIR. The page talks over a WebSocket at
/ws?t=T. The program outlives the page: a page that comes back gets what the screen showed and goes on.
When the program ends, so does the server. Python's standard library only.
"""

import argparse
import asyncio
import base64
import fcntl
import hashlib
import os
import pty
import signal
import struct
import sys
import termios
from urllib.parse import parse_qs, urlsplit

WS_GUID = b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
STATIC = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/index.html": ("index.html", "text/html; charset=utf-8"),
    "/client.js": ("client.js", "text/javascript; charset=utf-8"),
    "/xterm.js": ("xterm.js", "text/javascript; charset=utf-8"),
    "/xterm.css": ("xterm.css", "text/css; charset=utf-8"),
    "/addon-fit.js": ("addon-fit.js", "text/javascript; charset=utf-8"),
    "/addon-web-links.js": ("addon-web-links.js", "text/javascript; charset=utf-8"),
}
# What a page that comes back is shown first: the end of what the program printed.
HISTORY_BYTES = 256 * 1024


class Terminal:
    def __init__(self, argv):
        self.pid, self.fd = pty.fork()
        if self.pid == 0:
            os.environ["TERM"] = "xterm-256color"
            os.environ["COLORTERM"] = "truecolor"
            try:
                os.execvp(argv[0], argv)
            finally:
                os._exit(127)
        os.set_blocking(self.fd, False)
        self.history = bytearray()
        self.clients = set()
        self.pending = bytearray()
        self.ended = asyncio.get_running_loop().create_future()
        loop = asyncio.get_running_loop()
        loop.add_reader(self.fd, self._read)

    def _read(self):
        try:
            data = os.read(self.fd, 65536)
        except BlockingIOError:
            return
        except OSError:
            data = b""
        if not data:
            asyncio.get_running_loop().remove_reader(self.fd)
            if not self.ended.done():
                self.ended.set_result(None)
            return
        self.history += data
        if len(self.history) > HISTORY_BYTES:
            del self.history[: len(self.history) - HISTORY_BYTES]
        for client in list(self.clients):
            client.send(data)

    def write(self, data):
        self.pending += data
        self._flush()

    def _flush(self):
        loop = asyncio.get_running_loop()
        try:
            while self.pending:
                written = os.write(self.fd, self.pending)
                del self.pending[:written]
        except BlockingIOError:
            loop.add_writer(self.fd, self._drain)
            return
        except OSError:
            self.pending.clear()

    def _drain(self):
        asyncio.get_running_loop().remove_writer(self.fd)
        self._flush()

    def resize(self, cols, rows):
        if cols > 0 and rows > 0:
            fcntl.ioctl(self.fd, termios.TIOCSWINSZ, struct.pack("HHHH", rows, cols, 0, 0))

    def stop(self):
        try:
            os.kill(self.pid, signal.SIGHUP)
        except ProcessLookupError:
            pass

    def exit_code(self):
        try:
            _, status = os.waitpid(self.pid, 0)
        except ChildProcessError:
            return 0
        return os.waitstatus_to_exitcode(status)


class Client:
    def __init__(self, writer):
        self.writer = writer

    def send(self, data, opcode=2):
        header = bytearray([0x80 | opcode])
        size = len(data)
        if size < 126:
            header.append(size)
        elif size < 65536:
            header.append(126)
            header += struct.pack(">H", size)
        else:
            header.append(127)
            header += struct.pack(">Q", size)
        self.writer.write(bytes(header) + data)


async def read_frame(reader):
    """One WebSocket message: (opcode, payload). Pieces of a split message are put together."""
    message, first = bytearray(), None
    while True:
        head = await reader.readexactly(2)
        fin, opcode = head[0] & 0x80, head[0] & 0x0F
        size = head[1] & 0x7F
        if size == 126:
            size = struct.unpack(">H", await reader.readexactly(2))[0]
        elif size == 127:
            size = struct.unpack(">Q", await reader.readexactly(8))[0]
        mask = await reader.readexactly(4) if head[1] & 0x80 else b"\0\0\0\0"
        payload = bytearray(await reader.readexactly(size))
        for i in range(size):
            payload[i] ^= mask[i % 4]
        if opcode >= 8:
            return opcode, bytes(payload)
        if first is None:
            first = opcode
        message += payload
        if fin:
            return first, bytes(message)


def respond(writer, status, body=b"", content_type="text/plain; charset=utf-8"):
    writer.write(
        f"HTTP/1.1 {status}\r\nContent-Type: {content_type}\r\nContent-Length: {len(body)}\r\n"
        f"Cache-Control: no-store\r\nConnection: close\r\n\r\n".encode() + body
    )


async def serve(reader, writer, terminal, args):
    try:
        request = (await reader.readuntil(b"\r\n\r\n")).decode("latin-1")
        lines = request.split("\r\n")
        method, target = lines[0].split(" ")[:2]
        headers = {}
        for line in lines[1:]:
            if ":" in line:
                name, value = line.split(":", 1)
                headers[name.strip().lower()] = value.strip()
        url = urlsplit(target)
        if method != "GET":
            respond(writer, "405 Method Not Allowed")
        elif url.path == "/ws":
            if parse_qs(url.query).get("t", [""])[0] != args.token or "sec-websocket-key" not in headers:
                respond(writer, "403 Forbidden")
            else:
                await talk(reader, writer, terminal, headers["sec-websocket-key"])
                return
        elif url.path in STATIC:
            name, content_type = STATIC[url.path]
            with open(os.path.join(args.root, name), "rb") as f:
                respond(writer, "200 OK", f.read(), content_type)
        else:
            respond(writer, "404 Not Found")
        await writer.drain()
    except (asyncio.IncompleteReadError, asyncio.LimitOverrunError, ConnectionError, ValueError):
        pass
    finally:
        writer.close()


async def talk(reader, writer, terminal, key):
    accept = base64.b64encode(hashlib.sha1(key.encode() + WS_GUID).digest()).decode()
    writer.write(
        "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
        f"Sec-WebSocket-Accept: {accept}\r\n\r\n".encode()
    )
    client = Client(writer)
    if terminal.history:
        client.send(bytes(terminal.history))
    terminal.clients.add(client)
    try:
        while True:
            await writer.drain()
            opcode, payload = await read_frame(reader)
            if opcode == 8:
                break
            if opcode == 9:
                client.send(payload, opcode=10)
            elif opcode in (1, 2) and payload:
                # "i" and what was typed, or "r" and the screen's size as "columns,rows".
                kind, rest = payload[:1], payload[1:]
                if kind == b"i":
                    terminal.write(rest)
                elif kind == b"r":
                    cols, rows = rest.decode().split(",")
                    terminal.resize(int(cols), int(rows))
    except (asyncio.IncompleteReadError, ConnectionError, ValueError):
        pass
    finally:
        terminal.clients.discard(client)


async def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--token", required=True)
    parser.add_argument("--root", required=True)
    parser.add_argument("program", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    argv = args.program[1:] if args.program[:1] == ["--"] else args.program
    terminal = Terminal(argv)
    server = await asyncio.start_server(
        lambda r, w: serve(r, w, terminal, args), "127.0.0.1", args.port, limit=1 << 20
    )
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGTERM, signal.SIGINT):
        loop.add_signal_handler(sig, terminal.stop)
    print(f"terminal: http://127.0.0.1:{args.port}/", flush=True)
    async with server:
        await terminal.ended
    return terminal.exit_code()


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
