export async function verifyUser(req) {
  const token = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "").trim();
  if (!token || !process.env.FIREBASE_SERVICE_ACCOUNT) return null;
  try {
    const { getApps, initializeApp, cert } = await import("firebase-admin/app");
    const { getAuth } = await import("firebase-admin/auth");
    const app = getApps()[0] || initializeApp({ credential: cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)) });
    return (await getAuth(app).verifyIdToken(token)).uid;
  } catch {
    return null;
  }
}

// Sends 401/403 and returns false unless the signed-in user owns this device.
export async function ownsDevice(req, res, sql, deviceId) {
  const uid = await verifyUser(req);
  if (!uid) {
    res.status(401).json({ ok: false, error: "Sign in required" });
    return false;
  }
  await sql`CREATE TABLE IF NOT EXISTS device_owners (device_id TEXT PRIMARY KEY, uid TEXT NOT NULL)`;
  await sql`INSERT INTO device_owners (device_id, uid) VALUES (${deviceId}, ${uid}) ON CONFLICT DO NOTHING`;
  const rows = await sql`SELECT uid FROM device_owners WHERE device_id = ${deviceId}`;
  if (rows[0]?.uid === uid) return true;
  res.status(403).json({ ok: false, error: "Not your device" });
  return false;
}
