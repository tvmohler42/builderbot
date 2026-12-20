// Builder Bot shared brain server (Cloudflare Worker).
// Holds your OpenRouter key, answers only Builder Bot servers that know the password,
// forces the model you chose and stops for the day once the daily spending limit is hit.
//
// Secrets / settings (Cloudflare dashboard -> your worker -> Settings -> Variables and Secrets):
//   OPENROUTER_KEY  (secret)  your OpenRouter key
//   BOT_PASSWORD    (secret)  a long password you give to your friends' servers
//   MODEL           (text)    optional, default anthropic/claude-sonnet-5.5
//   DAILY_LIMIT     (text)    optional, dollars per day for everyone combined, default 20
// Binding: a KV namespace bound as USAGE (stores how much was spent each day).

const DEFAULT_MODEL = "anthropic/claude-sonnet-5.5";

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (request.method === "GET") {
      return json({ ok: true, name: "Builder Bot brain", model: env.MODEL || DEFAULT_MODEL });
    }
    if (request.method !== "POST" || !url.pathname.endsWith("/chat/completions")) {
      return error(404, "Not found. Point aiUrl at <this address>/v1/chat/completions");
    }

    // 1. Password
    const auth = request.headers.get("Authorization") || "";
    if (!env.BOT_PASSWORD || !env.OPENROUTER_KEY) return error(500, "Brain server is missing its secrets");
    if (!safeEqual(auth, "Bearer " + env.BOT_PASSWORD)) return error(401, "Wrong brain password (aiApiKey)");

    // 2. Only Builder Bot requests
    const raw = await request.text();
    if (raw.length > 300000) return error(413, "Request too big");
    let body;
    try { body = JSON.parse(raw); } catch { return error(400, "Bad JSON"); }
    const tools = Array.isArray(body.tools) ? body.tools : [];
    if (!Array.isArray(body.messages) || !tools.some(t => t && t.function && t.function.name === "run_command")) {
      return error(403, "This brain only answers Builder Bot");
    }

    // 3. Daily spending limit
    const day = new Date().toISOString().slice(0, 10);
    const limit = parseFloat(env.DAILY_LIMIT || "20");
    const spent = env.USAGE ? parseFloat((await env.USAGE.get(day)) || "0") : 0;
    if (spent >= limit) {
      return error(429, `The bot's brain hit today's $${limit} limit. It will be back tomorrow.`);
    }

    // 4. Forward to OpenRouter with your key and your model
    const out = {
      model: env.MODEL || DEFAULT_MODEL,
      messages: body.messages,
      tools,
      max_tokens: Math.min(Number(body.max_tokens) || 1500, 2000),
      usage: { include: true },
    };
    if (body.tool_choice) out.tool_choice = body.tool_choice;

    const r = await fetch("https://openrouter.ai/api/v1/chat/completions", {
      method: "POST",
      headers: {
        "Authorization": "Bearer " + env.OPENROUTER_KEY,
        "Content-Type": "application/json",
        "HTTP-Referer": "https://github.com/tvmohler42/builderbot",
        "X-Title": "Builder Bot",
      },
      body: JSON.stringify(out),
    });
    const text = await r.text();

    // 5. Add this request's cost to today's total
    if (r.ok && env.USAGE) {
      try {
        const usage = JSON.parse(text).usage || {};
        const cost = typeof usage.cost === "number"
          ? usage.cost
          : ((usage.prompt_tokens || 0) * 3 + (usage.completion_tokens || 0) * 15) / 1e6;
        const now = parseFloat((await env.USAGE.get(day)) || "0");
        ctx.waitUntil(env.USAGE.put(day, String(now + cost), { expirationTtl: 3 * 86400 }));
      } catch (e) { /* never block the answer on bookkeeping */ }
    }
    return new Response(text, { status: r.status, headers: { "Content-Type": "application/json" } });
  },
};

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), { status, headers: { "Content-Type": "application/json" } });
}
function error(status, message) {
  return json({ error: { message } }, status);
}
function safeEqual(a, b) {
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}
