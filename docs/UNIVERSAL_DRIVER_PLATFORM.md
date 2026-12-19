# Universal driver platform architecture

## Why the current implementation is not yet universal

The current 0.16.0 work proves USB discovery, a remote JSON profile list, and selected foo2zjs/foo2xqx conversion paths. It is still a small set of explicitly listed models and engines. In particular:

- P1006 is identified by USB VID/PID and assigned FOO2XQX, but its catalog profile has no verified firmware package.
- Firmware handling still contains HP 1020-specific filename, source, validation, storage, and upload assumptions.
- The remote catalog describes model-to-engine mappings, but it does not yet resolve capabilities or discover a safe driver package from a general package registry.
- A successful USB match does not establish that the printer accepts the chosen data stream.

Adding one P1006 firmware URL would only patch one model and would not solve the product requirement.

## Multi-vendor coverage

The target platform is multi-vendor from the core design onward. Initial vendor scope explicitly includes **HP, Canon, Samsung, and Brother**; the architecture must also allow other manufacturers to be added through verified profiles and existing protocol engines. Vendor names are not equivalent to compatibility: each exact model must be identified, its accepted print languages and transport determined, and any required data/firmware package verified before enabling a print route.

Do not create a separate engine or a hard-coded firmware workflow merely because a printer belongs to a different manufacturer. Reuse an existing engine whenever its declared input format, output language, device constraints, and transport match. Add a reviewed engine implementation only when a genuinely new protocol or rendering capability is required. The catalog should carry verified per-model facts; the generic app core remains manufacturer-neutral.

## Target runtime flow

Discovery -> identity + capabilities -> route resolver -> engine + package resolver -> document pipeline -> transport -> job result

### 1. Discovery

Create a normalized PrinterDevice record containing transport, vendor/product IDs, manufacturer/product strings, interface classes, endpoint capabilities, serial-independent identity, and (where supported) IEEE-1284 device ID fields such as MANUFACTURER, MODEL, COMMAND SET, and DESCRIPTION.

USB discovery must remain non-destructive. Do not claim interfaces or send data during identification. Network discovery should later add DNS-SD/mDNS and IPP capability queries.

### 2. Capability model

Represent capabilities independently of model names: print languages/formats (PCL 5/XL, PostScript, PWG Raster, Apple Raster/URF, PDF, ZjStream and other engine-declared formats); media sizes, duplex, color/mono, resolution, margins, copies; transport requirements and USB interface/endpoint constraints; firmware/data prerequisites and whether they are volatile after power-cycle.

An advertised capability is evidence, not an assumption. If the device does not advertise one, the resolver may use a catalog profile only when the exact identity and source are verified.

### 3. Route resolver and engine registry

Define a stable engine contract: probe(device, capabilities), supportedInputs, supportedOutputs, compatibility(device), prepare(job), and render/convert(job). The resolver scores only engines whose declared constraints match. Model-specific options live in profile data, not UI conditionals.

Engine implementation code is reviewed and shipped in the APK or through an explicitly designed, signed and platform-compliant module mechanism. A data catalog must never cause arbitrary downloaded native code, DEX, or JAR files to execute.

### 4. Generic package manager

Replace the single-model firmware workflow with package types:
- FIRMWARE: volatile or persistent device firmware/data required by a protocol.
- PRINTER_DATA: calibration, tables, or other non-executable engine data.
- PPD/DESCRIPTION: declarative capability and option metadata.
- ENGINE: executable implementation, accepted only through a reviewed app/module release channel, never as an ordinary catalog download.

Each package manifest must declare package ID/version/type, exact target identities or capability predicates, compatible engine/protocol versions, source URL and publisher, license/redistribution status, expected byte range, SHA-256, publisher signature where available, install location, and transfer strategy. Reject unknown or incomplete manifests. Do not invent a hash or infer a firmware URL from a filename.

The package manager exposes generic operations: resolve, check availability/license, download, verify, cache, update, and (when required) transfer to the currently matching device. Device-specific transfer commands are provided by a reviewed protocol adapter; the package manager itself remains model-neutral.

### 5. Standards-first fallback

Before seeking a proprietary model-specific driver, try a verified standard route: Android Print Framework / installed print services (Mopria and vendor services); IPP/IPPS and IPP Everywhere for network printers; PCL or PostScript when the device advertises support and a compatible renderer exists; PWG Raster/URF only when the device advertises those formats.

Do not assume every USB printer supports PCL, PostScript, or a common raster format. Unknown devices should remain discoverable and diagnosable without being sent incompatible bytes.

### 6. Catalog governance

Catalog entries are declarative and versioned. They describe identity aliases, capability evidence, route constraints, optional package manifests, source provenance, and test status. Catalog refresh must be HTTPS, size-limited, schema-validated, and signature-verified (or pinned to a trusted release digest). Preserve the last known-good catalog on failure.

A new model that uses an existing engine should be addable without an APK rebuild. A new protocol implementation requires a reviewed engine release; no catalog-only mechanism can safely create support for an entirely new print language.

## Current implementation gaps to close

1. Remove HP 1020-only filename/source/selection assumptions from the generic firmware UI and manager; retain the 1020 adapter as one profile.
2. Introduce normalized device identity and IEEE-1284 capability probing.
3. Replace direct model-to-engine selection with a resolver and engine registry.
4. Extend the catalog schema with provenance, package types, compatibility constraints, signatures, and test status.
5. Move firmware download/verification/cache/transfer orchestration into the generic package manager.
6. Route standards-based printers through Android Print Framework/IPP where available.
7. Keep unsupported/unknown printers visible with a precise diagnostic and no unsafe print attempt.
8. Add automated catalog, resolver, package-integrity, and HP 1020 regression tests.
9. Validate all changes with physical printing; never mark P1006 or any other model supported until its complete pipeline is verified.

## Acceptance criteria

- No printer model names or firmware filenames are hard-coded into generic UI/package-management code.
- A catalog-only addition can support a new model when it uses an already-shipped engine and has verified declarative data.
- Firmware is acquired and transferred through the same generic package manager for every model.
- Unknown or unsupported devices are diagnosed safely.
- HP 1020 continues to work through its existing known path.
- Build and tests pass, and each claimed model has a recorded physical test result.

## PCL5e encoder milestone (0.17.0 work in progress)

A manufacturer-neutral PBM P4 to uncompressed PCL5e raster encoder has now been added, together with unit tests for raster framing, row-byte preservation, comments, and CRLF headers. The encoder emits A4 page selection, the requested raster resolution, raster dimensions, one raster transfer command per row, and page termination.

**Important boundary:** this encoder is not yet registered in the live print route and must not be treated as working printer support. It is intended only for devices whose IEEE-1284 command set or exact verified catalog profile explicitly confirms PCL5/PCL5e. PCL6/XL, PCL3GUI, and proprietary host-based languages are not interchangeable with PCL5e. The next integration step must connect the encoder to the document-to-USB pipeline and add capability-gated routing tests before any model can use it.

An Android CI workflow has also been added to build the debug APK and run unit tests using Java 17, Android SDK 35, NDK 27.2.12479018, and Gradle 8.9. Its first run and a successful APK build are still pending verification.
