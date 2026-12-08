#!/usr/bin/env bash
# scripts/device-smoke.sh 자체 테스트(#225). 기기 없이 가짜 adb로 인자 해석, 흐름 시작 전 단계(설치·버전 확인), 준비 단계의 누름·검색어 입력(#251 #266)을 본다.
# 흐름 판정은 실기기·에뮬레이터에서만 확인한다(docs/device-smoke.md).
# 사용법: bash scripts/device-smoke-test.sh
set -uo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
script=${SMOKE_SCRIPT:-$root/scripts/device-smoke.sh}   # 다른 판을 시험할 때만 바꾼다
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# 가짜 adb. FAKE_INSTALL(ok|incompatible), FAKE_VERSION, FAKE_DEBUGGABLE(1이면 debug 빌드), FAKE_SCREEN(화면 덤프 XML 파일)으로 응답을 바꾼다.
# 받은 명령은 $work/adb.log에 남긴다.
# 검색 칸(#266): `input text`로 받은 글자를 $FAKE_FIELD에 이어 적고, 화면 덤프의 __TYPED__를 그 글자로 바꾼다. 누름은 칸을 비우고
# (새 검색 화면), KEYCODE_DEL 하나가 한 글자를 지운다. FAKE_TRUNCATE=<n>이면 처음 n번의 `input text`는 앞 4글자만 들어간다(잘림 흉내).
# FAKE_RESULTS_NEED_FULL=1이면 칸 글자가 검색어 전체일 때만 data-result 줄(검색 결과)을 보여 준다.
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
    printf '    versionCode=200 minSdk=26 targetSdk=37\n    versionName=%s\n    flags=[ %s ]\n' "${FAKE_VERSION:-0.2.0}" "$flags" ;;
  "shell dumpsys activity activities") echo "  topResumedActivity=ActivityRecord{1 u0 com.sunseat.app/.MainActivity t1}" ;;
  "shell input tap "*) : > "$FAKE_FIELD" ;;
  "shell input text "*)
    typed="$*"; typed=${typed#shell input text }; typed=${typed//%s/ }
    used=$(cat "$FAKE_FIELD.cut" 2>/dev/null || echo 0)
    if [ "$used" -lt "${FAKE_TRUNCATE:-0}" ]; then typed=${typed:0:4}; echo $((used + 1)) > "$FAKE_FIELD.cut"; fi
    printf '%s' "$(cat "$FAKE_FIELD")$typed" > "$FAKE_FIELD" ;;
  "shell input keyevent "*KEYCODE_DEL*)
    field=$(cat "$FAKE_FIELD"); for k in $*; do [ "$k" = KEYCODE_DEL ] && field=${field%?}; done
    printf '%s' "$field" > "$FAKE_FIELD" ;;
  "exec-out cat /sdcard/sunseat-smoke.xml")
    [ -n "${FAKE_SCREEN:-}" ] || exit 0
    field=$(cat "$FAKE_FIELD")
    if [ "${FAKE_RESULTS_NEED_FULL:-0}" = 1 ] && [ "$field" != "Seoul Station" ] && [ "$field" != "Gangnam Station" ]; then
      grep -v data-result "$FAKE_SCREEN"
    else cat "$FAKE_SCREEN"; fi | sed "s/__TYPED__/$field/" ;;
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
  : > "$work/adb.log"; : > "$work/field"; rm -f "$work/field.cut"
  env ADB="$work/adb" FAKE_LOG="$work/adb.log" FAKE_FIELD="$work/field" ANDROID_SERIAL= SMOKE_LOCK_DIR= SMOKE_OUT= ${envs[@]+"${envs[@]}"} \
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

run "설치된 버전이 기대와 다르면 흐름 전에 종료" 3 "기대한 값은 0.2.1" -- --apk "$work/app.apk" --expect-version 0.2.1
never_sent "버전이 다르면 앱을 실행하지 않는다" "am start"
# 가짜 기기의 시작 값은 1이다. 점검용 1.0으로 바꾼 뒤 끝날 때 1로 되돌려야 한다.
if [ "$(grep -F "settings put system font_scale" "$work/adb.log" | tail -1)" = "-s FAKE01 shell settings put system font_scale 1" ]; then
  echo "ok   버전이 달라 끝나도 글자 크기를 시작 값으로 되돌린다"
else echo "FAIL 설정 복원: 마지막 font_scale 변경이 시작 값(1)이 아니다"; fails=$((fails + 1)); fi

run "릴리스 전 점검에 debug 빌드가 깔려 있으면 흐름 전에 종료" 3 "debug 빌드다" FAKE_DEBUGGABLE=1 -- --expect-version 0.2.0
never_sent "debug 빌드면 앱을 실행하지 않는다" "am start"

# 버전이 맞으면 흐름 단계로 넘어간다. 가짜 adb는 화면 덤프를 주지 않으므로 흐름은 실패(1)하지만 앞 단계 통과와 머리 줄을 본다.
run "버전이 맞으면 흐름을 시작한다" 1 "" -- --apk "$work/app.apk" --expect-version 0.2.0 --flows 8
if grep -qF "앱: 0.2.0 (versionCode 200, release 빌드)" "$work/stdout"; then echo "ok   머리 줄에 release 빌드와 버전을 적는다"
else echo "FAIL 머리 줄: release 빌드 표시 없음"; sed 's/^/    /' "$work/stdout" | head -5; fails=$((fails + 1)); fi

run "debug 빌드 표시" 1 "" FAKE_DEBUGGABLE=1 FAKE_VERSION=0.2.0 -- --flows 8
if grep -qF "앱: 0.2.0 (versionCode 200, debug 빌드)" "$work/stdout"; then echo "ok   머리 줄에 debug 빌드를 적는다"
else echo "FAIL 머리 줄: debug 빌드 표시 없음"; sed 's/^/    /' "$work/stdout" | head -5; fails=$((fails + 1)); fi

# #251: 준비 단계는 "출발" 칸에서 서울역을 고른 뒤 "도착" 칸을 눌러야 한다. macOS awk는 문자열 ==를 로캘 정렬 규칙으로
# 비교해 en_US.UTF-8에서 "출발"과 "도착"을 같다고 본다. 사용자 로캘과 상관없이 두 라벨을 구분하는지 누른 좌표로 본다.
cat > "$work/screen.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node index="0" text="" resource-id="input_map" content-desc="" enabled="true" bounds="[0,0][1080,800]" /><node index="1" text="" resource-id="journey_header" content-desc="" enabled="true" bounds="[0,800][1080,1200]" /><node index="2" text="출발" resource-id="" content-desc="" enabled="true" bounds="[0,800][1080,1000]" /><node index="3" text="도착" resource-id="" content-desc="" enabled="true" bounds="[0,1000][1080,1200]" /><node index="4" text="서울역" resource-id="" content-desc="" enabled="true" bounds="[0,1300][1080,1400]" /><node index="5" text="강남역 2호선" resource-id="" content-desc="" enabled="true" bounds="[0,1500][1080,1600]" /><node index="6" text="" resource-id="candidate_0" content-desc="" enabled="true" bounds="[0,1700][1080,1900]" /><node index="7" text="__TYPED__" resource-id="" class="android.widget.EditText" content-desc="" focused="true" enabled="true" bounds="[0,1200][1080,1300]" /></hierarchy>
XML
# 출발 칸(540 900) → 서울역(540 1350) → 도착 칸(540 1100) → 강남역(540 1550)
want_taps="540 900,540 1350,540 1100,540 1550"
for loc in en_US.UTF-8 ko_KR.UTF-8 C; do
  # 흐름 1 판정은 가짜 화면에 시트 노드가 없어 실패(1)한다. 여기서는 준비 단계에서 누른 칸만 본다.
  run "준비 단계($loc): 가짜 화면으로 흐름 1까지 간다" 1 "" FAKE_SCREEN="$work/screen.xml" LANG="$loc" LC_ALL="$loc" -- --flows 1
  taps=$(grep -o 'input tap [0-9]* [0-9]*' "$work/adb.log" | cut -d' ' -f3,4 | paste -sd, -)
  if [ "$taps" = "$want_taps" ]; then echo "ok   준비 단계($loc): 서울역을 고른 뒤 '출발'이 아닌 '도착' 칸을 누른다"
  else echo "FAIL 준비 단계($loc): 누른 좌표 [$taps] (기대 [$want_taps])"; fails=$((fails + 1)); fi
done
# 위 검사는 macOS awk에서만 고치기 전 판을 잡는다. Linux(CI)의 awk는 로캘과 상관없이 바이트로 비교해 그대로 통과하므로,
# 어느 OS에서든 LC_ALL=C 고정이 빠지면 실패하게 한다: 첫 awk 호출보다 앞에서 내보내야 한다.
lc_line=$(grep -n '^export LC_ALL=C$' "$script" | head -1 | cut -d: -f1)
awk_line=$(grep -n 'awk ' "$script" | grep -v '^[0-9]*:#' | head -1 | cut -d: -f1)
if [ -n "$lc_line" ] && [ -n "$awk_line" ] && [ "$lc_line" -lt "$awk_line" ]; then echo "ok   첫 awk 호출 앞에서 LC_ALL=C를 내보낸다"
else echo "FAIL LC_ALL=C 고정: 'export LC_ALL=C' 줄(${lc_line:-없음})이 첫 awk 호출(${awk_line:-없음})보다 앞에 없다"; fails=$((fails + 1)); fi

# #266: 흐름 8은 입력 화면에서 도착 칸에 검색어를 넣는다. 기기에서 `input text`의 뒤쪽 글자가 칸에 닿지 않아
# (`Gang`, `Gangnam Stati`) 강남역 후보가 나오지 않은 적이 있다. 넣은 뒤 칸의 글자를 읽어 다르면 지우고 다시 넣고,
# 끝내 다르면 넣으려던 글자와 들어간 글자를 실패 줄에 적는다. 가짜 화면은 칸 글자가 검색어 전체일 때만 후보를 보여 준다.
cat > "$work/search.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node index="0" text="" resource-id="input_map" content-desc="" enabled="true" bounds="[0,0][1080,800]" />
<node index="1" text="" resource-id="journey_header" content-desc="" enabled="true" bounds="[0,800][1080,1200]" />
<node index="2" text="출발" resource-id="" content-desc="" enabled="true" bounds="[0,800][1080,1000]" />
<node index="3" text="도착" resource-id="" content-desc="" enabled="true" bounds="[0,1000][1080,1200]" />
<node index="4" text="__TYPED__" resource-id="" class="android.widget.EditText" content-desc="" focused="true" enabled="true" bounds="[0,1200][1080,1300]" />
<node index="5" text="강남역 2호선" resource-id="" content-desc="data-result" enabled="true" bounds="[0,1500][1080,1600]" />
</hierarchy>
XML
inputs() { grep -c 'input text Gangnam%sStation' "$work/adb.log"; }
run "흐름 8: 도착 검색어가 한 번 잘리면 지우고 다시 넣는다" 1 "" FAKE_SCREEN="$work/search.xml" FAKE_RESULTS_NEED_FULL=1 FAKE_TRUNCATE=1 -- --flows 8
if [ "$(inputs)" = 2 ] && ! grep -qF "도착지(강남역)를 넣었다" "$work/stdout"; then echo "ok   흐름 8: 잘린 검색어를 다시 넣어 강남역을 고른다"
else echo "FAIL 흐름 8 다시 넣기: 검색어를 $(inputs)번 넣었다(기대 2), 실패 줄:"; grep -F '[FAIL]' "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi
if grep -qF "넣으려던 글자 'Gangnam Station', 들어간 글자 'Gang'" "$work/stdout"; then echo "ok   흐름 8: 다시 넣을 때 잘린 글자를 적는다"
else echo "FAIL 흐름 8 다시 넣기: 잘린 글자 기록 없음"; fails=$((fails + 1)); fi

run "흐름 8: 검색어가 계속 잘리면 넣으려던 글자와 들어간 글자를 실패 줄에 적는다" 1 "" FAKE_SCREEN="$work/search.xml" FAKE_RESULTS_NEED_FULL=1 FAKE_TRUNCATE=9 -- --flows 8
if grep -F '[FAIL] 흐름 8' "$work/stdout" | grep -qF "넣으려던 글자 'Gangnam Station', 들어간 글자 'Gang'"; then echo "ok   흐름 8: 실패 줄에 넣으려던 글자와 들어간 글자"
else echo "FAIL 흐름 8 실패 줄: 넣으려던·들어간 글자 없음"; grep -F '[FAIL]' "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi
if [ "$(inputs)" = 3 ]; then echo "ok   흐름 8: 다시 넣기는 세 번까지"
else echo "FAIL 흐름 8 다시 넣기 횟수: $(inputs)번(기대 3)"; fails=$((fails + 1)); fi

# 검색 칸에 포커스가 가지 않으면 칸을 한 번 누른 뒤 넣고, 포커스 없이 넣었다고 적는다.
sed 's/focused="true"/focused="false"/' "$work/search.xml" > "$work/search-unfocused.xml"
run "흐름 8: 검색 칸에 포커스가 없으면 칸을 누른 뒤 넣는다" 1 "" FAKE_SCREEN="$work/search-unfocused.xml" FAKE_RESULTS_NEED_FULL=1 -- --flows 8
if grep -q 'input tap 540 1250' "$work/adb.log" && grep -qF "검색 칸에 포커스가 가지 않은 채 넣는다" "$work/stdout" && ! grep -qF "도착지(강남역)를 넣었다" "$work/stdout"; then
  echo "ok   흐름 8: 포커스 없는 검색 칸을 눌러 보고, 포커스 없이 넣었다고 적는다"
else echo "FAIL 흐름 8 포커스: 칸 누름·포커스 없음 기록·검색어 입력 중 빠진 것이 있다"; grep -F '[FAIL]' "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi

if [ "$fails" = 0 ]; then echo "device-smoke 자체 테스트 통과"; else echo "device-smoke 자체 테스트 실패 $fails건"; exit 1; fi
