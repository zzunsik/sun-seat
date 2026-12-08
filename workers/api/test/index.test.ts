import { env, exports } from "cloudflare:workers";
import { afterEach, describe, expect, it, vi } from "vitest";
import { type Env, GROUPS, KMA_NUM_OF_ROWS, RETRY_AFTER_SECONDS, handleRequest, resolve } from "../src/index";
import wranglerSource from "../wrangler.jsonc?raw";

/** wrangler.jsonc(주석 포함 JSON)를 읽는다. 주석은 한 줄 전체로만 쓴다는 가정. */
type RateLimitConfig = { name: string; namespace_id: string; simple: { limit: number; period: number } };
type WorkerConfig = { name: string; secrets?: { required?: string[] }; ratelimits: RateLimitConfig[] };
const wrangler = JSON.parse(wranglerSource.replace(/^\s*\/\/.*$/gm, "")) as WorkerConfig & {
  env: Record<string, Partial<WorkerConfig>>;
};
const kakaoLimit = wrangler.ratelimits.find((r) => r.name === "KAKAO_RATE_LIMITER")!.simple;
const kmaLimit = wrangler.ratelimits.find((r) => r.name === "KMA_RATE_LIMITER")!.simple;

/** 테스트용 가짜 키. 실제 키가 아니다(vitest.config.ts와 같은 값). */
const KEY = "test-rest-key-not-real";
/** 기상청 API허브 가짜 키(vitest.config.ts와 같은 값). */
const KMA_KEY = "test-kma-key-not-real";
const BASE = "https://api.example";

/** 앱이 실제로 보내는 형태의 요청(공개 POI 서울역·강남역 근처 좌표)과 전달될 카카오 주소. */
const ALLOWED: Record<string, { request: string; upstream: string }> = {
  "local/search/keyword": {
    request: "/kakao/local/search/keyword?query=%EC%84%9C%EC%9A%B8%EC%97%AD&x=126.97&y=37.55&size=15",
    upstream: "https://dapi.kakao.com/v2/local/search/keyword.json",
  },
  "local/geo/coord2address": {
    request: "/kakao/local/geo/coord2address?x=126.97&y=37.55",
    upstream: "https://dapi.kakao.com/v2/local/geo/coord2address.json",
  },
  "routing/publictraffic": {
    request: "/kakao/routing/publictraffic?start_x=126.97&start_y=37.55&end_x=127.02&end_y=37.49",
    upstream: "https://dapi.kakao.com/v2/routing/publictraffic",
  },
  "navi/directions": {
    request: "/kakao/navi/directions?origin=126.97%2C37.55&destination=127.02%2C37.49",
    upstream: "https://apis-navi.kakaomobility.com/v1/directions",
  },
};
const req = (route: string) => ALLOWED[route]!.request;

interface Recorded {
  url: string;
  headers: Headers;
  method: string;
}

function fakeUpstream(respond: (url: string) => Response = () => Response.json({ documents: [] })) {
  const calls: Recorded[] = [];
  const fetcher = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = input.toString();
    calls.push({ url, headers: new Headers(init?.headers), method: init?.method ?? "GET" });
    return respond(url);
  }) as typeof fetch;
  return { calls, fetcher };
}

function testEnv(
  allow = true,
  key: string | undefined | null = KEY,
  kmaKey: string | undefined | null = KMA_KEY,
): { env: Env; keys: string[]; limited: string[] } {
  const keys: string[] = [];
  const limited: string[] = [];
  const limiter = (name: string) =>
    ({
      limit: async ({ key: k }: { key: string }) => {
        keys.push(k);
        limited.push(name);
        return { success: allow };
      },
    }) as unknown as RateLimit;
  return {
    env: {
      KAKAO_REST_API_KEY: key ?? undefined,
      KAKAO_RATE_LIMITER: limiter("kakao"),
      KMA_API_HUB_KEY: kmaKey ?? undefined,
      KMA_RATE_LIMITER: limiter("kma"),
    },
    keys,
    limited,
  };
}

function get(path: string, init: RequestInit = {}): Request {
  return new Request(BASE + path, { headers: { "cf-connecting-ip": "203.0.113.7" }, ...init });
}

describe("허용 목록", () => {
  it("경로 묶음은 kakao·kma 둘, 카카오에서 앱이 쓰는 경로는 이 4개뿐이다", () => {
    expect(Object.keys(GROUPS)).toEqual(["kakao", "kma"]);
    expect(Object.keys(GROUPS.kakao!.routes).sort()).toEqual(Object.keys(ALLOWED).sort());
  });

  for (const [route, { request, upstream }] of Object.entries(ALLOWED)) {
    it(`/kakao/${route}는 ${upstream}로 전달하고 키를 서버에서 붙인다`, async () => {
      const { env } = testEnv();
      const up = fakeUpstream();
      const res = await handleRequest(get(request), env, up.fetcher);
      expect(res.status).toBe(200);
      expect(up.calls).toHaveLength(1);
      const call = up.calls[0]!;
      const target = new URL(call.url);
      expect(target.origin + target.pathname).toBe(upstream);
      expect(target.search).toBe(new URL(BASE + request).search);
      expect(call.method).toBe("GET");
      expect(call.headers.get("authorization")).toBe(`KakaoAK ${KEY}`);
    });
  }

  it("앱이 보낸 헤더는 카카오로 넘기지 않는다", async () => {
    const { env } = testEnv();
    const up = fakeUpstream();
    await handleRequest(
      get(req("navi/directions"), { headers: { authorization: "KakaoAK client-key", cookie: "a=b", "cf-connecting-ip": "203.0.113.7" } }),
      env,
      up.fetcher,
    );
    expect(up.calls[0]!.headers.get("authorization")).toBe(`KakaoAK ${KEY}`);
    expect(up.calls[0]!.headers.get("cookie")).toBeNull();
  });

  const notFound = [
    "/",
    "/kakao",
    "/kakao/",
    "/v2/local/search/keyword.json?query=a",
    "/v1/directions?origin=1,2&destination=3,4",
    "/naver/local/search/keyword?query=a",
    "/Kakao/navi/directions?origin=1,2&destination=3,4",
    "/__proto__/x",
    "/constructor/x",
  ];
  for (const path of notFound) {
    it(`모르는 묶음 ${path}는 404이고 외부 API·호출 제한을 건드리지 않는다`, async () => {
      const { env, keys } = testEnv();
      const up = fakeUpstream();
      const res = await handleRequest(get(path), env, up.fetcher);
      expect(res.status).toBe(404);
      expect(up.calls).toHaveLength(0);
      expect(keys).toHaveLength(0);
    });
  }

  const forbidden = [
    "/kakao/local/search/address?query=a",
    "/kakao/local/search/category?category_group_code=SW8",
    "/kakao/v2/local/search/keyword.json?query=a",
    "/kakao/navi/directions/?origin=1,2&destination=3,4",
    "/kakao/navi/waypoints?origin=1,2&destination=3,4",
    "/kakao/local/search/keyword?query=a&radius=100",
    "/kakao/local/search/keyword?query=a&query=b",
    "/kakao/local/search/keyword",
    "/kakao/local/geo/coord2address?x=1",
    "/kakao/navi/directions?origin=1,2&destination=3,4&waypoints=5,6",
    "/kakao/routing/publictraffic?start_x=1&start_y=2&end_x=3",
    `/kakao/local/search/keyword?query=${"a".repeat(201)}`,
    "/kakao/local%2Fsearch%2Fkeyword?query=a",
    "/kakao/toString?x=1",
    "/kakao/__proto__?x=1",
  ];
  for (const path of forbidden) {
    it(`허용 밖 요청 ${path.slice(0, 60)}는 403이고 외부 API·호출 제한을 건드리지 않는다`, async () => {
      const { env, keys } = testEnv();
      const up = fakeUpstream();
      const res = await handleRequest(get(path), env, up.fetcher);
      expect(res.status).toBe(403);
      expect(up.calls).toHaveLength(0);
      expect(keys).toHaveLength(0);
    });
  }

  it("앱이 보낸 쿼리 인코딩을 그대로 전달한다(공백 %20을 +로 바꾸지 않는다)", async () => {
    const { env } = testEnv();
    const up = fakeUpstream();
    await handleRequest(get("/kakao/local/search/keyword?query=%EC%84%9C%EC%9A%B8%EC%97%AD%20%EA%B4%91%EC%9E%A5&size=15"), env, up.fetcher);
    expect(new URL(up.calls[0]!.url).search).toBe("?query=%EC%84%9C%EC%9A%B8%EC%97%AD%20%EA%B4%91%EC%9E%A5&size=15");
  });

  it("resolve는 허용 경로의 외부 호스트만 고른다", () => {
    const r = resolve(new URL(BASE + req("navi/directions")));
    expect(r.kind === "ok" && r.target.host).toBe("apis-navi.kakaomobility.com");
  });
});

describe("메서드", () => {
  for (const method of ["POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS"]) {
    it(`${method}는 405이고 외부 API를 부르지 않는다`, async () => {
      const { env } = testEnv();
      const up = fakeUpstream();
      const res = await handleRequest(get(req("navi/directions"), { method }), env, up.fetcher);
      expect(res.status).toBe(405);
      expect(res.headers.get("allow")).toBe("GET");
      expect(up.calls).toHaveLength(0);
    });
  }
});

describe("호출 제한", () => {
  it("상한을 넘으면 카카오를 부르지 않고 429", async () => {
    const { env, keys } = testEnv(false);
    const up = fakeUpstream();
    const res = await handleRequest(get(req("local/search/keyword")), env, up.fetcher);
    expect(res.status).toBe(429);
    expect(res.headers.get("retry-after")).toBe(String(kakaoLimit.period));
    expect(up.calls).toHaveLength(0);
    expect(keys).toEqual(["203.0.113.7"]);
  });

  it("CF-Connecting-IP를 키로 센다(X-Forwarded-For는 믿지 않는다)", async () => {
    const { env, keys } = testEnv();
    const up = fakeUpstream();
    await handleRequest(get(req("navi/directions"), { headers: { "cf-connecting-ip": "198.51.100.1", "x-forwarded-for": "192.0.2.9" } }), env, up.fetcher);
    expect(keys).toEqual(["198.51.100.1"]);
  });
});

describe("응답", () => {
  for (const status of [200, 400, 401, 403, 429, 500, 503]) {
    it(`카카오 상태 ${status}와 본문을 그대로 돌려준다`, async () => {
      const { env } = testEnv();
      const body = JSON.stringify({ code: -10, msg: `status ${status}` });
      const up = fakeUpstream(() => new Response(body, { status, headers: { "content-type": "application/json;charset=UTF-8", "set-cookie": "s=1" } }));
      const res = await handleRequest(get(req("routing/publictraffic")), env, up.fetcher);
      expect(res.status).toBe(status);
      expect(await res.text()).toBe(body);
      expect(res.headers.get("content-type")).toBe("application/json;charset=UTF-8");
      expect(res.headers.get("set-cookie")).toBeNull();
    });
  }

  it("키와 인증 헤더는 응답에 나오지 않는다(카카오가 되돌려 보내도 가린다)", async () => {
    const { env } = testEnv();
    const up = fakeUpstream(() => new Response(`{"echo":"KakaoAK ${KEY}"}`, { status: 401, headers: { authorization: `KakaoAK ${KEY}`, "x-echo": KEY } }));
    const res = await handleRequest(get(req("navi/directions")), env, up.fetcher);
    const text = await res.text();
    expect(text).not.toContain(KEY);
    for (const [, value] of res.headers) expect(value).not.toContain(KEY);
    expect(res.headers.get("authorization")).toBeNull();
  });

  it("Retry-After는 wrangler.jsonc의 호출 제한 기간과 같다(모든 묶음)", () => {
    expect(RETRY_AFTER_SECONDS).toBe(kakaoLimit.period);
    for (const r of wrangler.ratelimits) expect(RETRY_AFTER_SECONDS).toBe(r.simple.period);
  });

  it("리디렉션을 따르지 않고(키가 다른 호스트로 가지 않게) 시간 제한을 건다", async () => {
    const { env } = testEnv();
    const inits: (RequestInit | undefined)[] = [];
    const res = await handleRequest(get(req("navi/directions")), env, (async (_: RequestInfo | URL, init?: RequestInit) => {
      inits.push(init);
      return new Response(null, { status: 302, headers: { location: "https://elsewhere.example/" } });
    }) as typeof fetch);
    expect(inits[0]?.redirect).toBe("manual");
    expect(inits[0]?.signal).toBeInstanceOf(AbortSignal);
    expect(res.status).toBe(502);
    expect(res.headers.get("location")).toBeNull();
  });

  it("본문이 없는 상태(204)도 그대로 돌려준다", async () => {
    const { env } = testEnv();
    const res = await handleRequest(get(req("navi/directions")), env, fakeUpstream(() => new Response(null, { status: 204 })).fetcher);
    expect(res.status).toBe(204);
  });

  it("카카오에 닿지 못하면 502이고 오류 내용을 넘기지 않는다", async () => {
    const { env } = testEnv();
    const res = await handleRequest(get(req("navi/directions")), env, (async () => {
      throw new TypeError(`network ${KEY}`);
    }) as typeof fetch);
    expect(res.status).toBe(502);
    expect(await res.text()).not.toContain(KEY);
  });

  it("시크릿이 없으면 카카오를 부르지 않고 503", async () => {
    for (const key of [null, "", "  "]) {
      const { env } = testEnv(true, key);
      const up = fakeUpstream();
      const res = await handleRequest(get(req("navi/directions")), env, up.fetcher);
      expect(res.status).toBe(503);
      expect(up.calls).toHaveLength(0);
    }
  });

  it("로그에 키를 남기지 않는다", async () => {
    const spies = (["log", "info", "warn", "error", "debug"] as const).map((m) => vi.spyOn(console, m));
    try {
      const { env } = testEnv();
      await handleRequest(get(req("navi/directions")), env, fakeUpstream(() => new Response("x", { status: 500 })).fetcher);
      await handleRequest(get(req("navi/directions")), env, (async () => { throw new Error("down"); }) as typeof fetch);
      for (const spy of spies) for (const args of spy.mock.calls) expect(JSON.stringify(args)).not.toContain(KEY);
    } finally {
      spies.forEach((s) => s.mockRestore());
    }
  });
});

/** wrangler.jsonc의 실제 바인딩(호출 제한·시크릿)으로 Worker 전체를 돌린다. */
describe("배포 설정으로 실행", () => {
  afterEach(() => vi.restoreAllMocks());

  it("wrangler.jsonc에 kakao·kma 호출 제한 바인딩이 있다", () => {
    expect(typeof env.KAKAO_RATE_LIMITER?.limit).toBe("function");
    expect(typeof env.KMA_RATE_LIMITER?.limit).toBe("function");
  });

  it("허용 경로는 키를 붙여 전달하고, 모르는 묶음은 404·허용 밖은 403·POST는 405", async () => {
    const upstream = vi.spyOn(globalThis, "fetch").mockImplementation(async () => Response.json({ documents: [] }));
    const ok = await exports.default.fetch(get(req("local/geo/coord2address")));
    expect(ok.status).toBe(200);
    expect(upstream).toHaveBeenCalledTimes(1);
    const [url, init] = upstream.mock.calls[0]!;
    expect(String(url)).toBe("https://dapi.kakao.com/v2/local/geo/coord2address.json?x=126.97&y=37.55");
    expect(new Headers(init?.headers).get("authorization")).toBe(`KakaoAK ${KEY}`);
    expect(await ok.text()).not.toContain(KEY);

    expect((await exports.default.fetch(get("/v2/local/search/address.json?query=a"))).status).toBe(404);
    expect((await exports.default.fetch(get("/kakao/local/search/address?query=a"))).status).toBe(403);
    expect((await exports.default.fetch(get(req("navi/directions"), { method: "POST" }))).status).toBe(405);
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it("한 IP가 상한(wrangler.jsonc 값)을 넘으면 429이고 그 요청은 카카오로 가지 않는다", async () => {
    const upstream = vi.spyOn(globalThis, "fetch").mockImplementation(async () => Response.json({ documents: [] }));
    const request = () => get(req("local/search/keyword"), { headers: { "cf-connecting-ip": "198.51.100.200" } });
    const statuses: number[] = [];
    // 로컬 카운터는 시계에 맞춘 창이라 창 경계를 넘을 수 있다. 상한의 두 배 남짓까지 보내 429가 나오는지 본다.
    for (let i = 0; i < kakaoLimit.limit * 2 + 10 && !statuses.includes(429); i++) {
      statuses.push((await exports.default.fetch(request())).status);
    }
    expect(statuses).toContain(429);
    expect(statuses.filter((s) => s === 200).length).toBeGreaterThanOrEqual(kakaoLimit.limit);
    expect(statuses.every((s) => s === 200 || s === 429)).toBe(true);
    // 429는 카카오를 부르지 않는다: 카카오 호출 수 = 200 응답 수.
    expect(upstream).toHaveBeenCalledTimes(statuses.filter((s) => s === 200).length);
    // 다른 IP는 영향을 받지 않는다.
    const other = await exports.default.fetch(get(req("local/search/keyword"), { headers: { "cf-connecting-ip": "198.51.100.201" } }));
    expect(other.status).toBe(200);
  });
});

/** 운영(최상위)과 개발(env.development) Worker는 같은 허용 목록·호출 제한을 쓴다(#191). */
describe("배포 환경", () => {
  const dev = wrangler.env.development!;

  it("운영은 api, 개발은 api-dev로 배포된다", () => {
    expect(wrangler.name).toBe("api");
    expect(dev.name).toBe("api-dev");
    expect(Object.keys(wrangler.env)).toEqual(["development"]);
  });

  it("개발 환경은 운영과 같은 호출 제한 바인딩·상한·기간을 쓰고 카운터(namespace_id)만 따로 쓴다", () => {
    // ratelimits는 환경으로 이어지지 않는다. 빠지면 개발 Worker에 호출 제한이 없게 된다.
    expect(dev.ratelimits?.map((r) => [r.name, r.simple])).toEqual(wrangler.ratelimits.map((r) => [r.name, r.simple]));
    const prodIds = wrangler.ratelimits.map((r) => r.namespace_id);
    for (const r of dev.ratelimits!) expect(prodIds).not.toContain(r.namespace_id);
  });

  it("개발 환경도 카카오 키 시크릿을 필수로 둔다", () => {
    expect(wrangler.secrets?.required).toContain("KAKAO_REST_API_KEY");
    expect(dev.secrets?.required).toEqual(wrangler.secrets?.required);
  });

  it("운영·개발 모두 기상청 키 시크릿을 필수로 두고, 필수 시크릿 목록이 같다", () => {
    expect(wrangler.secrets?.required).toEqual(["KAKAO_REST_API_KEY", "KMA_API_HUB_KEY"]);
    expect(dev.secrets?.required).toEqual(["KAKAO_REST_API_KEY", "KMA_API_HUB_KEY"]);
  });

  it("묶음마다 운영·개발 모두 호출 제한 바인딩이 있고, 카운터(namespace_id)는 어느 둘도 겹치지 않는다", () => {
    const bindings = ["KAKAO_RATE_LIMITER", "KMA_RATE_LIMITER"];
    expect(wrangler.ratelimits.map((r) => r.name)).toEqual(bindings);
    expect(dev.ratelimits?.map((r) => r.name)).toEqual(bindings);
    const ids = [...wrangler.ratelimits, ...dev.ratelimits!].map((r) => r.namespace_id);
    expect(new Set(ids).size).toBe(ids.length);
    for (const id of ids) expect(id).toMatch(/^[1-9][0-9]*$/);
  });

  it("관측 trace를 켜지 않는다(바깥 호출 주소에 든 기상청 키가 Cloudflare 관측 저장소에 남지 않게)", () => {
    const configs = [wrangler, dev] as { observability?: { enabled?: boolean; traces?: { enabled?: boolean } } }[];
    for (const config of configs) expect(config.observability?.traces?.enabled ?? false).toBe(false);
  });

  it("묶음마다 쓰는 바인딩·시크릿이 wrangler.jsonc에 있다", async () => {
    const { env: fake } = testEnv();
    expect(GROUPS.kakao!.limiter(fake)).toBe(fake.KAKAO_RATE_LIMITER);
    expect(GROUPS.kma!.limiter(fake)).toBe(fake.KMA_RATE_LIMITER);
  });
});

/** 기상청 API허브 단기예보 묶음(#261, WTH-02·WTH-09). 키는 쿼리 파라미터 authKey로 붙는다. */
describe("kma 묶음", () => {
  const KMA_UPSTREAM = "https://apihub.kma.go.kr/api/typ02/openApi/VilageFcstInfoService_2.0/getVilageFcst";
  const OK = "/kma/vilage-fcst?nx=60&ny=127&base_date=20261208&base_time=0500";
  /** 손으로 만든 최소 응답(실제 응답 원문 아님). */
  const fixture = (extra = "") =>
    JSON.stringify({
      response: {
        header: { resultCode: "00", resultMsg: "NORMAL_SERVICE" },
        body: {
          dataType: "JSON",
          items: { item: [{ category: "SKY", fcstDate: "20261208", fcstTime: "0600", fcstValue: "4", nx: 60, ny: 127, extra }] },
          pageNo: 1,
          numOfRows: Number(KMA_NUM_OF_ROWS),
          totalCount: 1,
        },
      },
    });

  it("허용 경로는 vilage-fcst 하나다", () => {
    expect(Object.keys(GROUPS.kma!.routes)).toEqual(["vilage-fcst"]);
  });

  it("앱이 보낸 격자·발표 시각 뒤에 고정 파라미터와 키를 붙여 API허브로 전달하고, 키는 헤더로 보내지 않는다", async () => {
    const { env, limited } = testEnv();
    const up = fakeUpstream(() => new Response(fixture(), { headers: { "content-type": "application/json;charset=UTF-8" } }));
    const res = await handleRequest(get(OK), env, up.fetcher);
    expect(res.status).toBe(200);
    expect(await res.text()).toBe(fixture());
    expect(limited).toEqual(["kma"]);
    expect(up.calls).toHaveLength(1);
    const call = up.calls[0]!;
    const target = new URL(call.url);
    expect(target.origin + target.pathname).toBe(KMA_UPSTREAM);
    expect(target.search).toBe(
      `?nx=60&ny=127&base_date=20261208&base_time=0500&pageNo=1&numOfRows=${KMA_NUM_OF_ROWS}&dataType=JSON&authKey=${KMA_KEY}`,
    );
    expect(call.headers.get("authorization")).toBeNull();
    for (const [, value] of call.headers) expect(value).not.toContain(KMA_KEY);
  });

  it("카카오 키는 기상청에, 기상청 키는 카카오에 보내지 않는다", async () => {
    const { env } = testEnv();
    const up = fakeUpstream();
    await handleRequest(get(OK), env, up.fetcher);
    await handleRequest(get(req("navi/directions")), env, up.fetcher);
    expect(up.calls[0]!.url).not.toContain(KEY);
    for (const [, value] of up.calls[0]!.headers) expect(value).not.toContain(KEY);
    expect(up.calls[1]!.url).not.toContain(KMA_KEY);
    for (const [, value] of up.calls[1]!.headers) expect(value).not.toContain(KMA_KEY);
  });

  it("키에 주소에서 인코딩되는 글자가 있으면 인코딩해 붙인다(다른 파라미터로 끊기지 않게)", async () => {
    const { env } = testEnv(true, KEY, "k&y=1+/");
    const up = fakeUpstream();
    await handleRequest(get(OK), env, up.fetcher);
    const target = new URL(up.calls[0]!.url);
    expect(target.searchParams.getAll("authKey")).toEqual(["k&y=1+/"]);
    expect(target.searchParams.has("y")).toBe(false);
  });

  const forbidden = [
    // 필수 파라미터 없음
    "/kma/vilage-fcst",
    "/kma/vilage-fcst?nx=60&ny=127&base_date=20261208",
    "/kma/vilage-fcst?ny=127&base_date=20261208&base_time=0500",
    // 모르는 파라미터
    `${OK}&fcstDate=20261208`,
    `${OK}&serviceKey=x`,
    `${OK}&AuthKey=x`,
    // 게이트웨이가 붙이는 파라미터(고정·키)를 앱이 보냄. 인코딩한 이름도 같다.
    `${OK}&authKey=x`,
    `${OK}&auth%4Bey=x`,
    `${OK}&numOfRows=10`,
    `${OK}&pageNo=2`,
    `${OK}&dataType=XML`,
    "/kma/vilage-fcst?authKey=x&nx=60&ny=127&base_date=20261208&base_time=0500",
    // 중복
    `${OK}&nx=61`,
    // 형식이 다름(쿼리 구분자·인코딩으로 다른 파라미터를 끼워 넣는 시도 포함)
    "/kma/vilage-fcst?nx=60;authKey=x&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst?nx=60%26authKey%3Dx&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst?nx=60&ny=127&base_date=2026-12-08&base_time=0500",
    "/kma/vilage-fcst?nx=60&ny=127&base_date=20261208&base_time=05",
    "/kma/vilage-fcst?nx=-1&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst?nx=1000&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst?nx=&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst?nx=%EF%BC%96%EF%BC%90&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst?nx=60%0A&ny=127&base_date=20261208&base_time=0500",
    // 허용 밖 경로
    "/kma/getVilageFcst?nx=60&ny=127&base_date=20261208&base_time=0500",
    "/kma/VilageFcstInfoService_2.0/getVilageFcst?nx=60&ny=127&base_date=20261208&base_time=0500",
    "/kma/vilage-fcst/?nx=60&ny=127&base_date=20261208&base_time=0500",
    "/kma/getUltraSrtFcst?nx=60&ny=127&base_date=20261208&base_time=0500",
    "/kma/toString?nx=1",
    // 묶음을 섞음
    "/kakao/vilage-fcst?nx=60&ny=127&base_date=20261208&base_time=0500",
    "/kma/local/search/keyword?query=a",
  ];
  for (const path of forbidden) {
    it(`허용 밖 요청 ${path.slice(0, 70)}는 403이고 외부 API·호출 제한을 건드리지 않는다`, async () => {
      const { env, keys } = testEnv();
      const up = fakeUpstream();
      const res = await handleRequest(get(path), env, up.fetcher);
      expect(res.status).toBe(403);
      expect(up.calls).toHaveLength(0);
      expect(keys).toHaveLength(0);
    });
  }

  it("허용 목록과 게이트웨이가 붙이는 이름(고정·키)은 겹치지 않는다", () => {
    for (const group of Object.values(GROUPS)) {
      for (const route of Object.values(group.routes)) {
        const reserved = [...Object.keys(route.fixed ?? {}), ...(group.authParams ?? [])];
        for (const name of reserved) expect(route.params).not.toContain(name);
      }
    }
    const { env } = testEnv();
    expect(Object.keys(GROUPS.kma!.auth(env)?.query ?? {})).toEqual(GROUPS.kma!.authParams);
  });

  it("앱이 끝에 &를 붙여도 빈 조각 없이 고정 파라미터를 잇는다", async () => {
    const { env } = testEnv();
    const up = fakeUpstream();
    await handleRequest(get(`${OK}&`), env, up.fetcher);
    expect(new URL(up.calls[0]!.url).search).toBe(
      `?nx=60&ny=127&base_date=20261208&base_time=0500&pageNo=1&numOfRows=${KMA_NUM_OF_ROWS}&dataType=JSON&authKey=${KMA_KEY}`,
    );
  });

  it("본문을 받는 도중 끊기거나 시간이 지나면 502이고 키가 나오지 않는다", async () => {
    const { env } = testEnv();
    for (const error of [new TypeError(`reset ${KMA_KEY}`), new DOMException(`timed out ${KMA_KEY}`, "TimeoutError")]) {
      const stream = new ReadableStream({
        start(controller) {
          controller.enqueue(new TextEncoder().encode('{"response":'));
          controller.error(error);
        },
      });
      const res = await handleRequest(get(OK), env, fakeUpstream(() => new Response(stream, { status: 200 })).fetcher);
      expect(res.status).toBe(502);
      expect(await res.json()).toEqual({ error: "upstream_unavailable" });
    }
  });

  it("상한을 넘으면 API허브를 부르지 않고 429", async () => {
    const { env, keys, limited } = testEnv(false);
    const up = fakeUpstream();
    const res = await handleRequest(get(OK), env, up.fetcher);
    expect(res.status).toBe(429);
    expect(res.headers.get("retry-after")).toBe(String(kmaLimit.period));
    expect(up.calls).toHaveLength(0);
    expect(keys).toEqual(["203.0.113.7"]);
    expect(limited).toEqual(["kma"]);
  });

  it("시크릿이 없으면 API허브를 부르지 않고 503(카카오 키만 있어도)", async () => {
    for (const kmaKey of [null, "", "  "]) {
      const { env } = testEnv(true, KEY, kmaKey);
      const up = fakeUpstream();
      const res = await handleRequest(get(OK), env, up.fetcher);
      expect(res.status).toBe(503);
      expect(up.calls).toHaveLength(0);
    }
  });

  it("API허브 상태와 본문을 그대로 돌려주되, 본문·헤더에 되돌아온 키는 날것·인코딩 모두 가린다", async () => {
    const key = "kma/key+1";
    const { env } = testEnv(true, KEY, key);
    const echoed = `${KMA_UPSTREAM}?authKey=${encodeURIComponent(key)} raw=${key}`;
    for (const status of [200, 400, 401, 403, 500]) {
      const up = fakeUpstream(
        () =>
          new Response(fixture(echoed), {
            status,
            headers: { "content-type": "application/json", location: echoed, "x-echo": key, "set-cookie": "s=1" },
          }),
      );
      const res = await handleRequest(get(OK), env, up.fetcher);
      expect(res.status).toBe(status);
      const text = await res.text();
      expect(text).not.toContain(key);
      expect(text).not.toContain(encodeURIComponent(key));
      expect(text).toContain("[redacted]");
      expect(text).toBe(fixture(echoed).split(encodeURIComponent(key)).join("[redacted]").split(key).join("[redacted]"));
      expect([...res.headers.keys()].sort()).toEqual(["cache-control", "content-type"]);
    }
  });

  it("리디렉션을 따르지 않고 502로 바꾸며, 이동 주소(키가 든 주소)를 넘기지 않는다", async () => {
    const { env } = testEnv();
    const inits: (RequestInit | undefined)[] = [];
    const res = await handleRequest(get(OK), env, (async (_: RequestInfo | URL, init?: RequestInit) => {
      inits.push(init);
      return new Response(`moved ${KMA_KEY}`, { status: 301, headers: { location: `https://elsewhere.example/?authKey=${KMA_KEY}` } });
    }) as typeof fetch);
    expect(inits[0]?.redirect).toBe("manual");
    expect(inits[0]?.signal).toBeInstanceOf(AbortSignal);
    expect(res.status).toBe(502);
    expect(res.headers.get("location")).toBeNull();
    expect(await res.text()).not.toContain(KMA_KEY);
  });

  it("API허브에 닿지 못하면 502이고, 키가 든 주소가 담긴 오류도 응답·로그에 나오지 않는다", async () => {
    const spies = (["log", "info", "warn", "error", "debug"] as const).map((m) => vi.spyOn(console, m));
    try {
      const { env } = testEnv();
      for (const fail of [
        async (input: RequestInfo | URL) => {
          throw new TypeError(`fetch failed: ${input.toString()}`);
        },
        async () => {
          throw new DOMException(`timed out ${KMA_KEY}`, "TimeoutError");
        },
      ]) {
        const res = await handleRequest(get(OK), env, fail as typeof fetch);
        expect(res.status).toBe(502);
        const text = await res.text();
        expect(text).not.toContain(KMA_KEY);
        expect(text).not.toContain("apihub");
        for (const [, value] of res.headers) expect(value).not.toContain(KMA_KEY);
      }
      await handleRequest(get(OK), env, fakeUpstream(() => new Response(`err ${KMA_KEY}`, { status: 500 })).fetcher);
      for (const spy of spies) {
        for (const args of spy.mock.calls) {
          expect(JSON.stringify(args)).not.toContain(KMA_KEY);
          expect(JSON.stringify(args)).not.toContain("authKey");
        }
      }
    } finally {
      spies.forEach((s) => s.mockRestore());
    }
  });

  it("고정 행 수는 하루 8번 발표분 가운데 가장 긴 것(실측 1,052행, README)을 한 쪽에 담는다", () => {
    expect(Number(KMA_NUM_OF_ROWS)).toBeGreaterThanOrEqual(1052);
    expect(GROUPS.kma!.routes["vilage-fcst"]!.fixed).toEqual({ pageNo: "1", numOfRows: KMA_NUM_OF_ROWS, dataType: "JSON" });
  });
});

/** wrangler.jsonc의 실제 바인딩·가짜 시크릿으로 kma 묶음을 Worker 전체에서 돌린다. */
describe("배포 설정으로 실행(kma)", () => {
  afterEach(() => vi.restoreAllMocks());
  const OK = "/kma/vilage-fcst?nx=60&ny=127&base_date=20261208&base_time=0500";

  it("허용 경로는 키를 쿼리에 붙여 API허브로 전달하고, 응답에 키가 나오지 않는다", async () => {
    const upstream = vi.spyOn(globalThis, "fetch").mockImplementation(async () => Response.json({ response: { header: { resultCode: "00" } } }));
    const ok = await exports.default.fetch(get(OK, { headers: { "cf-connecting-ip": "198.51.100.50" } }));
    expect(ok.status).toBe(200);
    expect(upstream).toHaveBeenCalledTimes(1);
    const [url, init] = upstream.mock.calls[0]!;
    expect(String(url)).toBe(
      `https://apihub.kma.go.kr/api/typ02/openApi/VilageFcstInfoService_2.0/getVilageFcst?nx=60&ny=127&base_date=20261208&base_time=0500&pageNo=1&numOfRows=${KMA_NUM_OF_ROWS}&dataType=JSON&authKey=${KMA_KEY}`,
    );
    expect(new Headers(init?.headers).get("authorization")).toBeNull();
    expect(await ok.text()).not.toContain(KMA_KEY);
    expect((await exports.default.fetch(get(`${OK}&authKey=x`))).status).toBe(403);
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it("한 IP가 kma 상한(wrangler.jsonc 값)을 넘으면 429이고, kma 카운터는 kakao와 따로다", async () => {
    const upstream = vi.spyOn(globalThis, "fetch").mockImplementation(async () => Response.json({}));
    const ip = { "cf-connecting-ip": "198.51.100.210" };
    const statuses: number[] = [];
    for (let i = 0; i < kmaLimit.limit * 2 + 10 && !statuses.includes(429); i++) {
      statuses.push((await exports.default.fetch(get(OK, { headers: ip }))).status);
    }
    expect(statuses).toContain(429);
    expect(statuses.filter((s) => s === 200).length).toBeGreaterThanOrEqual(kmaLimit.limit);
    expect(statuses.every((s) => s === 200 || s === 429)).toBe(true);
    expect(upstream).toHaveBeenCalledTimes(statuses.filter((s) => s === 200).length);
    // 같은 IP라도 kakao 묶음은 막히지 않는다.
    expect((await exports.default.fetch(get(req("local/geo/coord2address"), { headers: ip }))).status).toBe(200);
  });
});
