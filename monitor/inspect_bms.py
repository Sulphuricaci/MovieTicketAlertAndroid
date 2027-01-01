
import asyncio
import json
from urllib.parse import urlparse

from playwright.async_api import async_playwright


async def main():
    url = "https://in.bookmyshow.com/explore/movies-hyderabad"
    seen = set()

    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page()

        async def inspect_response(response):
            parsed = urlparse(response.url)

            if (
                "bookmyshow.com" not in parsed.netloc
                or "/api/" not in parsed.path
                or parsed.path in seen
            ):
                return

            seen.add(parsed.path)

            try:
                data = await response.json()
                keys = list(data.keys())[:25] if isinstance(data, dict) else []
                print(json.dumps({
                    "path": parsed.path,
                    "status": response.status,
                    "json_keys": keys
                }))
            except Exception:
                print(json.dumps({
                    "path": parsed.path,
                    "status": response.status,
                    "json": "not_available"
                }))

        page.on("response", inspect_response)

        try:
            response = await page.goto(
                url,
                wait_until="domcontentloaded",
                timeout=60000
            )

            await page.wait_for_timeout(10000)

            print("PAGE_STATUS:", response.status if response else "NO_RESPONSE")
            print("PAGE_TITLE:", await page.title())
            print("MOVIE_LINKS:", await page.locator(
                'a[href*="/movies/"]'
            ).count())

            print("INSPECTED_API_PATHS:", len(seen))

        except Exception as error:
            print("INSPECTION_ERROR:", str(error))

        finally:
            await browser.close()


asyncio.run(main())
