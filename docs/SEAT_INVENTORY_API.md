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
