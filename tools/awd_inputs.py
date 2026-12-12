"""Fingerprint the source inputs to the embedded J5 executable."""
from hashlib import sha256
from pathlib import Path
try:
    from .awd_native import NATIVE_INPUTS
except ImportError:
    from awd_native import NATIVE_INPUTS


def native_source_hash(root):
    root = Path(root)
    inputs = ("tools/awd_native.py", *(f"native/awd_receiver/{name}" for name in NATIVE_INPUTS))
    digest = sha256()
    for name in sorted(inputs):
        digest.update(name.encode("ascii") + b"\0")
        content = (root / name).read_bytes().replace(b"\r\n", b"\n")
        digest.update(sha256(content).digest())
    return digest.hexdigest()
