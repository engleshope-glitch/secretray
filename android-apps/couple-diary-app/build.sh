#!/bin/sh
# 작은 빌드 환경용: 캐시된 Gradle 홈·JDK 17·Android SDK 35, 데몬 없이 한 번에 하나씩.
#   ./build.sh assembleRelease
set -e
export JAVA_HOME=/workspace/.toolchain/jdk-17.0.21.1+2
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME=/workspace/.toolchain/sdk
export ANDROID_SDK_ROOT=/workspace/.toolchain/sdk
export GRADLE_USER_HOME=/workspace/tmp/gradle-home
export GRADLE_OPTS="-Dorg.gradle.jvmargs=-Xmx1024m -XX:MaxMetaspaceSize=512m -Xss1m -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -XX:CICompilerCount=2 -Dorg.gradle.vfs.watch=false"
exec ./gradlew --no-daemon --no-watch-fs --max-workers=1 \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Porg.gradle.parallel=false "$@"
