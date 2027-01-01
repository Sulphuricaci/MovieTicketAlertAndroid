import { ownsDevice } from "./_auth.js";
import { neon } from "@neondatabase/serverless";

export default async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");

  try {
    const sql = neon(process.env.DATABASE_URL);

    if (req.method === "POST") {
      const body = typeof req.body === "string"
        ? JSON.parse(req.body)
        : req.body;

      const deviceId = String(body?.device_id || "").trim();
      const movie = String(body?.movie_name || "").trim();
      const city = String(body?.city || "").trim();
      const theatre = String(body?.theatre || "").trim();
      const sources = Array.isArray(body?.sources)
        ? [...new Set(body.sources.map(value => String(value).trim()))]
        : [];

      if (!deviceId || !movie || !city || !theatre || !sources.length) {
        return res.status(400).json({
          ok: false,
          error: "Required fields missing"
        });
      }
      if (!(await ownsDevice(req, res, sql, deviceId))) return;

      const saved = [];

      for (const source of sources) {
        if (!["BookMyShow", "District"].includes(source)) continue;

        const rows = await sql`
          INSERT INTO movie_alerts
          (device_id, movie_name, city, source, theatre)
          VALUES (${deviceId}, ${movie}, ${city}, ${source}, ${theatre})
          ON CONFLICT (
            device_id,
            (lower(trim(movie_name))),
            (lower(trim(city))),
            (lower(trim(source))),
            (lower(trim(theatre)))
          ) WHERE active = TRUE
          DO UPDATE SET updated_at = NOW()
          RETURNING id, movie_name, city, source, theatre, active
        `;

        if (rows[0]) saved.push(rows[0]);
      }

      return res.status(200).json({
        ok: true,
        saved: saved.length,
        alerts: saved
      });
    }

    if (req.method === "DELETE") {
      const body = typeof req.body === "string"
        ? JSON.parse(req.body)
        : req.body;
      const deviceId = String(body?.device_id || "").trim();
      const movie = String(body?.movie_name || "").trim();
      const city = String(body?.city || "").trim();
      const theatre = String(body?.theatre || "").trim();
      const source = String(body?.source || "").trim();

      if (!deviceId || !movie || !city || !theatre || !source) {
        return res.status(400).json({
          ok: false,
          error: "Required fields missing"
        });
      }
      if (!(await ownsDevice(req, res, sql, deviceId))) return;

      const rows = await sql`
        UPDATE movie_alerts
        SET active = FALSE, updated_at = NOW()
        WHERE device_id = ${deviceId}
          AND lower(trim(movie_name)) = lower(trim(${movie}))
          AND lower(trim(city)) = lower(trim(${city}))
          AND lower(trim(theatre)) = lower(trim(${theatre}))
          AND lower(trim(source)) = lower(trim(${source}))
          AND active = TRUE
        RETURNING id
      `;

      return res.status(200).json({ ok: true, deactivated: rows.length });
    }
    if (req.method === "GET") {
      const deviceId = String(req.query?.device_id || "").trim();

      if (!deviceId) {
        return res.status(400).json({
          ok: false,
          error: "device_id required"
        });
      }
      if (!(await ownsDevice(req, res, sql, deviceId))) return;

      const alerts = await sql`
        SELECT id, movie_name, city, source, theatre, active
        FROM movie_alerts
        WHERE device_id = ${deviceId}
        AND active = TRUE
        ORDER BY created_at DESC
      `;

      return res.status(200).json({ ok: true, alerts });
    }

    res.setHeader("Allow", "GET, POST, DELETE");
    return res.status(405).json({ ok: false });
  } catch (error) {
    console.error("movie_alerts_api_error", error);
    return res.status(500).json({
      ok: false,
      error: "Database operation failed"
    });
  }
}
