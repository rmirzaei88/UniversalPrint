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

Firmware can be downloaded after the user selects the firmware action, or imported from a local file through Android's document picker. An imported package is copied into app-private storage and remains available offline. For catalog-pinned assets the app enforces HTTPS, a bounded file size, an exact SHA-256 digest, and a model-specific filename before upload. HP 1005 is currently a deliberate exception: its local import checks the exact filename, HPDL header, size range, and requires explicit user confirmation because no trusted digest is pinned. Upload is allowed only when the attached USB device still matches the profile. Never reuse another model's firmware or invent a digest. No binary .dl files are currently bundled in the repository/APK; an offline package must first be imported or downloaded once.

### HP LaserJet P1006 firmware

The current P1006 profile uses the `FOO2XQX` engine and pins the model-specific `sihpP1006.dl` asset with an exact SHA-256 and exact size bounds. The app verifies the downloaded or locally imported bytes before storage and upload. The asset is not bundled in the APK, so a first download or local import is required; after that, the saved package can be reused offline. Do not substitute `sihp1020.dl`, `sihp1005.dl`, or firmware for another printer. Upstream notes that some vendor-supplied firmware packages need conversion to the downloadable `.dl` format; do not assume an arbitrary `.img` or `.acl` file can be sent directly.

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
- HP LaserJet Pro P1102: catalog profile and foo2zjs `-z2` conversion route are present. No separate startup firmware requirement is documented by upstream foo2zjs for this model; physical printing and Smart Install/virtual-CD USB mode handling remain unverified.
- HP LaserJet P1006: `FOO2XQX` route and pinned `sihpP1006.dl` metadata (exact SHA-256 and size) are present. The binary is not bundled; it must be downloaded or imported once. Physical printing remains unverified.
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
| HP LaserJet P2035 | 03F0:5D17 | foo2zjs `-z1` | No separate startup firmware requirement documented upstream | Recognized; physical print test pending |
| HP LaserJet Pro P1102 | 03F0:002A | foo2zjs `-z2` | No separate startup firmware requirement documented upstream | Recognized; physical print / Smart Install test pending |
| HP LaserJet Pro M12a | 03F0:942A | foo2zjs `-z2` candidate | No verified separate firmware requirement; exact model route still needs validation | Recognized; physical print / Smart Install test pending |
| Canon PIXMA G3060 | 04A9:18C3 | Canon IJ proprietary driver not shipped | No firmware package used by this app | Recognized only; print unsupported |

### Why these routes differ

- foo2zjs upstream identifies HP 1005 as model 0, HP P2035 as model 1, and HP Pro P1102 / M12a as model 2. The Android JNI wrapper previously allowed only model values 1–3; version 0.18.2 adds model 0 without changing the existing 1020 model-1 path.
- Upstream foo2zjs documents mandatory power-on firmware loading for HP LaserJet 1000/1005/1018/1020 and P1005/P1006/P1007/P1008/P1505. It does not list P2035 or P1102 in that firmware-required group; these use the ZjStream engine route without a separate startup firmware package. M12a is not explicitly named in the upstream model list, so its -z2 mapping remains a candidate pending physical validation. A filename mention is not enough to publish an asset: this catalog requires a trusted HTTPS source, exact byte-size bounds, and a verified SHA-256. No placeholder digest or another model's firmware is accepted.
- The current app does not ship Canon's proprietary IJ printer engine. Canon's Linux driver listing for G3060 does not make that binary Android-compatible. Therefore G3060 is registered for USB identification only; the app must not send it ZjStream, XQX, or generic PCL data.

### Physical validation still required

The catalog and native route describe the intended conversion format; they do not prove the real printer accepts it. For HP 1005, HP 1006, and HP 1020, test the model-correct firmware transfer after a cold power cycle. For P2035, P1102, and M12a, test USB enumeration/interface selection and print output without sending an unrelated firmware file. For every model, test one-page PDF, multi-page PDF, image, portrait/landscape, and recovery after cable interruption. Keep HP 1006 and HP 1020 as regression tests on every build. Canon G3060 needs a dedicated Canon IJ-compatible Android engine before any direct USB print test can be enabled.

Sources used for this assessment:
- OpenPrinting foo2zjs driver support and firmware notes: https://openprinting.github.io/foomatic/driver/foo2zjs
- Upstream foo2zjs model options and M12a/P1102 model mapping: https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/foo2zjs-wrapper.in
- Upstream firmware filenames and transfer guidance: https://github.com/OpenPrinting/foo2zjs/blob/main-fixes/INSTALL
- Canon IJ Linux driver supported-model list: https://id.canon/en/support/0101091901
