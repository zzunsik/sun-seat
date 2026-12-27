#!/usr/bin/env bash
# scripts/release-deps.sh 자체 테스트(#309). 가짜 Gradle 명령과 가짜 시계(date·sleep·timeout)를 써서
# 네트워크에 나가지 않고 실제로 기다리지도 않는다. release.yml이 이 단계에 시크릿을 넘기지 않는지도 본다.
# 사용법: scripts/release-deps-test.sh
set -euo pipefail

scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
export WORK=$work
unset DEPS_WAITS DEPS_TOTAL_SECONDS RELEASE_KEYSTORE_BASE64 RELEASE_STORE_FILE RELEASE_STORE_PASSWORD \
  RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD KAKAO_NATIVE_APP_KEY

# 가짜 시계: sleep과 가짜 Gradle이 clock 파일의 초를 늘린다.
cat > "$work/bin/date" <<'FAKE'
#!/usr/bin/env bash
cat "$WORK/clock"
FAKE
cat > "$work/bin/sleep" <<'FAKE'
#!/usr/bin/env bash
echo "$1" >> "$WORK/sleeps"
echo $(($(cat "$WORK/clock") + $1)) > "$WORK/clock"
FAKE
# timeout -k 30 <상한> <명령...>: 명령이 쓴 가짜 시간이 상한을 넘으면 시계를 상한에 맞추고 124로 끝낸다.
# stubborn은 TERM을 무시한 명령이다. 30초 뒤 KILL로 끊고 137로 끝낸다.
cat > "$work/bin/timeout" <<'FAKE'
#!/usr/bin/env bash
limit=$3; shift 3
start=$(cat "$WORK/clock")
code=0; "$@" || code=$?
if [ $(($(cat "$WORK/clock") - start)) -gt "$limit" ]; then
  if [ -e "$WORK/stubborn" ]; then echo $((start + limit + 30)) > "$WORK/clock"; exit 137; fi
  echo $((start + limit)) > "$WORK/clock"
  exit 124
fi
exit "$code"
FAKE
# 가짜 Gradle: plan의 n번째 줄 "<출력 이름> <걸린 초>"대로 출력한다. 이름이 ok면 성공, killed면 137(강제 종료), 아니면 종료 코드 1.
cat > "$work/bin/fake-gradle" <<'FAKE'
#!/usr/bin/env bash
echo run >> "$WORK/runs"
read -r name took < <(sed -n "$(wc -l < "$WORK/runs")p" "$WORK/plan")
echo $(($(cat "$WORK/clock") + took)) > "$WORK/clock"
[ "$name" != ok ] || { echo "BUILD SUCCESSFUL"; exit 0; }
[ "$name" != killed ] || exit 137
[ "$name" != stubborn ] || { : > "$WORK/stubborn"; exit 0; }
cat "$WORK/$name" >&2
exit 1
FAKE
chmod +x "$work"/bin/*
export PATH="$work/bin:$PATH"

# 실패 출력. connect는 v0.2.0 릴리스(#298)에서 실제로 난 실패의 모양이다.
gradle_failure() { printf 'FAILURE: Build failed with an exception.\n\n* What went wrong:\n%s\n\n* Try:\n> Run with --stacktrace\n\nBUILD FAILED in 2m 22s\n' "$1"; }
get="Execution failed for task ':app:mergeReleaseNativeLibs'.
> Could not resolve all files for configuration ':app:releaseRuntimeClasspath'.
   > Could not resolve com.kakao.maps.open:android:2.15.2.
      > Could not get resource 'https://repo.example/a.pom'.
         > Could not GET 'https://repo.example/a.pom'."
compile="Execution failed for task ':app:compileReleaseKotlin'.
> Compilation error. See log for more details"
gradle_failure "$get
            > Connect to repo.example:443 [repo.example/192.0.2.1] failed: Connect timed out" > "$work/connect"
gradle_failure "$get
            > Read timed out" > "$work/read"
gradle_failure "$get
            > Connection reset" > "$work/reset"
gradle_failure "$get
            > repo.example: Temporary failure in name resolution" > "$work/dns"
gradle_failure "$get
            > repo.example" > "$work/dns-cached"
gradle_failure "$get Received status code 503 from server: Service Unavailable" > "$work/http503"
gradle_failure "$get Received status code 401 from server: Unauthorized" > "$work/http401"
gradle_failure "Execution failed for task ':app:mergeReleaseNativeLibs'.
> Could not find com.example:missing:1.0.
  Searched in the following locations:
    - https://repo.example/missing-1.0.pom" > "$work/missing"
gradle_failure "$compile" > "$work/compile"
{ echo "w: Could not GET 'https://repo.example/x': Connect timed out"; cat "$work/compile"; } > "$work/compile-warning"
cat "$work/connect" "$work/compile" > "$work/mixed"
gradle_failure "Execution failed for task ':app:lintVitalRelease'.
> Worker failed: Connection refused" > "$work/not-download"
printf 'Downloading https://services.example/gradle-bin.zip\nException in thread "main" java.net.SocketTimeoutException: Connect timed out\n\tat org.gradle.wrapper.Install.fetchDistribution(SourceFile:1)\n' > "$work/wrapper"
printf 'Exception in thread "main" java.lang.RuntimeException: Verification of Gradle distribution failed!\n\tat org.gradle.wrapper.Install.verify(SourceFile:1)\n' > "$work/wrapper-checksum"
gradle_failure "$get
            > Software caused connection abort" > "$work/abort"
gradle_failure "$get
            > SSL peer shut down incorrectly" > "$work/ssl-shutdown"
# 뒤 태스크의 묶음은 앞의 연결 실패 때문에 건너뛴 것뿐이다. 앞에 연결 실패가 없으면 네트워크로 보지 않는다.
skipped="Execution failed for task ':app:checkReleaseAarMetadata'.
> Could not resolve all files for configuration ':app:releaseRuntimeClasspath'.
   > Could not resolve com.kakao.maps.open:android:2.15.2.
      > Skipped due to earlier error"
{ cat "$work/connect"; gradle_failure "$skipped"; } > "$work/skipped"
gradle_failure "$skipped" > "$work/skipped-only"
# Android SDK 구성 요소 내려받기: 원인은 묶음 밖의 줄에 나온다.
sdk="Could not determine the dependencies of task ':app:compileReleaseJavaWithJavac'.
> Failed to install the following SDK components:
      platforms;android-37 Android SDK Platform 37"
{ echo 'Warning: An error occurred while preparing SDK package Android SDK Platform 37: Read timed out.'; gradle_failure "$sdk"; } > "$work/sdk"
gradle_failure "Could not determine the dependencies of task ':app:compileReleaseJavaWithJavac'.
> Failed to install the following Android SDK packages as some licences have not been accepted.
     platforms;android-37 Android SDK Platform 37" > "$work/sdk-license"
{ echo 'Warning: An error occurred while preparing SDK package Android SDK Platform 37: Read timed out.'; cat "$work/compile"; } > "$work/sdk-warning-compile"
# 컴파일 오류 묶음 안의 소스 줄에 주소나 연결 문구가 있어도 네트워크가 아니다.
gradle_failure "Execution failed for task ':app:compileReleaseJavaWithJavac'.
> Compilation failed; see the compiler output below.
  A.java:3: error: cannot find symbol
      log(\"Could not GET 'https://repo.example/a': Connect timed out\");" > "$work/compile-text"

pass=0
failures=0
ok() { pass=$((pass + 1)); }
bad() { echo "실패: $*"; failures=$((failures + 1)); }

# expect <설명> <종료 코드> <실행 횟수> <대기 초 목록> <출력에 있어야 할 문구> <계획 줄...>
expect() {
  local desc=$1 want=$2 runs=$3 sleeps=$4 text=$5 out code=0 got_runs got_sleeps
  shift 5
  echo 1000 > "$work/clock"
  : > "$work/runs"
  : > "$work/sleeps"
  rm -f "$work/stubborn"
  printf '%s\n' "$@" > "$work/plan"
  out=$(bash "$scripts/release-deps.sh" fake-gradle 2>&1) || code=$?
  got_runs=$(grep -c . "$work/runs" || true)
  got_sleeps=$(tr '\n' ' ' < "$work/sleeps")
  if [ "$code" = "$want" ] && [ "$got_runs" = "$runs" ] && [ "${got_sleeps% }" = "$sleeps" ] && grep -qF -- "$text" <<< "$out" &&
    { [ "$want" = 0 ] || grep -q '^::error::' <<< "$out"; }; then ok; return; fi
  bad "$desc: 종료 $code(기대 $want), 실행 $got_runs(기대 $runs), 대기 '${got_sleeps% }'(기대 '$sleeps'), 문구 '$text'"
  echo "$out" | sed 's/^/    /'
}

expect "첫 시도 성공" 0 1 "" "1번째 시도" "ok 200"
expect "실패 뒤 성공" 0 2 "30" "2번째 시도" "connect 140" "ok 200"
expect "세 번 실패 뒤 성공" 0 4 "30 60 120" "4번째 시도" "connect 140" "dns 5" "http503 5" "ok 200"
expect "모두 실패" 1 5 "30 60 120 240" "Re-run all jobs" "connect 140" "connect 140" "connect 140" "connect 140" "connect 140"
for kind in read reset dns dns-cached http503 wrapper abort ssl-shutdown skipped sdk; do
  expect "네트워크로 봄: $kind" 0 2 "30" "2번째 시도" "$kind 1" "ok 1"
done
# 분류하지 못한 실패는 코드 문제라고 단정하지 않는다. 로그를 먼저 보게 하고, 일시적이면 다시 돌리라고 알린다.
for kind in compile compile-warning compile-text mixed missing http401 not-download wrapper-checksum skipped-only sdk-license sdk-warning-compile; do
  expect "다시 하지 않음: $kind" 1 1 "" "로그를 먼저 확인하세요. 일시적인 연결 문제면 태그는 그대로 두고 \"Re-run all jobs\"" "$kind 1" "ok 1"
done
expect "네트워크 실패 뒤 컴파일 오류" 1 2 "30" "로그를 먼저 확인하세요" "connect 1" "compile 1" "ok 1"
expect "명령이 상한까지 멈춤" 1 1 "" "안에 끝나지 않아" "ok 1501"
expect "TERM을 무시해 상한에서 강제 종료" 1 1 "" "안에 끝나지 않아" "stubborn 1501"
expect "상한 전에 강제 종료(메모리 부족 등)" 1 1 "" "상한 전에 강제 종료" "killed 1" "ok 1"
expect "다음 시도는 남은 시간만 씀" 1 2 "30" "안에 끝나지 않아" "connect 1000" "ok 471"
expect "기다리면 상한을 넘음" 1 1 "" "다 되어 멈춥니다" "connect 1480" "ok 1"

for name in RELEASE_KEYSTORE_BASE64 RELEASE_STORE_FILE RELEASE_STORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD KAKAO_NATIVE_APP_KEY; do
  export "$name=fake-value"
  expect "시크릿이 넘어오면 돌리지 않음: $name" 1 0 "" "$name" "ok 1"
  unset "$name"
done

# release.yml: 의존성 받기 → 산출물 지우기 → 키스토어 풀기 순서이고, 받는 단계가 보는 env(워크플로·job·단계)에 시크릿이 없다.
check_workflow() {
  awk '
    { sub(/\r$/, "") }
    /^ *#/ { next }
    /^  [a-z]+:$/ { job = $1; step = 0 }
    /^[a-z]+:/ { job = "" }
    job == "" && /[$][{][{].*secrets/ { top = 1 }
    job != "build:" { next }
    /^    [a-z-]+:/ { step = 0 }
    /^      - / { step = ++steps }
    /[$][{][{].*secrets/ { secret[step] = 1 }
    /scripts\/release-deps\.sh/ { deps = step }
    /rm -rf app\/build build \.gradle$/ { clean = step }
    /base64 --decode/ { keystore = step }
    /cache-disabled: true/ { nocache = 1 }
    END { exit !(deps && deps < clean && clean < keystore && !secret[deps] && !secret[0] && !top && nocache) }
  ' "$1"
}
workflow=$scripts/../.github/workflows/release.yml
if check_workflow "$workflow"; then ok; else bad "release.yml: 의존성 받기 단계의 순서·시크릿·산출물 삭제·cache-disabled를 확인하세요"; fi
# 위 검사가 실제로 잡는지 release.yml을 하나씩 망가뜨려 본다.
# broken <설명> <sed 식>
broken() {
  sed "$2" "$workflow" > "$work/broken.yml"
  if cmp -s "$workflow" "$work/broken.yml"; then bad "release.yml을 바꾸지 못함: $1"
  elif check_workflow "$work/broken.yml"; then bad "release.yml 검사가 잡지 못함: $1"
  else ok; fi
}
leak='{ X: "${{ secrets.X }}" }'
broken "단계 env의 시크릿" "s/^\( *\)run: bash scripts\/release-deps\.sh/\1env: $leak\n&/"
broken "워크플로 env의 시크릿" "s/^jobs:/env: $leak\n&/"
broken "job env의 시크릿" "s/^    environment: release/&\n    env: $leak/"
broken "steps 뒤 job env의 시크릿" "s/^  attest:/    env: $leak\n&/"
broken "산출물 삭제 단계 없음" "/run: rm -rf app\/build/d"
broken "캐시 켬" "s/cache-disabled: true/cache-disabled: false/"

echo "통과 $pass, 실패 $failures"
[ "$failures" = 0 ]
