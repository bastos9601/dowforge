// Public short links: https://fredapps-pro.netlify.app/dowforge/<7-digit-code>
export default async (request, context) => {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return new Response("Method not allowed", { status: 405, headers: { Allow: "GET, HEAD" } });
  }

  const code = context.params.code ?? "";
  if (!/^\d{7}$/.test(code)) return new Response("Código inválido", { status: 400 });

  const projectUrl = process.env.SUPABASE_URL;
  const anonKey = process.env.SUPABASE_ANON_KEY;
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

    const url = new URL(destination);
    if (url.protocol !== "https:" && url.protocol !== "http:") {
      return new Response("Destino inválido", { status: 400 });
    }
    return Response.redirect(url.href, 302);
  } catch {
    return new Response("Error al procesar el enlace", { status: 502 });
  }
};

export const config = { path: "/dowforge/:code" };
