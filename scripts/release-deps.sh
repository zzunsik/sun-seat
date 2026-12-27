#!/usr/bin/env bash
# 릴리스 빌드에 필요한 의존성을 서명 단계 전에 미리 받는다(#309, AGENTS.md "변경 불가 릴리스와 실패했을 때").
# 넘겨받은 Gradle 명령을 돌리고, 실패 원인이 네트워크일 때만 간격을 두고 다시 시도한다.
# 컴파일 오류, 없는 의존성(404), 체크섬 불일치를 포함해 네트워크로 분류하지 못한 실패는 바로 끝낸다.
#
#   scripts/release-deps.sh ./gradlew assembleRelease --no-build-cache --no-configuration-cache --no-daemon --console=plain
#
# 서명·키 값이 환경 변수에 있으면 명령을 돌리지 않고 실패한다. 이 단계에는 넘기지 않는다.
# 환경 변수: DEPS_WAITS(시도 사이 대기 초, 기본 "30 60 120 240" → 최대 5번 시도), DEPS_TOTAL_SECONDS(전체 상한, 기본 1500).
#   상한을 늘리면 release.yml build job의 timeout-minutes도 함께 본다.
# 종료 코드: 0 성공, 1 실패, 2 사용법 오류
set -euo pipefail

fail() { echo "::error::$*"; exit 1; }

[ $# -gt 0 ] || { echo "사용법: $0 <명령> [인자...]"; exit 2; }
for name in RELEASE_KEYSTORE_BASE64 RELEASE_STORE_FILE RELEASE_STORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD KAKAO_NATIVE_APP_KEY; do
  [ -z "${!name:-}" ] || fail "의존성 받기 단계에 $name 이 넘어왔습니다. release.yml의 이 단계와 job env에서 빼세요."
done

read -r -a waits <<< "${DEPS_WAITS-30 60 120 240}"
total=${DEPS_TOTAL_SECONDS:-1500}
max=$((${#waits[@]} + 1))
rerun='잠시 뒤 Actions에서 이 실행을 "Re-run all jobs"로 다시 돌리세요. 태그는 그대로 둡니다. 계속 실패하면 저장소 상태(카카오 https://devrepo.kakao.com, Google Maven, Maven Central)를 확인하세요(AGENTS.md "변경 불가 릴리스와 실패했을 때").'

log=$(mktemp)
trap 'rm -f "$log"' EXIT

# 로그가 네트워크 실패인지 본다. Gradle의 "What went wrong" 묶음이 모두 "내려받기 실패 + 연결 원인"이어야 한다.
# 다른 실패가 하나라도 섞이면 다시 해도 실패하므로 네트워크로 보지 않는다. 묶음 밖의 경고는 판단에 쓰지 않는다.
# 묶음 안에서는 Gradle이 원인을 적는 "> " 줄만 본다(컴파일 오류가 보여 주는 소스 줄의 주소·문구에 속지 않는다).
# 예외 둘: 앞의 연결 실패 때문에 건너뛴 묶음(Skipped due to earlier error)은 다른 묶음이 네트워크 실패일 때 함께 인정하고,
# Android SDK 구성 요소 설치 실패는 원인이 묶음 밖의 "preparing SDK package" 줄에 나오므로 그 줄을 본다.
# 묶음이 없으면 Gradle 배포판을 받는 래퍼(org.gradle.wrapper)의 예외인지 본다.
is_network_failure() {
  awk '
    function cause(s) {
      return s ~ /[Tt]imed out|failed: timeout|Connection (refused|reset|closed)|Connection is closed|No route to host|Network is unreachable/ ||
        s ~ /Software caused connection abort|SSL peer shut down incorrectly/ ||
        s ~ /UnknownHostException|Name or service not known|Temporary failure in name resolution|No such host is known/ ||
        s ~ /> [A-Za-z0-9.-]+\.[a-z]+$/ ||
        s ~ /terminated the handshake|Premature end of|failed to respond|Unexpected end of file from server|Broken pipe/ ||
        s ~ /(status code|response code:?) (408|429|5[0-9][0-9])/
    }
    function close_block() {
      if (open) {
        blocks++
        if (fetch && net) network++
        else if (sdk) sdk_blocks++
        else if (skip && !missing) skipped++
      }
      open = 0
    }
    { sub(/\r$/, "") }
    /^\* What went wrong:/ { close_block(); open = 1; fetch = net = sdk = skip = missing = 0; next }
    /^\* (Try|Exception is):/ { close_block() }
    open && /^ *> Could not (GET|HEAD|download) / { fetch = 1 }
    open && /^ *> / && cause($0) { net = 1 }
    open && /^ *> Failed to install the following (Android )?SDK (components|packages)/ { sdk = 1 }
    open && /^ *> Skipped due to earlier error/ { skip = 1 }
    open && /^ *> Could not find / { missing = 1 }
    /preparing SDK package/ && cause($0) { sdk_net = 1 }
    /org\.gradle\.wrapper\./ { wrapper = 1 }
    cause($0) { anywhere = 1 }
    END {
      close_block()
      if (sdk_net) network += sdk_blocks
      if (blocks) exit !(network && network + skipped == blocks)
      exit !(wrapper && anywhere)
    }
  ' "$1"
}

started=$(date +%s)
elapsed() { echo $(($(date +%s) - started)); }

for ((attempt = 1; attempt <= max; attempt++)); do
  left=$((total - $(elapsed)))
  [ "$left" -gt 0 ] || fail "의존성을 받다가 전체 상한 ${total}초를 넘겼습니다. $rerun"
  echo "의존성 받기 $attempt/$max (남은 시간 ${left}초)"
  code=0
  timeout -k 30 "$left" "$@" 2>&1 | tee "$log" || code=${PIPESTATUS[0]}
  if [ "$code" = 0 ]; then
    echo "의존성을 모두 받았습니다($attempt번째 시도, $(elapsed)초)."
    exit 0
  fi
  # timeout이 끊으면 124(TERM)나 137(KILL)이다. 137은 메모리 부족 등으로 끊겨도 나오므로 상한에 닿았는지 함께 본다.
  if [ "$code" = 124 ] || { [ "$code" = 137 ] && [ "$(elapsed)" -ge "$total" ]; }; then
    fail "의존성 받기가 전체 상한 ${total}초 안에 끝나지 않아 멈췄습니다. $rerun"
  fi
  if [ "$code" = 137 ]; then
    fail "릴리스 빌드가 전체 상한 전에 강제 종료됐습니다(종료 코드 137, $(elapsed)초). 빌드 서버의 메모리 부족일 수 있습니다. 위 로그를 확인하고, 태그는 그대로 두고 \"Re-run all jobs\"로 다시 돌리세요. 되풀이되면 Gradle 메모리 설정(gradle.properties)을 확인하세요."
  fi
  if ! is_network_failure "$log"; then
    fail "네트워크 실패로 분류되지 않아 자동으로 다시 시도하지 않습니다(종료 코드 $code). 위 Gradle 출력의 \"What went wrong\"과 로그를 먼저 확인하세요. 일시적인 연결 문제면 태그는 그대로 두고 \"Re-run all jobs\"로 다시 돌리면 됩니다. 코드나 버전을 고쳐야 하는 것이 확인됐을 때만 고친 뒤 다음 끝번호로 릴리스하세요(AGENTS.md \"변경 불가 릴리스와 실패했을 때\")."
  fi
  [ "$attempt" -lt "$max" ] || break
  wait=${waits[attempt - 1]}
  if [ $(($(elapsed) + wait)) -ge "$total" ]; then
    fail "네트워크 문제로 의존성을 받지 못했고 전체 상한 ${total}초가 다 되어 멈춥니다($attempt번 시도). $rerun"
  fi
  echo "::warning::네트워크 문제로 의존성을 받지 못했습니다($attempt/$max). ${wait}초 뒤 다시 시도합니다."
  sleep "$wait"
done
fail "네트워크 문제로 의존성을 ${max}번 모두 받지 못했습니다($(elapsed)초). $rerun"
