#!/bin/bash
# ktcheck.sh <java_src_dir> – sprawdzenie typów Kotlin (błędy R pomijane)
cd "$1" && /home/claude/tools/kotlinc/bin/kotlinc -J-Xmx6g -nowarn -cp /home/claude/tools/android-platforms/android-34/android.jar:/tmp/stubs/libs.jar -d /tmp/ktout design 2>&1 | grep -E "error:" | grep -v "unresolved reference: R$" | sed 's/.*imudisplaypro\///'
echo "--- R-errors: $(cd "$1" && true)"
