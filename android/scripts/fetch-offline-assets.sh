#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
VENDOR="$ROOT/android/app/src/main/assets/vendor"
mkdir -p "$VENDOR/tesseract/lang-data" "$VENDOR/licenses"

fetch() {
  local url="$1" target="$2" min_bytes="$3"
  local size
  if [ -s "$target" ]; then
    size="$(wc -c < "$target")"
    if [ "$size" -ge "$min_bytes" ]; then
      echo "Using committed offline asset $(basename "$target") ($size bytes)"
      return
    fi
  fi
  echo "Fetching $(basename "$target")"
  curl --fail --location --silent --show-error --retry 3 --retry-all-errors \
    --connect-timeout 20 --max-time 300 "$url" -o "$target"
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
fetch "https://cdn.jsdelivr.net/npm/@techstark/opencv-js@4.9.0-release.3/dist/opencv.js" "$VENDOR/opencv.js" 1000000

# OCR worker, WebAssembly core, and offline English + Hindi language data.
fetch "https://cdn.jsdelivr.net/npm/tesseract.js@5.0.4/dist/worker.min.js" "$VENDOR/tesseract/worker.min.js" 10000
fetch "https://cdn.jsdelivr.net/npm/tesseract.js-core@5.0.0/tesseract-core-simd-lstm.wasm.js" "$VENDOR/tesseract/tesseract-core-simd-lstm.wasm.js" 10000
fetch "https://cdn.jsdelivr.net/npm/tesseract.js-core@5.0.0/tesseract-core-simd-lstm.wasm" "$VENDOR/tesseract/tesseract-core-simd-lstm.wasm" 1000000
fetch "https://tessdata.projectnaptha.com/4.0.0/eng.traineddata.gz" "$VENDOR/tesseract/lang-data/eng.traineddata.gz" 1000000
fetch "https://tessdata.projectnaptha.com/4.0.0/hin.traineddata.gz" "$VENDOR/tesseract/lang-data/hin.traineddata.gz" 1000000

# Preserve upstream notices alongside the redistributed binaries.
fetch "https://raw.githubusercontent.com/Hopding/pdf-lib/v1.17.1/LICENSE.md" "$VENDOR/licenses/pdf-lib-MIT.txt" 500
fetch "https://raw.githubusercontent.com/mozilla/pdf.js/v3.11.174/LICENSE" "$VENDOR/licenses/pdfjs-Apache-2.0.txt" 500
fetch "https://raw.githubusercontent.com/dolanmiu/docx/master/LICENSE" "$VENDOR/licenses/docx-MIT.txt" 500
fetch "https://raw.githubusercontent.com/smither777/pdf-encrypt/main/LICENSE" "$VENDOR/licenses/pdf-encrypt-MIT.txt" 500
fetch "https://raw.githubusercontent.com/parallax/jsPDF/v2.5.1/LICENSE" "$VENDOR/licenses/jspdf-MIT.txt" 500
fetch "https://raw.githubusercontent.com/niklasvh/html2canvas/v1.4.1/LICENSE" "$VENDOR/licenses/html2canvas-MIT.txt" 500
fetch "https://raw.githubusercontent.com/mwilliamson/mammoth.js/master/LICENSE" "$VENDOR/licenses/mammoth-BSD-2-Clause.txt" 500
fetch "https://raw.githubusercontent.com/SheetJS/sheetjs/v0.18.5/LICENSE" "$VENDOR/licenses/sheetjs-Apache-2.0.txt" 500
fetch "https://raw.githubusercontent.com/naptha/tesseract.js/master/LICENSE.md" "$VENDOR/licenses/tesseract.js-Apache-2.0.txt" 500
fetch "https://raw.githubusercontent.com/naptha/tesseract.js-core/master/LICENSE" "$VENDOR/licenses/tesseract-core-Apache-2.0.txt" 500
fetch "https://raw.githubusercontent.com/opencv/opencv/4.9.0/LICENSE" "$VENDOR/licenses/opencv-Apache-2.0.txt" 500

echo "Offline vendor bundle ready:"
du -sh "$VENDOR"
find "$VENDOR" -type f -printf '%P %s bytes\n' | sort
