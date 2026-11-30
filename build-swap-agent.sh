#!/usr/bin/env bash
set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
SWAP_AGENT_DIR="$SCRIPT_DIR/swap-agent"

if [ ! -d "$SWAP_AGENT_DIR" ]; then
    echo "ERROR: swap-agent project not found at $SWAP_AGENT_DIR"
    exit 1
fi

if [ -z "$ANDROID_HOME" ] && [ -z "$ANDROID_SDK_ROOT" ]; then
    echo "ERROR: ANDROID_HOME is not set. Set it to your Android SDK directory."
    exit 1
fi

resolve_java_home() {
    if command -v /usr/libexec/java_home >/dev/null 2>&1; then
        /usr/libexec/java_home -v 17 2>/dev/null \
            || /usr/libexec/java_home -v 21 2>/dev/null \
            || true
    fi
}

JAVA_HOME_CANDIDATE="$(resolve_java_home)"
if [ -z "$JAVA_HOME_CANDIDATE" ] || [ ! -d "$JAVA_HOME_CANDIDATE" ]; then
    echo "ERROR: No compatible JDK found (requires JDK 17 or 21)."
    exit 1
fi
export JAVA_HOME="$JAVA_HOME_CANDIDATE"
export PATH="$JAVA_HOME/bin:$PATH"

echo "=== Building swap-agent AAR (JAVA_HOME=$JAVA_HOME) ==="
"$SWAP_AGENT_DIR/gradlew" -p "$SWAP_AGENT_DIR" \
    :swap-agent-lib:publishReleasePublicationToMavenLocal

echo ""
echo "swap-agent published to ~/.m2 — lightning mode is ready."
echo "Run: kotlforge watch --lightning --project /path/to/your-app"
