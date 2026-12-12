#!/usr/bin/env bash
set -euo pipefail
shopt -s nullglob

version="${1:?version required}"
downloads="${2:?artifact directory required}"
output="${3:?output directory required}"
mkdir -p "$output"
for product in core comic; do
  variant="app${product^}"
  for abi in arm64-v8a armeabi-v7a universal; do
    files=("$downloads/$abi-apk-$variant-release/"*.apk)
    if [[ ${#files[@]} != 1 || ! -s "${files[0]:-}" ]]; then
      echo "Expected one $variant $abi APK" >&2
      exit 1
    fi
    cp "${files[0]}" "$output/legado-vox-$version-$product-$abi.apk"
  done
  mapping="$downloads/legado-vox.$variant.release.mapping/mapping.txt"
  test -s "$mapping"
  gzip -n -c "$mapping" > "$output/mapping-$product.txt.gz"
done
cd "$output"
sha256sum "legado-vox-$version-"*.apk mapping-*.txt.gz > SHA256SUMS.txt
