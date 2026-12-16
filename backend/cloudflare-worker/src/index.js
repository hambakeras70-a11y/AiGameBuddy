export default {
  async fetch(request, env) {
    const json = (body, status = 200) => new Response(JSON.stringify(body), {
      status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
    });
    if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
    if (!env.GEMINI_API_KEY || !env.APP_ACCESS_TOKEN) return json({ error: "server_not_configured" }, 503);
    const auth = request.headers.get("authorization") || "";
    if (auth !== `Bearer ${env.APP_ACCESS_TOKEN}`) return json({ error: "unauthorized" }, 401);
    const length = Number(request.headers.get("content-length") || 0);
    if (length > 8 * 1024 * 1024) return json({ error: "request_too_large" }, 413);
    let body;
    try { body = await request.json(); } catch { return json({ error: "invalid_json" }, 400); }

    const message = body?.messages?.find(m => m.role === "user");
    const parts = message?.content;
    if (!Array.isArray(parts)) return json({ error: "invalid_payload" }, 400);
    const textPart = parts.find(p => p.type === "text" && typeof p.text === "string");
    const imagePart = parts.find(p => p.type === "image_url" && typeof p.image_url?.url === "string");
    if (!textPart || !imagePart) return json({ error: "missing_image_or_prompt" }, 400);
    const match = imagePart.image_url.url.match(/^data:image\/(jpeg|png|webp);base64,([A-Za-z0-9+/=]+)$/);
    if (!match) return json({ error: "invalid_image_data" }, 400);

    const model = env.GEMINI_MODEL || "gemini-2.5-flash";
    const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;
    let upstream;
    try {
      upstream = await fetch(endpoint, {
        method: "POST",
        headers: { "content-type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
        body: JSON.stringify({
          contents: [{ role: "user", parts: [
            { text: textPart.text + "\nReturn only JSON. Allowed actions: tap, swipe, wait." },
            { inline_data: { mime_type: `image/${match[1]}`, data: match[2] } }
          ] }],
          generationConfig: { temperature: 0, maxOutputTokens: 256, responseMimeType: "application/json" }
        })
      });
    } catch {
      return json({ error: "upstream_unavailable" }, 502);
    }
    if (!upstream.ok) return json({ error: "vision_provider_error" }, 502);
    let result;
    try { result = await upstream.json(); } catch { return json({ error: "invalid_provider_response" }, 502); }
    const content = result?.candidates?.[0]?.content?.parts?.map(p => p.text || "").join("").trim();
    if (!content) return json({ error: "empty_model_response" }, 502);
    let decision;
    try { decision = JSON.parse(content); } catch { return json({ error: "invalid_model_json" }, 502); }
    if (!["tap", "swipe", "wait"].includes(decision.action)) return json({ error: "invalid_action" }, 502);
    if (decision.action === "tap" &&
        (!Number.isFinite(decision.x) || !Number.isFinite(decision.y) ||
         decision.x < 0 || decision.x > 1 || decision.y < 0 || decision.y > 1)) {
      return json({ error: "invalid_coordinates" }, 502);
    }
    if (decision.action === "swipe" && !["left", "right"].includes(decision.direction)) {
      return json({ error: "invalid_direction" }, 502);
    }
    const safeDecision = {
      action: decision.action,
      ...(decision.action === "tap" ? { x: decision.x, y: decision.y } : {}),
      ...(decision.action === "swipe" ? { direction: decision.direction } : {}),
      reason: typeof decision.reason === "string" ? decision.reason.slice(0, 180) : "model_decision"
    };
    return json({ choices: [{ message: { role: "assistant", content: JSON.stringify(safeDecision) } }] });
  }
};
