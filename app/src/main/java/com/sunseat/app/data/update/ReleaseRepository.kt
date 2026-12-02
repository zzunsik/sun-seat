package com.sunseat.app.data.update

/** 배포한 릴리스를 읽는 곳(UPD-03). 새 버전 확인의 네트워크 접속은 이 저장소의 구현 하나에만 있다. */
fun interface ReleaseRepository {
    /**
     * 최신 정식 릴리스의 태그(예: `v0.2.0`). 네트워크가 없거나 응답을 읽지 못하면 null이다(UPD-06).
     * 요청에는 장소·경로·설정·기기 정보를 싣지 않는다.
     */
    suspend fun latestReleaseTag(): String?
}
