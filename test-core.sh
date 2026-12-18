#!/usr/bin/env bash
set -euo pipefail
project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
cd "$project_dir"
model_dir="app/src/main/java/edu/hitsz"
mkdir -p tests/build
model_sources=()
for package_name in aircraft bullet strategy observer prop basic; do
    for source_file in "$model_dir/$package_name/"*.java; do model_sources+=("$source_file"); done
done
for class_name in Main Difficulty ImageManager SoundPlayer Game GameMode Loadout BattleStats Career BattleEffect DailyTask CampaignRating; do
    model_sources+=("$model_dir/application/$class_name.java")
done
jdk_bin="${JAVA_HOME:+$JAVA_HOME/bin/}"
"${jdk_bin}javac" -encoding UTF-8 -d tests/build "${model_sources[@]}" tests/CoreGameTest.java
"${jdk_bin}java" -cp tests/build CoreGameTest
