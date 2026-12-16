#!/bin/sh
# 게임 런처 빌드 러너: JDK 17 + Android SDK 35, 데몬 없이 한 번씩, 메모리 절약 설정.
set -e
export JAVA_HOME=/workspace/.toolchain/jdk-17.0.21.1+2
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME=/workspace/.toolchain/sdk
export ANDROID_SDK_ROOT=/workspace/.toolchain/sdk
export GRADLE_USER_HOME=/workspace/tmp/gradle-home
export GRADLE_OPTS="-Dorg.gradle.jvmargs=-Xmx1024m -XX:MaxMetaspaceSize=512m -Xss1m -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -XX:CICompilerCount=2 -XX:-UsePerfData -Dorg.gradle.vfs.watch=false"
cd "$(dirname "$0")/.."
exec ./gradlew --no-daemon --no-watch-fs --max-workers=1 \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Porg.gradle.parallel=false \
  "$@"
