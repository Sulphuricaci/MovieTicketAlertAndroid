import { ownsDevice } from "./_auth.js";
import { neon } from "@neondatabase/serverless";

function clean(value, max = 3000) {
  return String(value ?? "").trim().slice(0, max);
}

export default async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return res.status(405).json({ ok: false, error: "Method not allowed" });
  }
  try {
    const body = typeof req.body === "string" ? JSON.parse(req.body) : req.body;
    const deviceId = clean(body?.device_id, 200);
    const token = clean(body?.fcm_token, 4096);
    if (!deviceId || !token || token.length < 50) {
      return res.status(400).json({ ok: false, error: "Valid device_id and fcm_token required" });
    }
    const sql = neon(process.env.DATABASE_URL);
    if (!(await ownsDevice(req, res, sql, deviceId))) return;
    const rows = await sql`
      INSERT INTO device_push_tokens (device_id, fcm_token, updated_at)
      VALUES (${deviceId}, ${token}, NOW())
      ON CONFLICT (device_id)
      DO UPDATE SET fcm_token = EXCLUDED.fcm_token, updated_at = NOW()
      RETURNING device_id
    `;
    return res.status(200).json({ ok: true, registered: rows.length === 1 });
  } catch (error) {
    console.error("register_device_error", error);
    return res.status(500).json({ ok: false, error: "Device registration failed" });
  }
}
