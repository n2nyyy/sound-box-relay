const ALERT_LIFETIME_SECONDS = 600;
const ALLOWED_CLOCK_SKEW_SECONDS = 60;
const MAX_BODY_BYTES = 95;
const PAGE_SIZE = 16;
const TOKEN = /^tk_[0-9a-f]{64}$/;
const EVENT = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const encoder = new TextEncoder();
const decoder = new TextDecoder("utf-8", { fatal: true, ignoreBOM: true });

function reply(body, status, headers = {}) {
  return new Response(body, {
    status,
    headers: {
      "Content-Type": "text/plain; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

async function readMessage(body) {
  if (!body) return null;
  const bytes = new Uint8Array(MAX_BODY_BYTES);
  const reader = body.getReader();
  let length = 0;
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) return decoder.decode(bytes.subarray(0, length));
      if (value.length > bytes.length - length) {
        await reader.cancel();
        return null;
      }
      bytes.set(value, length);
      length += value.length;
    }
  } catch {
    return null;
  } finally {
    reader.releaseLock();
  }
}

function parseMessage(message, now) {
  const fields = message?.split("/");
  if (!fields || fields.length !== 5) return null;
  const [kind, timestamp, event, amount, phone] = fields;
  if (!/^[0-9]{10}$/.test(timestamp) || !EVENT.test(event)) return null;
  const postedAt = Number(timestamp);
  if (postedAt <= now - ALERT_LIFETIME_SECONDS || postedAt > now + ALLOWED_CLOCK_SKEW_SECONDS) return null;

  if (kind === "relay-test-v1") {
    if (amount !== "0" || phone !== "-") return null;
  } else if (kind !== "relay-v1" || !/^[1-9][0-9]{0,6}$/.test(amount)
      || !/^(?:-|09[0-9]{9})$/.test(phone)) {
    return null;
  }
  // Fields are sent in canonical form by the app. Reject even trailing whitespace.
  if (/[\s]/.test(message)) return null;
  return { event, expiresAt: postedAt + ALERT_LIFETIME_SECONDS };
}

async function publish(request, db, now) {
  const message = await readMessage(request.body);
  const alert = parseMessage(message, now);
  if (!alert) return reply("Invalid or expired alert.", 400);

  // WorkManager may retry after the relay stored the event but before the phone received its response.
  await db.prepare(`
    INSERT INTO messages (event_key, message, received_at, expires_at)
    VALUES (?, ?, ?, ?) ON CONFLICT (event_key) DO NOTHING
  `).bind(alert.event, message, now, alert.expiresAt).run();
  return reply(null, 204);
}

async function poll(url, db, topic, now) {
  const since = url.searchParams.get("since") ?? "";
  if (url.searchParams.get("poll") !== "1" || ![10, 12].includes(since.length) || /[^0-9]/.test(since)) {
    return reply("Expected poll=1 and a valid since cursor.", 400);
  }
  // Deleting expired rows cannot invalidate a cursor because AUTOINCREMENT never reuses its ID.
  const boundary = since.length === 12 ? "id > ?" : "received_at >= ?";
  const { results } = await db.prepare(`
    SELECT id, message, received_at FROM messages
    WHERE ${boundary} AND expires_at > ?
    ORDER BY id LIMIT ?
  `).bind(Number(since), now, PAGE_SIZE).all();
  const lines = results.map(row => JSON.stringify({
    id: String(row.id).padStart(12, "0"),
    time: row.received_at,
    event: "message",
    topic,
    message: row.message,
  }) + "\n");
  return reply(lines.join(""), 200, { "Content-Type": "application/x-ndjson; charset=utf-8" });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const isPublish = request.method === "POST" && url.pathname === `/${env.RELAY_TOPIC}`;
    const isPoll = request.method === "GET" && url.pathname === `/${env.RELAY_TOPIC}/json`;
    if (!isPublish && !isPoll) return reply("Not found.", 404);

    const { PUBLISH_TOKEN, SPEAKER_TOKEN } = env;
    if (PUBLISH_TOKEN?.length !== 67 || SPEAKER_TOKEN?.length !== 67
        || !TOKEN.test(PUBLISH_TOKEN) || !TOKEN.test(SPEAKER_TOKEN) || PUBLISH_TOKEN === SPEAKER_TOKEN) {
      return reply("Relay credentials are not configured.", 503);
    }
    const expectedToken = isPublish ? PUBLISH_TOKEN : SPEAKER_TOKEN;
    const providedToken = request.headers.get("Authorization")?.match(/^Bearer (tk_[0-9a-f]{64})$/i)?.[1];
    if (!providedToken || !crypto.subtle.timingSafeEqual(encoder.encode(providedToken), encoder.encode(expectedToken))) {
      return reply("Unauthorized.", 401, { "WWW-Authenticate": "Bearer" });
    }

    const now = Math.floor(Date.now() / 1000);
    return isPublish ? publish(request, env.DB, now) : poll(url, env.DB, env.RELAY_TOPIC, now);
  },

  async scheduled(controller, env) {
    const now = Math.floor(controller.scheduledTime / 1000);
    await env.DB.prepare("DELETE FROM messages WHERE expires_at <= ?").bind(now).run();
  },
};
