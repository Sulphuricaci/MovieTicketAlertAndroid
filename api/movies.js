export default async function handler(req, res) {
  res.setHeader("Cache-Control", "no-store");

  if (req.method !== "GET") {
    res.setHeader("Allow", "GET");
    return res.status(405).json({
      ok: false,
      error: "Method not allowed"
    });
  }

  const query = String(req.query?.q || "").trim();

  if (query.length < 2) {
    return res.status(200).json({
      ok: true,
      results: []
    });
  }

  const apiKey = process.env.TMDB_API_KEY;

  if (!apiKey) {
    return res.status(500).json({
      ok: false,
      error: "TMDB API key is not configured"
    });
  }

  try {
    const url = new URL(
      "https://api.themoviedb.org/3/search/movie"
    );

    url.searchParams.set("api_key", apiKey);
    url.searchParams.set("query", query);
    url.searchParams.set("include_adult", "false");
    url.searchParams.set("language", "en-US");
    url.searchParams.set("page", "1");

    const response = await fetch(url);

    if (!response.ok) {
      return res.status(502).json({
        ok: false,
        error: "TMDB search failed"
      });
    }

    const data = await response.json();

    const results = (data.results || [])
      .slice(0, 10)
      .map(movie => ({
        id: movie.id,
        title: movie.title,
        original_title: movie.original_title,
        release_date: movie.release_date || "",
        poster_path: movie.poster_path || null
      }));

    return res.status(200).json({
      ok: true,
      results
    });

  } catch (error) {
    return res.status(500).json({
      ok: false,
      error: "Movie search unavailable"
    });
  }
}
