#!/usr/bin/env bash
# scripts/pii-scan.sh 자체 테스트(#290). 임시 git 저장소에 값을 하나씩 넣어 판정과 출력을 확인한다.
# 이 파일도 검사 대상이라, 걸려야 하는 값은 두 조각으로 나눠 적고 실행할 때 잇는다.
# 사용법: scripts/pii-scan-test.sh
set -euo pipefail

SCAN=$(cd "$(dirname "$0")" && pwd)/pii-scan.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git init -q "$work/repo"
cd "$work/repo"
mkdir -p docs
fails=0
count=0

# run_case <이름> <hit|clean> <둘째 줄에 넣을 내용>
run_case() {
  local name=$1 want=$2 content=$3 out status got
  count=$((count + 1))
  printf '첫 줄\n%s\n끝 줄\n' "$content" > docs/sample.txt
  git add docs/sample.txt
  set +e
  out=$(bash "$SCAN" "$PWD" 2>&1)
  status=$?
  set -e
  case $status in 0) got=clean ;; 1) got=hit ;; *) got="error($status)" ;; esac
  if [ "$got" != "$want" ]; then
    echo "FAIL $name: 기대 $want, 실제 $got"; fails=$((fails + 1)); return
  fi
  if [ "$want" = hit ]; then
    # 첫 줄은 파일:줄만이고, 찾은 값은 출력 어디에도 없어야 한다.
    if [ "$(head -1 <<< "$out")" != "docs/sample.txt:2" ] || grep -qF -- "$content" <<< "$out"; then
      echo "FAIL $name: 출력이 파일:줄이 아니거나 값이 들어 있음"; fails=$((fails + 1)); return
    fi
  fi
  echo "ok   $name ($got)"
}

run_case mac-path hit "/Us""ers/someone/project"
run_case linux-path hit "/ho""me/someone/project"
run_case windows-path hit "C:\\Us""ers\\someone\\project"
run_case windows-path-escaped hit "C:\\\\Us""ers\\\\someone"
run_case korean-path hit "/Us""ers/홍길동/project"
run_case path-placeholder clean 'C:\Users\... /Users/<이름>/project /home/$USER/x'
run_case path-runner clean '/home/runner/work/repo'
run_case path-in-url clean 'https://example.com/home/page'

run_case ip-192 hit "http://192.""168.0.12:8080"
run_case ip-10 hit "10.""1.2.3"
run_case ip-172 hit "172.""20.10.2"
run_case ip-shared hit "100.""100.1.2"
run_case ip-public clean '8.8.8.8 172.32.0.1 100.128.0.1 127.0.0.1'
run_case ip-emulator clean 'http://10.0.2.2:8787'
run_case ip-version clean '1.10.0.0.1'

run_case serial-samsung hit "R5""CT123ABCD"
run_case serial-wireless hit "adb""-R5CT12-AbC123._adb-tls-connect._tcp"
run_case serial-option hit "adb"" -s 1A2B3C4D5E logcat"
run_case serial-env hit "ANDROID_""SERIAL=1A2B3C4D5E"
run_case serial-placeholder clean 'adb -s <serial> shell; adb -s "$serial" shell; adb -s emulator-5554 shell'

run_case email hit "someone@""gmail.com"
run_case email-subdomain hit "a.b+c@""mail.corp.co.kr"
run_case email-noreply clean '1234+someone@users.noreply.github.com noreply@anthropic.com'
run_case email-example clean 'test@example.invalid user@example.com'
run_case email-lookalike clean 'layer.record { this@drawWithContent.drawContent() } icon@2x.png git@github.com:o/r.git'

run_case latitude hit "37.""1234"
run_case longitude hit "LatLng(37.5, 127.""1234567)"
run_case coordinate-coarse clean '37.12, 127.34 37.5000000 127.0100000'
run_case coordinate-allowed clean 'LatLng(37.5547, 126.9707) 126.9780'
run_case not-coordinate clean '0.37123 237.1234 45.1234 137.12345'

# 추적하지 않는 파일과 바이너리는 보지 않는다.
printf 'someone@%s\n' gmail.com > untracked.txt
printf 'a\0someone@%s\n' gmail.com > docs/data.bin
git add docs/data.bin
run_case untracked-and-binary clean '내용 없음'

# 여러 파일·이름에 공백이 있는 파일
printf 'x\nsomeone@%s\n' gmail.com > "docs/a b.txt"
git add "docs/a b.txt"
printf '%s\n' ok > docs/sample.txt
count=$((count + 1))
if out=$(bash "$SCAN" "$PWD" 2>&1); then echo "FAIL space-in-name: 통과함"; fails=$((fails + 1))
elif [ "$(head -1 <<< "$out")" = "docs/a b.txt:2" ]; then echo "ok   space-in-name (hit)"
else echo "FAIL space-in-name: $out"; fails=$((fails + 1)); fi

echo "== ${count}건 중 실패 ${fails}건"
[ "$fails" -eq 0 ]
