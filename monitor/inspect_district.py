import asyncio
import json
import os
import re
from urllib.parse import urljoin

from playwright.async_api import async_playwright

BASE = "https://www.district.in"

def slugify(value):
    return re.sub(r"[^a-z0-9]+", "-", value.lower()).strip("-")

def walk(value):
    if isinstance(value, dict):
        yield value
        for child in value.values():
            yield from walk(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk(child)

async def main():
    movie = os.getenv("MOVIE", "Pushpa 2").strip()
    city = os.getenv("CITY", "Hyderabad").strip()
    movie_slug = slugify(movie)
    city_slug = slugify(city)

    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(
            user_agent=("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
        )
        try:
            response = await page.goto(BASE + "/movies/", wait_until="domcontentloaded", timeout=60000)
            await page.wait_for_timeout(5000)
            print("DISTRICT_LIST_STATUS:", response.status if response else "NO_RESPONSE")
            print("DISTRICT_LIST_TITLE:", await page.title())

            links = await page.locator('a[href*="-movie-tickets-"]').evaluate_all(
                "(els) => els.map(a => ({text:(a.innerText||'').trim(), href:a.href}))"
            )
            print("MOVIE_LINK_COUNT:", len(links))
            candidates = []
            for item in links:
                href = item.get("href", "")
                match = re.search(r"/movies/([a-z0-9-]+?)-movie-tickets(?:-in-[a-z0-9-]+?)?-(MV\\d+)", href, re.I)
                if match and slugify(match.group(1)).startswith(movie_slug):
                    candidates.append((item, match))
            if not candidates:
                print("MOVIE_MATCH: NOT_FOUND")
                print("SAMPLE_MOVIE_LINKS:", json.dumps(links[:8], ensure_ascii=False))
                return

            item, match = candidates[0]
            movie_url = f"{BASE}/movies/{match.group(1)}-movie-tickets-in-{city_slug}-{match.group(2)}"
            print("MOVIE_MATCH:", item.get("text", ""))
            print("MOVIE_PAGE_URL:", movie_url)
            movie_response = await page.goto(movie_url, wait_until="domcontentloaded", timeout=60000)
            await page.wait_for_timeout(5000)
            print("MOVIE_PAGE_STATUS:", movie_response.status if movie_response else "NO_RESPONSE")
            print("MOVIE_PAGE_TITLE:", await page.title())

            raw = await page.locator('script#__NEXT_DATA__').text_content()
            if not raw:
                print("NEXT_DATA: NOT_FOUND")
                print("PAGE_TEXT_SAMPLE:", (await page.locator("body").inner_text())[:1500])
                return

            data = json.loads(raw)
            print("NEXT_DATA_TOP_KEYS:", json.dumps(list(data.keys())[:60]))
            matches = []
            for obj in walk(data):
                cinema = obj.get("cinemaInfo")
                sessions = obj.get("sessions")
                if isinstance(cinema, dict) and isinstance(sessions, list):
                    sample = sessions[0] if sessions else {}
                    matches.append({
                        "cinema_keys": list(cinema.keys())[:30],
                        "theatre": cinema.get("name"),
                        "session_count": len(sessions),
                        "session_keys": list(sample.keys())[:40] if isinstance(sample, dict) else [],
                        "session_sample": sample,
                    })
            print("CINEMA_SESSION_OBJECTS:", len(matches))
            print("SHOW_DATA_SAMPLE:", json.dumps(matches[:3], ensure_ascii=False)[:12000])
        except Exception as exc:
            print("DISTRICT_INSPECTION_ERROR:", repr(exc))
        finally:
            await browser.close()

asyncio.run(main())
