import { ownsDevice } from "./_auth.js";
import { neon } from "@neondatabase/serverless";

const STATUSES = new Set(["available", "sold", "blocked", "unknown"]);
const MAX_SEATS = 5000;

function clean(value, max = 200) {
  return String(value ?? "").trim().slice(0, max);
}

function authorized(req) {
  const token = process.env.SEAT_INGEST_TOKEN;
  if (!token) return false;
  const supplied = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "").trim();
  return supplied.length > 0 && supplied === token;
}

export default async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");

  try {
    const sql = neon(process.env.DATABASE_URL);

    if (req.method === "POST") {
      if (!authorized(req)) {
        return res.status(401).json({
          ok: false,
          error: process.env.SEAT_INGEST_TOKEN
            ? "Valid Bearer token required"
            : "SEAT_INGEST_TOKEN is not configured"
        });
      }

      const body = typeof req.body === "string" ? JSON.parse(req.body) : req.body;
      const alertId = Number(body?.alert_id);
      const showKey = clean(body?.show_key, 300);
      const seats = Array.isArray(body?.seats) ? body.seats : [];

      if (!Number.isSafeInteger(alertId) || alertId <= 0 || !showKey || !seats.length) {
        return res.status(400).json({ ok: false, error: "alert_id, show_key and seats are required" });
      }
      if (seats.length > MAX_SEATS) {
        return res.status(413).json({ ok: false, error: `Maximum ${MAX_SEATS} seats per request` });
      }

      const alerts = await sql`
        SELECT id FROM movie_alerts WHERE id = ${alertId} AND active = TRUE LIMIT 1
      `;
      if (!alerts.length) {
        return res.status(404).json({ ok: false, error: "Active alert not found" });
      }

      let inserted = 0;
      let changed = 0;
      let becameAvailable = 0;
      const transitions = [];

      for (const seat of seats) {
        const row = clean(seat?.row, 30);
        const number = clean(seat?.number, 30);
        const status = clean(seat?.status, 20).toLowerCase();
        const section = clean(seat?.section, 100) || null;
        const showDate = clean(body?.show_date, 20) || null;
        const showTime = clean(body?.show_time, 20) || null;
        const price = seat?.price == null ? null : Number(seat.price);

        if (!row || !number || !STATUSES.has(status)) continue;
        if (price !== null && (!Number.isFinite(price) || price < 0)) continue;

        const previous = await sql`
          SELECT seat_status FROM seat_inventory
          WHERE alert_id = ${alertId} AND show_key = ${showKey}
            AND seat_row = ${row} AND seat_number = ${number}
          LIMIT 1
        `;
        const oldStatus = previous[0]?.seat_status ?? null;

        const saved = await sql`
          INSERT INTO seat_inventory
            (alert_id, show_key, show_date, show_time, section_name,
             seat_row, seat_number, seat_status, price, currency, observed_at)
          VALUES
            (${alertId}, ${showKey}, ${showDate}, ${showTime}, ${section},
             ${row}, ${number}, ${status}, ${price}, 'INR', NOW())
          ON CONFLICT (alert_id, show_key, seat_row, seat_number)
          DO UPDATE SET
            show_date = EXCLUDED.show_date,
            show_time = EXCLUDED.show_time,
            section_name = EXCLUDED.section_name,
            seat_status = EXCLUDED.seat_status,
            price = EXCLUDED.price,
            observed_at = NOW()
          RETURNING seat_row, seat_number, seat_status
        `;

        if (oldStatus === null) inserted++;
        else if (oldStatus !== status) {
          changed++;
          if (status === "available") becameAvailable++;
          transitions.push({
            row,
            number,
            from: oldStatus,
            to: status
          });
        }
      }

      let pushSent = 0;
      if (becameAvailable > 0) {
        try {
          const alertRows = await sql`
            SELECT device_id, movie_name, city, theatre
            FROM movie_alerts WHERE id = ${alertId} LIMIT 1
          `;
          const tokens = alertRows.length ? await sql`
            SELECT fcm_token FROM device_push_tokens
            WHERE device_id = ${alertRows[0].device_id}
          ` : [];
          if (tokens.length && process.env.FIREBASE_SERVICE_ACCOUNT) {
            const { getApps, initializeApp, cert } = await import("firebase-admin/app");
            const { getMessaging } = await import("firebase-admin/messaging");
            let app = getApps()[0];
            if (!app) {
              const serviceAccount = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT);
              app = initializeApp({ credential: cert(serviceAccount) });
            }
            const result = await getMessaging(app).sendEachForMulticast({
              tokens: tokens.map(item => item.fcm_token),
              notification: {
                title: "Movie tickets available!",
                body: `${alertRows[0].movie_name} — ${alertRows[0].theatre}, ${alertRows[0].city}: ${becameAvailable} seat(s) became available.`
              },
              data: {
                alert_id: String(alertId),
                show_key: showKey,
                event: "seat_became_available"
              }
            });
            pushSent = result.successCount;
            const invalid = result.responses
              .map((response, index) => response.success ? null : ({ token: tokens[index].fcm_token, code: response.error?.code }))
              .filter(item => item && ["messaging/registration-token-not-registered", "messaging/invalid-registration-token"].includes(item.code));
            for (const item of invalid) {
              await sql`DELETE FROM device_push_tokens WHERE device_id = ${alertRows[0].device_id} AND fcm_token = ${item.token}`;
            }
          }
        } catch (pushError) {
          console.error("seat_inventory_push_error", pushError);
        }
      }

      return res.status(200).json({
        ok: true,
        alert_id: alertId,
        show_key: showKey,
        received: seats.length,
        inserted,
        changed,
        becameAvailable,
        pushSent,
        transitions
      });
    }

    if (req.method === "GET") {
      const deviceId = clean(req.query?.device_id, 200);
      const alertId = Number(req.query?.alert_id);
      const showKey = clean(req.query?.show_key, 300);

      if (!deviceId) {
        return res.status(400).json({ ok: false, error: "device_id required" });
      }
      if (!(await ownsDevice(req, res, sql, deviceId))) return;

      if (Number.isSafeInteger(alertId) && alertId > 0 && showKey) {
        const rows = await sql`
          SELECT s.alert_id, s.show_key, s.show_date, s.show_time,
                 s.section_name, s.seat_row, s.seat_number, s.seat_status,
                 s.price, s.currency, s.observed_at
          FROM seat_inventory s
          JOIN movie_alerts a ON a.id = s.alert_id
          WHERE a.device_id = ${deviceId}
            AND a.id = ${alertId}
            AND a.active = TRUE
            AND s.show_key = ${showKey}
          ORDER BY s.section_name, s.seat_row, s.seat_number
        `;
        return res.status(200).json({ ok: true, seats: rows });
      }

      const shows = await sql`
        SELECT DISTINCT s.alert_id, a.movie_name, a.city, a.theatre,
               s.show_key, s.show_date, s.show_time,
               MAX(s.observed_at) AS observed_at,
               COUNT(*)::int AS seat_count,
               COUNT(*) FILTER (WHERE s.seat_status = 'available')::int AS available_count
        FROM seat_inventory s
        JOIN movie_alerts a ON a.id = s.alert_id
        WHERE a.device_id = ${deviceId} AND a.active = TRUE
        GROUP BY s.alert_id, a.movie_name, a.city, a.theatre,
                 s.show_key, s.show_date, s.show_time
        ORDER BY MAX(s.observed_at) DESC
      `;
      return res.status(200).json({ ok: true, shows });
    }

    res.setHeader("Allow", "GET, POST");
    return res.status(405).json({ ok: false, error: "Method not allowed" });
  } catch (error) {
    console.error("seat_inventory_api_error", error);
    return res.status(500).json({ ok: false, error: "Seat inventory operation failed" });
  }
}
