// Pencarian YouTube tanpa API key. Dipanggil dari worker.js lewat GET /youtube-search?q=...
// Prioritas 1: Innertube (endpoint internal WEB YouTube). Prioritas 2: instance Invidious publik sebagai cadangan.
// Hanya untuk pengguna yang sudah login (token Firebase dicek lewat Identity Toolkit).

const INNERTUBE_URL = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false";
const INNERTUBE_CLIENT_VERSION = "2.20241120.01.00";
// Filter "video" milik YouTube (bukan video siaran/playlist/channel).
const VIDEO_ONLY_PARAMS = "EgIQAQ==";
// Ubah daftar ini bila instance tidak aktif. Instance dicoba berurutan dengan timeout pendek.
const FALLBACK_INSTANCES = [
  "https://yewtu.be",
  "https://invidious.nerdvpn.de",
  "https://inv.nadeko.net",
];
const MAX_ITEMS = 15;
const TIMEOUT_MS = 4000;

export async function verifyFirebaseUid(request, env) {
  const token = (request.headers.get("Authorization") || "").replace(/^Bearer /, "");
  if (!token) return null;
  const lookup = await fetch(
    `https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${env.FIREBASE_API_KEY}`,
    { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ idToken: token }) },
  );
  if (!lookup.ok) return null;
  return (await lookup.json())?.users?.[0]?.localId ?? null;
}

function formatSeconds(total) {
  const s = Math.max(0, Math.floor(Number(total) || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = String(s % 60).padStart(2, "0");
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${sec}` : `${m}:${sec}`;
}

function parseInnertube(data) {
  const sections =
    data?.contents?.twoColumnSearchResultsRenderer?.primaryContents?.sectionListRenderer?.contents ?? [];
  const out = [];
  for (const section of sections) {
    for (const block of section?.itemSectionRenderer?.contents ?? []) {
      const v = block?.videoRenderer;
      if (!v?.videoId) continue;
      const thumbs = v.thumbnail?.thumbnails ?? [];
      out.push({
        videoId: v.videoId,
        title: v.title?.runs?.map((r) => r.text).join("") ?? "Tanpa judul",
        channel: v.ownerText?.runs?.[0]?.text ?? "",
        duration: v.lengthText?.simpleText ?? "",
        thumbnail: thumbs[thumbs.length - 1]?.url ?? `https://i.ytimg.com/vi/${v.videoId}/mqdefault.jpg`,
      });
      if (out.length >= MAX_ITEMS) return out;
    }
  }
  return out;
}

async function searchInnertube(q) {
  const res = await fetch(INNERTUBE_URL, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "User-Agent": "Mozilla/5.0",
      Origin: "https://www.youtube.com",
    },
    body: JSON.stringify({
      context: { client: { clientName: "WEB", clientVersion: INNERTUBE_CLIENT_VERSION, hl: "id", gl: "ID" } },
      query: q,
      params: VIDEO_ONLY_PARAMS,
    }),
    signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  // Non-200 dilempar agar terbaca sebagai kegagalan, bukan hasil kosong.
  if (!res.ok) throw new Error(`innertube HTTP ${res.status}`);
  return parseInnertube(await res.json());
}

async function searchInvidious(base, q) {
  const res = await fetch(`${base}/api/v1/search?q=${encodeURIComponent(q)}&type=video`, {
    headers: { "User-Agent": "Mozilla/5.0" },
    signal: AbortSignal.timeout(TIMEOUT_MS),
  });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const list = await res.json();
  if (!Array.isArray(list)) throw new Error("respons bukan array");
  return list
    .filter((v) => v?.type === "video" && v.videoId)
    .slice(0, MAX_ITEMS)
    .map((v) => ({
      videoId: v.videoId,
      title: v.title ?? "Tanpa judul",
      channel: v.author ?? "",
      duration: formatSeconds(v.lengthSeconds),
      thumbnail: v.videoThumbnails?.find((t) => t.quality === "medium")?.url ?? `https://i.ytimg.com/vi/${v.videoId}/mqdefault.jpg`,
    }));
}

const JSON_HEADERS = { "Content-Type": "application/json", "Cache-Control": "private, max-age=60" };

export async function handleYoutubeSearch(request, env, cors) {
  const uid = await verifyFirebaseUid(request, env);
  if (!uid) return new Response(JSON.stringify({ error: "invalid_token" }), { status: 401, headers: cors });

  const q = (new URL(request.url).searchParams.get("q") || "").trim().slice(0, 100);
  if (!q) return new Response(JSON.stringify({ source: "none", items: [] }), { headers: { ...cors, ...JSON_HEADERS } });

  // Setiap percobaan dicatat agar penyebab kegagalan terlihat di log Worker dan di app.
  const attempts = [];
  let items = [];
  let source = "innertube";
  try {
    items = await searchInnertube(q);
    attempts.push({ src: "innertube", ok: true, count: items.length });
  } catch (e) {
    attempts.push({ src: "innertube", ok: false, error: String(e?.message ?? e) });
  }

  if (items.length === 0) {
    source = "fallback";
    for (const base of FALLBACK_INSTANCES) {
      try {
        items = await searchInvidious(base, q);
        attempts.push({ src: base, ok: true, count: items.length });
        if (items.length > 0) break;
      } catch (e) {
        attempts.push({ src: base, ok: false, error: String(e?.message ?? e) });
      }
    }
  }

  console.log("[youtube-search]", JSON.stringify({ q, attempts }));

  // Semua upstream gagal: 502 agar app menampilkan error, bukan "tidak ditemukan".
  if (!attempts.some((a) => a.ok)) {
    return new Response(JSON.stringify({ error: "upstream_failed", attempts }), {
      status: 502,
      headers: { ...cors, ...JSON_HEADERS },
    });
  }
  if (items.length === 0) source = "none";
  return new Response(JSON.stringify({ source, items }), { headers: { ...cors, ...JSON_HEADERS } });
}
