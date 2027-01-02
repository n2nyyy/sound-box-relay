import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { readFile } from "node:fs/promises";
import { after, before, test } from "node:test";
import { fileURLToPath } from "node:url";
import { Miniflare, convertV4MiniflareOptions } from "miniflare";

const PHONE = `tk_${"a".repeat(64)}`;
const SPEAKER = `tk_${"b".repeat(64)}`;
const ORIGIN = "https://soundbox.test";
const TOPIC = "store-speaker";
const now = () => Math.floor(Date.now() / 1000);
let worker;
let db;

before(async () => {
  worker = new Miniflare(convertV4MiniflareOptions({
    modules: true,
    scriptPath: fileURLToPath(new URL("../src/worker.js", import.meta.url)),
    compatibilityDate: "2026-12-17",
    d1Databases: ["DB"],
    bindings: { PUBLISH_TOKEN: PHONE, SPEAKER_TOKEN: SPEAKER, RELAY_TOPIC: TOPIC },
  }));
  db = await worker.getD1Database("DB");
  const migration = await readFile(new URL("../migrations/0001_messages.sql", import.meta.url), "utf-8");
  const statements = migration.split(";").map(sql => sql.trim()).filter(Boolean);
  await db.batch(statements.map(sql => db.prepare(sql)));
});

after(async () => {
  await worker?.dispose();
});

function post(body, token = PHONE) {
  return worker.dispatchFetch(`${ORIGIN}/${TOPIC}`, {
    method: "POST",
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body,
  });
}

function poll(since, token = SPEAKER) {
  return worker.dispatchFetch(`${ORIGIN}/${TOPIC}/json?poll=1&since=${encodeURIComponent(since)}`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });
}

async function messages(response) {
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("Cache-Control"), "no-store");
  assert.match(response.headers.get("Content-Type"), /application\/x-ndjson/);
  const body = await response.text();
  if (!body) return [];
  assert.ok(body.endsWith("\n"), "ESP32 requires a newline after each JSON record");
  return body.trimEnd().split("\n").map(line => JSON.parse(line));
}

test("only the publisher can send and only the speaker can read", async () => {
  const check = `relay-test-v1/${now()}/${randomUUID()}/0/-`;
  assert.equal((await post(check, null)).status, 401);
  assert.equal((await post(check, SPEAKER)).status, 401);
  assert.equal((await poll(now(), null)).status, 401);
  assert.equal((await poll(now(), PHONE)).status, 401);
  assert.equal((await worker.dispatchFetch(`${ORIGIN}/another-topic/json`)).status, 404);
});

test("delivers both wire formats in order and deduplicates phone retries", async () => {
  const timestamp = now();
  const payment = `relay-v1/${timestamp}/${randomUUID()}/100025/09000000000`;
  const check = `relay-test-v1/${timestamp}/${randomUUID()}/0/-`;
  const receipts = await Promise.all([post(payment), post(payment)]);
  assert.deepEqual(receipts.map(response => response.status), [204, 204]);
  assert.equal((await post(check)).status, 204);
  const alerts = await messages(await poll(timestamp));
  assert.deepEqual(alerts.map(alert => alert.message), [payment, check]);
  for (const alert of alerts) {
    assert.match(alert.id, /^[0-9]{12}$/);
    assert.equal(alert.topic, TOPIC);
    assert.equal(alert.event, "message");
  }
  assert.deepEqual(await messages(await poll(alerts[0].id)), [alerts[1]]);
  assert.deepEqual(await messages(await poll(alerts[1].id)), []);
});

test("rejects malformed and expired events and removes old messages", async () => {
  const timestamp = now();
  for (const bad of [
    `relay-test-v1/${timestamp}/${randomUUID()}/100/-`,
    `relay-v1/${timestamp}/${randomUUID()}/99999999/-`,
    `relay-v1/${timestamp}/${randomUUID()}/100/09123`,
    `relay-v1/${timestamp - 601}/${randomUUID()}/100/-`,
    `relay-v1/${timestamp + 61}/${randomUUID()}/100/-`,
    "a".repeat(96),
  ]) {
    assert.equal((await post(bad)).status, 400);
  }
  assert.equal((await poll(`${timestamp}\n`)).status, 400);

  const event = randomUUID();
  await db.prepare("INSERT INTO messages (event_key, message, received_at, expires_at) VALUES (?, ?, ?, ?)")
    .bind(event, "expired", timestamp, timestamp - 1).run();
  assert.ok(!(await messages(await poll(timestamp))).some(alert => alert.message === "expired"));
  const fetcher = await worker.getWorker();
  const run = await fetcher.scheduled({ scheduledTime: Date.now(), cron: "*/5 * * * *" });
  assert.equal(run.outcome, "ok");
  assert.equal(await db.prepare("SELECT id FROM messages WHERE event_key = ?").bind(event).first(), null);
});

test("continues from a cursor across bounded pages", async () => {
  const pending = Array.from({ length: 17 }, () => `relay-test-v1/${now()}/${randomUUID()}/0/-`);
  const latest = await db.prepare("SELECT MAX(id) AS id FROM messages").first();
  for (const check of pending) assert.equal((await post(check)).status, 204);
  const cursor = String(latest.id ?? 0).padStart(12, "0");
  const first = await messages(await poll(cursor));
  assert.equal(first.length, 16);
  const second = await messages(await poll(first.at(-1).id));
  assert.deepEqual([...first, ...second].map(alert => alert.message), pending);
});
