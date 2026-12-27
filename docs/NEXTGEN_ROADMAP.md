# Super Converter Next-Generation Roadmap

## Product direction
Build one document platform with two first-class clients:
- Web/PWA: responsive browser tools, local-first processing, and offline-capable workflows where supported.
- Android: native camera/scanning, native file sharing/storage, background processing, and the same converter workflows.

Do not replace the stable production branch until each feature passes regression testing.

## Phase 1: Android foundation
- Kotlin Android shell with a secure WebView for the existing hosted PWA.
- Native ML Kit Document Scanner for multi-page capture, edge detection, auto capture, crop, rotation, filters, and PDF/JPEG output.
- A narrowly scoped JavaScript bridge exposed to the trusted app origin.
- Save scanned PDFs in Downloads/Super Converter and report completion to the web UI.
- Keep browser camera/gallery flow as fallback when the native bridge is absent.

The ML Kit scanner is delivered through Google Play services; first use may require scanner components to download. A later CameraX + OpenCV custom scanner can provide a fully branded live viewfinder and fallback where needed.

## Phase 2: Original-preserving PDF Editor
Required modes:
1. Native text/content editing: select existing PDF text objects and change text/properties while preserving position, font, size, color, character spacing and line geometry where possible.
2. Image/object editing: select, move, replace, resize and delete objects.
3. Annotation mode: comments, highlight, draw, stamps and signatures.
4. Page operations: reorder, rotate, insert, extract and delete pages.
5. OCR mode: make scanned PDFs searchable; do not pretend raster text is native editable text.

Exact replacement cannot be guaranteed for every PDF. Subset fonts, missing embedded fonts, glyph encoding, ligatures, clipping paths, complex text operators and image-only pages can prevent faithful replacement. Detect unsupported cases and explain before applying changes. Never silently rasterize the whole document or claim zero visual change.

## PDF engine evaluation
- Evaluate a commercial high-fidelity SDK such as Apryse for real content editing across Android and Web; confirm licensing/pricing before adoption.
- Open-source fallback can cover viewing, annotations, forms and page operations, but PDF.js/pdf-lib/PDFBox alone must not be marketed as Acrobat-level existing-text editing.

## Shared quality requirements
- Preserve original file; Save As by default.
- Undo/redo and before/after comparison.
- Progress, cancellation, recoverable errors and safe memory cleanup.
- Large files processed in bounded batches/background workers.
- Documents stay on-device unless user explicitly chooses a cloud feature.
- Test on low-memory Android devices and desktop browsers.

## Release gates
- Regression PDFs: embedded fonts, subset fonts, ligatures, multi-column layouts, tables, scanned pages, forms, annotations, signatures, encrypted and malformed PDFs.
- Device tests: camera lifecycle, rotation, flash, multi-page capture, cancellation, app background/resume, low storage and no-network conditions.
- Keep production `main` unchanged until acceptance.
