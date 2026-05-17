#!/usr/bin/env bash
# Sync vendored auto-cli copy from an external source directory.
#
# Usage:
#   bash scripts/sync-auto-cli-bundle.sh                   # default: sibling ../auto-cli
#   bash scripts/sync-auto-cli-bundle.sh /path/to/auto-cli # custom source
#
# What it does:
#   - Wipes auto-cli-bundle/{commands,agents,skills,hooks,rules}
#   - Copies fresh content from the source repo
#   - Updates auto-cli-bundle/source-package.json (for version tracking)
#   - Copies LICENSE -> AUTO-CLI-LICENSE for attribution
#
# Does NOT auto-bump plugin version. Run this whenever upstream auto-cli changes.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
BUNDLE_DIR="$REPO_ROOT/auto-cli-bundle"

SOURCE_DIR="${1:-$REPO_ROOT/../auto-cli}"

if [ ! -d "$SOURCE_DIR" ]; then
    echo "ERROR: auto-cli source not found at: $SOURCE_DIR" >&2
    echo "Pass the path explicitly: bash scripts/sync-auto-cli-bundle.sh /path/to/auto-cli" >&2
    exit 1
fi

for required in commands agents skills hooks rules package.json LICENSE; do
    if [ ! -e "$SOURCE_DIR/$required" ]; then
        echo "ERROR: $SOURCE_DIR/$required is missing" >&2
        exit 1
    fi
done

echo "Syncing auto-cli from: $SOURCE_DIR"
echo "         into bundle: $BUNDLE_DIR"

mkdir -p "$BUNDLE_DIR"
for dir in commands agents skills hooks rules; do
    rm -rf "$BUNDLE_DIR/$dir"
    cp -r "$SOURCE_DIR/$dir" "$BUNDLE_DIR/$dir"
done

cp "$SOURCE_DIR/AGENTS.md" "$BUNDLE_DIR/AGENTS.md" 2>/dev/null || true
cp "$SOURCE_DIR/LICENSE" "$BUNDLE_DIR/AUTO-CLI-LICENSE"
cp "$SOURCE_DIR/package.json" "$BUNDLE_DIR/source-package.json"

SRC_VERSION=$(grep -oE '"version"\s*:\s*"[^"]+"' "$BUNDLE_DIR/source-package.json" | head -1 | sed -E 's/.*"([^"]+)"$/\1/')
echo "Synced auto-cli version: $SRC_VERSION"
echo "File count: $(find "$BUNDLE_DIR" -type f | wc -l)"
echo "Total size: $(du -sh "$BUNDLE_DIR" | cut -f1)"
echo "Done. Remember to commit auto-cli-bundle/ changes."
