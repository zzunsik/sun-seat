#!/usr/bin/env bash
# scripts/changelog.sh 자체 테스트(#290). 임시 git 저장소에 경우별 브랜치를 만들어 판정을 확인한다.
# 사용법: scripts/changelog-test.sh
set -euo pipefail

TOOL=$(cd "$(dirname "$0")" && pwd)/changelog.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git init -q -b develop "$work/repo"
cd "$work/repo"
git config user.email test@example.invalid
git config user.name changelog-test
git config core.autocrlf false
mkdir -p changelog.d/releases app
echo '# 쓰는 법' > changelog.d/README.md
echo '- 앞 릴리스 내용 (#1)' > changelog.d/releases/0.1.0.md
echo x > app/a.kt
git add .
git commit -qm base

fails=0
count=0
result() { # result <이름> <기대> <실제> <출력> [출력에 있어야 할 문자열]
  count=$((count + 1))
  if [ "$2" = "$3" ] && { [ -z "${5:-}" ] || grep -qF -- "$5" <<< "$4"; }; then echo "ok   $1 ($3)"
  else echo "FAIL $1: 기대 $2 '${5:-}', 실제 $3"; sed 's/^/     | /' <<< "$4"; fails=$((fails + 1)); fi
}
same() { if [ "$1" = "$2" ]; then echo same; else echo differs; fi; }
# check <이름> <pass|fail> <라벨> <대상 브랜치> <변경 함수> [출력에 있어야 할 문자열]
check() {
  local out status got=pass
  git checkout -q -b "case-$1" develop
  $5
  git add -A
  git commit -qm "$1" --allow-empty
  set +e
  out=$(PR_LABELS=$3 BASE_REF=$4 bash "$TOOL" check develop HEAD 2>&1)
  status=$?
  set -e
  [ $status -eq 0 ] || got=fail
  [ $status -le 1 ] || got="error($status)"
  result "$1" "$2" "$got" "$out" "${6:-}"
  git checkout -q develop
}

none() { echo y >> app/a.kt; }
good() { none; echo '- 지도가 경로에 맞게 움직여요.' > changelog.d/12-map-fit.md; }
korean_name() { echo '- 지도가 경로에 맞게 움직여요.' > changelog.d/12-지도-맞춤.md; }
bad_name() { echo '- 내용' > changelog.d/map-fit.md; }
empty() { printf '\n \n' > changelog.d/12-map-fit.md; }
not_list() { printf -- '- 첫 줄\n둘째 줄\n' > changelog.d/12-map-fit.md; }
only_readme() { echo '고침' >> changelog.d/README.md; echo '- 고침' >> changelog.d/releases/0.1.0.md; }

check feature-without fail '구현' develop none '조각이 필요합니다'
check feature-with pass 'accessibility,구현' develop good
check feature-korean-name pass '구현' develop korean_name '12-지도-맞춤.md'
check bug-without fail 'bug' develop none '조각이 필요합니다'
check bug-feature-with pass 'bug,구현' develop good
check setup-without pass '세팅' develop none
check setup-bug-without pass '세팅,bug' develop none
check research-without pass '조사' develop none
check dependabot-without pass 'dependencies,java' develop none
check setup-and-feature-without fail '세팅,구현' develop none
check no-label fail '' develop none '라벨이 없어'
check other-label fail 'accessibility' develop good '라벨이 없어'
check readme-is-not-fragment fail '구현' develop only_readme '조각이 필요합니다'
check bad-name fail '구현' develop bad_name '이름은'
check empty-content fail '구현' develop empty '비었습니다'
check not-a-list fail '구현' develop not_list '시작해야'
check bad-format-in-setup fail '세팅' develop not_list
# 이미 있던 조각을 지우기만 한 PR
echo '- 앞 PR의 조각' > changelog.d/9-old.md; git add changelog.d/9-old.md; git commit -qm '조각'
remove_only() { git rm -q changelog.d/9-old.md; }
check remove-only fail '구현' develop remove_only '조각이 필요합니다'
git rm -q changelog.d/9-old.md; git commit -qm '조각 지움'
check main-clean pass '' main none
check main-leftover fail '세팅' main good 'collect'

# collect → notes
git checkout -q -b collect develop
printf -- '- 열째 이슈' > changelog.d/10-b.md
printf -- '- 둘째 이슈 하나\r\n\r\n- 둘째 이슈 둘\r\n' > changelog.d/2-a.md
bash "$TOOL" collect 0.2.0-rc.1 > /dev/null
want=$'- 둘째 이슈 하나 (#2)\n- 둘째 이슈 둘 (#2)\n- 열째 이슈 (#10)'
got=$(cat changelog.d/releases/0.2.0.md)
result collect-order same "$(same "$got" "$want")" "$got"
result collect-removes 1 "$(find changelog.d -maxdepth 1 -type f | wc -l | tr -d ' ')" "$(ls changelog.d)"
printf '%s' "$want" > changelog.d/releases/0.2.0.md # 다듬다가 끝 줄바꿈이 빠진 경우
echo '- 시험판 뒤 수정' > changelog.d/11-c.md
bash "$TOOL" collect 0.2.0 > /dev/null
got=$(bash "$TOOL" notes v0.2.0)
result collect-appends same "$(same "$got" "$want"$'\n- 시험판 뒤 수정 (#11)')" "$got"
result notes-prerelease same "$(same "$(bash "$TOOL" notes v0.2.0-rc.2)" "$got")" ''
result notes-missing '' "$(bash "$TOOL" notes v0.3.0)" ''
set +e
out=$(bash "$TOOL" collect ../x 2>&1); status=$?
set -e
result collect-bad-version 2 "$status" "$out" '버전 형식'

echo "== ${count}건 중 실패 ${fails}건"
[ "$fails" -eq 0 ]
