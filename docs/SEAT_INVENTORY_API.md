# Seat inventory API

Deployed as `/api/seat-inventory`.

## Required Vercel environment variable

Set `SEAT_INGEST_TOKEN` to a long random secret before sending observations. Keep it private; do not put it in source control or share it in chat. The POST endpoint returns HTTP 401 until this variable is configured.

## Submit a seat snapshot

`POST /api/seat-inventory`

Header: `Authorization: Bearer <SEAT_INGEST_TOKEN>`

JSON body:

```json
{
  "alert_id": 123,
  "show_key": "movie-theatre-show-2027-01-02-1830",
  "show_date": "2027-01-02",
  "show_time": "18:30",
  "seats": [
    { "section": "Platinum", "row": "F", "number": "12", "status": "available", "price": 250 },
    { "section": "Platinum", "row": "F", "number": "13", "status": "sold", "price": 250 }
  ]
}
```

Valid statuses: `available`, `sold`, `blocked`, `unknown`. Up to 5,000 seats are accepted per request. Repeated snapshots update the same seat records. The response reports new seats and status transitions, including seats that became available.

## Read saved shows

`GET /api/seat-inventory?device_id=<device-id>`

## Read a show's seats

`GET /api/seat-inventory?device_id=<device-id>&alert_id=<alert-id>&show_key=<encoded-show-key>`

The device ID must match the device that owns the active alert.

## Important

This API stores observations supplied by an authorized inventory collector. It does not log in to BookMyShow or District, scrape their pages, poll either provider, or send Android push notifications by itself. A permitted live inventory source and a notification worker still need to be connected.


## Push notification setup

The Android app registers its Firebase Cloud Messaging token with `POST /api/register-device` when it starts and whenever Firebase rotates the token. The database migration creates `device_push_tokens`.

To enable server-to-device delivery:

1. In Firebase Console for project `movieticketalert`, enable Firebase Cloud Messaging.
2. Create/download a Firebase Admin SDK service-account JSON for the same project. Keep it private.
3. In Vercel → Project → Settings → Environment Variables, add `FIREBASE_SERVICE_ACCOUNT` with the **entire JSON file contents** as its value (Production; Preview too if used), then redeploy. Never commit this JSON or share it in chat.
4. After deploying the updated `api/setup-db.js`, run `https://movieticketalertandroid.vercel.app/api/setup-db` once to create the device-token table.
5. Install the latest APK and open the app once. Allow notifications; the app will register its FCM token.

When a submitted seat snapshot changes a previously non-available seat to `available`, the API sends a push to the registered device. Repeating the same `available` snapshot does not trigger another push. Push delivery requires both a registered Android token and `FIREBASE_SERVICE_ACCOUNT`.

This pipeline only sends alerts for seat snapshots posted by an authorized collector. It does not itself collect live BookMyShow or District inventory.
