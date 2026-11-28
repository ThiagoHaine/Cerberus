"""Build a tiny torrent of a file we wrote. No third-party code.

The torrent lists an HTTP web seed. On a device test, forward that port with
`adb reverse tcp:8765 tcp:8765` and serve the file from this directory.
"""
import hashlib
import os
import sys

PIECE = 16 * 1024


def bencode(value):
    if isinstance(value, int):
        return b"i" + str(value).encode() + b"e"
    if isinstance(value, bytes):
        return str(len(value)).encode() + b":" + value
    if isinstance(value, str):
        raw = value.encode()
        return str(len(raw)).encode() + b":" + raw
    if isinstance(value, list):
        return b"l" + b"".join(bencode(item) for item in value) + b"e"
    if isinstance(value, dict):
        parts = []
        for key in sorted(value):
            parts.append(bencode(key))
            parts.append(bencode(value[key]))
        return b"d" + b"".join(parts) + b"e"
    raise TypeError(type(value))


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    payload = os.path.join(here, "CerberusNote.txt")
    text = "Cerberus torrent probe. This file was written for the project.\n"
    with open(payload, "w", encoding="utf-8", newline="\n") as handle:
        handle.write(text)
    data = text.encode()
    pieces = b"".join(hashlib.sha1(data[i:i + PIECE]).digest() for i in range(0, len(data), PIECE))
    torrent = {
        "announce": "http://127.0.0.1:8765/announce",
        "url-list": "http://127.0.0.1:8765/CerberusNote.txt",
        "info": {
            "name": "CerberusNote.txt",
            "piece length": PIECE,
            "pieces": pieces,
            "length": len(data),
        },
    }
    out = os.path.join(here, "CerberusNote.torrent")
    with open(out, "wb") as handle:
        handle.write(bencode(torrent))
    print(out, os.path.getsize(out))


if __name__ == "__main__":
    sys.exit(main())
