#!/usr/bin/env bash
# 릴리스 전 실기기 점검용 release APK를 로컬에서 만든다(#225).
#   - ./gradlew assembleRelease로 배포판과 같은 release 빌드(BuildConfig.DEBUG=false, 운영 게이트웨이
#     SUNSEAT_API_BASE_URL_RELEASE, 코드 축소 설정)를 만들고, 개발용 키(~/.android/debug.keystore)로 서명한다.
#   - 배포용 키는 쓰지 않는다. 키는 GitHub Environment `release`에만 둔다(AGENTS.md "서명과 시크릿").
#     local.properties에 RELEASE_* 값이 있어 배포용 키로 서명돼 나와도 개발용 키로 다시 서명한다.
#   - 개발용 키로 서명하므로 기기의 debug 빌드 위에 덮어 설치되고(앱 데이터 유지), 카카오 콘솔에 등록된
#     debug 키 해시로 지도가 뜬다. 배포용 서명 자체(카카오 release 키 해시 등)는 이 APK로 볼 수 없다.
#   - 결과: app/build/outputs/apk/release/sun-seat-local-release.apk (build 폴더라 커밋되지 않는다)
#
# 사용법: scripts/local-release-apk.sh [--no-build]   (저장소 최상위에서. --no-build는 이미 만든 release APK만 서명)
# apksigner는 ANDROID_HOME(없으면 ANDROID_SDK_ROOT, Windows는 %LOCALAPPDATA%/Android/Sdk)의 가장 새 build-tools에서 찾는다.
# 종료 코드: 0 성공, 1 빌드·서명 실패, 2 사용법 오류·도구 없음
set -euo pipefail

build=true
case "${1:-}" in
  "") ;;
  --no-build) build=false ;;
  *) echo "사용법: $0 [--no-build]" >&2; exit 2 ;;
esac
[ $# -le 1 ] || { echo "사용법: $0 [--no-build]" >&2; exit 2; }

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-${LOCALAPPDATA:-}/Android/Sdk}}
bt=$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1)
apksigner=""
for t in "$bt/apksigner" "$bt/apksigner.bat" "$bt/apksigner.exe"; do [ -f "$t" ] && { apksigner=$t; break; }; done
[ -n "$apksigner" ] || { echo "apksigner를 찾지 못했습니다: ${bt:-$sdk/build-tools}" >&2; exit 2; }
keystore="$HOME/.android/debug.keystore"
[ -f "$keystore" ] || { echo "개발용 키가 없습니다: $keystore (debug 빌드를 한 번 만들면 생깁니다)" >&2; exit 2; }

if $build; then ./gradlew assembleRelease || exit 1; fi

dir=app/build/outputs/apk/release
src=""
for f in "$dir/app-release-unsigned.apk" "$dir/app-release.apk"; do [ -f "$f" ] && { src=$f; break; }; done
[ -n "$src" ] || { echo "release APK가 없습니다($dir). --no-build 없이 다시 실행합니다" >&2; exit 1; }
out="$dir/sun-seat-local-release.apk"

"$apksigner" sign --ks "$keystore" --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android \
  --out "$out" "$src" || exit 1
"$apksigner" verify "$out" || exit 1
rm -f "$out.idsig"
echo "$out"
