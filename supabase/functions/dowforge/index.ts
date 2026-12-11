// Public redirect for links created in DOWFORGE.
// URL: https://<project>.supabase.co/functions/v1/dowforge/<7-digit-code>
Deno.serve(async (request: Request) => {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return new Response("Method not allowed", { status: 405, headers: { Allow: "GET, HEAD" } });
  }

  const code = new URL(request.url).pathname.split("/").filter(Boolean).at(-1) ?? "";
  if (!/^\d{7}$/.test(code)) return new Response("Código inválido", { status: 400 });

  const projectUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  if (!projectUrl || !anonKey) return new Response("Servicio no configurado", { status: 500 });

  try {
    const response = await fetch(`${projectUrl}/rest/v1/rpc/find_saved_link`, {
      method: "POST",
      headers: {
        apikey: anonKey,
        Authorization: `Bearer ${anonKey}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ p_code: code }),
    });
    if (!response.ok) return new Response("No se pudo buscar el código", { status: 502 });

    const rows = await response.json();
    const destination = rows?.[0]?.url;
    if (typeof destination !== "string") return new Response("Código no encontrado", { status: 404 });

    const parsed = new URL(destination);
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
      return new Response("Destino inválido", { status: 400 });
    }
    return new Response(null, {
      status: 302,
      headers: { Location: parsed.href, "Cache-Control": "no-store" },
    });
  } catch {
    return new Response("Error al procesar el enlace", { status: 502 });
  }
});
