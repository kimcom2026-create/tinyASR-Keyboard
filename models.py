"""Populate APK assets at build time. Never invoked by the Android app."""
import hashlib
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent / "assets"
HF = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models/"
GIT = "https://raw.githubusercontent.com/dkaraush/tinyasr/39021c5372df3d311c9968583c60331e03ab097b/models/"
MODELS = {
    "tinypar.tpar.gz": ("cc84c450dd4e4fd84932e09f1e4154cced22ce2026a2e949d26ceeca072a4d50", [HF+"tinypar.tpar.gz"]),
    "en-fa.tzf.gz": ("026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411",
                     [HF+"en-fa.tzf.gz", GIT+"en-fa.tzf.gz"]),
    "tinylid.bin.gz": ("40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876",
                       [HF+"tinylid.bin.gz"]),
    "vad.gz": ("4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
               [GIT+"silero_vad.onnx.gz", HF+"silero_vad.onnx.gz"]),
}


def valid(path, digest):
    return path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == digest


def fetch(root=ROOT):
    root.mkdir(exist_ok=True, parents=True)
    for name, (digest, urls) in MODELS.items():
        dest = root / name
        if not valid(dest, digest):
            with tempfile.TemporaryDirectory(dir=root.parent) as tmp:
                part = Path(tmp) / name
                for url in urls:
                    print("Fetching", name, flush=True)
                    result = subprocess.run(["curl", "-fsSL", "--retry", "2", "--connect-timeout", "20",
                                             "--max-time", "600", "-o", str(part), url])
                    if result.returncode == 0 and valid(part, digest):
                        part.replace(dest)
                        break
                else:
                    raise SystemExit("Unable to retrieve a verified copy of " + name)
        print("Verified", name)


if __name__ == "__main__":
    fetch()
