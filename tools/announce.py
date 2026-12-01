#!/usr/bin/env python3
"""Send an announcement to every MoshGrid phone (1.6). See docs/MOSH_ANNOUNCEMENTS.md.

    python3 tools/announce.py keygen                      # once: makes your maker key (kept on this computer only)
    python3 tools/announce.py send "Gates open at 6"      # signs it and puts it on MoshGrid's relay
    python3 tools/announce.py send "1.6 is out" --link https://moshgrid.vercel.app/#install --hours 12

The private key lives in ~/.moshgrid/announce.key (only you can read it) and is never printed. keygen prints
the PUBLIC key and the line to add to ~/.gradle/gradle.properties so release builds trust it.
"""
import argparse
import asyncio
import hashlib
import json
import os
import secrets
import stat
import sys
import time
from pathlib import Path

KEY_FILE = Path.home() / ".moshgrid" / "announce.key"
OWN_RELAY = "wss://relay.gagangulyani.com"
SITE = "https://moshgrid.vercel.app/"
KIND, D_TAG, MAX_TEXT = 30078, "moshgrid-announcement", 280

# --- BIP-340 Schnorr signatures (reference algorithm, secp256k1) -------------------------------------------
P = 0xFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F
N = 0xFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141
G = (0x79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798,
     0x483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8)


def _add(p1, p2):
    if p1 is None:
        return p2
    if p2 is None:
        return p1
    if p1[0] == p2[0] and p1[1] != p2[1]:
        return None
    if p1 == p2:
        lam = (3 * p1[0] * p1[0] * pow(2 * p1[1], P - 2, P)) % P
    else:
        lam = ((p2[1] - p1[1]) * pow(p2[0] - p1[0], P - 2, P)) % P
    x3 = (lam * lam - p1[0] - p2[0]) % P
    return x3, (lam * (p1[0] - x3) - p1[1]) % P


def _mul(p, n):
    r = None
    for i in range(256):
        if (n >> i) & 1:
            r = _add(r, p)
        p = _add(p, p)
    return r


def _tagged(tag, msg):
    t = hashlib.sha256(tag.encode()).digest()
    return hashlib.sha256(t + t + msg).digest()


def _xonly(p):
    return p[0].to_bytes(32, "big")


def pubkey(seckey: int) -> bytes:
    return _xonly(_mul(G, seckey))


def sign(msg: bytes, seckey: int) -> bytes:
    p = _mul(G, seckey)
    d = seckey if p[1] % 2 == 0 else N - seckey
    aux = secrets.token_bytes(32)
    t = (d ^ int.from_bytes(_tagged("BIP0340/aux", aux), "big")).to_bytes(32, "big")
    k0 = int.from_bytes(_tagged("BIP0340/nonce", t + _xonly(p) + msg), "big") % N
    if k0 == 0:
        raise RuntimeError("bad nonce")
    r = _mul(G, k0)
    k = k0 if r[1] % 2 == 0 else N - k0
    e = int.from_bytes(_tagged("BIP0340/challenge", _xonly(r) + _xonly(p) + msg), "big") % N
    return _xonly(r) + ((k + e * d) % N).to_bytes(32, "big")


# --- commands ------------------------------------------------------------------------------------------------

def keygen(_args):
    if KEY_FILE.exists():
        sys.exit(f"A key already exists at {KEY_FILE}. Remove it yourself first if you really want a new one "
                 "(phones then stop trusting the old one after the next update).")
    KEY_FILE.parent.mkdir(mode=0o700, exist_ok=True)
    sk = secrets.randbelow(N - 1) + 1
    fd = os.open(KEY_FILE, os.O_WRONLY | os.O_CREAT | os.O_EXCL, stat.S_IRUSR | stat.S_IWUSR)
    with os.fdopen(fd, "w") as f:
        f.write(f"{sk:064x}\n")
    pub = pubkey(sk).hex()
    print(f"Maker key saved to {KEY_FILE} (only you can read it). Back it up somewhere safe.")
    print("Public key (safe to share):", pub)
    print("Add this line to ~/.gradle/gradle.properties, then build the release:")
    print(f"moshgridMakerPubkey={pub}")


def _load_key() -> int:
    if not KEY_FILE.exists():
        sys.exit("No maker key yet. Run: python3 tools/announce.py keygen")
    return int(KEY_FILE.read_text().strip(), 16)


async def _publish(relay: str, event: dict):
    import websockets  # same library as the local test relay
    async with websockets.connect(relay, open_timeout=15) as ws:
        await ws.send(json.dumps(["EVENT", event]))
        reply = json.loads(await asyncio.wait_for(ws.recv(), 15))
        return reply


def send(args):
    text = args.text.strip()
    if not text or len(text) > MAX_TEXT:
        sys.exit(f"Text must be 1 to {MAX_TEXT} characters.")
    if args.link and not args.link.startswith(SITE):
        sys.exit(f"Links may only point to {SITE}")
    sk = _load_key()
    pub = pubkey(sk).hex()
    now = int(time.time())
    content = {"id": secrets.token_hex(6), "text": text}
    if args.link:
        content["link"] = args.link
    tags = [["d", D_TAG], ["expiration", str(now + int(args.hours * 3600))]]
    body = json.dumps(content, separators=(",", ":"), ensure_ascii=False)
    serial = json.dumps([0, pub, now, KIND, tags, body], separators=(",", ":"), ensure_ascii=False).encode()
    eid = hashlib.sha256(serial).digest()
    event = {"id": eid.hex(), "pubkey": pub, "created_at": now, "kind": KIND, "tags": tags, "content": body,
             "sig": sign(eid, sk).hex()}
    reply = asyncio.run(_publish(args.relay, event))
    ok = isinstance(reply, list) and len(reply) >= 3 and reply[0] == "OK" and reply[2] is True
    print("Sent. Phones show it as they come online." if ok else f"The relay said no: {reply}")
    sys.exit(0 if ok else 1)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("keygen").set_defaults(fn=keygen)
    s = sub.add_parser("send")
    s.add_argument("text")
    s.add_argument("--link", default=None)
    s.add_argument("--hours", type=float, default=24, help="how long phones keep showing it (max 24)")
    s.add_argument("--relay", default=OWN_RELAY)
    s.set_defaults(fn=send)
    args = ap.parse_args()
    if getattr(args, "hours", 24) > 24:
        sys.exit("At most 24 hours.")
    args.fn(args)


if __name__ == "__main__":
    main()
