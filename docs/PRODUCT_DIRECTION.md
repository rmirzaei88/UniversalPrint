# UniversalPrint product direction

UniversalPrint is a general-purpose Android printing application. It must not be designed or branded as an app for one printer model or one manufacturer.

## Product requirements
- Preserve the existing HP LaserJet 1020 printing path and its known-good behavior.
- Support printing user-selected documents and images, including PDF and common image formats.
- Discover connected USB printers and collect USB identity/capability information before selecting a print path.
- Use a modular printer capability and engine registry. Match printers to an engine by protocol, device identifiers, and validated capabilities rather than scattering model-specific checks throughout the UI.
- Allow new compatible printer definitions, engine packages, and firmware metadata to be added through a remotely updateable catalog, without requiring an app source change for every new model.
- Download only files from trusted, documented sources. Verify signatures or pinned cryptographic hashes and compatibility before installation or transfer. Never invent firmware, hashes, or driver compatibility.
- Handle firmware-required devices with a generic, explicit per-device firmware workflow. Do not hard-code a single printer model as the product's purpose.
- Keep unsupported devices clearly identified and explain what is missing; never claim universal compatibility where the device protocol or firmware is unavailable.
- Keep the print UI model-neutral: connected device, selected engine, readiness/firmware status, document preview, print settings, and print result.

## Architecture direction
1. USB discovery and device identification.
2. Capability/catalog resolver.
3. Pluggable print engines and protocol adapters.
4. Generic firmware/package manager with integrity validation.
5. Document rendering/conversion pipeline.
6. USB transport and job lifecycle/error reporting.

## Validation
- Build and automated checks must pass before publishing an APK.
- Regression-test the HP 1020 path.
- Test each additional printer model on physical hardware before marking it fully supported. Emulator/build success is not proof of successful physical printing.
