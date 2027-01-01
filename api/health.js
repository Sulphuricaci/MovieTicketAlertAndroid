export default function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");

  res.status(200).json({
    ok: true,
    service: "Movie Ticket Alert API",
    version: "0.1.0",
    monitoring: "not_configured",
    message:
      "API is online. Live booking and seat-map integrations are not connected yet."
  });
}
