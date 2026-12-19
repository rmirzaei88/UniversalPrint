# UniversalPrint product direction

UniversalPrint is a general-purpose Android printing platform, not an app for HP, one printer family, or a fixed list of hand-coded models.

## Multi-vendor scope (required)

The product is intended to support printers across manufacturers, including **HP, Canon, Samsung, and Brother**, and must remain open to other manufacturers (for example Epson, Lexmark, Xerox, Kyocera, Ricoh, and Pantum) as verified compatibility is added. These names define the vendor scope, not a promise that every model is already supported.

Support is capability- and protocol-based, not a separate hard-coded implementation for each brand. Where different manufacturers use the same supported print language or standard transport, they should share the same engine. Vendor/model profiles provide only verified identity, capabilities, options, and any required trusted data packages. A model is marked fully supported only after its complete print path has been physically tested.

## User experience (required)
1. The user connects a printer (USB/OTG first; network discovery follows).
2. The app discovers the device and reads its identity and capabilities automatically.
3. The app resolves the best available print path without asking the user to know driver, protocol, or firmware filenames.
4. If a compatible, legally redistributable firmware/data package is required, the app obtains it from a trusted source, validates it, and performs the required device-specific transfer.
5. The user selects a PDF, image, or another supported document, previews it, configures print settings, and prints.
6. If no safe compatible path exists, the app explains the exact missing capability and does not send arbitrary data to the printer.

## Non-negotiable architecture
- Model-neutral core: UI and print workflow must not contain per-model branches. Model-specific knowledge belongs in declarative profiles or protocol adapters.
- Discovery before guessing: collect USB VID/PID, interface and endpoint descriptors, USB Printer Class data, and IEEE-1284 device ID when available. For network devices, discover IPP/IPPS, DNS-SD/mDNS, and supported standard protocols.
- Capability-based resolution: choose a path using device identity, advertised languages (PCL, PostScript, PWG Raster, URF, ZjStream, etc.), transport capabilities, and validated engine support. Do not equate USB recognition with print compatibility.
- Protocol engines: engines are independently versioned adapters with declared input/output formats, supported languages, transport requirements, and device constraints. A new model using an already-supported protocol should normally require catalog data only.
- Generic package manager: firmware, calibration/data assets, PPD/description files, and engine modules are different package types with separate policies. Never treat a firmware file as a driver or vice versa.
- Trusted acquisition: package metadata must include source provenance, target device/protocol constraints, version, byte limits, cryptographic digest and preferably publisher signature/license. Validate all of them before install or transfer. Do not scrape arbitrary download sites or invent URLs/hashes.
- No arbitrary remote code: the catalog is data-only. Native libraries, DEX/JAR code, or executable modules must not be downloaded and run merely because a remote catalog points to them. New engine code must arrive through a reviewed, signed app/module release.
- Generic firmware workflow: the same package manager handles all supported models. It must not be hard-coded to sihp1020.dl, sihpP1006.dl, or any one filename. Model-specific validation and transfer strategy are declared by a trusted profile/adapter.
- Preserve working paths: the existing HP LaserJet 1020 path is a regression baseline and must remain intact while the platform is generalized.
- Honest support state: distinguish discovered, identified, protocol-compatible, firmware-ready, transport-ready, and physically tested. Never label a model fully supported solely because it was recognized or the APK built.

## Layered design
1. Discovery layer: USB hotplug, descriptors, IEEE-1284 device ID; later network discovery.
2. Identity and capability layer: normalized device identity and supported print languages/features.
3. Resolver/catalog layer: signed/versioned data maps identity + capabilities to protocol engines and optional data packages.
4. Engine registry: stable engine interface; adapters for native and Android Print Framework paths.
5. Package manager: source resolution, license/provenance checks, download, hash/signature verification, caching, updates, rollback, and generic firmware transfer.
6. Document pipeline: PDF/image/document normalization, page selection, raster/vector conversion, color and paper settings.
7. Transport/job layer: USB bulk/control, IPP/IPPS/network transports, cancellation, progress, and structured error reporting.
8. Model-neutral UI: device, capabilities, selected route, readiness, preview, settings, and job status.

## Release and validation requirements
- Catalog updates must be independent from APK releases and backward compatible.
- App updates must retain the same application ID and signing key, and use an incremented version code so users can update without uninstalling.
- Build, static checks, catalog schema validation, and automated tests must pass before publishing an APK.
- Regression-test HP LaserJet 1020.
- Test each newly claimed printer on physical hardware. Build success, USB recognition, or successful byte transfer is not proof of printed output.