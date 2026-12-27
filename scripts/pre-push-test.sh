#!/usr/bin/env bash
# scripts/git-hooks/pre-push 자체 테스트(#290). 임시 저장소와 원격에 훅을 설치하고 실제로 push해 본다.
# 금지어는 지어낸 말(가상금지어, SecretCorp)을 쓴다.
# 사용법: scripts/pre-push-test.sh
set -euo pipefail

HOOK=$(cd "$(dirname "$0")" && pwd)/git-hooks/pre-push
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
export SUNSEAT_BANNED_WORDS_FILE=$work/words.txt
printf '# 설명 줄\n\n가상금지어\nSecretCorp\n' > words.txt

git init -q --bare remote.git
git init -q -b develop repo
cd repo
git config user.email test@example.invalid
git config user.name pre-push-test
git config core.autocrlf false
git remote add origin "$work/remote.git"
# 훅을 설치하기 전에 올라간 내용은 다시 보지 않는다.
echo '이미 공개된 가상금지어' > old.txt
git add old.txt
git commit -qm base
git push -q origin develop
cp "$HOOK" .git/hooks/pre-push
chmod +x .git/hooks/pre-push

fails=0
count=0
# try_push <이름> <pass|block> <기대 출력(없으면 빈 문자열)> <push 인자...>
try_push() {
  local name=$1 want=$2 needle=$3 out got=pass
  shift 3
  count=$((count + 1))
  out=$(git push "$@" 2>&1) || got=block
  if [ "$got" != "$want" ] || { [ -n "$needle" ] && ! grep -qF -- "$needle" <<< "$out"; }; then
    echo "FAIL $name: 기대 $want '$needle', 실제 $got"; sed 's/^/     | /' <<< "$out"; fails=$((fails + 1)); return
  fi
  if [ "$want" = block ] && { ! grep -q '^pre-push:' <<< "$out" || grep -qiE '가상금지어|secretcorp' <<< "$out"; }; then
    echo "FAIL $name: 훅이 막은 것이 아니거나 금지어가 출력됨"; sed 's/^/     | /' <<< "$out"; fails=$((fails + 1)); return
  fi
  echo "ok   $name ($got)"
}
branch() { git checkout -q -b "$1" develop; }
commit() { git add "$1"; git commit -qm "${2:-변경}"; }

branch clean; printf '하나\n둘\n' > a.txt; commit a.txt
try_push clean pass '' origin clean

branch word; printf '하나\n둘\n여기 가상금지어 있음\n' > a.txt; commit a.txt
try_push added-line block 'a.txt:3' origin word

branch case; echo 'made by secretcorp' > a.txt; commit a.txt
try_push ignore-case block 'a.txt:1' origin case

branch nfd; perl -CO -MUnicode::Normalize -Mutf8 -e 'print NFD("가상금지어"), "\n"' > a.txt; commit a.txt
try_push decomposed-hangul block 'a.txt:1' origin nfd

branch plus; printf '++ b/x\n가상금지어\n' > a.txt; commit a.txt
try_push line-like-header block 'a.txt:2' origin plus

branch middle; echo '가상금지어' > a.txt; commit a.txt; echo '지움' > a.txt; commit a.txt
try_push removed-later block 'a.txt:1' origin middle

branch message; echo x > a.txt; commit a.txt '가상금지어 반영'
try_push commit-message block '커밋 메시지' origin message

branch author; echo x > a.txt; git add a.txt; git -c user.name=SecretCorp commit -qm '변경'
try_push author block '커밋 메시지·작성자' origin author

branch filename; echo x > 'SecretCorp 메모.txt'; commit 'SecretCorp 메모.txt'
try_push file-name block '새 파일 이름' origin filename

branch remove; git rm -q old.txt; git commit -qm '지움'
try_push remove-published-word pass '' origin remove

branch refname; echo x > a.txt; commit a.txt
try_push branch-name block '이름' origin refname:refs/heads/secretcorp-x
git tag -a t1 -m '가상금지어'
try_push tag-message block '태그 메시지' origin t1

# 병합 커밋에서 충돌을 풀며 넣은 줄
branch side; echo side > c.txt; commit c.txt
branch merge; echo main > c.txt; commit c.txt
git merge -q side > /dev/null 2>&1 || true
echo '가상금지어' > c.txt; git add c.txt; git commit -qm '병합'
try_push merge-resolution block 'c.txt:1' origin merge

branch merge-name; echo y > d.txt; commit d.txt
git merge -q --no-commit side > /dev/null 2>&1
echo x > SecretCorp.txt; git add SecretCorp.txt; git commit -qm '병합'
try_push merge-new-file-name block '새 파일 이름' origin merge-name

for n in 1 2; do branch "octo$n"; echo x > "o$n.txt"; commit "o$n.txt"; done
branch octopus; echo x > o3.txt; commit o3.txt
git merge -q octo1 octo2 -m '병합' > /dev/null 2>&1
try_push octopus-merge block '부모가 셋 이상' origin octopus

branch binary; printf 'a\0b\nSecretCorp\n' > a.dat; commit a.dat
try_push binary-file block 'a.dat:2' origin binary

branch cp949; perl -MEncode -Mutf8 -e 'print encode("cp949", "가상금지어\n")' > a.txt; commit a.txt
try_push cp949-content block 'a.txt:1' origin cp949

branch encoding; echo x > a.txt; commit a.txt '가상금지어 반영'
git config i18n.logOutputEncoding cp949
try_push log-encoding block '커밋 메시지' origin encoding
git config --unset i18n.logOutputEncoding

git tag -a inner -m '가상금지어' develop
git tag -a outer -m '바깥' inner
git tag -d inner > /dev/null
try_push nested-tag block '태그 메시지' origin outer

git checkout -q clean
try_push delete-branch pass '' origin --delete clean

git checkout -q develop
branch url; echo x > b.txt; commit b.txt
perl -MEncode -Mutf8 -e 'print encode("UTF-16", "가상금지어\n")' > "$work/words.txt"
try_push utf16-word-file block 'UTF-8로 읽지 못했습니다' origin url
perl -MEncode -Mutf8 -e 'print encode("cp949", "가상금지어\n")' > "$work/words.txt"
try_push cp949-word-file block 'UTF-8로 읽지 못했습니다' origin url
: > "$work/words.txt"
try_push empty-word-file block '비어 있습니다' origin url
rm "$work/words.txt"
try_push no-word-file block '금지어 파일이 없습니다' origin url

echo "== ${count}건 중 실패 ${fails}건"
[ "$fails" -eq 0 ]
