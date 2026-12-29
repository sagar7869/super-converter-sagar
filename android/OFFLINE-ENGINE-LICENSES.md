# Offline engine bundle — third-party notices

The Android build downloads these pinned browser engines into `android/app/src/main/assets/vendor/`. Their original license texts are included in that directory under `licenses/`.

| Component | Version | License | Used by |
|---|---:|---|---|
| pdf-lib | 1.17.1 | MIT | PDF create, merge, split, organize, scan output and editing |
| PDF.js | 3.11.174 | Apache-2.0 | PDF parsing, page rendering, previews and export workflows |
| docx | 8.5.0 | MIT | PDF text to DOCX |
| @pdfsmaller/pdf-encrypt | 1.2.0 | MIT | PDF password protection |
| jsPDF | 2.5.1 | MIT | Image/document to PDF and PDF export |
| html2canvas | 1.4.1 | MIT | HTML, DOCX and spreadsheet rendering |
| Mammoth | 1.8.0 | BSD-2-Clause | DOCX to HTML/PDF |
| SheetJS Community Edition | 0.18.5 | Apache-2.0 | Excel parsing and spreadsheet conversion |
| Tesseract.js | 5.0.4 | Apache-2.0 | OCR runtime |
| Tesseract.js Core | 5.0.0 | Apache-2.0 | OCR WebAssembly engine |
| OpenCV.js | 4.9.0 | Apache-2.0 | Smart Scan document-edge detection |
| PDFBox Android | 2.0.27.0 | Apache-2.0 | Native PDF parsing, text extraction and low-level page content processing (integration in progress) |

The bundle includes English and Hindi Tesseract language data. Google Identity/Drive authorization and hosted Office conversion remain network services because they require Google account access or a full Office rendering engine; they are not represented as offline features.

No GPL/AGPL component is added by this bundle. Keep the included upstream license texts with redistributed builds.
