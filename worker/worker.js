// Cloudflare Worker: upload avatar dan sampul profil ke R2 setelah mengecek token Firebase.
// Environment yang harus diisi di dashboard Worker:
//   - R2 bucket binding:  AVATARS  -> bucket R2 kamu
//   - Variable FIREBASE_API_KEY  -> Web API key dari google-services.json (current_key)
//   - Variable PUBLIC_BASE_URL   -> URL Worker ini sendiri, tanpa / di akhir
// Sampul dikirim dengan header X-Upload-Kind: banner -> disimpan di banners/{uid}/{timestamp}.{ext}.

const MAX_BYTES = 5 * 1024 * 1024;
const MAX_BANNER_BYTES = 8 * 1024 * 1024;
const ALLOWED = ["image/jpeg", "image/png", "image/gif", "image/webp", "audio/mp4"];
const MAX_VOICE_BYTES = 1024 * 1024;
const SERVED_PREFIXES = ["avatars/", "banners/", "voice/", "fonts/"];
const MAX_FONT_BYTES = 2 * 1024 * 1024;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type, X-Upload-Kind",
};

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { ...CORS, "Content-Type": "application/json" },
  });
}

function extFor(mime) {
  if (mime === "image/gif") return "gif";
  if (mime === "image/png") return "png";
  if (mime === "image/webp") return "webp";
  if (mime === "audio/mp4") return "m4a";
  return "jpg";
}

import { handleYoutubeSearch } from "./youtube-search.js";

async function handleFontUpload(request, env, uid) {
  const name = request.headers.get("X-File-Name") || "";
  if (!/^[a-f0-9]{32}\.(ttf|otf)$/.test(name)) return json({ error: "bad_name" }, 400);
  const body = await request.arrayBuffer();
  if (body.byteLength === 0) return json({ error: "empty" }, 400);
  if (body.byteLength > MAX_FONT_BYTES) return json({ error: "too_large" }, 413);
  const key = `fonts/${uid}/${name}`;
  const contentType = name.endsWith(".otf") ? "font/otf" : "font/ttf";
  await env.AVATARS.put(key, body, { httpMetadata: { contentType } });
  return json({ url: `${env.PUBLIC_BASE_URL}/${key}` });
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return new Response(null, { headers: CORS });

    // GET /youtube-search?q=... -> hasil pencarian YouTube tanpa API key (lihat youtube-search.js).
    if (request.method === "GET" && new URL(request.url).pathname === "/youtube-search") {
      return handleYoutubeSearch(request, env, CORS);
    }

    // GET /avatars/... atau /banners/... -> kirim file dari R2 lewat domain Worker ini.
    if (request.method === "GET") {
      const key = new URL(request.url).pathname.slice(1);
      if (!SERVED_PREFIXES.some((p) => key.startsWith(p))) {
        return new Response("Not found", { status: 404, headers: CORS });
      }
      const obj = await env.AVATARS.get(key);
      if (!obj) return new Response("Not found", { status: 404, headers: CORS });
      return new Response(obj.body, {
        headers: {
          ...CORS,
          "Content-Type": obj.httpMetadata?.contentType || "application/octet-stream",
          "Cache-Control": "public, max-age=86400",
        },
      });
    }

    if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);

    // 1. Cek token Firebase lewat Identity Toolkit.
    const token = (request.headers.get("Authorization") || "").replace(/^Bearer /, "");
    if (!token) return json({ error: "no_token" }, 401);

    const lookup = await fetch(
      `https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${env.FIREBASE_API_KEY}`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ idToken: token }),
      },
    );
    if (!lookup.ok) return json({ error: "invalid_token" }, 401);
    const uid = (await lookup.json())?.users?.[0]?.localId;
    if (!uid) return json({ error: "invalid_token" }, 401);

    // POST /upload-font -> font kustom (.ttf/.otf) disimpan di fonts/{uid}/{md5}.{ext}.
    if (new URL(request.url).pathname === "/upload-font") {
      return handleFontUpload(request, env, uid);
    }

    // 2. Cek tipe dan ukuran file.
    const mime = (request.headers.get("Content-Type") || "").split(";")[0];
    if (!ALLOWED.includes(mime)) return json({ error: "bad_type" }, 400);

    const kind = request.headers.get("X-Upload-Kind");
    const isBanner = kind === "banner";
    const isVoice = kind === "voice";
    if (isVoice !== (mime === "audio/mp4")) return json({ error: "bad_type" }, 400);
    const limit = isBanner ? MAX_BANNER_BYTES : isVoice ? MAX_VOICE_BYTES : MAX_BYTES;

    const body = await request.arrayBuffer();
    if (body.byteLength === 0) return json({ error: "empty" }, 400);
    if (body.byteLength > limit) return json({ error: "too_large" }, 413);

    // 3. Simpan ke R2 di folder milik user. Byte asli disimpan apa adanya (GIF/WebP tetap animasi).
    const ext = extFor(mime);
    const key = isBanner
      ? `banners/${uid}/${Date.now()}.${ext}`
      : isVoice
        ? `voice/${uid}/${crypto.randomUUID()}.${ext}`
        : `avatars/${uid}/${crypto.randomUUID()}.${ext}`;
    await env.AVATARS.put(key, body, { httpMetadata: { contentType: mime } });

    return json({ url: `${env.PUBLIC_BASE_URL}/${key}` });
  },
};
