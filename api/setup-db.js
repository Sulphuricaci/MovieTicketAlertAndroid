
import { neon } from "@neondatabase/serverless";

export default async function handler(req, res) {
  if (req.method !== "GET" && req.method !== "POST") {
    return res.status(405).json({ ok: false });
  }

  try {
    const sql = neon(process.env.DATABASE_URL);

    await sql`
      CREATE TABLE IF NOT EXISTS movie_alerts (
        id BIGSERIAL PRIMARY KEY,
        device_id TEXT NOT NULL DEFAULT 'legacy',
        movie_name TEXT NOT NULL,
        city TEXT NOT NULL DEFAULT 'Hyderabad',
        source TEXT NOT NULL,
        theatre TEXT NOT NULL DEFAULT 'All theatres',
        show_date DATE,
        show_time TEXT,
        booking_url TEXT,
        active BOOLEAN NOT NULL DEFAULT TRUE,
        created_at TIMESTAMPTZ DEFAULT NOW(),
        updated_at TIMESTAMPTZ DEFAULT NOW()
      )
    `;

    await sql`
      ALTER TABLE movie_alerts
      ADD COLUMN IF NOT EXISTS device_id TEXT NOT NULL DEFAULT 'legacy'
    `;

    return res.status(200).json({
      ok: true,
      database: "connected",
      schema: "ready",
      table: "movie_alerts",
      deviceId: "ready"
    });
  } catch (error) {
    return res.status(500).json({
      ok: false,
      schema: "error"
    });
  }
}
