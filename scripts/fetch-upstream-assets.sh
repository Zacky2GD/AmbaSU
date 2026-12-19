#!/usr/bin/env bash
# Fetch the prebuilt kernel assets (kernelsu.ko modules, busybox, ksuinit,
# waitsys, bootctl) that ksud embeds, from the pinned KernelSU-Next commit.
# These binaries live upstream and are not stored in this repo.
set -euo pipefail

UPSTREAM_REPO="https://github.com/KernelSU-Next/KernelSU-Next.git"
UPSTREAM_COMMIT="b810f4c6e78bbde8fba7a5f5d2d9c609634092ab"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP" 2>/dev/null || true' EXIT

echo "Fetching KernelSU-Next @ $UPSTREAM_COMMIT ..."
git clone --filter=blob:none --no-checkout "$UPSTREAM_REPO" "$TMP/upstream"
git -C "$TMP/upstream" sparse-checkout init --cone
git -C "$TMP/upstream" sparse-checkout set userspace/ksud/bin
git -C "$TMP/upstream" checkout "$UPSTREAM_COMMIT"

mkdir -p "$ROOT/userspace/ksud/bin"
cp -r "$TMP/upstream/userspace/ksud/bin/." "$ROOT/userspace/ksud/bin/"
echo "Assets copied to userspace/ksud/bin:"
find "$ROOT/userspace/ksud/bin" -type f | sort
