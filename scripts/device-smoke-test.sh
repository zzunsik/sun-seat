#!/usr/bin/env bash
# scripts/device-smoke.sh 자체 테스트(#225). 기기 없이 가짜 adb로 인자 해석과 흐름 시작 전 단계(설치·버전 확인)만 본다.
# 흐름 판정은 실기기·에뮬레이터에서만 확인한다(docs/device-smoke.md).
# 사용법: bash scripts/device-smoke-test.sh
set -uo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
script=${SMOKE_SCRIPT:-$root/scripts/device-smoke.sh}   # 다른 판을 시험할 때만 바꾼다
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# 가짜 adb. FAKE_INSTALL(ok|incompatible), FAKE_VERSION, FAKE_DEBUGGABLE(1이면 debug 빌드)로 응답을 바꾼다.
# 받은 명령은 $work/adb.log에 남긴다.
cat > "$work/adb" <<'EOF'
#!/usr/bin/env bash
echo "$*" >> "$FAKE_LOG"
[ "${1:-}" = devices ] && { printf 'List of devices attached\nFAKE01\tdevice\n'; exit 0; }
[ "${1:-}" = -s ] && shift 2
case "$*" in
  install*)
    if [ "${FAKE_INSTALL:-ok}" = incompatible ]; then
      echo "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.sunseat.app signatures do not match newer version; ignoring!]"; exit 1
    fi
    echo Success ;;
  "shell settings get system "*) echo 1 ;;
  "shell getprop ro.product.cpu.abilist") echo arm64-v8a ;;
  "shell getprop "*) echo "" ;;
  "shell pm path com.sunseat.app") echo package:/data/app/base.apk ;;
  "shell wm density") echo "Physical density: 420" ;;
  "shell dumpsys package com.sunseat.app")
    flags="HAS_CODE ALLOW_BACKUP"; [ "${FAKE_DEBUGGABLE:-0}" = 1 ] && flags="DEBUGGABLE HAS_CODE ALLOW_BACKUP"
    printf '    versionCode=200 minSdk=26 targetSdk=37\n    versionName=%s\n    flags=[ %s ]\n' "${FAKE_VERSION:-0.2.0-rc.1}" "$flags" ;;
  "shell dumpsys activity activities") echo "  topResumedActivity=ActivityRecord{1 u0 com.sunseat.app/.MainActivity t1}" ;;
esac
exit 0
EOF
chmod +x "$work/adb"
touch "$work/app.apk"

fails=0
# run <설명> <기대 종료 코드> <stderr에 있어야 할 글자(없으면 빈 값)> [환경 변수=값 ...] -- [인자 ...]
run() {
  local name=$1 want=$2 grep_for=$3; shift 3
  local envs=()
  while [ $# -gt 0 ] && [ "$1" != -- ]; do envs+=("$1"); shift; done
  shift
  : > "$work/adb.log"
  env ADB="$work/adb" FAKE_LOG="$work/adb.log" ANDROID_SERIAL= SMOKE_LOCK_DIR= SMOKE_OUT= ${envs[@]+"${envs[@]}"} \
    bash "$script" -o "$work/out" "$@" >"$work/stdout" 2>"$work/stderr"
  local got=$?
  if [ "$got" != "$want" ]; then
    echo "FAIL $name: 종료 코드 $got (기대 $want)"; sed 's/^/    /' "$work/stderr"; fails=$((fails + 1)); return
  fi
  if [ -n "$grep_for" ] && ! grep -qF -- "$grep_for" "$work/stderr"; then
    echo "FAIL $name: stderr에 '$grep_for' 없음"; sed 's/^/    /' "$work/stderr"; fails=$((fails + 1)); return
  fi
  echo "ok   $name"
}
# 가짜 adb가 받은 명령에 이 글자가 없어야 한다(기기를 조작하지 않았는지)
never_sent() {
  if grep -qF -- "$2" "$work/adb.log"; then echo "FAIL $1: 보내면 안 되는 명령 '$2'를 보냈다"; fails=$((fails + 1)); else echo "ok   $1"; fi
}

run "모르는 인자는 사용법 오류" 2 "알 수 없는 인자" -- --bogus
run "--flows에 숫자·쉼표 말고 다른 글자" 2 "--flows" -- --flows 1,a
run "--flows 없는 흐름 번호(9)" 2 "받은 값: 9" -- --flows 1,9
run "--flows 0" 2 "받은 값: 0" -- --flows 0
run "--flows 빈 값(흐름 0개로 통과하지 않게)" 2 "--flows" -- --flows ""
run "--expect-version 값 없음" 2 "--expect-version" -- --expect-version
run "--expect-version 빈 값" 2 "--expect-version" -- --expect-version ""

run "서명이 다른 빌드가 깔려 있으면 지우지 않고 안내 후 종료" 3 "서명이 다른 빌드" FAKE_INSTALL=incompatible -- --apk "$work/app.apk"
never_sent "설치 실패 때 앱을 지우지 않는다" "uninstall"
never_sent "설치 실패 때 흐름 입력을 보내지 않는다" "input tap"

run "설치된 버전이 기대와 다르면 흐름 전에 종료" 3 "기대한 값은 0.2.0-rc.2" -- --apk "$work/app.apk" --expect-version 0.2.0-rc.2
never_sent "버전이 다르면 앱을 실행하지 않는다" "am start"
# 가짜 기기의 시작 값은 1이다. 점검용 1.0으로 바꾼 뒤 끝날 때 1로 되돌려야 한다.
if [ "$(grep -F "settings put system font_scale" "$work/adb.log" | tail -1)" = "-s FAKE01 shell settings put system font_scale 1" ]; then
  echo "ok   버전이 달라 끝나도 글자 크기를 시작 값으로 되돌린다"
else echo "FAIL 설정 복원: 마지막 font_scale 변경이 시작 값(1)이 아니다"; fails=$((fails + 1)); fi

run "릴리스 전 점검에 debug 빌드가 깔려 있으면 흐름 전에 종료" 3 "debug 빌드다" FAKE_DEBUGGABLE=1 -- --expect-version 0.2.0-rc.1
never_sent "debug 빌드면 앱을 실행하지 않는다" "am start"

# 버전이 맞으면 흐름 단계로 넘어간다. 가짜 adb는 화면 덤프를 주지 않으므로 흐름은 실패(1)하지만 앞 단계 통과와 머리 줄을 본다.
run "버전이 맞으면 흐름을 시작한다" 1 "" -- --apk "$work/app.apk" --expect-version 0.2.0-rc.1 --flows 8
if grep -qF "앱: 0.2.0-rc.1 (versionCode 200, release 빌드)" "$work/stdout"; then echo "ok   머리 줄에 release 빌드와 버전을 적는다"
else echo "FAIL 머리 줄: release 빌드 표시 없음"; sed 's/^/    /' "$work/stdout" | head -5; fails=$((fails + 1)); fi

run "debug 빌드 표시" 1 "" FAKE_DEBUGGABLE=1 FAKE_VERSION=0.2.0 -- --flows 8
if grep -qF "앱: 0.2.0 (versionCode 200, debug 빌드)" "$work/stdout"; then echo "ok   머리 줄에 debug 빌드를 적는다"
else echo "FAIL 머리 줄: debug 빌드 표시 없음"; sed 's/^/    /' "$work/stdout" | head -5; fails=$((fails + 1)); fi

if [ "$fails" = 0 ]; then echo "device-smoke 자체 테스트 통과"; else echo "device-smoke 자체 테스트 실패 $fails건"; exit 1; fi
