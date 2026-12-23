# 코드 규칙

소스를 고치기 전에 읽는다. 지금 코드에서 실제로 지켜지는 것만 적는다(#290). 테스트 규칙은 `AGENTS.md` "테스트", 구조와 계산은 [architecture.md](architecture.md), 화면 규칙은 [DESIGN.md](DESIGN.md)에 있으며 여기서 되풀이하지 않는다.

## 패키지 경계

- `domain`은 순수 Kotlin이다. `android.*`·`androidx.*`를 import하지 않고 `data`·`location`·`ui`도 모른다. 외부 라이브러리는 태양 위치 계산(commons-suncalc)만 쓴다.
- `data`와 `location`은 `ui`를 import하지 않는다.
- 화면 문구는 `domain`에 두지 않는다. `domain`은 이유 코드나 값으로 돌려주고 `ui`가 문구 리소스로 바꾼다.

## 상태와 의존성

- 화면 상태는 `ViewModel`이 `StateFlow`로 내보낸다. 고칠 수 있는 쪽(`MutableStateFlow`)은 `private`으로 둔다.
- 저장소·API는 인터페이스로 받고 구현은 `data`에 둔다(`FavoritesRepository` ↔ `DataStoreFavoritesRepository`, `PlaceSearchApi` ↔ `KakaoPlaceSearchApi`). 테스트는 이 경계에서 가짜로 바꾼다.
- API 결과는 예외 대신 `ApiResult`(`Success`·`Failure`)로 돌려준다.

## 화면 코드

- 색은 `SunSeatTheme`, 간격·크기는 `Spacing`·`Sizes`의 토큰을 쓴다. 필요한 값이 없으면 토큰을 더하고 DESIGN.md도 고친다. dp 숫자를 직접 쓴 곳은 그림을 그리는 `SideTimeline`·`SeatSunDiagram`·`SunSeatIcons`뿐이다. 새로 늘리지 않는다.
- 문구는 `res/values/strings.xml`에 둔다. 이름은 `<화면>_<요소>`, 여러 화면이 쓰면 `common_`으로 시작한다(DESIGN.md 10장). 날짜 형식과 접근성 동작 이름 몇 개(`TimeSheet`)는 아직 코드에 있다.
- 어절 단위로 꺾는 글은 `WordText`로 그리고 `measureWords`로 잰다(DESIGN.md 4.4).
- 진동은 `rememberSunSeatHaptics()`로 받아 쓰고, 움직임 줄이기는 `SunSeatTheme.reduceMotion`으로 판단한다(DESIGN.md 7장).

## 빌드와 검사

- 의존성 버전은 `gradle/libs.versions.toml`에만 적고 `build.gradle.kts`에서는 `libs.*`로 부른다.
- lint에는 Compose 규칙(compose-lints)이 들어 있다. baseline 파일은 없다.
