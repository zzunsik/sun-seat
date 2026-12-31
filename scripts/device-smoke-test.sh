#!/usr/bin/env bash
# scripts/device-smoke.sh 자체 테스트(#225). 기기 없이 가짜 adb로 인자 해석, 흐름 시작 전 단계(설치·버전 확인), 준비 단계의 누름·검색어 입력(#251 #266), 앱을 열 때 뜨는 대화상자(#300), 실패했을 때 남는 줄(#302), 기기에서 읽은 값이 비었을 때(#305 #313), 흐름 3의 지도 발자국 비교(#304)를 본다.
# 그 밖의 흐름 통과 판정은 실기기·에뮬레이터에서만 확인한다(docs/device-smoke.md).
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
# 시작 대화상자(#300): FAKE_DIALOG_SCREEN(대화상자 화면 XML)을 주면 FAKE_DIALOG_AFTER(기본 1)번째 화면 덤프부터 그 화면을 준다.
# KEYCODE_BACK을 받으면 닫히고 다시 뜨지 않는다. FAKE_DIALOG_STUCK=1이면 닫히지 않는다.
# 대화상자가 없을 때 받은 KEYCODE_BACK은 실제 앱처럼 앱을 뒤로 물린다: 홈 화면이 앞에 오고 덤프에도 홈 화면만 나온다. 앱을 다시 열면 돌아온다.
# FAKE_DIALOG_STALE=<n>이면 닫힌 뒤에도 덤프 n번은 옛 대화상자 화면을 준다. FAKE_BLANK_AFTER_BACK=<n>이면 첫 KEYCODE_BACK 뒤 덤프 n번이
# 비어 있다(스크립트는 화면 한 번을 읽을 때 덤프를 6번까지 다시 뜬다). FAKE_PID를 주면 앱 프로세스가 있는 것으로 답한다(기본은 없음).
# FAKE_EXIT_ON_BACK=1이면 대화상자가 받은 KEYCODE_BACK에도 앱이 종료되어 홈 화면이 앞에 온다(#302).
# 앞 앱 조회(#305): FAKE_FRONT_EMPTY=<n>이면 처음 n번의 조회가 빈 값이고, FAKE_FRONT_OTHER=1이면 그 뒤 조회에 다른 앱이 나온다.
# 시작 대화상자를 주는 실행에서는 첫 KEYCODE_BACK 뒤의 조회부터 센다.
# FAKE_NO_DEST_AFTER_PICK=1이면 강남역(540 1550)을 고른 뒤의 화면 덤프에서 "도착" 글자 노드 줄을 뺀다(#313).
# 시트와 지도 카메라 로그(#304): 화면 덤프의 __HANDLE__은 손잡이 상자로 바뀌고, 누른 채 움직이면(motionevent) 손잡이가 그 높이를 따라간다.
# FAKE_CAMERA(파일)를 주면 logcat이 그 줄들을 준다. 줄 앞의 숫자는 몇 번째 logcat 조회부터 보이는지, up은 손을 뗀(motionevent UP) 뒤부터, held는 누른 채 움직이는 동안에만 보인다는 뜻이다.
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
  "shell am start "*) rm -f "$FAKE_FIELD.left" ;;
  "shell pidof "*) echo "${FAKE_PID:-}" ;;
  "shell dumpsys activity activities")
    if [ -z "${FAKE_DIALOG_SCREEN:-}" ] || [ -f "$FAKE_FIELD.back" ]; then
      asked=$(( $(cat "$FAKE_FIELD.front" 2>/dev/null || echo 0) + 1 )); echo "$asked" > "$FAKE_FIELD.front"
      [ "$asked" -le "${FAKE_FRONT_EMPTY:-0}" ] && exit 0
      [ "${FAKE_FRONT_OTHER:-0}" = 1 ] && { echo "  topResumedActivity=ActivityRecord{3 u0 com.example.other/.MainActivity t3}"; exit 0; }
    fi
    if [ -f "$FAKE_FIELD.left" ]; then echo "  topResumedActivity=ActivityRecord{2 u0 com.android.launcher3/.Launcher t2}"
    else echo "  topResumedActivity=ActivityRecord{1 u0 com.sunseat.app/.MainActivity t1}"; fi ;;
  "shell input tap "*) : > "$FAKE_FIELD"; [ "$*" = "shell input tap 540 1550" ] && : > "$FAKE_FIELD.picked" ;;
  "shell input motionevent "*) echo "$6" > "$FAKE_FIELD.sheet"; [ "$4" = UP ] && : > "$FAKE_FIELD.up" ;;
  "logcat "*SunSeatMapCamera*)
    [ -n "${FAKE_CAMERA:-}" ] || exit 0
    asked=$(( $(cat "$FAKE_FIELD.logcat" 2>/dev/null || echo 0) + 1 )); echo "$asked" > "$FAKE_FIELD.logcat"
    while read -r from line; do
      if [ "$from" = up ]; then [ -f "$FAKE_FIELD.up" ] || continue
      elif [ "$from" = held ]; then { [ -f "$FAKE_FIELD.sheet" ] && [ ! -f "$FAKE_FIELD.up" ]; } || continue
      elif [ "$asked" -lt "$from" ]; then continue; fi
      echo "12-27 10:00:00.000  4321  4321 D SunSeatMapCamera: $line"
    done < "$FAKE_CAMERA" ;;
  "shell input text "*)
    typed="$*"; typed=${typed#shell input text }; typed=${typed//%s/ }
    used=$(cat "$FAKE_FIELD.cut" 2>/dev/null || echo 0)
    if [ "$used" -lt "${FAKE_TRUNCATE:-0}" ]; then typed=${typed:0:4}; echo $((used + 1)) > "$FAKE_FIELD.cut"; fi
    printf '%s' "$(cat "$FAKE_FIELD")$typed" > "$FAKE_FIELD" ;;
  "shell input keyevent KEYCODE_BACK")
    dumps=$(cat "$FAKE_FIELD.dumps" 2>/dev/null || echo 0)
    [ -f "$FAKE_FIELD.back" ] || echo "$dumps" > "$FAKE_FIELD.back"
    if [ -n "${FAKE_DIALOG_SCREEN:-}" ] && [ "$dumps" -ge "${FAKE_DIALOG_AFTER:-1}" ] && [ ! -f "$FAKE_FIELD.closed" ]; then
      [ "${FAKE_DIALOG_STUCK:-0}" = 1 ] || echo "$dumps" > "$FAKE_FIELD.closed"
      [ "${FAKE_EXIT_ON_BACK:-0}" = 1 ] && : > "$FAKE_FIELD.left"
    else : > "$FAKE_FIELD.left"; fi ;;
  "shell input keyevent "*KEYCODE_DEL*)
    field=$(cat "$FAKE_FIELD"); for k in $*; do [ "$k" = KEYCODE_DEL ] && field=${field%?}; done
    printf '%s' "$field" > "$FAKE_FIELD" ;;
  "exec-out cat /sdcard/sunseat-smoke.xml")
    dumps=$(( $(cat "$FAKE_FIELD.dumps" 2>/dev/null || echo 0) + 1 )); echo "$dumps" > "$FAKE_FIELD.dumps"
    [ -f "$FAKE_FIELD.back" ] && [ $(( dumps - $(cat "$FAKE_FIELD.back") )) -le "${FAKE_BLANK_AFTER_BACK:-0}" ] && exit 0
    if [ -f "$FAKE_FIELD.left" ]; then
      echo '<hierarchy rotation="0"><node index="0" text="" resource-id="launcher" content-desc="" enabled="true" bounds="[0,0][1080,2400]" /></hierarchy>'; exit 0
    fi
    if [ -n "${FAKE_DIALOG_SCREEN:-}" ] && [ "$dumps" -ge "${FAKE_DIALOG_AFTER:-1}" ] &&
      { [ ! -f "$FAKE_FIELD.closed" ] || [ $(( dumps - $(cat "$FAKE_FIELD.closed") )) -le "${FAKE_DIALOG_STALE:-0}" ]; }; then
      cat "$FAKE_DIALOG_SCREEN"; exit 0
    fi
    [ -n "${FAKE_SCREEN:-}" ] || exit 0
    field=$(cat "$FAKE_FIELD"); sheet=$(cat "$FAKE_FIELD.sheet" 2>/dev/null || echo 1240)
    if [ "${FAKE_RESULTS_NEED_FULL:-0}" = 1 ] && [ "$field" != "Seoul Station" ] && [ "$field" != "Gangnam Station" ]; then
      grep -v data-result "$FAKE_SCREEN"
    elif [ "${FAKE_NO_DEST_AFTER_PICK:-0}" = 1 ] && [ -f "$FAKE_FIELD.picked" ]; then grep -v 'text="도착"' "$FAKE_SCREEN"
    else cat "$FAKE_SCREEN"; fi | sed "s/__TYPED__/$field/; s/__HANDLE__/[0,$((sheet - 40))][1080,$((sheet + 40))]/" ;;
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
  : > "$work/adb.log"; : > "$work/field"; rm -f "$work/field.cut" "$work/field.dumps" "$work/field.closed" "$work/field.back" "$work/field.left" "$work/field.front" "$work/field.sheet" "$work/field.up" "$work/field.logcat" "$work/field.picked"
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
# #300: 시작 대화상자가 없으면 지금과 같다. 뒤로 가기를 보내지 않고(입력 화면에서 보내면 앱이 닫힌다) 대화상자 줄도 없다.
if ! grep -qF KEYCODE_BACK "$work/adb.log" && ! grep -qF "대화상자" "$work/stdout"; then echo "ok   시작 대화상자가 없으면 뒤로 가기를 보내지 않고 대화상자 줄을 적지 않는다"
else echo "FAIL 시작 대화상자 없음: 뒤로 가기를 보냈거나 대화상자 줄을 적었다"; grep -F "대화상자" "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi

# #300: 바뀐 점이 있는 버전으로 올린 뒤 처음 열면 바뀐 점 대화상자(#221)가 입력 화면을 가린다. uiautomator는 앞에 뜬 대화상자 창만
# 읽으므로 그동안 input_map이 없다. 리소스 ID로 찾아 뒤로 가기로 닫고, 결과에 한 줄 남긴 뒤 준비를 이어 간다.
cat > "$work/whats-new.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node index="0" text="" resource-id="whats_new_dialog" content-desc="" enabled="true" bounds="[60,600][1020,1700]"><node index="0" text="0.2.0에서 바뀐 점" resource-id="" content-desc="" enabled="true" bounds="[120,660][960,740]" /><node index="1" text="닫기" resource-id="" class="android.widget.Button" content-desc="" enabled="true" bounds="[760,1560][960,1660]" /></node></hierarchy>
XML
backs() { grep -c 'input keyevent KEYCODE_BACK$' "$work/adb.log"; }
# 아래 대화상자 검사의 결과는 기다린 시간이 아니라 덤프 횟수로 정해지므로 sleep을 짧은 것으로 바꿔 돌린다.
mkdir "$work/fast"; printf '#!/bin/sh\nexec /bin/sleep 0.05\n' > "$work/fast/sleep"; chmod +x "$work/fast/sleep"
dialog_case() { # 설명 FAKE_DIALOG_AFTER
  run "시작 대화상자($1): 준비 단계를 지나 흐름 1까지 간다" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_DIALOG_SCREEN="$work/whats-new.xml" FAKE_DIALOG_AFTER="$2" -- --flows 1
  taps=$(grep -o 'input tap [0-9]* [0-9]*' "$work/adb.log" | cut -d' ' -f3,4 | paste -sd, -)
  if ! grep -qF "[FAIL] 준비" "$work/stdout" && [ "$taps" = "$want_taps" ]; then echo "ok   시작 대화상자($1): 닫은 뒤 서울역 → 강남역을 넣는다"
  else echo "FAIL 시작 대화상자($1): 누른 좌표 [$taps] (기대 [$want_taps]), 준비 줄:"; grep -F "준비" "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi
  if [ "$(grep -cF "바뀐 점 대화상자(0.2.0)를 닫았다" "$work/stdout")" = 1 ] && [ "$(backs)" = 1 ]; then echo "ok   시작 대화상자($1): 뒤로 가기 한 번으로 닫고 결과에 한 줄 남긴다"
  else echo "FAIL 시작 대화상자($1): 뒤로 가기 $(backs)번, 닫은 줄 $(grep -cF "바뀐 점 대화상자(0.2.0)를 닫았다" "$work/stdout")개(기대 1, 1)"; fails=$((fails + 1)); fi
}
dialog_case "앱을 열자마자" 1
# 입력 화면이 먼저 그려진 뒤 대화상자가 뜨는 경우: 입력 화면 덤프 두 번(input_map, journey_header) 뒤, 출발 칸을 누르기 전에 뜬다.
dialog_case "입력 화면 뒤에 늦게" 3

run "시작 대화상자가 닫히지 않으면 준비 실패" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_DIALOG_SCREEN="$work/whats-new.xml" FAKE_DIALOG_STUCK=1 -- --flows 1
if grep -F "[FAIL] 준비" "$work/stdout" | grep -qF "바뀐 점 대화상자(whats_new_dialog)가" && grep -F "[FAIL] 준비" "$work/stdout" | grep -qF "남아 있었다"; then
  echo "ok   시작 대화상자가 닫히지 않으면 준비 실패 줄에 대화상자가 남아 있었다고 적는다"
else echo "FAIL 시작 대화상자 닫기 실패: 준비 실패 줄에 대화상자 이유가 없다"; grep -F "[FAIL]" "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi
if [ "$(backs)" = 3 ] && ! grep -q 'input tap' "$work/adb.log" && ! grep -qF "를 닫았다" "$work/stdout"; then echo "ok   시작 대화상자가 닫히지 않으면 뒤로 가기 3번 뒤 칸을 누르지 않고 멈춘다"
else echo "FAIL 시작 대화상자 닫기 실패: 뒤로 가기 $(backs)번(기대 3), 누름 $(grep -c 'input tap' "$work/adb.log")번(기대 0)"; fails=$((fails + 1)); fi

# 뒤로 가기를 보낸 뒤의 덤프가 늦거나(닫혔는데 옛 대화상자 화면) 비어 있을 때(PR #301 검증 지적). 바로 다시 보낸 뒤로 가기는 입력 화면에
# 들어가 앱이 물러나고, 읽지 못한 화면을 닫힌 것으로 보면 릴리스 점검에 틀린 줄이 남는다.
reread_case() { # 설명 뒤로-가기-수 닫은-줄-수 준비-실패-이유(빈 값이면 준비 통과) [환경 변수=값 ...]
  local name=$1 want_backs=$2 want_closed=$3 reason=$4 closed line good=1; shift 4
  run "$name" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_DIALOG_SCREEN="$work/whats-new.xml" "$@" -- --flows 1
  taps=$(grep -o 'input tap [0-9]* [0-9]*' "$work/adb.log" | cut -d' ' -f3,4 | paste -sd, -)
  closed=$(grep -cF "바뀐 점 대화상자(0.2.0)를 닫았다" "$work/stdout"); line=$(grep -F "[FAIL] 준비" "$work/stdout")
  [ "$(backs)" = "$want_backs" ] && [ "$closed" = "$want_closed" ] || good=0
  if [ -z "$reason" ]; then [ -z "$line" ] && [ "$taps" = "$want_taps" ] || good=0
  else [ -z "$taps" ] || good=0; case "$line" in *"$reason"*) ;; *) good=0 ;; esac; fi
  if [ $good = 1 ]; then echo "ok   $name: 뒤로 가기 ${want_backs}번, 닫은 줄 ${want_closed}개, 준비 $([ -z "$reason" ] && echo 통과 || echo '실패 줄에 이유')"
  else
    echo "FAIL $name: 뒤로 가기 $(backs)번(기대 $want_backs), 닫은 줄 ${closed}개(기대 $want_closed), 누른 좌표 [$taps], 준비 실패 줄 [$line] (기대 [${reason:-없음}])"
    fails=$((fails + 1))
  fi
}
reread_case "닫힌 뒤 옛 덤프가 한 번 더 나온다" 1 1 "" FAKE_DIALOG_STALE=1
reread_case "닫힌 뒤 옛 덤프가 두 번 더 나온다" 1 1 "" FAKE_DIALOG_STALE=2
reread_case "늦게 뜬 대화상자가 닫힌 뒤 옛 덤프가 한 번 더 나온다" 1 1 "" FAKE_DIALOG_AFTER=3 FAKE_DIALOG_STALE=1
reread_case "닫힌 뒤 화면을 한 번 읽지 못한다" 1 1 "" FAKE_BLANK_AFTER_BACK=6 FAKE_PID=4321
reread_case "대화상자가 닫히지 않고 화면도 읽지 못한다" 1 0 "바뀐 점 대화상자(whats_new_dialog)가 닫혔는지 확인하지 못했다" FAKE_DIALOG_STUCK=1 FAKE_BLANK_AFTER_BACK=99
reread_case "대화상자가 닫히지 않고 화면을 한 번 읽지 못한다" 3 0 "바뀐 점 대화상자(whats_new_dialog)가 뒤로 가기 3번에도 닫히지 않고 남아 있었다" FAKE_DIALOG_STUCK=1 FAKE_BLANK_AFTER_BACK=6
# #302: 대화상자가 없는 화면을 읽었어도 앱이 앞에 없으면(홈 화면) 닫았다고 적지 않고, 준비 실패 줄에 앱이 앞에 없었다고 적는다.
reread_case "닫힌 뒤 옛 덤프가 계속 나와 다시 보낸 뒤로 가기에 앱이 물러난다" 2 0 "앱이 앞에 없었다" FAKE_DIALOG_STALE=99
reread_case "뒤로 가기 직후 앱이 종료되어 홈 화면이 나온다" 1 0 "앱이 앞에 없었다" FAKE_EXIT_ON_BACK=1
# #305: 앞 앱 조회가 비면 다시 조회한다. 끝내 읽지 못하면 앱이 앞에 없었다고 하지 않고 확인하지 못했다고 적는다.
reread_case "닫힌 뒤 앞 앱 조회가 한 번 빈다" 1 1 "" FAKE_FRONT_EMPTY=1
reread_case "닫힌 뒤 앞 앱 조회가 끝까지 빈다" 1 0 "앞 앱을 확인하지 못했다" FAKE_FRONT_EMPTY=99
if ! grep -qF "앱이 앞에 없었다" "$work/stdout"; then echo "ok   앞 앱 조회가 끝까지 비면 앱이 앞에 없었다고 적지 않는다"
else echo "FAIL 앞 앱 조회가 끝까지 빈다: 읽지 못했는데 앱이 앞에 없었다고 적었다"; fails=$((fails + 1)); fi
reread_case "닫힌 뒤 다른 앱이 앞에 있다" 1 0 "앱이 앞에 없었다" FAKE_FRONT_OTHER=1
reread_case "닫힌 뒤 앞 앱 조회가 한 번 비고 다음에 다른 앱이 나온다" 1 0 "앱이 앞에 없었다" FAKE_FRONT_EMPTY=1 FAKE_FRONT_OTHER=1
# 입력을 보내기 전 확인(#305 #313): 다른 앱이 앞에 있으면 바로, 앞 앱 조회가 비면 세 번까지 다시 조회한 뒤 누르지 않고 종료 코드 4로 멈춘다.
# 읽지 못한 것을 다른 앱이 앞에 있다고 적지 않는다. 이 앱이 앞에 있다고 읽은 때만 누른다.
front_asked() { # 설명 기대-조회-수
  local got; got=$(grep -c 'dumpsys activity activities$' "$work/adb.log")
  if [ "$got" = "$2" ]; then echo "ok   $1"; else echo "FAIL $1: 앞 앱 조회 ${got}번(기대 $2)"; fails=$((fails + 1)); fi
}
run "다른 앱이 앞에 있으면 입력 전에 멈춘다" 4 "다른 앱이 앞에 있어 입력을 보내지 않고 멈춘다" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_FRONT_OTHER=1 -- --flows 1
never_sent "다른 앱이 앞에 있으면 누르지 않는다" "input tap"
front_asked "다른 앱이 앞에 있으면 다시 조회하지 않고 바로 멈춘다" 1
run "입력 전 앞 앱 조회가 끝까지 비면 확인하지 못했다고 적고 멈춘다" 4 "앞 앱을 확인하지 못해 입력을 보내지 않고 멈춘다" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_FRONT_EMPTY=99 -- --flows 1
never_sent "입력 전 앞 앱 조회가 끝까지 비면 누르지 않는다" "input tap"
front_asked "입력 전 앞 앱 조회는 세 번까지 한다" 3
if ! grep -qF "다른 앱이 앞에 있어" "$work/stderr"; then echo "ok   입력 전 앞 앱을 읽지 못하면 다른 앱이 앞에 있다고 적지 않는다"
else echo "FAIL 입력 전 앞 앱 조회가 끝까지 빈다: 읽지 못했는데 다른 앱이 앞에 있다고 적었다"; fails=$((fails + 1)); fi
run "입력 전 앞 앱 조회가 한 번 비고 다음에 다른 앱이 나오면 멈춘다" 4 "다른 앱이 앞에 있어 입력을 보내지 않고 멈춘다" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_FRONT_EMPTY=1 FAKE_FRONT_OTHER=1 -- --flows 1
never_sent "입력 전 앞 앱 조회가 한 번 비고 다음에 다른 앱이 나오면 누르지 않는다" "input tap"
front_asked "입력 전 앞 앱 조회가 한 번 비면 다시 조회해 다른 앱을 읽는다" 2
run "입력 전 앞 앱 조회가 한 번 비고 다음에 이 앱이 나오면 이어 간다" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_FRONT_EMPTY=1 -- --flows 1
taps=$(grep -o 'input tap [0-9]* [0-9]*' "$work/adb.log" | cut -d' ' -f3,4 | paste -sd, -)
if [ "$taps" = "$want_taps" ]; then echo "ok   입력 전 앞 앱 조회가 한 번 비어도 다시 조회해 서울역 → 강남역을 넣는다"
else echo "FAIL 입력 전 앞 앱 조회가 한 번 빈다: 누른 좌표 [$taps] (기대 [$want_taps])"; fails=$((fails + 1)); fi
# 위 검사가 기대는 가짜 앱 확인: 옛 덤프가 끝없이 나와 닫힌 뒤에 다시 보낸 뒤로 가기는 입력 화면이 받는다. 앱이 물러나 준비가 실패해야 한다.
run "입력 화면이 뒤로 가기를 받는다" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" FAKE_DIALOG_SCREEN="$work/whats-new.xml" FAKE_DIALOG_STALE=99 -- --flows 1
if [ "$(backs)" = 2 ] && [ -f "$work/field.left" ] && grep -qF "[FAIL] 준비" "$work/stdout" && ! grep -q 'input tap' "$work/adb.log"; then echo "ok   입력 화면이 뒤로 가기를 받으면 앱이 물러나 준비가 실패한다"
else echo "FAIL 입력 화면이 받은 뒤로 가기: 뒤로 가기 $(backs)번(기대 2), 누름 $(grep -c 'input tap' "$work/adb.log")번(기대 0), 준비 줄:"; grep -F "준비" "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi

# #302: 시트 손잡이(candidates_sheet_handle)가 없는 화면(screen.xml)에서도 흐름 2가 스크립트를 중간에 끝내지 않고, 고른 흐름마다 결과 줄과 요약을 남긴다.
no_handle_case() { # 흐름 목록
  local f good=1
  run "손잡이가 없는 화면(--flows $1)" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" -- --flows "$1"
  for f in ${1//,/ }; do
    [ "$(grep -c "^\[FAIL\] 흐름 $f — ." "$work/stdout")" = 1 ] && grep -qxF "흐름 $f: FAIL" "$work/stdout" || good=0
  done
  grep -qxF "[FAIL] 흐름 2 — 손잡이 노드가 있다" "$work/stdout" || good=0
  grep -qF "unbound variable" "$work/stderr" && good=0
  if [ $good = 1 ]; then echo "ok   손잡이가 없는 화면(--flows $1): 흐름마다 실패 이유와 요약을 남긴다"
  else
    echo "FAIL 손잡이가 없는 화면(--flows $1): 결과 줄·요약이 빠졌거나 스크립트가 중간에 끝났다"
    grep -E '^(\[FAIL\]|흐름 )' "$work/stdout" | sed 's/^/    /'; sed 's/^/    stderr: /' "$work/stderr"; fails=$((fails + 1))
  fi
}
no_handle_case 2
no_handle_case 2,4,5

# #305: 후보 카드(candidate_0)는 있는데 시각 노드(candidate_time_<n>)가 없는 화면(screen.xml). 흐름 6·7은 누를 카드가 없다는 이유로 실패하고 흐름 8과 요약까지 간다.
run "카드 시각 노드가 없는 화면(--flows 6,7,8)" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/screen.xml" -- --flows 6,7,8
good=1
for f in 6 7; do grep "^\[FAIL\] 흐름 $f — " "$work/stdout" | grep -qF "누를 카드(candidate_time_0)를 찾지 못했다" || good=0; done
grep -qxF "[FAIL] 흐름 8 — 검색 화면에 '지도에서 선택'이 보인다" "$work/stdout" || good=0   # 가짜 화면에 없는 노드. 여기까지 왔으면 흐름 8이 돌았다
for f in 6 7 8; do grep -qxF "흐름 $f: FAIL" "$work/stdout" || good=0; done
grep -qF "unbound variable" "$work/stderr" && good=0
if [ $good = 1 ]; then echo "ok   카드 시각 노드가 없으면 흐름 6·7에 이유를 적고 흐름 8과 요약까지 간다"
else
  echo "FAIL 카드 시각 노드가 없는 화면: 흐름 6·7의 이유, 흐름 8, 요약 중 빠진 것이 있다"
  grep -E '^(\[FAIL\]|흐름 )' "$work/stdout" | sed 's/^/    /'; sed 's/^/    stderr: /' "$work/stderr"; fails=$((fails + 1))
fi
# 시각 노드가 있으면 지금처럼 그 노드를 누른다(그 뒤 화면은 가짜 화면에 없어 흐름 6은 실패한다).
sed 's#</hierarchy>#<node index="8" text="35분" resource-id="candidate_time_0" content-desc="" enabled="true" bounds="[0,1720][200,1780]" /></hierarchy>#' "$work/screen.xml" > "$work/card-time.xml"
run "카드 시각 노드가 있는 화면(--flows 6)" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/card-time.xml" -- --flows 6
if grep -q 'input tap 100 1750$' "$work/adb.log" && ! grep -qF "누를 카드" "$work/stdout"; then echo "ok   카드 시각 노드가 있으면 그 노드를 누른다"
else echo "FAIL 카드 시각 노드가 있는 화면: 시각 노드(100 1750)를 누르지 않았거나 누를 카드가 없다고 적었다"; fails=$((fails + 1)); fi

# #304: 흐름 3은 후보 목록 지도의 맞춤(ALL_ROUTES, 카드를 골랐으면 SELECTED_ROUTE)이 끝난 뒤의 발자국을 처음 값으로 쓴다.
# 입력 화면에서 남은 맞춤(ENDPOINTS)을 처음 값으로 쓰면 앱이 정상이어도 실패한다. 줄 형식은 앱(NativeMap.logFootprints)과 같다.
sed 's#</hierarchy>#<node index="8" text="" resource-id="candidates_header" content-desc="" enabled="true" bounds="[0,0][1080,400]" /><node index="9" text="" resource-id="candidates_sheet_handle" content-desc="" enabled="true" bounds="__HANDLE__" /></hierarchy>#' "$work/screen.xml" > "$work/sheet.xml"
camera() { # 보이는 때 모드 발자국 카메라가-도착했는지(기본 true, #353)
  echo "$1 mode=$2 zoom=12 minZoom=6/6 view=1080x2000 visible=0,0,1080,800 settled=${4:-true} $3"
}
box_input="route=- marks=100,100,160,180;800,600,860,680"
box_list="route=200,150,880,650 marks=170,90,230,150;850,590,910,650"
box_moved="route=200,310,880,810 marks=170,250,230,310;850,750,910,810"
# 맞춤을 기다리는 20초 안에 로그를 몇 번 읽는지가 PC 속도에 달리지 않게, 스크립트의 시계(SECONDS)를 sleep이 준 초만큼만 가게 한다.
printf 'unset SECONDS; SECONDS=0\nsleep() { SECONDS=$((SECONDS + ${1%%%%.*})); }\n' > "$work/clock.sh"
map_case() { # 설명 PASS|FAIL 있어야-할-글자 없어야-할-글자(없으면 빈 값). 카메라 로그는 표준 입력으로 받는다(비면 로그 없음). 파이프로 주면 fails가 서브셸에서만 늘어난다
  local name=$1 want=$2 has=$3 hasnt=$4 good=1
  cat > "$work/camera"
  run "$name" "$([ "$want" = PASS ] && echo 0 || echo 1)" "" BASH_ENV="$work/clock.sh" FAKE_PID=4321 FAKE_SCREEN="$work/sheet.xml" FAKE_CAMERA="$work/camera" -- --flows 3
  grep -qxF "흐름 3: $want" "$work/stdout" && grep -qF -- "$has" "$work/stdout" || good=0
  [ -n "$hasnt" ] && grep -qF -- "$hasnt" "$work/stdout" && good=0
  if [ $good = 1 ]; then echo "ok   $name: 흐름 3 ${want}, 근거 줄이 맞다"
  else
    echo "FAIL $name: 기대 ${want}, 있어야 할 글자 [$has], 없어야 할 글자 [${hasnt}]"
    grep -E '지도 발자국|카메라 로그|^\[|^흐름 ' "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1))
  fi
}
same="지도 발자국 처음 [$box_list] → 내린 뒤 [$box_list]"
no_fit="목록의 지도 맞춤이 20초 안에 끝나지 않아"
map_case "입력 화면의 맞춤 뒤에 목록의 맞춤이 늦게 나온다" PASS "$same" "" \
  < <(camera 1 "Fitted(ENDPOINTS)" "$box_input"; camera 5 "Fitted(ALL_ROUTES)" "$box_list")
map_case "입력 화면의 맞춤 뒤에 고른 경로의 맞춤이 늦게 나온다" PASS "$same" "" \
  < <(camera 1 "Fitted(ENDPOINTS)" "$box_input"; camera 5 "Fitted(SELECTED_ROUTE)" "$box_list")
map_case "목록의 맞춤이 시간 안에 나오지 않는다" FAIL "$no_fit" "지도 발자국 처음" \
  < <(camera 1 "Fitted(ENDPOINTS)" "$box_input")
map_case "시트를 내린 뒤 목록 지도가 다시 맞춰졌다(#148)" FAIL "지도 발자국 처음 [$box_list] → 내린 뒤 [$box_moved]" "$no_fit" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_list"; camera up "Fitted(ALL_ROUTES)" "$box_moved")
map_case "시트를 끌 때 목록 지도가 함께 움직였다(#148)" FAIL "지도 발자국 처음 [$box_list] → 내린 뒤 [$box_moved]" "$no_fit" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_list"; camera up UserMoved "$box_moved")
map_case "내린 뒤 마지막 줄이 목록 지도의 맞춤이 아니다" FAIL "내린 뒤 마지막 카메라 로그가 목록 지도의 것이 아니어서" "지도 발자국 처음" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_list"; camera up "Fitted(ENDPOINTS)" "$box_list")
# #353: 앱이 맞춤을 요청한 뒤에도 지도는 한동안 앞 카메라로 투영한다(settled=false). 그 줄이 2초 넘게 그대로여도 처음 값으로 쓰지 않는다.
box_before="route=163,-817,11496,8835 marks=490,746,590,841;5162,6502,5262,6597"
map_case "맞춤 전 카메라로 잰 줄이 오래 남아 있다가 카메라가 도착한다" PASS "$same" "" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_before" false; camera 6 "Fitted(ALL_ROUTES)" "$box_list"; camera up "Fitted(ALL_ROUTES)" "$box_list")
map_case "카메라가 시간 안에 도착하지 않는다" FAIL "$no_fit" "지도 발자국 처음" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_before" false)
map_case "시트를 올린 동안 지도가 따라 움직였다가 돌아온다(#148)" FAIL "올린 채 지도 발자국 [$box_moved]" "$no_fit" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_list"; camera held "Fitted(ALL_ROUTES)" "$box_moved"; camera up "Fitted(ALL_ROUTES)" "$box_list")
map_case "시트를 내린 뒤 지도가 다시 맞춰지는 중이다(#148)" FAIL "내린 뒤 지도 카메라가 맞춘 자리에 있지 않다" "$no_fit" \
  < <(camera 1 "Fitted(ALL_ROUTES)" "$box_list"; camera up "Fitted(ALL_ROUTES)" "$box_list" false)
map_case "카메라 로그가 없다(release 빌드)" PASS "지도 발자국은 비교하지 않았다" "지도 발자국 처음" < /dev/null

# 새 버전 알림(#219)은 입력 화면 안의 한 줄이라 가리지 않는다. 닫지 않고(뒤로 가기 없음) 떠 있었다고 한 번만 적는다.
sed 's#</hierarchy>#<node index="9" text="새 버전 0.2.1이 나왔어요" resource-id="update_notice" content-desc="" enabled="true" bounds="[0,1200][1080,1260]" /></hierarchy>#' "$work/screen.xml" > "$work/notice.xml"
run "새 버전 알림이 떠 있어도 준비 단계를 지난다" 1 "" FAKE_SCREEN="$work/notice.xml" -- --flows 1
taps=$(grep -o 'input tap [0-9]* [0-9]*' "$work/adb.log" | cut -d' ' -f3,4 | paste -sd, -)
if [ "$taps" = "$want_taps" ] && [ "$(backs)" = 0 ] && [ "$(grep -cF "새 버전 알림(update_notice)" "$work/stdout")" = 1 ]; then
  echo "ok   새 버전 알림은 닫지 않고 한 번만 적는다"
else echo "FAIL 새 버전 알림: 누른 좌표 [$taps], 뒤로 가기 $(backs)번(기대 0), 알림 줄 $(grep -cF "새 버전 알림(update_notice)" "$work/stdout")개(기대 1)"; fails=$((fails + 1)); fi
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

# #313: 도착지를 고른 뒤의 입력 화면에 "도착" 칸이 없으면 빈 좌표를 누르다 끝나지 않고, 그 이유로 흐름 8을 실패로 적고 요약까지 간다.
run "흐름 8: 도착지를 고른 뒤 '도착' 칸이 없다" 1 "" PATH="$work/fast:$PATH" FAKE_SCREEN="$work/search.xml" FAKE_NO_DEST_AFTER_PICK=1 -- --flows 8
if [ -f "$work/field.picked" ] && grep -F '[FAIL] 흐름 8' "$work/stdout" | grep -qF "'도착' 칸을 찾지 못했다" && grep -qxF "흐름 8: FAIL" "$work/stdout" &&
  ! grep -qF "unbound variable" "$work/stderr"; then echo "ok   흐름 8: '도착' 칸이 없으면 이유를 적고 요약까지 간다"
else
  echo "FAIL 흐름 8 '도착' 칸 없음: 이유나 요약이 빠졌거나 스크립트가 중간에 끝났다"
  grep -E '^(\[FAIL\]|흐름 )' "$work/stdout" | sed 's/^/    /'; sed 's/^/    stderr: /' "$work/stderr"; fails=$((fails + 1))
fi
if [ "$(grep 'input tap' "$work/adb.log" | tail -1)" = "-s FAKE01 shell input tap 540 1550" ]; then echo "ok   흐름 8: '도착' 칸이 없으면 강남역을 고른 뒤 아무 곳도 누르지 않는다"
else echo "FAIL 흐름 8 '도착' 칸 없음: 마지막 누름이 강남역(540 1550)이 아니다"; fails=$((fails + 1)); fi

# 검색 칸에 포커스가 가지 않으면 칸을 한 번 누른 뒤 넣고, 포커스 없이 넣었다고 적는다.
sed 's/focused="true"/focused="false"/' "$work/search.xml" > "$work/search-unfocused.xml"
run "흐름 8: 검색 칸에 포커스가 없으면 칸을 누른 뒤 넣는다" 1 "" FAKE_SCREEN="$work/search-unfocused.xml" FAKE_RESULTS_NEED_FULL=1 -- --flows 8
if grep -q 'input tap 540 1250' "$work/adb.log" && grep -qF "검색 칸에 포커스가 가지 않은 채 넣는다" "$work/stdout" && ! grep -qF "도착지(강남역)를 넣었다" "$work/stdout"; then
  echo "ok   흐름 8: 포커스 없는 검색 칸을 눌러 보고, 포커스 없이 넣었다고 적는다"
else echo "FAIL 흐름 8 포커스: 칸 누름·포커스 없음 기록·검색어 입력 중 빠진 것이 있다"; grep -F '[FAIL]' "$work/stdout" | sed 's/^/    /'; fails=$((fails + 1)); fi

# #302: macOS 기본 bash 3.2는 UTF-8 로캘에서 중괄호 없는 변수 바로 뒤의 한글을 변수 이름으로 읽어 unbound variable로 끝난다.
# 실패했을 때만 지나는 줄이라 통과할 때는 드러나지 않고 CI(Linux)에서도 보이지 않으므로, 이 파일에 그런 줄이 없는지 글자로 본다(주석은 뺀다).
glued=$(LC_ALL=C grep -nE '\$[A-Za-z_][A-Za-z0-9_]*[^[:print:][:space:]]' "$root/scripts/device-smoke-test.sh" | grep -v '^[0-9]*: *#')
if [ -z "$glued" ]; then echo "ok   자체 테스트에 한글이 바로 붙은 중괄호 없는 변수가 없다"
else echo "FAIL 자체 테스트: 변수 바로 뒤에 한글이 온다(중괄호로 감싼다)"; printf '%s\n' "$glued" | cut -c1-160 | sed 's/^/    /'; fails=$((fails + 1)); fi

if [ "$fails" = 0 ]; then echo "device-smoke 자체 테스트 통과"; else echo "device-smoke 자체 테스트 실패 ${fails}건"; exit 1; fi
