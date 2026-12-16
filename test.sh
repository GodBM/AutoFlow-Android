#!/bin/zsh
set -euo pipefail
root=${0:A:h}
jdk=${JAVA_HOME:-"/Applications/Android Studio.app/Contents/jbr/Contents/Home"}
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
src="$root/src/main/java/kr/bbm/foldflow"
"$jdk/bin/javac" --release 17 -encoding UTF-8 -d "$temp" "$src/UpdatePolicy.java" "$src/SimRole.java" "$src/Kit.java" "$src/SmartPolicy.java" "$src/ShortcutOptions.java" "$src/Billing.java" "$src/AutomationRule.java" "$src/ShortcutAccess.java" "$src/AppOpenPolicy.java" "$src/HomePolicy.java" "$src/MenuMotion.java" "$src/BackMotion.java" "$src/LibraryActions.java" "$src/ActionSearch.java" "$src/NoticeMotion.java" "$src/WidgetGrid.java" "$src/TrashPolicy.java" "$src/SimPolicy.java" \
    "$src/Workflow.java" "$src/Program.java" "$src/DeviceOption.java" "$src/RestorePolicy.java" "$src/EditHistory.java" "$src/Trigger.java" "$src/UsageHistory.java" "$src/NetworkUsage.java" "$root/tests/EngineTest.java"
"$jdk/bin/java" -cp "$temp" kr.bbm.foldflow.EngineTest
