#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
src=app/src/main/java/ahnu/timetable
mkdir -p build/check
javac -encoding UTF-8 -d build/check \
  "$src"/{AhnuCourseParser,Schedule,CourseCalendar,Portal,BellSchedule,Agenda,LocalTimetable,Planner,PendingIcs,ImportDate,ExportSelection,CalendarCollisionIndex}.java \
  tests/*Test.java
for suite in Parser Batch Portal Season Agenda Import LocalCopy Planner; do
  java -cp build/check "${suite}Test"
done
for suite in RefreshAndIcs RebaseEdits CalendarCollision ExportSelection ImportDate; do
  java -cp build/check "ahnu.timetable.${suite}Test"
done
python3 tests/replay_clock.py
if command -v node >/dev/null; then node tests/collect_frames_test.js; fi
AHNU_TEST_CLASSES="$PWD/build/check" python3 tests/collect_test.py
if [[ -n ${ANDROID_JSON_JAR:-} ]]; then
  python3 tests/check_updater_offline.py "$ANDROID_JSON_JAR" app/build/outputs/apk/debug/app-debug.apk
fi
