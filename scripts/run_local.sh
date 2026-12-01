#!/usr/bin/env bash
# Compile and run the tests without Maven, using the JUnit/Mockito jars from the OS packages
# (apt install junit5 libmockito-java). CI uses `mvn verify` with the versions pinned in pom.xml.
set -euo pipefail
cd "$(dirname "$0")/.."
J=/usr/share/java
CP=$(ls $J/junit-platform-console-standalone.jar $J/mockito-core.jar $J/byte-buddy.jar $J/byte-buddy-agent.jar $J/objenesis.jar $J/junit-jupiter-api.jar $J/junit-jupiter-params.jar $J/junit-jupiter-engine.jar $J/junit-platform-commons.jar $J/junit-platform-engine.jar $J/opentest4j.jar $J/apiguardian-api.jar | tr '\n' ':')
OUT=target/local
rm -rf "$OUT" && mkdir -p "$OUT/main" "$OUT/test"
javac --release 17 -Xlint:all -Werror -d "$OUT/main" src/main/java/pl/sn77mrk/ledger/*.java
javac --release 17 -Xlint:all,-processing,-path -Werror -cp "$OUT/main:$CP" -d "$OUT/test" src/test/java/pl/sn77mrk/ledger/*.java
java -Dnet.bytebuddy.experimental=true -jar $J/junit-platform-console-standalone.jar \
  --class-path "$OUT/main:$OUT/test:$CP" --scan-class-path "$OUT/test" --disable-banner --details=summary
