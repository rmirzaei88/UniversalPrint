# Remote printer catalog

`printer-catalog/catalog.json` is the data source for model identities. The Android app refreshes it over HTTPS and matches the USB VID/PID. Adding another model that uses an engine already shipped in the APK should require a catalog-only change, not an Android source change.

## Profile fields

- `vendorId`, `productId`: USB IDs in decimal.
- `model`: user-facing model name.
- `engine`: an engine already compiled into the APK (`FOO2ZJS`, `FOO2XQX`, `PCL`, or `POSTSCRIPT`).
- `engineOption`: allow-listed, engine-specific model option. For the current foo2zjs bridge, use `-z1`, `-z2`, or `-z3`.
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

## Adding models

1. Confirm the printer's USB VID/PID and exact model.
2. Confirm that its print language/protocol is supported by an engine already shipped in the APK.
3. Add a profile to this catalog with the correct engine options.
4. If firmware is required, obtain a redistributable, model-correct asset from a trusted source and record its exact SHA-256 and size bounds.
5. Validate USB interface/endpoints and physically test printing before marking the model as tested.

A new engine implementation still requires a reviewed app update. The app does not download or execute native libraries, DEX, or JAR files from the catalog.

## Current coverage

- HP LaserJet 1020: built-in identity and legacy print/firmware path retained.
- HP LaserJet P2035: catalog profile, foo2zjs `-z1` conversion path and generic Bulk OUT transport; physical printing needs a device test.
- HP LaserJet Pro P1102: catalog profile, foo2zjs `-z2` conversion path and generic Bulk OUT transport; physical printing needs a device test. Smart Install/virtual-CD interfaces may require additional USB mode handling.
- HP LaserJet P1006: catalog identity only at present. The foo2xqx engine and verified P1006 firmware package are not yet integrated, so printing is not enabled.
