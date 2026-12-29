package com.sunseat.app.domain

/** UNKNOWN includes conflicting or missing source data; it must never imply sunlight. */
enum class GroundLevel { ABOVE, BELOW, UNKNOWN }

/**
 * 내장 데이터가 있는 도시철도 지역(#317). 다른 지역의 노선도 이름이 같으므로("1호선") 구간 좌표로 지역을 먼저 정한다.
 * 범위 값의 근거와 지역별 노선은 docs/subway-ground-data.md "지역 구분"에 있다. 범위는 서로 겹치지 않는다.
 *
 * @property lines 이 지역에서 찾을 수 있는 `subway_ground.csv`의 노선 이름
 * @property aliases 경로 응답의 노선 이름 → `subway_ground.csv`의 노선 이름
 */
enum class SubwayRegion(
    internal val latitudes: ClosedFloatingPointRange<Double>,
    internal val longitudes: ClosedFloatingPointRange<Double>,
    internal val lines: Set<String>,
    internal val aliases: Map<String, String> = emptyMap(),
) {
    CAPITAL(
        36.7..38.2, 126.3..127.8,
        setOf(
            "1호선", "2호선", "3호선", "4호선", "5호선", "6호선", "7호선", "8호선",
            "경강선", "경의중앙선", "경춘선", "서해선", "수인분당선", "인천1호선", "인천2호선",
        ),
    ),
    GWANGJU(35.0..35.3, 126.6..127.1, setOf("광주1호선"), mapOf("1호선" to "광주1호선")),
    DAEGU(35.7..36.3, 128.2..128.9, setOf("대경선")),
    BUSAN_ULSAN(34.9..35.65, 128.7..129.5, setOf("동해선")),
    ;

    private operator fun contains(point: LatLng) = point.latitude in latitudes && point.longitude in longitudes

    companion object {
        /** 모든 좌표가 한 지역 안에 있을 때만 그 지역이다. 좌표가 없거나 벗어난 좌표가 있으면 null. */
        fun of(path: List<LatLng>): SubwayRegion? =
            if (path.isEmpty()) null else entries.firstOrNull { region -> path.all { it in region } }
    }
}

/** Bundled, offline station lookup. Keys always include the line to distinguish transfer platforms. */
class SubwayGroundData private constructor(private val stations: Map<Pair<String, String>, GroundLevel>) {
    /** [region]을 모르거나 그 지역 데이터에 없는 노선이면 UNKNOWN. 다른 지역의 같은 이름 노선으로 대신하지 않는다. */
    fun level(region: SubwayRegion?, line: String, station: String): GroundLevel {
        val name = normalizeLine(line)
        val dataLine = region?.aliases?.get(name) ?: name
        if (region == null || dataLine !in region.lines) return GroundLevel.UNKNOWN
        return stations[dataLine to normalizeStation(station)] ?: GroundLevel.UNKNOWN
    }

    fun section(region: SubwayRegion?, line: String, stops: List<String>): GroundLevel {
        if (stops.size < 2) return GroundLevel.UNKNOWN
        val levels = stops.map { level(region, line, it) }
        return when {
            levels.all { it == GroundLevel.ABOVE } -> GroundLevel.ABOVE
            levels.any { it == GroundLevel.BELOW } -> GroundLevel.BELOW
            else -> GroundLevel.UNKNOWN
        }
    }

    companion object {
        val bundled: SubwayGroundData by lazy {
            val stream = checkNotNull(SubwayGroundData::class.java.getResourceAsStream("/subway_ground.csv"))
            stream.bufferedReader().use { parse(it.readText()) }
        }

        internal fun parse(csv: String): SubwayGroundData {
            val entries = csv.lineSequence().drop(1).filter { it.isNotBlank() }.map { row ->
                val cells = row.split(',')
                require(cells.size == 3) { "Invalid station row" }
                (normalizeLine(cells[0]) to normalizeStation(cells[1])) to GroundLevel.valueOf(cells[2])
            }.groupBy({ it.first }, { it.second })
            return SubwayGroundData(entries.mapValues { (_, values) -> values.distinct().singleOrNull() ?: GroundLevel.UNKNOWN })
        }

        fun normalizeStation(name: String): String = name
            .replace(Regex("\\([^)]*\\)|（[^）]*）"), "")
            .replace(Regex("\\s+"), "").removeSuffix("역")

        private fun normalizeLine(name: String): String {
            val compact = name.replace(Regex("\\s+"), "")
                .removePrefix("수도권").removePrefix("서울지하철").removePrefix("서울")
            return when (compact) {
                "수인분당", "분당선", "수인선", "수인·분당선", "수인ㆍ분당선" -> "수인분당선"
                "경의중앙", "경의·중앙선", "경의ㆍ중앙선" -> "경의중앙선"
                else -> compact
            }
        }
    }
}
