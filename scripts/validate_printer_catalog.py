#!/usr/bin/env python3
"""Fail-fast checks for the printer profiles requested for the Printer 2 checkpoint."""
import json
import sys
from pathlib import Path

catalog_path = Path(sys.argv[1] if len(sys.argv) > 1 else "UniversalPrint/printer-catalog/catalog.json")
data = json.loads(catalog_path.read_text(encoding="utf-8"))
profiles = data.get("profiles", [])
by_id = {(p.get("vendorId"), p.get("productId")): p for p in profiles}

def require(vid, pid, model, engine, option=None, firmware_required=None):
    p = by_id.get((vid, pid))
    assert p is not None, f"Missing USB profile {vid:04x}:{pid:04x} ({model})"
    assert p.get("model") == model, f"Unexpected model label for {model}: {p.get('model')}"
    assert p.get("engine") == engine, f"Wrong engine for {model}: {p.get('engine')}"
    if option is not None:
        assert p.get("engineOption") == option, f"Wrong foo2zjs selector for {model}"
    if firmware_required is not None:
        assert bool(p.get("requiresFirmware", False)) is firmware_required, f"Wrong firmware requirement for {model}"
    return p

require(0x03F0, 0x2B17, "HP LaserJet 1020", "FOO2ZJS_HP1020")
p1006 = require(0x03F0, 0x3E17, "HP LaserJet P1006", "FOO2XQX")
fw = p1006.get("firmware") or {}
assert fw.get("fileName") == "sihpP1006.dl", "P1006 firmware filename mismatch"
assert len(fw.get("sha256", "")) == 64, "P1006 firmware SHA-256 missing"
assert fw.get("minBytes") == fw.get("maxBytes") == 222891, "P1006 firmware size metadata mismatch"

require(0x03F0, 0x5D17, "HP LaserJet P2035", "FOO2ZJS", "-z1", False)
require(0x03F0, 0x002A, "HP LaserJet Pro P1102", "FOO2ZJS", "-z2", False)
require(0x03F0, 0x1317, "HP LaserJet 1005", "FOO2ZJS", "-z0", True)
require(0x03F0, 0x942A, "HP LaserJet Pro M12a", "FOO2ZJS", "-z2", False)
require(0x04A9, 0x18C3, "Canon PIXMA G3060", "UNSUPPORTED")

# The classic LaserJet 1005 firmware is deliberately imported from a trusted local
# source until an independently verifiable downloadable asset/hash is available.
p1005 = by_id[(0x03F0, 0x1317)]
assert "firmware" not in p1005, "Do not publish an unverified converted HP 1005 .dl checksum."
source = p1005.get("firmwareImport") or {}
assert source.get("sourcePackageUrl", "").startswith("https://ftp.hp.com/"), "HP 1005 source package must be from HP."
assert source.get("sourceImageFileName") == "sihp1005.img", "HP 1005 source image name mismatch."
assert source.get("sourceImageBytes") == 116892, "HP 1005 source image size mismatch."
assert source.get("sourceImageSha256") == "638b9ad4a2cf6888208926ef7c7de073da8ba4cded25d31000a585c4526a9ca1", "HP 1005 source image digest mismatch."
assert source.get("outputFileName") == "sihp1005.dl" and source.get("outputBytes") == 116925, "HP 1005 converted file metadata mismatch."
print(f"Validated {len(profiles)} catalog profiles; requested model/engine/firmware guards passed.")
