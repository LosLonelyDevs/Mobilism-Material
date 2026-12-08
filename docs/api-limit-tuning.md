# API limit tuning

For Vercel config traffic, use **Controls > API controls > Limits > Notice polling**. The default of 360 minutes gives an active client four scheduled checks a day. A 1,440-minute interval gives one. A longer interval also delays delivery of new notices and control changes. Published APKs through 0.1.28 keep their original schedule.

For traffic to Mobilism, start with the values below. Durations in the table are milliseconds.

| Group | Field | Value |
| --- | --- | ---: |
| API reads | Request spacing | 1,000 |
| API reads | Concurrent reads | 1 |
| API reads | Retry delay | 2,000 |
| API reads | Initial cooldown | 300,000 |
| Search | Request spacing | 5,000 |
| Search | Concurrent categories | 1 |
| Search | Requests per category | 3 |
| Search | Cache lifetime | 900,000 |
| Search | Failure cooldown | 300,000 |
| Discussions | First-page cache | 300,000 |
| Messages | Check interval | 300,000 |
| Member profiles | Lookup spacing | 3,000 |

Leave other fields blank initially. Blank fields use the client defaults shown as placeholders. These values trade faster loading and broader search coverage for fewer requests. Cached discussions can lag five minutes; searches can lag fifteen minutes. Foreground message checks run roughly every five minutes, with background checks subject to Android scheduling.

Limits apply per installation, not across the server's whole population. Check request counts by endpoint, active installations, response latency, and 429/5xx rates after rollout. The app respects server `Retry-After` instructions; changing User-Agent does not remove rate limits. See [HTTP 429 semantics](https://www.rfc-editor.org/rfc/rfc6585.html#section-4).

This profile is guidance only. Deploying the dashboard does not apply it to live configuration.

For release lists, adjust one lifetime under **Device caches** and watch release-list request counts. For Following misses, check capacity and retention under **Followed App Cache > Cache storage**. Track hits, misses and direct searches together. More slots help only when a recent, usable version is available. The protected 500 newest apps and the six-hour verification window stay in effect.
