#!/usr/bin/env bash
# Opens the archives exported by InteropTest with independent desktop tools and compares every checksum.
set -euo pipefail

source=$(realpath "${1:?usage: verify-interop.sh <directory with SHA256SUMS>}")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failures=0
checked=0

verify() {
    local label=$1 archive=$2 sums=$3
    shift 3
    rm -rf "$work/out" && mkdir "$work/out"
    checked=$((checked + 1))
    if (cd "$work/out" && "$@" "$source/$archive") >"$work/log" 2>&1 &&
        (cd "$work/out" && sha256sum --check --strict "$sums") >>"$work/log" 2>&1 &&
        [ "$(find "$work/out" -type f | wc -l)" -eq "$(wc -l <"$sums")" ]; then
        echo "ok    $label  $archive"
    else
        echo "FAIL  $label  $archive"
        cat "$work/log"
        failures=$((failures + 1))
    fi
}

to_stdout() {
    local output=$1
    shift
    "$@" >"$output"
}

# Runs a tool on all parts of a split archive, whose name comes last.
joined() {
    cat "${!#}".* | "${@:1:$#-1}"
}

grep '  text.txt$' "$source/SHA256SUMS" >"$work/single"
sevenzip=$(command -v 7zz || command -v 7z)

for archive in "$source"/*.7z "$source"/*.zip; do
    verify 7-Zip "$(basename "$archive")" "$source/SHA256SUMS" "$sevenzip" x -pinterop-test
done
for name in deflate store encrypted-zip_crypto; do
    verify unzip "$name.zip" "$source/SHA256SUMS" unzip -P interop-test
done
for archive in "$source"/*.tar "$source"/*.tar.*; do
    gnu_tar=(tar)
    [[ $archive == *.lz4 ]] && gnu_tar=(tar --use-compress-program=lz4)
    verify "GNU tar" "$(basename "$archive")" "$source/SHA256SUMS" "${gnu_tar[@]}" -xf
    verify bsdtar "$(basename "$archive")" "$source/SHA256SUMS" bsdtar -xf
done
for tool in gz:gzip bz2:bzip2 xz:xz zst:zstd lz4:lz4; do
    verify "${tool#*:}" "text.txt.${tool%%:*}" "$work/single" to_stdout text.txt "${tool#*:}" -dc
done

split=$(dirname "$source")/interop-split
if [ -d "$split" ]; then
    source=$split
    grep '  random.bin$' "$source/SHA256SUMS" >"$work/single"
    for first in "$source"/*.001; do
        name=$(basename "$first")
        sums=$source/SHA256SUMS
        case $name in
        *.tar.*.001) verify "GNU tar" "${name%.001}" "$sums" joined tar -x --zstd -f - ;;
        *.xz.001) verify xz "${name%.001}" "$work/single" to_stdout random.bin joined xz -dc ;;
        *) verify 7-Zip "$name" "$sums" "$sevenzip" x -pinterop-test ;;
        esac
    done
fi

echo "$checked checks, $failures failed"
[ "$checked" -gt 0 ] && [ "$failures" -eq 0 ]
