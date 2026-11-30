#!/usr/bin/env bash
# 所有 Gradle 调用的公共环境。用 `source scripts/env.sh` 引入。
#
# 关于代理：本机 HTTP(S)_PROXY 默认指向本地代理端口，该端口连 dl.google.com
# 与 maven.google.com 均失败。构建所需的仓库走阿里云镜像直连最快（见 settings.gradle.kts），
# 因此这里统一清掉代理变量，否则 Gradle 自动下载 SDK 组件时会 SSL 握手失败。
#
# 关于 JDK：AGP 9.5 / Gradle 9.6 需要 JDK 17+，本机只装了 JDK 21（21.0.13），
# 没有 AGENTS.md 里写的 java-17 目录，这里用实际存在的 default-java。

export JAVA_HOME=/usr/lib/jvm/default-java
export ANDROID_HOME=/usr/lib/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

unset HTTP_PROXY HTTPS_PROXY ALL_PROXY http_proxy https_proxy all_proxy

# 本机签名（可选）：存在就带上，让 debug 包也用正式签名，能直接覆盖安装已有安装。
# 文件不在仓库里；CI 从 Secrets 注入同名变量。
if [ -z "${PULSE_KEYSTORE:-}" ]; then
    for candidate in "$HOME/.pulse-signing/pulse-signing-env.sh" "/home/debian/.pulse-signing/pulse-signing-env.sh"; do
        if [ -f "$candidate" ]; then
            # shellcheck disable=SC1090
            . "$candidate"
            break
        fi
    done
fi
