
import { neon } from "@neondatabase/serverless";

export default async function handler(req, res) {
  if (req.method !== "GET" && req.method !== "POST") {
    return res.status(405).json({ ok: false });
  }

  const key = process.env.SEAT_INGEST_TOKEN;
  if (!key || req.headers.authorization !== `Bearer ${key}`) {
    return res.status(401).json({ ok: false });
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

    // Remove legacy duplicate active alerts before enforcing uniqueness.
    await sql`
      DELETE FROM movie_alerts older
      USING movie_alerts newer
      WHERE older.active = TRUE
        AND newer.active = TRUE
        AND older.id < newer.id
        AND older.device_id = newer.device_id
        AND lower(trim(older.movie_name)) = lower(trim(newer.movie_name))
        AND lower(trim(older.city)) = lower(trim(newer.city))
        AND lower(trim(older.source)) = lower(trim(newer.source))
        AND lower(trim(older.theatre)) = lower(trim(newer.theatre))
    `;

    await sql`
      CREATE UNIQUE INDEX IF NOT EXISTS movie_alerts_active_unique
      ON movie_alerts (
        device_id,
        (lower(trim(movie_name))),
        (lower(trim(city))),
        (lower(trim(source))),
        (lower(trim(theatre)))
      )
      WHERE active = TRUE
    `;

    await sql`
      CREATE TABLE IF NOT EXISTS device_push_tokens (
        device_id TEXT PRIMARY KEY,
        fcm_token TEXT NOT NULL,
        updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      )
    `;

    // Seat-level inventory history. This stores only observations supplied by
    // an authorized inventory integration; it does not scrape booking pages.
    await sql`
      CREATE TABLE IF NOT EXISTS seat_inventory (
        id BIGSERIAL PRIMARY KEY,
        alert_id BIGINT NOT NULL REFERENCES movie_alerts(id) ON DELETE CASCADE,
        show_key TEXT NOT NULL,
        show_date DATE,
        show_time TEXT,
        section_name TEXT,
        seat_row TEXT NOT NULL,
        seat_number TEXT NOT NULL,
        seat_status TEXT NOT NULL CHECK (seat_status IN ('available', 'sold', 'blocked', 'unknown')),
        price NUMERIC(10,2),
        currency TEXT NOT NULL DEFAULT 'INR',
        observed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
        UNIQUE (alert_id, show_key, seat_row, seat_number)
      )
    `;

    await sql`
      CREATE INDEX IF NOT EXISTS seat_inventory_available_idx
      ON seat_inventory (alert_id, show_key, seat_status, observed_at DESC)
    `;

    return res.status(200).json({
      ok: true,
      database: "connected",
      schema: "ready",
      seatInventory: "ready",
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
