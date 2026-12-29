#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
VENDOR="$ROOT/android/app/src/main/assets/vendor"
mkdir -p "$VENDOR/tesseract/lang-data"

fetch() {
  local url="$1" target="$2" min_bytes="$3"
  echo "Fetching $(basename "$target")"
  curl --fail --location --silent --show-error --retry 3 --retry-all-errors \
    --connect-timeout 20 --max-time 300 "$url" -o "$target"
  local size
  size="$(wc -c < "$target")"
  if [ "$size" -lt "$min_bytes" ]; then
    echo "Downloaded asset is unexpectedly small: $target ($size bytes)" >&2
    exit 1
  fi
}

# Main conversion engines (versions pinned to the versions already used by the app).
fetch "https://unpkg.com/pdf-lib@1.17.1/dist/pdf-lib.min.js" "$VENDOR/pdf-lib.min.js" 100000
fetch "https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.min.js" "$VENDOR/pdf.min.js" 100000
fetch "https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.worker.min.js" "$VENDOR/pdf.worker.min.js" 100000
fetch "https://unpkg.com/docx@8.5.0/build/index.umd.js" "$VENDOR/docx.umd.js" 100000
fetch "https://cdn.jsdelivr.net/npm/@pdfsmaller/pdf-encrypt@1.2.0/dist/pdf-encrypt.umd.js" "$VENDOR/pdf-encrypt.umd.js" 5000
fetch "https://cdnjs.cloudflare.com/ajax/libs/jspdf/2.5.1/jspdf.umd.min.js" "$VENDOR/jspdf.umd.min.js" 100000
fetch "https://cdnjs.cloudflare.com/ajax/libs/html2canvas/1.4.1/html2canvas.min.js" "$VENDOR/html2canvas.min.js" 50000
fetch "https://cdnjs.cloudflare.com/ajax/libs/mammoth/1.8.0/mammoth.browser.min.js" "$VENDOR/mammoth.browser.min.js" 30000
fetch "https://cdnjs.cloudflare.com/ajax/libs/xlsx/0.18.5/xlsx.full.min.js" "$VENDOR/xlsx.full.min.js" 300000
fetch "https://cdnjs.cloudflare.com/ajax/libs/tesseract.js/5.0.4/tesseract.min.js" "$VENDOR/tesseract.min.js" 50000

# Smart Scan automatic document-edge detection.
fetch "https://docs.opencv.org/4.9.0/opencv.js" "$VENDOR/opencv.js" 100000
fetch "https://docs.opencv.org/4.9.0/opencv_js.wasm" "$VENDOR/opencv_js.wasm" 1000000

# OCR worker, WebAssembly core, and offline English + Hindi language data.
fetch "https://cdn.jsdelivr.net/npm/tesseract.js@5.0.4/dist/worker.min.js" "$VENDOR/tesseract/worker.min.js" 10000
fetch "https://cdn.jsdelivr.net/npm/tesseract.js-core@5.0.0/tesseract-core-simd-lstm.wasm.js" "$VENDOR/tesseract/tesseract-core-simd-lstm.wasm.js" 10000
fetch "https://cdn.jsdelivr.net/npm/tesseract.js-core@5.0.0/tesseract-core-simd-lstm.wasm" "$VENDOR/tesseract/tesseract-core-simd-lstm.wasm" 1000000
fetch "https://tessdata.projectnaptha.com/4.0.0/eng.traineddata.gz" "$VENDOR/tesseract/lang-data/eng.traineddata.gz" 1000000
fetch "https://tessdata.projectnaptha.com/4.0.0/hin.traineddata.gz" "$VENDOR/tesseract/lang-data/hin.traineddata.gz" 1000000

echo "Offline vendor bundle ready:"
du -sh "$VENDOR"
find "$VENDOR" -type f -printf '%P %s bytes\n' | sort
