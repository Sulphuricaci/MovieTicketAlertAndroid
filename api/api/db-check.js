import { neon } from "@neondatabase/serverless";

export default async function handler(req, res) {
  try {
    const sql = neon(process.env.DATABASE_URL);
    const result = await sql`SELECT NOW() AS server_time`;

    res.status(200).json({
      ok: true,
      database: "connected",
      serverTime: result[0].server_time
    });
  } catch (error) {
    res.status(500).json({
      ok: false,
      database: "error"
    });
  }
}
