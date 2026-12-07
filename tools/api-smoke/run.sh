#!/usr/bin/env bash
# 本地冒烟：不启动 Minecraft 服务端、不连 MySQL，用 com.sun.net.httpserver 起假服务端打真实 HTTP。
# 覆盖：config.yml 的 api 段解析、鉴权、限流、路由、请求体上限、礼物目录 JSON。
# 需要：JDK 21 + python（拼 classpath 用）+ 已经 package 过一次（target/classes 存在）。
#
#   export JAVA_HOME="/c/Program Files/Zulu/zulu-21"
#   bash tools/api-smoke/run.sh                 # 用 src/main/resources/config.yml
#   bash tools/api-smoke/run.sh /path/to.yml    # 用自己的配置（api-key 会被 YZ_API_KEY 覆盖）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

: "${JAVA_HOME:=/c/Program Files/Zulu/zulu-21}"
if [ ! -x "$JAVA_HOME/bin/javac" ]; then
    echo "JAVA_HOME 不可用：$JAVA_HOME（需要 JDK 21，可用 export JAVA_HOME=... 覆盖）" >&2
    exit 1
fi
if [ ! -d target/classes ]; then
    echo "缺少 target/classes，先跑一次构建：" >&2
    echo "  mvn -o -B -DskipTests package" >&2
    exit 1
fi

CONFIG="${1:-src/main/resources/config.yml}"
BUILD="target/api-smoke"
mkdir -p "$BUILD"

# git-bash(MSYS) 会把命令行里带 ';' 的 classpath 拆坏，所以统一走 @argfile
python - "$BUILD" <<'PY'
import glob, os, sys
build = sys.argv[1]
home = os.path.expanduser("~")
patterns = [
    home + "/.m2/repository/io/papermc/paper/paper-api/*/paper-api-*.jar",
    home + "/.m2/repository/com/google/code/gson/gson/2.10.1/gson-2.10.1.jar",
    home + "/.m2/repository/com/google/guava/guava/*/guava-*-jre.jar",
    home + "/.m2/repository/org/yaml/snakeyaml/2.2/snakeyaml-2.2.jar",
    home + "/.m2/repository/net/kyori/*/4.17.0/*-4.17.0.jar",
    home + "/.m2/repository/net/kyori/examination-*/*/*.jar",
]
jars = []
for pattern in patterns:
    hits = sorted(glob.glob(pattern))
    if not hits:
        raise SystemExit("找不到依赖 jar：" + pattern + "（先在联网状态下 mvn package 一次，让依赖落进 ~/.m2）")
    # kyori 是「一组 jar」（adventure-api / key / examination / serializer...），全部加进来
    jars.extend(hits if "net/kyori" in pattern else [hits[-1]])
jars = sorted(set(jars))
cp = os.pathsep.join(["target/classes"] + [j.replace("\\", "/") for j in jars])
open(os.path.join(build, "cp.args"), "w", encoding="utf-8").write("-cp\n" + cp + "\n")
print("classpath: %d jars" % len(jars))
PY

"$JAVA_HOME/bin/javac" @"$BUILD/cp.args" -encoding UTF-8 -d "$BUILD" tools/api-smoke/ApiSmokeTest.java
python - "$BUILD" "$CONFIG" <<'PY'
import os, sys
build, config = sys.argv[1], sys.argv[2]
cp = open(os.path.join(build, "cp.args"), encoding="utf-8").read().split("\n")[1]
open(os.path.join(build, "run.args"), "w", encoding="utf-8").write(
    "-cp\n" + cp + os.pathsep + build + "\nApiSmokeTest\n" + config + "\n")
PY

exec "$JAVA_HOME/bin/java" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 @"$BUILD/run.args"
