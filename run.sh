#!/usr/bin/env bash
#
# Start this project with JDK 17 without changing the system default JDK.
# Usage:
#   ./run.sh            # start the app
#   ./run.sh --check    # only print the JDK / Maven versions that would be used
#
set -euo pipefail

cd "$(dirname "$0")"

is_java17() {
    [ -n "${1:-}" ] && [ -x "$1/bin/java" ] && "$1/bin/java" -version 2>&1 | grep -q 'version "17\.'
}

find_java17() {
    if is_java17 "${JAVA_HOME_17:-}"; then
        echo "$JAVA_HOME_17"
        return 0
    fi
    if is_java17 "${JAVA_HOME:-}"; then
        echo "$JAVA_HOME"
        return 0
    fi
    if [ -x /usr/libexec/java_home ]; then
        local mac_home
        mac_home="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
        if is_java17 "$mac_home"; then
            echo "$mac_home"
            return 0
        fi
    fi
    local candidate
    for candidate in \
        "$HOME/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home" \
        "/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home" \
        "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
        "/usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home" \
        "$HOME"/.sdkman/candidates/java/17*/; do
        if is_java17 "$candidate"; then
            echo "$candidate"
            return 0
        fi
    done
    return 1
}

JAVA17_HOME="$(find_java17 || true)"
if [ -z "$JAVA17_HOME" ]; then
    cat >&2 <<'MSG'
未找到 JDK 17。安装方式（不会改变系统默认 JDK）：
  brew install --cask temurin@17
安装后重新运行：./run.sh
MSG
    exit 1
fi

export JAVA_HOME="$JAVA17_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

echo "使用 JDK: $JAVA_HOME"
java -version 2>&1 | head -1

if [ -x "./mvnw" ]; then
    MAVEN="./mvnw"
elif command -v mvn >/dev/null 2>&1; then
    MAVEN="mvn"
else
    echo "未找到 Maven，请执行：brew install maven" >&2
    exit 1
fi

if [ "${1:-}" = "--check" ]; then
    echo
    "$MAVEN" -v
    exit 0
fi

echo
exec "$MAVEN" spring-boot:run "$@"
