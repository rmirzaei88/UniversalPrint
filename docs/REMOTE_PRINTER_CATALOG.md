# Remote printer catalog

`printer-catalog/catalog.json` is the data source for model identities. The Android app refreshes it over HTTPS and matches the USB VID/PID. Adding another model that uses an engine already shipped in the APK should require a catalog-only change, not an Android source change.

## Profile fields

- `vendorId`, `productId`: USB IDs in decimal.
- `model`: user-facing model name.
- `engine`: an engine already compiled into the APK. Only engines present in the shipped engine registry can be routed.
- `engineOption`: allow-listed, engine-specific model option. For the current foo2zjs bridge, use `-z1`, `-z2`, or `-z3`. Do not add options that the selected engine does not consume.
- `firmware`: optional. Include only when the printer requires a downloadable firmware/data asset. The object must contain `fileName`, HTTPS `url`, exact `sha256`, `minBytes`, and `maxBytes`.

Example for a foo2zjs model:

```json
{
  "vendorId": 1008,
  "productId": 23831,
  "model": "HP LaserJet P2035",
  "engine": "FOO2ZJS",
  "engineOption": "-z1"
}
```

## Firmware safety

Firmware is downloaded only after the user selects the firmware action. The app enforces HTTPS, a bounded file size, an exact SHA-256 digest, and a model-specific filename before any upload. Upload is allowed only when the attached USB device still matches the profile. Never reuse another model's firmware or invent a digest.

### HP LaserJet P1006 firmware

The upstream OpenPrinting foo2zjs installation documentation identifies the P1006 firmware payload as `sihpP1006.dl` under the foo2xqx firmware set. This confirms the model-specific filename, but it does not by itself provide a verified, redistributable HTTPS binary with a known digest for this Android catalog.

The P1006 profile is therefore recognition-only (`UNSUPPORTED`) and remains without a `firmware` asset. Printing stays disabled until a trusted binary source is obtained and its exact size and SHA-256 are independently verified. Do not substitute `sihp1020.dl`, `sihpP1005.dl`, or a firmware file for another printer. The upstream project also notes that some vendor-supplied firmware packages need conversion to the downloadable `.dl` format; do not assume an arbitrary `.img` or `.acl` file can be sent directly.

References:
- OpenPrinting SpliX supported models and ML-2160 PPD: https://github.com/OpenPrinting/splix
- SpliX build dependencies (CUPS/libcups and libjbig): https://github.com/OpenPrinting/splix/blob/master/INSTALL
- OpenPrinting foo2qpdl model scope: https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/foo2qpdl.c
- Brother HL-1450 official specifications: https://support.brother.com/g/b/spec.aspx?c=us&lang=en&prod=hl1450_all
- Brother guidance for HL-1450 non-Windows printing and PostScript/PCL emulations: https://support.brother.com/g/b/faqend.aspx?c=us&faqid=faq00000180_000&lang=en&prod=hl1450_all
- OpenPrinting SpliX supported models and protocol scope: https://github.com/OpenPrinting/splix
- https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/INSTALL
- https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/INSTALL.osx

## Adding models

1. Confirm the printer's USB VID/PID and exact model.
2. Confirm that its print language/protocol is supported by an engine already shipped in the APK and enabled in the engine registry.
3. Add a profile to this catalog with the correct engine options.
4. If firmware is required, obtain a redistributable, model-correct asset from a trusted source and record its exact SHA-256 and size bounds.
5. Validate USB interface/endpoints and physically test printing before marking the model as tested.

A new engine implementation still requires a reviewed app update. The app does not download or execute native libraries, DEX, or JAR files from the catalog.

## Current coverage and limitations

- HP LaserJet 1020: built-in identity and legacy print/firmware path retained as the regression baseline.
- HP LaserJet P2035: catalog profile and foo2zjs `-z1` conversion route are present; physical printing has not been verified in this project.
- HP LaserJet Pro P1102: catalog profile and foo2zjs `-z2` conversion route are present; physical printing has not been verified. Smart Install/virtual-CD interfaces may require additional USB mode handling.
- HP LaserJet P1006: catalog identity is present for recognition only (`UNSUPPORTED`). The upstream firmware filename is known (`sihpP1006.dl`), but no verified binary with exact digest and size bounds is published; no print route is enabled.
- Brother HL-1450: catalog profile uses the shipped PostScript Level 2 encoder, based on Brother's official specification listing PostScript Level II emulation. The USB identity is already present in the catalog; confirm it against the attached device's IEEE-1284 ID before sending. Physical USB printing still requires a real-device test.
- Canon LBP2900 (CAPT): recognition-only. CAPT is a proprietary host-driven protocol and is not interchangeable with PCL or PostScript.
- Samsung ML-2160 (SPL): recognition-only. OpenPrinting SpliX includes an ML-2160 PPD and lists the model as supported by its QPDL pipeline. The upstream SpliX driver consumes CUPS Raster and depends on CUPS/libcups and libjbig. This Android project currently has no SpliX/CUPS-Raster encoder. The existing `FOO2XQX` engine emits HP ZjStream (`XQX`), not Samsung QPDL, and must not be reused for ML-2160. The separate `foo2qpdl` utility documents only specific model families/options and does not establish ML-2160 compatibility. Therefore the profile remains `UNSUPPORTED` until a dedicated QPDL engine is ported, built, tested against reference streams, and physically validated.
- QPDL: explicit IEEE-1284 `CMD:QPDL` is now recognized as a diagnostic capability, but it is intentionally not routable. Generic `SPL` or `SPL2` strings are not treated as proof of QPDL compatibility.
- PCL5e and PostScript Level 2: raster converters are shipped and routes are enabled only when the exact language is explicitly advertised by IEEE-1284 or a reviewed catalog profile. These engines still require physical validation on each printer model. Generic PCL/PCLXL and ambiguous PS identifiers are not promoted to these formats.
- PWG Raster and Apple Raster/URF: detected for diagnostics only; no raster-language encoder is currently shipped.

USB recognition, converter availability, and successful byte transfer are not proof of a physical printed page. Mark a model supported only after a complete print test on that exact model.


### Official HPLIP plugin archive research (2026-12)

The current HPLIP binary-plugin package metadata lists version **3.26.10** (published in the FreeBSD ports tree on 2026-12-08) and includes `hp_laserjet_p1006.fw.gz`. The package metadata records the upstream archive as:

- Archive: `hplip-3.26.10-plugin.run`
- Size: `11,506,038` bytes
- SHA-256: `7d5478ab8acfd225ca1ad1a8852dbf4bb95422f1a302523876cbefc69ccaf774`
- Upstream download locations listed by the packaging metadata:
  - `https://developers.hp.com/sites/default/files/2026-12/hplip-3.26.10-plugin.run`
  - `https://www.openprinting.org/download/printdriver/auxfiles/HP/plugins/hplip-3.26.10-plugin.run`

This digest is the **archive digest**, not the digest of the P1006 firmware payload. It is recorded by downstream packaging metadata and has not been independently checked against downloaded archive bytes in this development environment. The package is explicitly license-restricted (`HPLIP_PLUGIN`). The archive must not be copied into this repository or redistributed by the app without an appropriate license basis and explicit user acceptance.

This research narrows the next implementation step but does not make P1006 printable: the exact archive bytes, signature/key trust, embedded license text, extraction layout, resulting firmware payload, and whether the payload must be transformed into `sihpP1006.dl` still need validation. Do not treat the gzip filename as proof that decompression alone produces a valid foo2xqx upload image. Until those checks are completed, keep the P1006 catalog profile as `UNSUPPORTED` and do not add a guessed payload digest.
