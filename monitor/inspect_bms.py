import asyncio
import json
from urllib.parse import urlparse

from playwright.async_api import async_playwright


async def main():
    url = "https://in.bookmyshow.com/explore/movies-hyderabad"
    seen = set()

    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        page = await browser.new_page(
            user_agent=(
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            )
        )

        async def inspect_response(response):
            parsed = urlparse(response.url)
            if "bookmyshow.com" not in parsed.netloc:
                return
            if response.request.resource_type not in ("xhr", "fetch"):
                return

            key = (response.request.method, parsed.path)
            if key in seen:
                return
            seen.add(key)

            record = {
                "path": parsed.path,
                "method": response.request.method,
                "status": response.status,
                "resource_type": response.request.resource_type,
                "content_type": response.headers.get("content-type", ""),
            }

            try:
                body = await response.json()
                record["json_type"] = type(body).__name__
                if isinstance(body, dict):
                    record["json_keys"] = list(body.keys())[:60]
                elif isinstance(body, list):
                    record["item_count"] = len(body)
                    if body and isinstance(body[0], dict):
                        record["first_item_keys"] = list(body[0].keys())[:60]
                # Keep diagnostic output bounded while retaining real response data.
                serialized = json.dumps(body, ensure_ascii=False)
                record["json_sample"] = serialized[:12000]
            except Exception:
                record["body"] = "Response was not JSON or could not be read."

            print("BMS_RESPONSE:", json.dumps(record, ensure_ascii=False))

        page.on("response", inspect_response)

        try:
            response = await page.goto(
                url,
                wait_until="domcontentloaded",
                timeout=60000
            )
            await page.wait_for_timeout(15000)

            print("PAGE_STATUS:", response.status if response else "NO_RESPONSE")
            print("PAGE_TITLE:", await page.title())
            print("MOVIE_LINKS:", await page.locator('a[href*="/movies/"]').count())
            print("INSPECTED_XHR_FETCH_PATHS:", len(seen))

        except Exception as error:
            print("INSPECTION_ERROR:", str(error))

        finally:
            await browser.close()


asyncio.run(main())
