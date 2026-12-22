#!/usr/bin/env bash
# 변경 내용 조각(changelog.d/)을 검사하고 모은다(#290, 쓰는 법은 changelog.d/README.md).
#
#   scripts/changelog.sh check <base> <head>
#     PR 검사(CI changelog job). 환경 변수 BASE_REF(대상 브랜치), PR_LABELS(쉼표로 이은 라벨).
#     - 모든 조각의 이름과 형식을 본다.
#     - develop 대상: `구현`이나 `bug` PR은 조각을 더하거나 고쳐야 한다. `구현` 없이 `세팅`·`조사`·`dependencies`가
#       붙은 PR은 조각이 없어도 된다. 이 라벨이 하나도 없으면 판단할 수 없으므로 실패한다.
#     - main 대상(릴리스·핫픽스): 모으지 않은 조각이 남아 있으면 실패한다.
#   scripts/changelog.sh collect <버전>
#     버전 올림 PR에서 돌린다. 조각을 changelog.d/releases/<버전>.md에 모으고 조각 파일을 지운다(커밋은 직접 한다).
#     시험판(0.2.0-rc.1)은 정식판 파일(0.2.0.md)에 모은다. 파일이 이미 있으면 뒤에 덧붙인다.
#   scripts/changelog.sh notes <태그>
#     그 버전에 모은 내용을 출력한다(릴리스 워크플로가 노트에 붙인다). 없으면 아무것도 출력하지 않는다.
#
# 종료 코드: 0 통과, 1 실패, 2 사용법 오류
set -euo pipefail
export LC_ALL=C

usage() { echo "사용법: $0 check <base> <head> | collect <버전> | notes <태그>" >&2; exit 2; }
fail() { echo "::error::$*"; exit 1; }

cd "$(git rev-parse --show-toplevel)"
DIR=changelog.d

# 버전이나 태그에서 정식판 버전을 꺼낸다.
base_version() {
  local v=${1#v}
  [[ $v =~ ^([0-9]+\.[0-9]+\.[0-9]+)(-rc\.[0-9]+)?$ ]] || { echo "버전 형식이 아닙니다: $1(예: 0.2.0, 0.2.0-rc.1)" >&2; return 1; }
  echo "${BASH_REMATCH[1]}"
}

# 조각이 아닌 파일(README.md, releases/)을 뺀다.
only_fragments() { grep -vE "^$DIR/(README\.md$|releases/)" || true; }

# 조각 내용(표준 입력)의 문제를 한 줄로 출력한다. 문제가 없으면 출력이 없다.
content_problem() {
  awk '
    /^[ \t\r]*$/ { next }
    /^- [^ \t\r]/ { items++; next }
    { bad = 1 }
    END { if (bad) print "모든 줄은 \"- \"로 시작해야 합니다"; else if (!items) print "내용이 비었습니다" }'
}

check_format() { # check_format <경로>  (내용은 표준 입력)
  local problem
  [[ $1 =~ ^$DIR/[0-9]+-[^/]+\.md$ ]] || { echo "$1: 이름은 <이슈번호>-<요약>.md여야 합니다"; return 1; }
  problem=$(content_problem)
  [ -z "$problem" ] || { echo "$1: $problem"; return 1; }
}

cmd_check() {
  local base=$1 head=$2 labels=",${PR_LABELS:-}," mb fragments changed file bad=0
  mb=$(git merge-base "$base" "$head")
  fragments=$(git -c core.quotepath=off ls-tree -r --name-only "$head" -- "$DIR/" | only_fragments)
  while IFS= read -r file; do
    [ -n "$file" ] || continue
    git show "$head:$file" | check_format "$file" || bad=1
  done <<< "$fragments"
  [ "$bad" -eq 0 ] || fail "조각 형식이 맞지 않습니다(changelog.d/README.md)."

  if [ "${BASE_REF:-}" = main ]; then
    [ -z "$fragments" ] || { echo "$fragments"; fail "모으지 않은 조각이 있습니다. 버전 올림 PR에서 scripts/changelog.sh collect <버전>을 돌려 먼저 모으세요."; }
    echo "통과: 남은 조각이 없습니다."
    return
  fi

  case $labels in
    *,구현,*) ;;
    *,세팅,*|*,조사,*|*,dependencies,*) echo "통과: 조각이 필요 없는 PR입니다."; return ;;
    *,bug,*) ;;
    *) fail "PR에 종류 라벨이 없어 조각이 필요한지 알 수 없습니다. 세팅·조사·구현 중 하나를 붙이세요(결함 수정이면 bug도)." ;;
  esac
  changed=$(git -c core.quotepath=off diff --name-only --no-renames --diff-filter=AM "$mb" "$head" -- "$DIR/" | only_fragments)
  [ -n "$changed" ] || fail "기능·버그 PR에는 변경 내용 조각이 필요합니다. changelog.d/<이슈번호>-<요약>.md를 더하세요(changelog.d/README.md)."
  echo "통과: $(paste -sd ' ' - <<< "$changed")"
}

cmd_collect() {
  local version out file issue line files
  version=$(base_version "$1") || exit 2
  out=$DIR/releases/$version.md
  files=$(find "$DIR" -maxdepth 1 -type f -name '*.md' | only_fragments | sort -t/ -k2n)
  [ -n "$files" ] || { echo "모을 조각이 없습니다."; return; }
  while IFS= read -r file; do check_format "$file" < "$file" || exit 1; done <<< "$files"
  mkdir -p "$DIR/releases"
  # 다듬으면서 끝 줄바꿈이 빠졌으면 채운다. 그대로 덧붙이면 두 항목이 한 줄이 된다.
  if [ -s "$out" ] && [ -n "$(tail -c 1 "$out")" ]; then echo >> "$out"; fi
  while IFS= read -r file; do
    issue=${file#"$DIR"/}
    issue=${issue%%-*}
    while IFS= read -r line || [ -n "$line" ]; do
      line=${line%$'\r'}
      [[ $line =~ [^[:space:]] ]] || continue
      echo "$line (#$issue)"
    done < "$file" >> "$out"
    rm "$file"
    echo "모음: $file"
  done <<< "$files"
  echo "$out 을 읽어 다듬고, 지운 조각과 함께 커밋하세요."
}

cmd_notes() {
  local version
  version=$(base_version "$1") || exit 2
  [ ! -f "$DIR/releases/$version.md" ] || cat "$DIR/releases/$version.md"
}

case "${1:-}" in
  check) [ $# -eq 3 ] || usage; cmd_check "$2" "$3" ;;
  collect) [ $# -eq 2 ] || usage; cmd_collect "$2" ;;
  notes) [ $# -eq 2 ] || usage; cmd_notes "$2" ;;
  *) usage ;;
esac
