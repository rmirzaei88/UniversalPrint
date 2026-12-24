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


## Requested models — 0.18.2 assessment

| Model | USB VID:PID | Engine route | Firmware state | Release status |
|---|---:|---|---|---|
| HP LaserJet 1005 (not P1005) | 03F0:1317 | foo2zjs `-z0` | Required; exact redistributable payload and SHA-256 not verified | Recognized; print gated |
| HP LaserJet P2035 | 03F0:5D17 | foo2zjs `-z1` | Required by the foo2zjs family guidance; no verified package in this catalog | Recognized; print gated |
| HP LaserJet Pro P1102 | 03F0:002A | foo2zjs `-z2` | Required; no verified package in this catalog | Recognized; print gated |
| HP LaserJet Pro M12a | 03F0:942A | foo2zjs `-z2` | Required; no verified package in this catalog | Recognized; print gated |
| Canon PIXMA G3060 | 04A9:18C3 | Canon IJ proprietary driver not shipped | No firmware package used by this app | Recognized only; print unsupported |

### Why these routes differ

- foo2zjs upstream identifies HP 1005 as model 0, HP P2035 as model 1, and HP Pro P1102 / M12a as model 2. The Android JNI wrapper previously allowed only model values 1–3; version 0.18.2 adds model 0 without changing the existing 1020 model-1 path.
- The foo2zjs documentation lists model-specific HP firmware payloads and warns that relevant HP host-based models need firmware loaded after power-on. A filename mention is not enough to publish an asset: this catalog requires a trusted HTTPS source, exact byte-size bounds, and a verified SHA-256. No placeholder digest or another model's firmware is accepted.
- The current app does not ship Canon's proprietary IJ printer engine. Canon's Linux driver listing for G3060 does not make that binary Android-compatible. Therefore G3060 is registered for USB identification only; the app must not send it ZjStream, XQX, or generic PCL data.

### Physical validation still required

The catalog and native route describe the intended conversion format; they do not prove the real printer accepts it. For each new HP model, test USB enumeration, firmware transfer after a cold power cycle, one-page PDF, multi-page PDF, image, portrait/landscape, and recovery after cable interruption. Keep HP 1006 and HP 1020 as regression tests on every build. Canon G3060 needs a dedicated Canon IJ-compatible Android engine before any direct USB print test can be enabled.

Sources used for this assessment:
- OpenPrinting foo2zjs driver support and firmware notes: https://openprinting.github.io/foomatic/driver/foo2zjs
- Upstream foo2zjs model options and M12a/P1102 model mapping: https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/foo2zjs-wrapper.in
- Upstream firmware filenames and transfer guidance: https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/INSTALL
- Canon IJ Linux driver supported-model list: https://id.canon/en/support/0101091901
