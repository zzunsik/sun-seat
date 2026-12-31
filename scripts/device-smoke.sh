#!/usr/bin/env bash
# 연결된 기기에서 주요 화면 흐름과 전환을 adb + uiautomator로 점검한다(#169).
# 사용법·판정 기준은 docs/device-smoke.md. 로컬 전용이며 CI에서 돌리지 않는다.
#
# 사용법: scripts/device-smoke.sh [-s <serial>] [--apk <apk>] [--expect-version <이름>] [--flows 1,2,...] [--lock-dir <dir>] [-o <dir>] [--no-capture]
#   -s <serial>       기기 시리얼(없으면 ANDROID_SERIAL, 둘 다 없으면 연결된 기기가 하나일 때 그 기기)
#   --apk <apk>       점검 전에 이 APK(debug, 또는 릴리스 전 점검의 로컬 release, scripts/local-release-apk.sh)를 덮어 설치한다(없으면 설치된 앱을 쓴다)
#   --expect-version <이름>  릴리스 전 점검용. 설치(--apk) 뒤 앱이 이 versionName의 release 빌드가 아니면 흐름을 돌리지 않고 끝낸다(예: 0.2.0)
#   --flows <목록>    돌릴 흐름 번호(쉼표). 기본 1~8 전체
#   --lock-dir <dir>  공용 기기 잠금 폴더(SMOKE_LOCK_DIR). 시작할 때 만들고 끝나면 지운다. 이미 있으면 기기를 건드리지 않고 끝낸다
#   -o <dir>          결과 폴더(SMOKE_OUT). 기본 ${TMPDIR:-/tmp}/sun-seat-device-smoke/<시각>. 저장소 안에 두지 않는다
#   --no-capture      실패한 흐름의 화면 캡처를 남기지 않는다
# 환경 변수: ADB(adb 경로), ANDROID_SERIAL, SMOKE_LOCK_DIR, SMOKE_OUT, SMOKE_FORCE_3D=1(에뮬레이터에서도 흐름 6·7 실행)
#
# 종료 코드: 0 모든 흐름 통과(건너뜀 포함), 1 실패한 흐름 있음, 2 사용법 오류, 3 기기를 쓸 수 없음(잠금 사용 중·연결 없음·잠금 화면·설치 실패·앱 버전 다름), 4 입력하려는데 다른 앱이 앞에 있거나 앞 앱을 확인하지 못해 멈춤(공용 기기)
#
# 기기에 하는 일: 앱 강제 종료·실행, 탭·끌기·뒤로 가기, 글자 크기(font_scale)·회전(accelerometer_rotation, user_rotation)
# 임시 변경. 바꾼 설정은 끝날 때(실패·중단 포함) 원래 값으로 되돌린다. adb connect/disconnect/kill-server는 쓰지 않는다.
# 검색어는 공개 장소(서울역 → 강남역)만 쓴다. 앱의 최근 장소 목록에 이 두 곳이 남는다.
set -uo pipefail
[ "${BASH_VERSINFO[0]:-0}" -ge 4 ] || { echo "bash 4 이상이 필요하다(macOS 기본 /bin/bash 3.2는 안 된다. brew install bash)" >&2; exit 2; }
# #251: awk·grep·sed가 사용자 로캘을 따르지 않게 한다. macOS awk는 문자열 ==를 로캘 정렬 규칙으로 비교해
# en_US.UTF-8에서 "출발"과 "도착"을 같다고 본다. C 로캘은 바이트로 비교하고, 한글은 바이트 그대로 읽고 쓴다.
export LC_ALL=C
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'   # Git Bash가 /sdcard 같은 기기 경로를 Windows 경로로 바꾸지 않게 한다

PKG=com.sunseat.app
ACTIVITY=com.sunseat.app/.MainActivity
ORIGIN_QUERY='Seoul Station'      # adb input text는 한글을 못 넣는다. 카카오 검색이 영문 이름으로 찾는다
ORIGIN_PICK='^서울역$'
DEST_QUERY='Gangnam Station'
DEST_PICK='^강남역( |$)'

serial=${ANDROID_SERIAL:-}
apk=""
expect_version=""
flows="1,2,3,4,5,6,7,8"
lock_dir=${SMOKE_LOCK_DIR:-}
out=${SMOKE_OUT:-}
capture=1

usage() { sed -n '4,12p' "$0" >&2; exit 2; }
while [ $# -gt 0 ]; do
  case $1 in
    -s) serial=${2:-}; shift 2 ;;
    --apk) apk=${2:-}; shift 2 ;;
    --expect-version) expect_version=${2:-}; [ -n "$expect_version" ] || { echo "--expect-version에 versionName을 준다(예: 0.2.0)" >&2; exit 2; }; shift 2 ;;
    --flows) flows=${2:-}; shift 2 ;;
    --lock-dir) lock_dir=${2:-}; shift 2 ;;
    -o) out=${2:-}; shift 2 ;;
    --no-capture) capture=0; shift ;;
    -h|--help) usage ;;
    *) echo "알 수 없는 인자: $1" >&2; usage ;;
  esac
done
# 흐름 번호는 1~8만 받는다. 빈 값이나 없는 번호로 흐름 0개가 돌아 통과(종료 코드 0)로 끝나지 않게 한다.
case ",$flows," in *[!0-9,]*|,,) echo "--flows는 1~8 숫자를 쉼표로 이은 값이다" >&2; exit 2 ;; esac
for f in ${flows//,/ }; do case $f in [1-8]) ;; *) echo "--flows는 1~8 숫자를 쉼표로 이은 값이다(받은 값: $f)" >&2; exit 2 ;; esac; done

# ---------- adb ----------
if [ -z "${ADB:-}" ]; then
  if command -v adb >/dev/null 2>&1; then ADB=adb
  else
    for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "${LOCALAPPDATA:-}/Android/Sdk" "$HOME/Android/Sdk" "$HOME/Library/Android/sdk"; do
      [ -n "$sdk" ] || continue
      for c in "$sdk/platform-tools/adb" "$sdk/platform-tools/adb.exe"; do [ -x "$c" ] && { ADB=$c; break 2; }; done
    done
  fi
fi
[ -n "${ADB:-}" ] || { echo "adb를 찾지 못했다. ADB 환경 변수로 경로를 준다" >&2; exit 3; }

devices=$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}')
if [ -z "$serial" ]; then
  n=$(printf '%s\n' "$devices" | grep -c . || true)
  [ "$n" = 1 ] || { echo "기기가 $n대 연결되어 있다. -s <serial>로 고른다" >&2; exit 3; }
  serial=$devices
fi
printf '%s\n' "$devices" | grep -qxF "$serial" || { echo "연결된 기기 목록에 지정한 기기가 없다(adb devices 확인)" >&2; exit 3; }
a() { "$ADB" -s "$serial" "$@"; }
# 공용 기기: 입력(누름·끌기·글자·키)을 보내기 전마다 앞에 있는 앱이 이 앱인지 본다. 다른 앱이 앞에 있거나 앞 앱을 읽지 못하면 입력 없이 멈춘다(종료 코드 4).
front_state() { # 이 앱이 앞이면 0, 다른 앱이 앞이면 1, 세 번 조회해도 앞 앱을 읽지 못하면 2. 조회가 비었을 때만 1초 뒤 다시 조회한다(#305 #313)
  local look line
  for look in 1 2 3; do
    [ $look = 1 ] || sleep 1
    line=$(sh_ dumpsys activity activities 2>/dev/null | grep 'topResumedActivity.*/')
    case "$line" in *"$PKG/"*) return 0 ;; ?*) return 1 ;; esac
  done
  return 2
}
front_or_exit() { # 이 앱이 앞에 있다고 읽었을 때만 돌아온다
  front_state
  case $? in
    0) return 0 ;;
    1) printf '다른 앱이 앞에 있어 입력을 보내지 않고 멈춘다(%s)\n' "$*" >&2 ;;
    *) printf '앞 앱을 확인하지 못해 입력을 보내지 않고 멈춘다(3번 조회해도 읽지 못함, %s)\n' "$*" >&2 ;;
  esac
  exit 4
}
sh_() {
  # 누른 채 이어지는 동작(motionevent)은 motion DOWN에서 한 번 보고, 시작할 때 화면 깨우기는 보지 않는다.
  if [ "${1:-}" = input ]; then
    case "$*" in
      "input motionevent "*|"input keyevent KEYCODE_WAKEUP") ;;
      *) front_or_exit "$*" ;;
    esac
  fi
  "$ADB" -s "$serial" shell "$@" | tr -d '\r'
}

# ---------- 결과 폴더 ----------
[ -n "$out" ] || out="${TMPDIR:-/tmp}/sun-seat-device-smoke/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$out" || { echo "결과 폴더를 만들 수 없다: $out" >&2; exit 2; }
if top=$(git rev-parse --show-toplevel 2>/dev/null) && [ -n "$top" ]; then
  case "$(cd "$out" && pwd -P)/" in "$(cd "$top" && pwd -P)/"*) echo "결과 폴더를 저장소 안에 두지 않는다(-o로 바깥 경로를 준다)" >&2; exit 2 ;; esac
fi
log() { printf '%s\n' "$*" | tee -a "$out/summary.txt"; }

# ---------- 잠금과 설정 복원 ----------
lock_taken=0
orig_font=""; orig_rot=""; orig_accel=""; settings_saved=0
restore() {
  if [ "$settings_saved" = 1 ]; then
    set_setting font_scale "$orig_font"
    set_setting accelerometer_rotation "$orig_accel"
    set_setting user_rotation "$orig_rot"
    local now; now="$(sh_ settings get system font_scale)/$(sh_ settings get system accelerometer_rotation)/$(sh_ settings get system user_rotation)"
    log "설정 복원: font_scale/accelerometer_rotation/user_rotation = $now (시작 값 $orig_font/$orig_accel/$orig_rot)"
    settings_saved=0
  fi
  if [ "$lock_taken" = 1 ]; then rm -rf "$lock_dir"; lock_taken=0; fi
}
set_setting() { # 이름 값. 시작할 때 값이 없었으면(null) 지운다
  if [ "$2" = null ] || [ -z "$2" ]; then sh_ settings delete system "$1" >/dev/null; else sh_ settings put system "$1" "$2"; fi
}
trap restore EXIT
trap 'exit 130' INT TERM

if [ -n "$lock_dir" ]; then
  if ! mkdir "$lock_dir" 2>/dev/null; then
    echo "기기 잠금이 사용 중이다(잠금 폴더가 이미 있다). 다른 사용자가 끝낸 뒤 다시 실행한다" >&2
    exit 3
  fi
  lock_taken=1
  printf 'device-smoke.sh (pid %s, %s)\n' "$$" "$(date '+%Y-%m-%d %H:%M:%S')" > "$lock_dir/owner.txt"
fi

# ---------- 기기 준비 ----------
sh_ input keyevent KEYCODE_WAKEUP
if sh_ dumpsys window | grep -q 'isKeyguardShowing=true'; then
  sh_ wm dismiss-keyguard >/dev/null 2>&1; sleep 1
  sh_ dumpsys window | grep -q 'isKeyguardShowing=true' && { echo "잠금 화면이 풀리지 않는다. 기기에서 직접 잠금을 푼 뒤 다시 실행한다" >&2; exit 3; }
fi
orig_font=$(sh_ settings get system font_scale)
orig_rot=$(sh_ settings get system user_rotation)
orig_accel=$(sh_ settings get system accelerometer_rotation)
settings_saved=1
set_setting font_scale 1.0
set_setting accelerometer_rotation 0
set_setting user_rotation 0

emulator=0
[ "$(sh_ getprop ro.kernel.qemu)" = 1 ] || [ "$(sh_ getprop ro.boot.qemu)" = 1 ] && emulator=1
if [ -n "$apk" ]; then
  [ -f "$apk" ] || { echo "APK가 없다: $apk" >&2; exit 2; }
  local_apk=$apk; command -v cygpath >/dev/null 2>&1 && local_apk=$(cygpath -m "$apk")
  abi=()
  # 카카오 지도 SDK는 arm 라이브러리만 있다. x86_64 에뮬레이터는 arm64 변환으로 설치해야 지도가 뜬다.
  sh_ getprop ro.product.cpu.abilist | grep -q arm64-v8a && abi=(--abi arm64-v8a)
  if ! a install -r "${abi[@]}" "$local_apk" >"$out/install.txt" 2>&1; then
    cat "$out/install.txt" >&2; echo "설치 실패" >&2
    # debug 빌드와 release 빌드는 서명이 달라 서로 덮어 설치되지 않는다. 지우면 저장한 설정·장소가 사라지므로 스크립트는 지우지 않는다.
    grep -q INSTALL_FAILED_UPDATE_INCOMPATIBLE "$out/install.txt" &&
      echo "기기에 서명이 다른 빌드(debug ↔ release)가 깔려 있다. 앱을 지워도 되는지 확인한 뒤 직접 지우고 다시 실행한다(docs/device-smoke.md \"릴리스 전 점검\")" >&2
    exit 3
  fi
fi
sh_ pm path "$PKG" | grep -q . || { echo "$PKG이 설치되어 있지 않다(--apk로 APK를 준다)" >&2; exit 3; }
pkg_info=$(sh_ dumpsys package "$PKG")
app_version=$(printf '%s\n' "$pkg_info" | awk -F= '/versionName=/ {print $2; exit}')
app_code=$(printf '%s\n' "$pkg_info" | grep -o 'versionCode=[0-9]*' | head -1 | cut -d= -f2)
app_build=release; printf '%s\n' "$pkg_info" | grep -q 'flags=\[.* DEBUGGABLE' && app_build=debug
if [ -n "$expect_version" ] && [ "$app_version" != "$expect_version" ]; then
  echo "설치된 앱 versionName이 ${app_version:-(없음)}이다. 기대한 값은 $expect_version 이다(--apk로 점검할 APK를 준다)" >&2
  exit 3
fi
if [ -n "$expect_version" ] && [ "$app_build" != release ]; then
  echo "설치된 앱이 debug 빌드다. 릴리스 전 점검은 scripts/local-release-apk.sh로 만든 release APK로 한다(--apk로 준다)" >&2
  exit 3
fi
density=$(sh_ wm density | awk -F': ' '/Override/ {o=$2} /Physical/ {p=$2} END {print (o!="" ? o : p)}')
dp() { echo $(( $1 * 160 / density )); }   # px → dp
px() { echo $(( $1 * density / 160 )); }   # dp → px

# ---------- 화면 읽기 ----------
screen_read() { grep -q '<hierarchy' "$out/screen.xml"; }   # 마지막 dump가 화면을 읽었는가
# dump: 화면 노드를 $out/screen.tsv(아이디 글자 설명 x1 y1 x2 y2 enabled 클래스 focused)로 만든다.
dump() {
  local i
  for i in 1 2 3 4 5 6; do
    sh_ rm -f /sdcard/sunseat-smoke.xml
    sh_ uiautomator dump /sdcard/sunseat-smoke.xml >/dev/null 2>&1
    a exec-out cat /sdcard/sunseat-smoke.xml > "$out/screen.xml" 2>/dev/null
    screen_read && break
    sleep 1
  done
  sh_ rm -f /sdcard/sunseat-smoke.xml
  sed 's/<node /\n<node /g' "$out/screen.xml" | awk -v OFS='\t' '
    function attr(n,   s) { if (match($0, " " n "=\"[^\"]*\"")) { s = substr($0, RSTART + length(n) + 3, RLENGTH - length(n) - 4)
        gsub(/&#10;/, " ", s); gsub(/&quot;/, "\"", s); gsub(/&lt;/, "<", s); gsub(/&gt;/, ">", s); gsub(/&amp;/, "\\&", s); gsub(/\t/, " ", s); return s } return "" }
    /^<node / { b = attr("bounds"); gsub(/[\[\]]/, " ", b); gsub(/,/, " ", b); split(b, p, " ")
      print attr("resource-id"), attr("text"), attr("content-desc"), p[1]+0, p[2]+0, p[3]+0, p[4]+0, attr("enabled"), attr("class"), attr("focused") }' > "$out/screen.tsv"
}
# 첫 번째로 맞는 노드의 "x1 y1 x2 y2". 열 1=아이디, 2=글자, 3=설명. 없으면 빈 줄과 실패.
find_node() { awk -F'\t' -v c="$1" -v re="$2" '$c ~ re { print $4, $5, $6, $7; f=1; exit } END { exit !f }' "$out/screen.tsv"; }
by_id() { find_node 1 "^$1\$"; }
by_text() { find_node 2 "$1"; }
has_id() { by_id "$1" >/dev/null; }
enabled_text() { awk -F'\t' -v re="$1" '$2 ~ re { e = $8 } END { exit e != "true" }' "$out/screen.tsv"; }
fmt() { set -- $1; [ $# = 4 ] && echo "[$1,$2][$3,$4]" || echo "(없음)"; }
center() { set -- $1; echo "$(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))"; }
tap() { set -- $1; sh_ input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); }
drag() { sh_ input touchscreen swipe "$1" "$2" "$3" "$4" "${5:-800}"; }   # 지도·시트는 600ms 이상 천천히 끈다
motion() { [ "$1" = DOWN ] && front_or_exit "motionevent DOWN"; sh_ input motionevent "$@" 2>&1 | grep -qiE "error|unknown|usage" && return 1; return 0; }   # 누른 채 움직이기(Android 11+)
alive() { sh_ pidof "$PKG" | grep -q .; }
# 지도 카메라 debug 로그(#168). 지금 떠 있는 앱 프로세스의 로그만 본다. 앞 실행(다른 빌드 포함)의 줄이 버퍼에 남아 있어도 섞이지 않는다. 공용 기기라 버퍼를 지우지 않는다.
app_log() { local pid; pid=$(sh_ pidof "$PKG" | awk '{print $1}'); [ -n "$pid" ] || return 0; "$ADB" -s "$serial" logcat -d --pid="$pid" -s SunSeatMapCamera:D 2>/dev/null | tr -d '\r'; }
# 지도 카메라 debug 로그의 마지막 줄(모드부터). 로그가 없으면 빈 문자열.
camera_line() { app_log | grep -o 'mode=.*' | tail -1; }
# 카메라 로그 한 줄에서 경로 외곽 상자와 표식 상자(px)만 꺼낸다.
footprints() { grep -o 'route=.*' <<<"$1"; }
# 후보 목록 지도의 맞춤인가(#304). 목록은 후보 전체(ALL_ROUTES)나 고른 경로(SELECTED_ROUTE)에 맞춘다. ENDPOINTS는 경로가 없을 때의 맞춤이다:
# 입력 화면의 지도, 또는 후보를 아직 받지 못한 목록. 후보가 그려지면 다시 맞춰지므로 비교에 쓰지 않는다.
list_fitted() { case "$1" in "mode=Fitted(ALL_ROUTES) "*|"mode=Fitted(SELECTED_ROUTE) "*) return 0 ;; esac; return 1; }
# #353: 정책이 요청한 카메라에 지도가 도착한 뒤의 줄인가. mode는 맞춤을 요청하는 순간 Fitted가 되지만 지도는 한동안 앞 카메라로 투영한다.
# 그동안 찍힌 줄(settled=false)의 발자국은 맞춤 전 값이고, 다음 줄이 몇 초 뒤에야 나올 수 있어 "2초 동안 그대로"만으로는 거르지 못한다.
settled() { case "$1" in *" settled=true "*) return 0 ;; esac; return 1; }
# #181: 목록의 지도 맞춤이 적용되고 카메라가 멈출 때까지 기다린다: 마지막 줄이 목록의 맞춤이고, 카메라가 도착했고(#353), 2초 뒤에도 같다.
# 그 줄을 fitted_line에 둔다. 시간(초) 안에 안 되면 1.
wait_fitted() {
  local end=$(( SECONDS + ${1:-20} )) prev="" cur
  fitted_line=""
  while [ $SECONDS -lt $end ]; do
    cur=$(camera_line)
    list_fitted "$cur" && settled "$cur" && [ "$cur" = "$prev" ] && { fitted_line=$cur; return 0; }
    prev=$cur; sleep 2
  done
  return 1
}
wait_id() { # 아이디 시간(초)
  local end=$(( SECONDS + ${2:-15} ))
  while [ $SECONDS -lt $end ]; do dump; has_id "$1" && return 0; alive || return 1; sleep 1; done
  return 1
}
wait_text() {
  local end=$(( SECONDS + ${2:-15} ))
  while [ $SECONDS -lt $end ]; do dump; by_text "$1" >/dev/null && return 0; alive || return 1; sleep 1; done
  return 1
}

# ---------- 결과 기록 ----------
declare -A result=()
current=""
want() { case ",$flows," in *",$1,"*) return 0 ;; esac; return 1; }
begin() { current=$1; log ""; log "== 흐름 $1: $2"; }
note() { log "   $*"; }
pass() { result[$current]=PASS; log "[PASS] 흐름 $current — $*"; }
skip() { result[$1]=SKIP; log "[SKIP] 흐름 $1 — $2"; }
fail() {
  result[$current]=FAIL; log "[FAIL] 흐름 $current — $*"
  cp "$out/screen.xml" "$out/flow$current-fail.xml" 2>/dev/null
  if ! alive; then sh_ logcat -d -b crash -t 80 > "$out/flow$current-crash.txt" 2>/dev/null; log "   앱 프로세스가 없다(종료됨). 크래시 로그: flow$current-crash.txt"; fi
  [ "$capture" = 1 ] && a exec-out screencap -p > "$out/flow$current-fail.png" 2>/dev/null
}
check() { # 조건(0/1) 설명
  if [ "$1" = 0 ]; then note "통과: $2"; else note "실패: $2"; failed_checks+=("$2"); fi
}
finish() { if [ ${#failed_checks[@]} = 0 ]; then pass "$1"; else fail "${failed_checks[*]}"; fi; failed_checks=(); }
failed_checks=()
lt() { [ "$1" -le "$2" ] && echo 0 || echo 1; }   # a ≤ b

# ---------- 공통 준비 ----------
# #300: 앱을 열 때 뜨는 바뀐 점 대화상자(#221)는 입력 화면을 가린다. 리소스 ID(whats_new_dialog)로 찾아 뒤로 가기로 닫고
# 결과에 한 줄 남긴다(릴리스 점검에서 대화상자가 떴다는 근거). 닫혔는지는 읽은 화면으로만 판단한다. 닫히지 않았거나 확인하지 못했으면
# input_problem에 남기고 실패한다. 닫힌 뒤의 덤프가 옛 화면일 수 있어, 뒤로 가기 한 번마다 화면을 세 번까지 읽고 그래도 남아 있을 때만
# 다시 보낸다(최대 3번). 이미 닫혔는데 또 보내면 입력 화면이 받아 앱이 뒤로 물러난다. 화면을 읽지 못했을 때도 다시 보내지 않는다.
# #302: 대화상자가 없는 화면이어도 앱이 앞에 없으면(종료되었거나 물러나 홈 화면을 읽음) 닫았다고 적지 않고 input_problem에 남긴다.
# #305: 앞 앱 조회가 비면 다시 조회하고, 끝내 읽지 못하면 앱이 앞에 없었다고 하지 않고 확인하지 못했다고 남긴다.
# 새 버전 알림(update_notice, #219)은 대화상자가 아니라 입력 화면 안의 한 줄이라 가리지 않는다. 처음 본 한 번만 적고 그대로 둔다.
notice_logged=0
start_dialog() { # 지금 화면(screen.tsv)을 본다. 대화상자를 닫았거나 없으면 0, 닫지 못했으면 1
  if [ "$notice_logged" = 0 ] && has_id update_notice; then
    log "   새 버전 알림(update_notice)이 입력 화면에 떠 있다. 대화상자가 아니라 그대로 둔다"; notice_logged=1
  fi
  has_id whats_new_dialog || return 0
  local back look
  for back in 1 2 3; do
    sh_ input keyevent KEYCODE_BACK
    for look in 1 2 3; do
      sleep 1; dump
      if screen_read && ! has_id whats_new_dialog; then
        front_state
        case $? in
          1) input_problem="바뀐 점 대화상자(whats_new_dialog)를 닫으려고 뒤로 가기를 보낸 뒤 앱이 앞에 없었다(종료되었거나 뒤로 물러남)"; return 1 ;;
          2) input_problem="바뀐 점 대화상자(whats_new_dialog)를 닫으려고 뒤로 가기를 보낸 뒤 앞 앱을 확인하지 못했다(3번 조회해도 읽지 못함)"; return 1 ;;
        esac
        log "   바뀐 점 대화상자(${app_version:-?})를 닫았다(whats_new_dialog, 앱을 열 때)"; return 0
      fi
    done
    screen_read || { input_problem="뒤로 가기를 보낸 뒤 화면을 읽지 못해 바뀐 점 대화상자(whats_new_dialog)가 닫혔는지 확인하지 못했다"; return 1; }
  done
  input_problem="바뀐 점 대화상자(whats_new_dialog)가 뒤로 가기 3번에도 닫히지 않고 남아 있었다"
  return 1
}
wait_ready() { # 아이디 시간(초). wait_id와 같되 시작 대화상자를 닫으며 기다린다
  local end=$(( SECONDS + $2 ))
  while [ $SECONDS -lt $end ]; do
    dump; start_dialog || return 1
    has_id "$1" && return 0; alive || return 1; sleep 1
  done
  return 1
}
launch() {
  sh_ am force-stop "$PKG"
  sh_ am start -n "$ACTIVITY" >/dev/null
  input_problem=""
  wait_ready input_map 30 && wait_ready journey_header 10
}
# 검색 칸(EditText)의 글자와 포커스. 칸이 없으면 실패.
search_box() { awk -F'\t' '$9 == "android.widget.EditText" { print $4, $5, $6, $7; f=1; exit } END { exit !f }' "$out/screen.tsv"; }
search_text() { awk -F'\t' '$9 == "android.widget.EditText" { print $2; exit }' "$out/screen.tsv"; }
search_focused() { awk -F'\t' '$9 == "android.widget.EditText" && $10 == "true" { f=1; exit } END { exit !f }' "$out/screen.tsv"; }
# #266: 기기에서 `input text`의 뒤쪽 글자가 칸에 닿지 않은 적이 있다(`Gang`, `Gangnam Stati`, 흐름 8). 칸에 포커스가 간 뒤
# 넣고, 칸의 글자를 읽어 검색어와 다르면 지우고 다시 넣는다(세 번까지). 끝내 다르면 input_problem에 넣으려던 글자와 들어간 글자를 남긴다.
input_problem=""
clear_search() { # 칸 글자 수: 끝으로 가서 그만큼(+2) 지운다
  local keys=(KEYCODE_MOVE_END) k
  for (( k = 0; k < $1 + 2; k++ )); do keys+=(KEYCODE_DEL); done
  sh_ input keyevent "${keys[@]}"
}
type_query() { # 검색어
  local try got="" prev i focused=1
  for i in 1 2 3 4 5; do dump; search_focused && break; [ $i = 2 ] && { local box; box=$(search_box) && tap "$box"; }; sleep 1; done
  search_box >/dev/null || { input_problem="검색 칸(EditText)이 화면에 없다"; return 1; }
  search_focused || { focused=0; note "검색 칸에 포커스가 가지 않은 채 넣는다"; }
  for try in 1 2 3; do
    dump; got=$(search_text)
    # 앞 검색어가 남아 있으면(장소를 바꾸는 검색은 지금 이름으로 열린다) 지운다
    if [ -n "$got" ]; then
      clear_search ${#got}; dump; got=$(search_text)
      [ -z "$got" ] || note "검색 칸을 다 지우지 못했다(남은 글자 '$got')"
    fi
    sh_ input text "${1// /%s}"
    # 칸 글자가 검색어와 같으면 끝. 다르면 두 번 잇달아 같은 글자를 읽을 때까지(늦게 반영되는 글자를 기다린다) 최대 5번 본다.
    prev=$'\n'
    for i in 1 2 3 4 5; do dump; got=$(search_text); [ "$got" = "$1" ] && return 0; [ "$got" = "$prev" ] && break; prev=$got; sleep 1; done
    note "검색어가 다르게 들어갔다($try번째): 넣으려던 글자 '$1', 들어간 글자 '$got'$([ $try -lt 3 ] && echo ' — 지우고 다시 넣는다')"
  done
  input_problem="넣으려던 글자 '$1', 들어간 글자 '$got'(3번 넣음$([ $focused = 0 ] && echo ', 검색 칸 포커스 없음'))"
  return 1
}
pick_place() { # 필드 라벨 검색어 고를 글자(정규식)
  local b
  input_problem=""
  # 바뀐 점 대화상자가 입력 화면보다 늦게 뜰 수 있다(#300). 칸을 누르기 전에 한 번 더 본다.
  dump; start_dialog || return 1
  b=$(awk -F'\t' -v l="$1" '$2 == l { print $4, $5, $6, $7; exit }' "$out/screen.tsv")
  [ -n "$b" ] || { input_problem="입력 화면에 '$1' 칸이 없다"; return 1; }
  tap "$b"; sleep 2
  type_query "$2" || return 1
  wait_text "$3" 20 || { input_problem="'$2' 검색 결과에 고를 장소가 없다"; return 1; }
  b=$(by_text "$3"); tap "$b"; sleep 2
}
to_list() { # 입력 → 서울역 → 강남역 후보 목록
  launch || return 1
  pick_place 출발 "$ORIGIN_QUERY" "$ORIGIN_PICK" || return 1
  pick_place 도착 "$DEST_QUERY" "$DEST_PICK" || return 1
  wait_id candidate_0 40
}
visible_cards() { # 화면 안에 48dp 이상 보이는 후보 카드 수
  awk -F'\t' -v min="$(px 48)" '$1 ~ /^candidate_[0-9]+$/ && $7 - $5 >= min { n++ } END { print n + 0 }' "$out/screen.tsv"
}
full_expanded() { # 시트가 완전 확장: 지도 띠가 없고 손잡이가 헤더 바로 아래
  local h s; h=$(by_id candidates_header) || return 1; s=$(by_id candidates_sheet_handle) || return 1
  set -- $h; local hb=$4; set -- $s
  [ $(( $2 - hb )) -le "$(px 8)" ] && { ! by_id candidate_map >/dev/null || map_band_px | grep -qx 0; }
}
map_band_px() { # 헤더 아래끝 ~ 손잡이 위끝 사이 지도 띠 높이
  local h s; h=$(by_id candidates_header) && s=$(by_id candidates_sheet_handle) || { echo 0; return; }
  set -- $h; local hb=$4; set -- $s; local v=$(( $2 - hb )); [ $v -lt 0 ] && v=0; echo $v
}
field_value() { # 여정 헤더에서 라벨(출발·도착) 다음에 오는 첫 글자 노드
  awk -F'\t' -v l="$1" 'f && $2 != "" { print $2; exit } $2 == l { f = 1 }' "$out/screen.tsv"
}
pick_card() { # 누를 카드 번호: 두 번째 카드가 있으면 그것(선택 변화가 보이게), 없으면 첫 번째
  if has_id candidate_time_1; then echo 1; else echo 0; fi
}

log "sun-seat 기기 점검 $(date '+%Y-%m-%d %H:%M')  기기: $(sh_ getprop ro.product.model) / Android $(sh_ getprop ro.build.version.release)$([ $emulator = 1 ] && echo ' (에뮬레이터)')  밀도 ${density}dpi"
log "앱: $app_version (versionCode $app_code, $app_build 빌드)  흐름: $flows"

# ---------- 흐름 1~5: 후보 목록 ----------
list_ok=1
if want 1 || want 2 || want 3 || want 4 || want 5; then
  if ! to_list; then
    list_ok=0; current=0; log "[FAIL] 준비 — 서울역 → 강남역 후보 목록에 들어가지 못했다${input_problem:+ ($input_problem)}"; cp "$out/screen.xml" "$out/setup-fail.xml" 2>/dev/null
    for f in 1 2 3 4 5; do want $f && result[$f]=FAIL; done
  fi
fi

if [ $list_ok = 1 ] && want 1; then
  begin 1 "목록 첫 진입: 헤더 아래끝 ≤ 손잡이 위끝, 지도 띠 높이 > 0"
  dump; h=$(by_id candidates_header); s=$(by_id candidates_sheet_handle); m=$(map_band_px)
  note "헤더 $(fmt "$h") 손잡이 $(fmt "$s") 지도 띠 ${m}px($(dp $m)dp)"
  if [ -n "$h" ] && [ -n "$s" ]; then
    set -- $h; hb=$4; set -- $s
    check "$(lt $hb $2)" "헤더 아래끝($hb) ≤ 손잡이 위끝($2)"
    check "$([ $m -gt 0 ] && echo 0 || echo 1)" "지도 띠 높이 > 0"
  else check 1 "헤더·손잡이 노드가 있다"; fi
  finish "헤더 $(fmt "$h"), 손잡이 $(fmt "$s"), 지도 띠 $(dp $m)dp"
fi

if [ $list_ok = 1 ] && want 3; then
  begin 3 "시트를 약 60dp 올렸다 내림(#148)"
  # #181: 목록에 막 들어온 직후에는 첫 맞춤(후보 개요)이 아직 끝나지 않았을 수 있다. 맞춤이 적용되고 카메라가 멈춘 뒤에 처음 발자국을 잰다.
  # #304: 그때까지 마지막 줄은 입력 화면의 맞춤일 수 있다. 기다려서 확인한 목록의 줄에서 잰다.
  f0=""; f1=""; fit_timeout=0
  if [ -n "$(camera_line)" ]; then
    if wait_fitted 20; then f0=$(footprints "$fitted_line"); else fit_timeout=1; fi
  fi
  dump; s0=$(by_id candidates_sheet_handle); m0=$(map_band_px)
  if [ -n "$s0" ]; then
    # 손을 떼지 않고 올린 채로 화면을 읽은 뒤 제자리로 내리고 뗀다(input motionevent). 떼고 다시 잡으면 시트가 걸림점으로 돌아가 버린다.
    read -r cx cy <<<"$(center "$s0")"; d=$(px 60)
    if motion DOWN "$cx" "$cy"; then
      for i in 1 2 3 4 5 6; do motion MOVE "$cx" $(( cy - d * i / 6 )); done
      dump; s1=$(by_id candidates_sheet_handle); m1=$(map_band_px); f1=$(footprints "$(camera_line)")
      for i in 5 4 3 2 1 0; do motion MOVE "$cx" $(( cy - d * i / 6 )); done
      motion UP "$cx" "$cy"
      note "올린 채 손잡이 $(fmt "$s1") 지도 띠 $(dp $m1)dp"
      set -- ${s1:-0 99999 0 0}; up=$(( cy - ($2 + $4) / 2 ))
      check "$(lt "$(px 20)" $up)" "누른 채 올리면 시트가 따라 올라간다($(dp $up)dp)"
    else
      note "이 기기는 input motionevent가 없어 올렸다 뗀 뒤 다시 내린다"
      drag "$cx" "$cy" "$cx" $(( cy - d )); sleep 1; dump; s1=$(by_id candidates_sheet_handle)
      read -r cx cy <<<"$(center "${s1:-$s0}")"; drag "$cx" "$cy" "$cx" $(( cy + d ))
    fi
    sleep 2; dump; s2=$(by_id candidates_sheet_handle); m2=$(map_band_px)
    note "처음 손잡이 $(fmt "$s0") 지도 띠 $(dp $m0)dp → 내린 뒤 $(fmt "$s2") 지도 띠 $(dp $m2)dp"
    set -- $s0; y0=$2; set -- ${s2:-0 99999 0 0}; y2=$2; diff=$(( y2 - y0 )); [ $diff -lt 0 ] && diff=$(( -diff ))
    check "$(lt $diff "$(px 8)")" "내린 뒤 손잡이 위치가 처음과 8dp 안(차이 $(dp $diff)dp)"
    check "$([ "$m2" -gt 0 ] && echo 0 || echo 1)" "지도 띠가 다시 보인다"
    alive; check $? "앱이 살아 있다"
    # #168: 시트만 움직이면 카메라도 지도 내용도 그대로다. debug 로그(보이는 영역·발자국 상자 px)의 마지막 줄을 전후로 비교한다.
    # 내린 뒤 값도 목록 지도의 줄이어야 한다(#304). 목록의 맞춤이 끝난 뒤라 목록 맞춤이 아닌 Fitted 줄이면 비교하지 않고 실패로 적는다.
    # 지도가 끌린 줄(UserMoved)은 목록 지도에서 나온 것이므로 그대로 비교한다(#148).
    c2=$(camera_line); f2=$(footprints "$c2"); c2_other=0
    case "$c2" in "mode=Fitted("*) list_fitted "$c2" || c2_other=1 ;; esac
    if [ "$fit_timeout" = 1 ]; then
      note "마지막 카메라 로그: [$c2]"
      check 1 "목록의 지도 맞춤이 20초 안에 끝나지 않아(mode=Fitted(ALL_ROUTES)나 Fitted(SELECTED_ROUTE)이고 settled=true인 줄이 2초 동안 그대로인 때가 없음) 지도 발자국을 비교하지 못했다"
    elif [ -n "$f0" ] && [ $c2_other = 1 ]; then
      note "마지막 카메라 로그: [$c2]"
      check 1 "내린 뒤 마지막 카메라 로그가 목록 지도의 것이 아니어서 지도 발자국을 비교하지 못했다"
    elif [ -n "$f0" ] && [ -n "$f2" ]; then
      note "지도 발자국 처음 [$f0] → 내린 뒤 [$f2]"
      check "$([ "$f0" = "$f2" ] && echo 0 || echo 1)" "시트를 올렸다 내려도 지도 표식 위치가 그대로다(#148)"
      # #353: 시트를 따라 움직였다가 제자리로 돌아온 지도는 전후 비교에 드러나지 않는다. 올린 채로 읽은 값도 본다.
      if [ -n "$f1" ]; then
        [ "$f0" = "$f1" ] || note "올린 채 지도 발자국 [$f1]"
        check "$([ "$f0" = "$f1" ] && echo 0 || echo 1)" "시트를 올린 동안에도 지도 표식 위치가 그대로다(#148)"
      fi
      if ! settled "$c2"; then
        note "마지막 카메라 로그: [$c2]"
        check 1 "시트를 내린 뒤 지도 카메라가 맞춘 자리에 있지 않다(settled=false). 시트만 움직였으면 카메라는 그대로여야 한다(#148)"
      fi
    else note "지도 카메라 debug 로그(SunSeatMapCamera)가 없어 지도 발자국은 비교하지 않았다(release 빌드이거나 지도를 쓸 수 없음)"; fi
  else check 1 "손잡이 노드가 있다"; fi
  finish "손잡이 $(fmt "$s0") → $(fmt "${s2:-}")"
fi

if [ $list_ok = 1 ] && { want 2 || want 4 || want 5; }; then
  begin 2 "손잡이로 끌어 완전 확장 → 카드 누름 → 미리보기 열림(#162)"
  card=""   # 손잡이가 없으면 카드를 고르지 못한 채 결과 줄까지 간다(#302)
  dump; s=$(by_id candidates_sheet_handle)
  if [ -n "$s" ]; then
    read -r cx cy <<<"$(center "$s")"
    drag "$cx" "$cy" "$cx" "$(px 40)" 900; sleep 2; dump
    full_expanded; check $? "끈 뒤 완전 확장(손잡이 $(fmt "$(by_id candidates_sheet_handle)"), 헤더 $(fmt "$(by_id candidates_header)"))"
    card=$(pick_card); t=$(by_id candidate_time_$card)
    if [ -n "$t" ]; then
      tap "$t"; wait_id candidates_preview_sheet 8
      p=$(by_id candidates_preview_sheet); [ -n "$p" ]; check $? "카드 $card 누름 뒤 미리보기 열림 $(fmt "$p")"
    else check 1 "누를 카드가 보인다"; fi
  else check 1 "손잡이 노드가 있다"; fi
  want 2 && finish "끌기 뒤 카드 $card 누름 → 미리보기 $(fmt "${p:-}")" || failed_checks=()
  flow2_ok=$([ -n "${p:-}" ] && echo 1 || echo 0)

  if want 4; then
    begin 4 "완전 확장에서 미리보기 열기 → 닫기 → 시트 완전 확장·선택 카드 보임(#145 #135)"
    if [ "$flow2_ok" = 1 ]; then
      sh_ input keyevent KEYCODE_BACK; wait_id candidate_list 8
      ! has_id candidates_preview_sheet; check $? "미리보기가 닫혔다"
      full_expanded; check $? "시트가 다시 완전 확장(손잡이 $(fmt "$(by_id candidates_sheet_handle)"))"
      c=$(by_id candidate_$card); check "$([ -n "$c" ] && set -- $c && [ $(( $4 - $2 )) -ge "$(px 48)" ] && echo 0 || echo 1)" "고른 카드 $card 이 보인다 $(fmt "$c")"
      has_id route_timeline_$card; check $? "고른 카드가 선택 상태로 펼쳐져 있다(route_timeline_$card)"
      finish "닫은 뒤 손잡이 $(fmt "$(by_id candidates_sheet_handle)"), 카드 $(fmt "$c")"
    else failed_checks=("흐름 2에서 미리보기를 열지 못했다"); finish ""; fi
  fi

  if want 5; then
    begin 5 "목록·미리보기에서 회전 → 카드 1장 이상 보임(#144)"
    dump; has_id candidates_preview_sheet && { sh_ input keyevent KEYCODE_BACK; sleep 2; }
    set_setting user_rotation 1; sleep 3; wait_id candidates_header 10
    n=$(visible_cards); check "$([ "$n" -ge 1 ] && echo 0 || echo 1)" "가로 목록에서 카드 ${n}장 보임"
    alive; check $? "회전 뒤 앱이 살아 있다"
    t=$(by_id candidate_time_$(pick_card))
    if [ -n "$t" ]; then
      tap "$t"; wait_id candidates_preview_sheet 8; p=$(by_id candidates_preview_sheet); [ -n "$p" ]; check $? "가로에서 미리보기 열림 $(fmt "$p")"
      set_setting user_rotation 0; sleep 3; wait_id candidates_header 10
      p=$(by_id candidates_preview_sheet); [ -n "$p" ]; check $? "미리보기에서 세로로 돌린 뒤 미리보기 유지 $(fmt "$p")"
      sh_ input keyevent KEYCODE_BACK; sleep 2; dump
      n2=$(visible_cards); check "$([ "$n2" -ge 1 ] && echo 0 || echo 1)" "세로 목록으로 돌아와 카드 ${n2}장 보임"
    else check 1 "가로 목록에서 누를 카드가 보인다"; set_setting user_rotation 0; sleep 2; fi
    finish "가로 목록 카드 ${n}장, 미리보기 회전 뒤 $(fmt "${p:-}"), 세로 복귀 카드 ${n2:-0}장"
  fi
fi

# ---------- 흐름 6~7: 햇빛 따라가기 ----------
if want 6 || want 7; then
  if [ $emulator = 1 ] && [ "${SMOKE_FORCE_3D:-0}" != 1 ]; then
    reason="에뮬레이터: 3D(Filament) 화면이 arm64 변환에서 종료되어 실기기에서만 본다(SMOKE_FORCE_3D=1로 강제)"
    want 6 && skip 6 "$reason"; want 7 && skip 7 "$reason"
  else
    sim_ok=0
    current=6
    if to_list; then
      card=$(pick_card); t=$(by_id candidate_time_$card)
      # 누를 카드가 없으면 이유를 남기고 흐름 6·7을 실패로 적는다(#305). 빈 좌표로 tap을 부르면 스크립트가 끝난다.
      if [ -z "$t" ]; then input_problem="후보 목록에서 누를 카드(candidate_time_$card)를 찾지 못했다"
      elif tap "$t"; wait_id preview_seat 8; then
        tap "$(by_id preview_seat)"
        # 결과의 햇빛 따라가기 진입 행(#226): 제목·보조 문구가 한 노드로 묶여 글자 대신 id로 찾는다.
        if wait_id result_simulation_entry 15; then
          set_setting font_scale 1.5; sleep 3
          wait_id result_simulation_entry 10 && tap "$(by_id result_simulation_entry)" && wait_id simulation_info_card 20 && sim_ok=1
        fi
      fi
    fi
    if want 6; then
      begin 6 "글자 1.5배 햇빛 따라가기: 정보 카드·조작 패널과 본문 글자 비겹침(#113 #155 #161)"
      if [ $sim_ok = 1 ]; then
        sleep 2; dump
        mp=$(by_id simulation_map); ic=$(by_id simulation_info_card); de=$(by_id simulation_details); co=$(by_id simulation_controls)
        note "지도 $(fmt "$mp") 정보 카드 $(fmt "$ic") 본문 $(fmt "$de") 조작 패널 $(fmt "$co")"
        if [ -n "$mp" ] && [ -n "$ic" ] && [ -n "$de" ] && [ -n "$co" ]; then
        set -- $mp; my2=$4; set -- $ic; iy1=$2; iy2=$4; set -- $de; dy1=$2; dy2=$4; set -- $co; cy1=$2; cy2=$4
        check "$(lt $iy2 $my2)" "정보 카드가 지도 안에 들어간다(카드 아래끝 $iy2 ≤ 지도 아래끝 $my2)"
        check "$(lt "$(px 48)" $(( my2 - iy2 )))" "정보 카드 아래로 지도가 48dp 이상 보인다($(dp $(( my2 - iy2 )))dp)"
        check "$(lt $dy2 $cy1)" "본문 아래끝($dy2) ≤ 조작 패널 위끝($cy1)"
        # 카드·패널 안에서 시작하는 글자가 그 부품 밖으로 넘치지 않고, 본문 글자가 패널 아래로 들어가지 않는다
        over=$(awk -F'\t' -v iy1=$iy1 -v iy2=$iy2 -v cy1=$cy1 -v cy2=$cy2 -v dy1=$dy1 -v dy2=$dy2 '
          $2 == "" { next }
          $5 >= iy1 && $5 < iy2 && $7 > iy2 { printf "정보카드[%d,%d] ", $5, $7 }
          $5 >= cy1 && $5 < cy2 && $7 > cy2 { printf "조작패널[%d,%d] ", $5, $7 }
          $5 >= dy1 && $5 < dy2 && $7 > cy1 && $7 <= cy2 + 1 && $5 < cy1 { printf "본문→패널[%d,%d] ", $5, $7 }' "$out/screen.tsv")
        check "$([ -z "$over" ] && echo 0 || echo 1)" "글자가 카드·패널 경계를 넘지 않는다${over:+ ($over)}"
        else check 1 "지도·정보 카드·본문·조작 패널 노드가 모두 있다"; fi
        finish "정보 카드 $(fmt "$ic"), 본문 $(fmt "$de"), 조작 패널 $(fmt "$co")"
      else failed_checks=("햇빛 따라가기 화면에 들어가지 못했다${input_problem:+ ($input_problem)}"); finish ""; fi
    fi
    set_setting font_scale "$orig_font"; sleep 2
    if want 7; then
      begin 7 "따라가기 끄기 → 따라가기 줄이 지도와 겹치지 않음(#122)"
      if [ $sim_ok = 1 ] && wait_id simulation_map 10; then
        mp=$(by_id simulation_map); read -r cx cy <<<"$(center "$mp")"
        drag "$cx" "$cy" $(( cx - $(px 80) )) $(( cy + $(px 40) )) 800
        if wait_id simulation_follow_row 8; then
          mp=$(by_id simulation_map); fr=$(by_id simulation_follow_row); de=$(by_id simulation_details)
          note "지도 $(fmt "$mp") 따라가기 줄 $(fmt "$fr") 본문 $(fmt "$de")"
          set -- ${mp:-0 0 0 0}; my2=$4; set -- $fr; fy1=$2; fy2=$4; set -- ${de:-0 99999 0 99999}; dy1=$2
          check "$(lt $my2 $fy1)" "지도 아래끝($my2) ≤ 따라가기 줄 위끝($fy1)"
          check "$(lt $fy2 $dy1)" "따라가기 줄 아래끝($fy2) ≤ 본문 위끝($dy1)"
          b=$(by_text '^따라가기$'); check "$([ -n "$b" ] && set -- $b && [ $2 -ge $fy1 ] && [ $4 -le $fy2 ] && echo 0 || echo 1)" "따라가기 버튼이 줄 안에 있다 $(fmt "$b")"
          [ -n "$b" ] && { tap "$b"; sleep 2; dump; ! has_id simulation_follow_row; check $? "따라가기를 누르면 줄이 사라진다"; }
        else check 1 "지도를 끈 뒤 따라가기 줄이 나타난다"; fi
        finish "지도 $(fmt "$mp"), 따라가기 줄 $(fmt "${fr:-}")"
      else failed_checks=("햇빛 따라가기 화면에 들어가지 못했다${input_problem:+ ($input_problem)}"); finish ""; fi
    fi
  fi
fi

# ---------- 흐름 8: 지도에서 위치 선택 ----------
if want 8; then
  begin 8 "지도에서 위치 선택 열기·선택(#85)"
  input_problem=""
  set_setting font_scale "$orig_font"; set_setting user_rotation 0
  if launch && pick_place 도착 "$DEST_QUERY" "$DEST_PICK" && wait_id journey_header 10; then
    dump; before=$(field_value 도착)
    b=$(awk -F'\t' '$2 == "도착" { print $4, $5, $6, $7; exit }' "$out/screen.tsv")
    # #313: 칸이 없으면 빈 좌표를 tap에 넘기지 않는다(set -u로 스크립트가 끝난다).
    if [ -z "$b" ]; then failed_checks=("도착지를 고른 뒤 입력 화면에서 '도착' 칸을 찾지 못했다")
    elif tap "$b"; wait_text '^지도에서 선택$' 8; then
      tap "$(by_text '^지도에서 선택$')"
      if wait_text '^도착지로 선택$' 15; then
        check 0 "지도 선택 화면이 열렸다"
        dump; mp=$(awk -F'\t' '$3 ~ / 지도\. 가운데 핀 위치: / { print $4, $5, $6, $7; exit }' "$out/screen.tsv")
        [ -n "$mp" ] || mp="0 $(px 200) $(sh_ wm size | awk -F'[ x]' '/size/ {w=$(NF-1)} END {print w}') $(px 500)"
        read -r cx cy <<<"$(center "$mp")"
        drag "$cx" "$cy" $(( cx + $(px 40) )) $(( cy + $(px 40) )) 800
        end=$(( SECONDS + 15 )); ok=1
        while [ $SECONDS -lt $end ]; do sleep 1; dump; enabled_text '^도착지로 선택$' && { ok=0; break; }; done
        check $ok "핀을 옮긴 뒤 선택 버튼이 켜진다"
        b=$(by_text '^도착지로 선택$'); [ -n "$b" ] && tap "$b"
        wait_id input_map 10; ! by_text '^도착지로 선택$' >/dev/null; check $? "선택하면 입력 화면으로 돌아온다"
        after=$(field_value 도착)
        check "$([ -n "$after" ] && [ "$after" != "장소 검색" ] && [ "$after" != "$before" ] && echo 0 || echo 1)" "도착지가 지도에서 고른 곳으로 바뀌었다(이름은 출력하지 않음)"
      else check 1 "지도 선택 화면이 열렸다"; fi
    else check 1 "검색 화면에 '지도에서 선택'이 보인다"; fi
  else check 1 "입력 화면에서 도착지(강남역)를 넣었다${input_problem:+ ($input_problem)}"; fi
  finish "지도 선택 열기 → 핀 이동 → 도착지로 선택"
fi

# ---------- 요약 ----------
log ""
log "결과 폴더: $out (로컬 전용. 덤프·캡처는 커밋하지 않는다. PR에는 아래 요약과 [PASS]/[FAIL] 줄만 붙인다)"
log ""
log "== 요약"
fails=0
for f in 1 2 3 4 5 6 7 8; do
  want $f || continue
  r=${result[$f]:-FAIL}; [ "$r" = FAIL ] && fails=$((fails + 1))
  log "흐름 $f: $r"
done
sh_ am force-stop "$PKG"
[ $fails = 0 ]
