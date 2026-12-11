import { AwsClient } from "aws4fetch";

const APK_MIME = "application/vnd.android.package-archive";
const MAX_APK_BYTES = 500 * 1024 * 1024;

function json(data, status = 200) {
  return Response.json(data, { status, headers: { "Cache-Control": "no-store" } });
}

function authorized(request, env) {
  const expected = env.UPLOAD_TOKEN;
  const supplied = request.headers.get("Authorization") ?? "";
  return Boolean(expected) && supplied === `Bearer ${expected}`;
}

function decodeObjectKey(pathname, prefix) {
  try {
    const encoded = pathname.slice(prefix.length);
    const key = decodeURIComponent(encoded);
    if (!key.startsWith("apks/") || key.includes("..")) return null;
    return key;
  } catch {
    return null;
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (url.pathname === "/upload-url" && request.method === "POST") {
      if (!authorized(request, env)) return json({ error: "No autorizado" }, 401);
      if (!env.R2_ACCOUNT_ID || env.R2_ACCOUNT_ID === "PON_AQUI_TU_ACCOUNT_ID") {
        return json({ error: "Configura R2_ACCOUNT_ID en wrangler.toml" }, 503);
      }

      let input;
      try { input = await request.json(); } catch { return json({ error: "JSON inválido" }, 400); }
      const size = Number(input?.size);
      const rawName = String(input?.filename ?? "");
      if (!rawName.toLowerCase().endsWith(".apk")) return json({ error: "Solo se admiten archivos APK" }, 400);
      if (!Number.isSafeInteger(size) || size < 1 || size > MAX_APK_BYTES) {
        return json({ error: "El APK debe pesar menos de 500 MB" }, 413);
      }
      if (input?.contentType !== APK_MIME) return json({ error: "Tipo de archivo no válido" }, 415);

      const safeName = rawName.split(/[\\/]/).pop().replace(/[^A-Za-z0-9._-]/g, "_").slice(-120) || "app.apk";
      const objectKey = `apks/${crypto.randomUUID()}/${safeName}`;
      const keyPath = objectKey.split("/").map(encodeURIComponent).join("/");
      const bucket = env.R2_BUCKET_NAME || "dowforge-apks";
      const s3Url = new URL(`/${encodeURIComponent(bucket)}/${keyPath}`, `https://${env.R2_ACCOUNT_ID}.r2.cloudflarestorage.com`);
      s3Url.searchParams.set("X-Amz-Expires", "900");

      const signer = new AwsClient({
        accessKeyId: env.R2_ACCESS_KEY_ID,
        secretAccessKey: env.R2_SECRET_ACCESS_KEY,
        service: "s3",
        region: "auto",
      });
      const signed = await signer.sign(new Request(s3Url, {
        method: "PUT",
        headers: { "Content-Type": APK_MIME },
      }), { aws: { signQuery: true } });

      return json({
        uploadUrl: signed.url,
        downloadUrl: `${url.origin}/download/${objectKey.split("/").map(encodeURIComponent).join("/")}`,
        objectKey,
      });
    }

    if (url.pathname.startsWith("/object/") && request.method === "DELETE") {
      if (!authorized(request, env)) return json({ error: "No autorizado" }, 401);
      const objectKey = decodeObjectKey(url.pathname, "/object/");
      if (!objectKey) return json({ error: "Objeto inválido" }, 400);
      await env.APK_BUCKET.delete(objectKey);
      return new Response(null, { status: 204 });
    }

    if (url.pathname.startsWith("/download/") && (request.method === "GET" || request.method === "HEAD")) {
      const objectKey = decodeObjectKey(url.pathname, "/download/");
      if (!objectKey) return new Response("Archivo no encontrado", { status: 404 });
      const range = request.headers.has("Range") ? { range: request.headers } : undefined;
      const object = await env.APK_BUCKET.get(objectKey, range);
      if (!object) return new Response("Archivo no encontrado", { status: 404 });

      const filename = objectKey.split("/").pop().replace(/[\"\r\n]/g, "_");
      const headers = new Headers();
      object.writeHttpMetadata(headers);
      headers.set("Content-Type", APK_MIME);
      headers.set("Content-Length", String(object.range?.length ?? object.size));
      headers.set("Accept-Ranges", "bytes");
      headers.set("Content-Disposition", `attachment; filename="${filename}"`);
      headers.set("Cache-Control", "public, max-age=31536000, immutable");
      headers.set("ETag", object.httpEtag);
      if (object.range) {
        const start = object.range.offset;
        headers.set("Content-Range", `bytes ${start}-${start + object.range.length - 1}/${object.size}`);
      }
      return new Response(request.method === "HEAD" ? null : object.body, {
        status: object.range ? 206 : 200,
        headers,
      });
    }

    return new Response("No encontrado", { status: 404 });
  },
};
