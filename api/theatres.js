const theatres = [
  { name: "AAA Cinemas", city: "Hyderabad", area: "Ameerpet" },
  { name: "ALLU Cinemas", city: "Hyderabad", area: "Kokapet" },
  { name: "AMB Cinemas", city: "Hyderabad", area: "Gachibowli" },
  { name: "Aparna Cinemas", city: "Hyderabad", area: "Nallagandla" },
  { name: "ART CINEMAS", city: "Hyderabad", area: "Vanasthalipuram" },
  { name: "Asian Cineplanet Multiplex", city: "Hyderabad", area: "Kompally" },
  { name: "Asian Jyothi", city: "Hyderabad", area: "Chanda Nagar" },
  { name: "Asian Lakshmikala Cinepride", city: "Hyderabad", area: "Moosapet" },
  { name: "Asian Mukta A2 Sensation Cinema", city: "Hyderabad", area: "Khairatabad" },
  { name: "Asian M Cube Mall", city: "Hyderabad", area: "Attapur" },
  { name: "Asian Rajya Lakshmi", city: "Hyderabad", area: "Uppal" },
  { name: "Asian Super Cinema", city: "Hyderabad", area: "Balapur" },
  { name: "Cinepolis Lulu Mall", city: "Hyderabad", area: "Kukatpally" },
  { name: "Cinepolis TNR North City", city: "Hyderabad", area: "Suchitra" },
  { name: "Cinepolis CCPL Mall", city: "Hyderabad", area: "Malkajgiri" },
  { name: "Cineverse Multiplex", city: "Hyderabad", area: "Uppal" },
  { name: "Devi 70MM", city: "Hyderabad", area: "RTC X Roads" },
  { name: "GPR Multiplex", city: "Hyderabad", area: "Nizampet" },
  { name: "INOX GVK One", city: "Hyderabad", area: "Banjara Hills" },
  { name: "INOX GSM Mall", city: "Hyderabad", area: "Miyapur" },
  { name: "INOX Maheshwari Parmeshwari Mall", city: "Hyderabad", area: "Kachiguda" },
  { name: "INOX Prism Mall", city: "Hyderabad", area: "Gachibowli" },
  { name: "Miraj Cinemas CineTown", city: "Hyderabad", area: "Miyapur" },
  { name: "Miraj Cinemas Geeta", city: "Hyderabad", area: "Chanda Nagar" },
  { name: "Miraj Cinemas Shalini Shivani", city: "Hyderabad", area: "Kothapet" },
  { name: "PVR Central Mall", city: "Hyderabad", area: "Panjagutta" },
  { name: "PVR ICON Hitech", city: "Hyderabad", area: "Madhapur" },
  { name: "PVR Irrum Manzil", city: "Hyderabad", area: "Khairatabad" },
  { name: "PVR Lakeshore PXL", city: "Hyderabad", area: "Kukatpally" },
  { name: "PVR Musarambagh", city: "Hyderabad", area: "Malakpet" },
  { name: "PVR Nexus Mall Kukatpally", city: "Hyderabad", area: "Kukatpally" },
  { name: "PVR RK Cineplex", city: "Hyderabad", area: "Banjara Hills" },
  { name: "Prasads Multiplex", city: "Hyderabad", area: "Khairatabad" },
  { name: "Sree Ramulu 70MM", city: "Hyderabad", area: "Moosapet" },
  { name: "Sudarshan 35MM", city: "Hyderabad", area: "RTC X Roads" },

  { name: "Amrutha Cinema", city: "Warangal", area: "Hanumakonda" },
  { name: "Asian Ashoka Air-Conditioned", city: "Warangal", area: "Hanumakonda" },
  { name: "Asian Gemini Theatre", city: "Warangal", area: "Warangal" },
  { name: "Asian Sridevi Multiplex", city: "Warangal", area: "Hanumakonda" },
  { name: "Bhavani Picture Palace", city: "Warangal", area: "Kazipet" },
  { name: "PVR Warangal Maddox Mall", city: "Warangal", area: "Girmajipet" },
  { name: "Radhika Theatre", city: "Warangal", area: "Girmajipet" },
  { name: "Shambhavi 70MM", city: "Warangal", area: "Kazipet" },
  { name: "Venkatrama 70MM", city: "Warangal", area: "Warangal" }
];

export default function handler(req, res) {
  res.setHeader("Cache-Control", "public, s-maxage=3600");

  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({ ok: false, error: "Method not allowed" });
  }

  const query = String(req.query?.q || "").trim().toLowerCase();
  const city = String(req.query?.city || "").trim().toLowerCase();
  const all = String(req.query?.all || "") === "1";

  if (!all && query.length < 2) {
    return res.status(200).json({ ok: true, results: [] });
  }

  const cityKey = ["hanamkonda", "kazipet"].includes(city)
    ? "warangal"
    : city;

  const results = theatres
    .filter(item => !cityKey || item.city.toLowerCase() === cityKey)
    .filter(item => all ||
      item.name.toLowerCase().includes(query) ||
      item.area.toLowerCase().includes(query)
    )
    .slice(0, all ? 500 : 15);

  return res.status(200).json({ ok: true, results });
}
