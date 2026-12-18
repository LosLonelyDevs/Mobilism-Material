# Remote app controls

App controls manage notices, required updates, and API thresholds through the existing Vercel service. No app version changes are needed to edit a published configuration. Older builds without this feature cannot receive it.

## Feature gates

Gate syncs send up to 64 supported IDs in `X-Supported-Gates`. The dashboard shows the first
app version to report each saved gate, using the existing User-Agent. This is a client report,
not proof of the earliest compatible build. It never changes rollout rules or forces a sync.
Older clients keep syncing without reporting IDs. Apply `schema.sql` before deploying the service.

**BatchDownloadsEnabled** (`batch_downloads_enabled`) defaults off. A pass lets signed-in
Premium users download updates together from Following. Queued updates check the gate again
before resolving a download.

**ShowReleaseOverviewFirst** (`show_release_overview_first`) defaults off. A pass shows
**Show release overview first** in Appearance. Users must turn it on to get the new layout.
Closing the gate hides the switch and restores the standard layout while keeping their choice.
Downloads stays in the toolbar and Follow stays in the release menu in both layouts.

**InfiniteScroll** (`infinite_scroll`) defaults off. Latest, Top and Search show Load more until the gate passes.
With the gate on, scrolling near the end queues one page. Automatic requests wait at least three seconds
between page starts and respect the existing read limits, cooldowns and Retry-After. Each additional
page needs more scrolling. A short list that fits on screen, an empty filtered batch or a Top
page with no new rows still needs a tap. Search defaults to Latest activity, the server's order.

Open **Gates** from the top bar or Overview. The owner has access. Admins can grant or revoke **Gates** under **Users**.

Choose **Add gate** and enter a name. The first save generates its permanent ID. For example, `SnowBackground Feature` becomes `snow_background_feature`. Choose another name if that ID already exists. Later edits can change the display name. SnowBackground keeps its existing `f1` ID.

1. For a private test, choose **Selected audience**, add a username condition, and set **% pass** to **100**. Drag exceptions above broader rules. An **Everyone** rule matches every remaining request.
2. Set **% pass** from 0 to 100 on each card. The first matching audience decides the result. At 0 the rule returns false. At 100 it returns true. If no audience matches, the final **Else** returns false.
3. Use **Test rules as enabled** to check a draft against an account or a guest. Save the gate, then enable it from its card when ready. New gates start disabled.

From 1% to 99%, the service hashes the permanent gate ID with the normalized username hash. An account keeps its bucket across requests, renames and rule moves. Increasing the percentage includes more buckets. Guests pass only when their first matching rule is set to 100%.

To use a dashboard-created gate in Android, register its permanent ID in `services/daily-usage/lib/feature-catalog.json` with a code name and a false fallback. Read it with `remoteControl.featureGates.value["snow_background_feature"]` or use the generated `FeatureGate` entry. Installed builds ignore IDs they do not recognize.

**Metrics sampling (%)** controls independent sampling at each client gate read. The default is 0. At 100 every eligible read counts. Rates take effect on the next personalized gate refresh. Checks use the gate boolean before any calendar or UI conditions. Participating clients batch check and pass counts by gate and UTC day with the next daily usage report. The card shows the last seven completed days with reported samples. Pass rate is passes divided by sampled checks. The service discards incoming samples for gates currently at 0%.

Android checks gates through its existing personalized POST to `/api/app-config`. It supplies a username hash or null for a guest. The service reads app version and build from the installed app's User-Agent. Android API targeting requires a client that sends the API level. Missing fields cannot satisfy a condition that needs them. The private response contains only resolved IDs and booleans alongside the usual app configuration.

Android schedules a check when an update installs, even if the last check ran minutes ago. It waits for a connection and respects Retry-After. Opening the app can complete the same check first. The installation timestamp stays on the device. Regular checks run at most once per 24 hours per account on that installation and Android version. Cached values survive restarts and failed checks. Missing keys in a successful response return to their compiled fallbacks.

For an urgent change, save the rules first. Choose **Gates > Request gate sync** and confirm once. This increments the shared sync version. Creating, editing, enabling or disabling a gate leaves the version alone. The number confirms the request. Devices do not report delivery.

Updated Android clients read `X-Feature-Gate-Version` on responses from the configured service. When a newer version arrives, the app makes one personalized check outside the daily schedule. Offline devices catch up on their next contact. A device can skip intermediate versions. Only valid gate values advance the account's saved version. After a failure the next signal can retry after five minutes or the server's longer Retry-After delay.

Apply the `gate_sync` table and seed from `services/daily-usage/schema.sql` before deploying. The server caches the counter for 60 seconds and purges tagged responses on a bump. Existing cached responses may delay delivery. Older clients keep the regular schedule.

## Existing installations

The v0.1.19 API error handler already displays `error.text` from a JSON error response, limited to 240 characters. The API owner can return HTTP 403 with `Content-Type: application/json` and [this response body](update-required-response.json) for blocked old clients. This displays an error on the requested screen. It does not create a global notice or clickable link. An HTML block page or browser challenge will instead show the app's generic connection error.

Existing update checks can also prompt for a newer published version when automatic updates are enabled. Neither option silently installs an APK. Remote mandatory notices require a build containing this feature first.

## Publish a notice

1. Sign in to the dashboard with your password and authenticator.
2. Open **App controls** at `/app-controls`, then **Add notice**. Usage reports are at `/app-usage`.
3. Set the message, audience rules, and action. Schedule and **Device notification** are optional; device notifications default off.
4. Use **Test this notice**, then choose **Create notice**. The form closes and the saved preview card appears, disabled.
5. Review the card, then switch it to **Enabled**. Use its edit icon for changes; **Save notice** returns to the list.

Only saved cards can enable or disable notices. Those switches save immediately, with confirmation when version targeting is missing. Form changes stay local until saved. Cancel leaves the saved notice unchanged. Reload discards drafts. A stale editor cannot overwrite a newer save. API limits have a separate save button; saving a notice does not publish pending limit changes.

Schedule is a separate collapsible card. Both dates are optional and use your browser's local time; the service stores UTC. Blank dates mean immediate start and no scheduled end. All version targeting belongs in Audience.

Notice actions:

- **Notice only:** Dismissible information, with an optional inline HTTPS link.
- **Ask to update:** Opens the existing update screen. Users can choose Later.
- **Require an update:** Blocks normal navigation while the audience matches. Use an app-version cutoff to stop the notice after updating. Publish the target APK first. Android still controls installation approval.

Required notices take priority. Other notices use their listed order. Repeat options are once, each process launch, or each foreground visit. Editing a notice makes it eligible to appear again; unrelated threshold changes do not. Required notices ignore dismissal settings.

In-app notices hold dismissal for three seconds after rendering. Back, outside taps, and notice actions stay locked during the countdown. Required notices remain blocking afterward. Diagnostic logging records `NoticeDisplay/Rendered` after layout and a foreground frame, and `NoticeDisplay/Dismissed` when dismissed. Logs use a notice fingerprint, with no message text or username, and respect the existing logging setting.

### Device notifications

The optional toggle posts an Android notification on the next matching app check. Updated clients share a polling interval between foreground and background checks. Android can delay background delivery.

Enabled state, audience, app version, and schedule apply to both delivery types. Each changed notice alerts once per account, with duplicate suppression across restarts. Notification permission and the **App notices** channel must be enabled. Tapping opens the matching in-app notice; revoked, expired, or mismatched notices cannot bypass targeting. Android controls notification-shade dismissal.

Diagnostics record `DeviceNotification/Posted` only after Android accepts the notification. This does not claim the user opened the notification shade or read it.

## Audience rules

Choose **Everyone** for a notice that applies to all matching installations, including signed-out users. Choose **Selected audience** to select usernames, app versions, and other conditions.

Each group can match **ALL conditions (AND)** or **ANY condition (OR)**. Groups can nest three levels deep. Username fields accept multiple entries and suggest previously configured usernames. Version lists use a searchable multi-select; range comparisons use one release dropdown. This is a configured allowlist, not a directory collected from usage reports.

| Field | Comparisons |
| --- | --- |
| Username | Is one of, is not one of |
| App version | Is one of, is not one of, less than, at most, greater than, at least |
| Android API level | Equals, below, at most, above, at least |
| Signed in | Signed in, signed out |

For a private test, use an ALL group containing your username and the app version you want to test. Anyone outside that combination is excluded. For separate test populations, use an ANY group with an ALL group for each username/version combination.

The app reads the username from its current Mobilism session. Matching ignores username case and surrounding whitespace. Signing out or switching accounts re-evaluates rules immediately. Username rules never match signed-out users, including exclusion rules. Dismissals are scoped to the account so one user's dismissal does not hide the notice for another.

Schedules apply outside the rule tree with AND. Saved legacy build restrictions migrate into audience conditions without broadening targeting. An empty or invalid custom audience cannot be published. Unknown or malformed rules cause the app to ignore that notice, including mandatory notices.

**Test this notice** checks its enabled state, schedule, and audience against a sample account, app version, and Android API. Build numbers resolve automatically from the chosen release. Username fields contain account names, never passwords or session tokens.

The protected release catalog reads published GitHub releases and verifies each tag's Android version metadata. Results cache for ten minutes. Comparisons use verified version codes already supported by existing APKs; no patch-to-build formula is assumed. Missing metadata disables new comparisons. A failed refresh retains the last verified catalog with a warning.

Publishing a changed, enabled notice without version targeting requires confirmation. This includes OR branches that can match without a version condition. Disabled drafts and unrelated API-limit edits do not trigger it. Notice headers update with a compact summary as you edit.

Readable usernames stay in the protected configuration. The public payload substitutes normalized username hashes; the app matches locally without sending credentials or usernames to Vercel. Hashes are identifiers, not authentication. Notice contents remain public.

The public protocol is schema 2. Clients that only understand schema 1 reject it instead of ignoring targeting and showing a restricted notice to everyone. Stored schema 1 notices migrate to an explicit Everyone audience. Old dashboard editors cannot overwrite schema 2 configuration.

## Test on your account

1. Add your signed-in Mobilism username to a Username rule.
2. Add the intended app version in the same ALL group.
3. Set **Each foreground visit** while testing. Enable and publish the notice.
4. In **Settings > Developer options**, enable **Manual notice checks**, then tap **Check app notices**. The switch defaults to off and resets when developer mode is disabled.
5. Disable the notice and publish again when finished.

Manual notice checks run at most once every 15 seconds. Changing notice text also makes a previously dismissed notice eligible again. The test APK retains its version, so select that version when testing. Publish an actual newer APK before requiring an update for general users.

Links appear after the message with the configured link text. They open in the user's browser. Message text is plain text, not HTML. Notices, links, schedules, and thresholds are public configuration. Never put credentials or private information in them.

## API thresholds

| Control | App default | Allowed range |
| --- | ---: | ---: |
| Notice and config check interval | 360 minutes (6 hours) | 15 to 1,440 minutes |
| Minimum search spacing | 3,000 ms | 1,000 to 60,000 ms |
| Search cache lifetime | 300,000 ms | 0 to 3,600,000 ms |
| Failed search cooldown | 60,000 ms | 60,000 to 3,600,000 ms |
| Search requests per category | 6 | 1 to 30 |
| Concurrent category searches | 4 | 1 to 4 |
| Read retry delay | 500 ms | 0 to 5,000 ms |
| Minimum read spacing | 250 ms | 100 to 60,000 ms |
| Concurrent reads per endpoint | 3 | 1 to 3 |
| Initial failed read cooldown | 60,000 ms | 60,000 to 3,600,000 ms |
| Maximum failed read cooldown | 900,000 ms | 60,000 to 3,600,000 ms |
| Discussion category cache lifetime | 300,000 ms | 0 to 3,600,000 ms |
| Discussion first-page cache lifetime | 60,000 ms | 0 to 3,600,000 ms |
| Minimum message check interval | 60,000 ms | 60,000 to 3,600,000 ms |
| Maximum failed message check cooldown | 900,000 ms | 60,000 to 3,600,000 ms |
| Minimum member lookup spacing | 1,000 ms | 1,000 to 60,000 ms |
| Member identity cache lifetime | 3,600,000 ms | 60,000 to 86,400,000 ms |
| Missing member cache lifetime | 3,600,000 ms | 60,000 to 86,400,000 ms |
| Initial failed member lookup cooldown | 60,000 ms | 60,000 to 3,600,000 ms |
| Maximum failed member lookup cooldown | 900,000 ms | 60,000 to 3,600,000 ms |
| Minimum debrid refresh interval | 900,000 ms | 60,000 to 3,600,000 ms |
| Following apps per batch | 5 | 1 to 20 |
| Minimum interval per followed app | 21,600,000 ms (6 hours) | 3,600,000 to 604,800,000 ms (1 hour to 7 days) |
| Minimum following batch interval | 900,000 ms (15 minutes) | 900,000 to 86,400,000 ms (15 minutes to 24 hours) |
| Shared-cache background interval | 60 minutes | 15 to 1,440 minutes |
| Vercel apps per background request | 200 | 0 to 512 |
| Manual Vercel check cooldown | 5 minutes | 1 to 60 minutes |
| Pull to refresh on Following | Off | Off or on |

Open **API controls > Limits** to edit thresholds. Blank fields remove the override. **Use app defaults** clears all threshold overrides in the draft; **Save API limits** applies them. Server `Retry-After` delays remain authoritative even when local limits change.

For a starting profile that reduces request volume, see [API limit tuning](api-limit-tuning.md).

### Following limits

Users can follow more than five apps. **API controls > Limits > Following** sets
apps per batch (`followBatchSize`), the minimum interval per app
(`followAppIntervalMs`), and the minimum interval between attempts
(`followAttemptIntervalMs`). Defaults stay at five apps, six hours, and 15 minutes.
These limits apply to both manual and background checks, oldest checks first.
Changing limits preserves check history.

**Following on Vercel** controls the automatic interval, apps per background request,
manual cooldown, and pull-to-refresh gesture. The gesture defaults off. Save the
switch to enable it on compatible clients. Pulling checks the whole watchlist in
one request, subject to the manual cooldown. Background checks rotate through
larger lists. A batch size of zero disables cache reads and contributions.
Users can select a slower schedule. Background checks stop when the last app is unfollowed.

Each check compares followed apps against one shared snapshot. If there is no
usable match or Vercel is unavailable, the existing direct-search budget applies.
Background direct searches still run at most once per six hours, or less often
if the user selected a longer interval. A pull can start another eligible
batch after 15 minutes by default. Each search reads page one. A Mobilism error
ends the batch and server `Retry-After` still applies. With 20 cache misses,
five direct searches every six hours take about a day to cover the list.

Admins and users explicitly granted **Cache** can view its reports and
manage pull-to-refresh at `/following-cache`. The switch defaults to off.
The other request thresholds live under **Controls**. The Following section stays
hidden until the verified release catalog contains a stable v0.1.24 or newer.
Vercel lookup controls can be prepared ahead of that release.
Once available, it displays **Requires v0.1.24 or later.** Drafts, prereleases,
and unverified releases do not reveal it. The catalog caches for ten minutes;
reload the dashboard after a release to refresh its catalog.

The fields are optional in schema 2; existing APKs ignore them. Only v0.1.24 and
later use these overrides. Deploying the service does not publish overrides or
change the app version. Missing, invalid, failed, or expired configuration uses
defaults. If the next supporting release changes, update `followingMinimumVersion`
before publishing it.

### Configuration behavior

Failure cooldowns double after repeated failures, up to the configured maximum. The effective maximum is never below the initial cooldown. Message checks use their normal interval as the initial cooldown. Background message work keeps Android's 15-minute minimum scheduling interval; the policy also applies to foreground checks. These controls preserve the request deduplication and refresh behavior introduced in 0.1.21.

Notices, API limits, and the other shared app controls stay in memory. A cold start begins with their shipped defaults. Failed requests, invalid documents, and expired configuration discard these overrides. Account-specific feature gates use the separate 24-hour device cache described above.

Set **Controls > API controls > Limits > Notice polling** to change the interval. An updated app uses the new interval after its next successful config fetch. Clear the field and save to restore 6 hours. Published APKs through 0.1.28 keep their built-in schedule.

The device remembers the polling interval and last attempt across restarts. A cold foreground launch or Following check can fetch sooner to restore memory-only controls after a successful check. Failed checks restore the default interval and keep their cooldown across restarts. A manual **Refresh notice** or **Check app notices** can fetch once per 15 seconds.

While the app is open, it evaluates downloaded notice schedules every 30 seconds. A failed refresh clears shared controls immediately. Without a refresh, they expire 15 minutes after the next check was due.

Vercel shares successful public configuration reads until the next UTC quarter hour. Saving a configuration invalidates its regional and CDN copies. If invalidation fails, copies expire at the same quarter-hour boundary. Dashboard settings read directly from Postgres. Latest, Discover and Installed share their public results within their existing freshness windows.

Remote controls work independently of usage reporting and the user's optional update alerts. They use the service configured by `DAILY_USAGE_ENDPOINT`. Builds without that endpoint keep their defaults and show no remote notices.

### Release images

Admins with Controls access can manage release images under **Controls > API controls > Device caches**. These controls require Android support added after the published 0.1.27 APK.

- **Cache release images** lets the app reuse artwork from memory and disk. Turning it off bypasses both caches on new network-enabled image loads and can increase requests to image hosts. Turning it back on reuses good copies.
- **Retry failed images** lets the next view retry a known failure after one minute. Repeated failures wait five minutes, thirty minutes, then one hour. Turning it off pauses those attempts.
- **Retry failed thumbnails** lets each failed URL skip its longer local wait once. A phone still waits at least a minute between attempts for that URL, retries at most three failed images per rolling minute, and honors the host’s Retry-After. The command travels with normal config refreshes. It does not download images in the background.

The app rejects the image host’s error text before writing to disk and removes cached files that fail decoding. It saves retry timing under a hash of the URL.

## Cache lifetimes and resets

Under **Controls > API controls > Device caches**, administrators can set Latest and Top lifetimes in minutes and the maximum age of Premium host lists in hours. Latest defaults to 5 minutes and Top to 15 minutes on disk. Home Latest uses 5 minutes. Home Popular normally stays loaded for the screen session. An explicit feed lifetime also applies when returning to its list or Home shelf. Zero bypasses reuse on the next visit. Pull-to-refresh remains available.

Each reset targets Latest, Top or one Premium provider. Phones apply it once on next use and remember its revision across restarts. Premium catalog age defaults to unlimited. An expired or reset catalog becomes inactive until a normal provider refresh verifies host support. Saved accounts stay connected. These device controls require a supporting Android build.

Under **Followed App Cache > Cache storage**, the default catalog keeps 1,000 apps with no time limit. A device can replace a version it saw earlier. Dotted numeric versions compare by number, so an older repost cannot overwrite a higher version. Other formats use release order. The newest 500 apps get priority, followed by recent lookup demand, up to 1 MiB total. Administrators can set capacity from 500 to 2,000 or choose a 6 to 72 hour time limit. Existing explicit limits still apply. Latest and Discover keep separate freshness checks. Category Top keeps a 24-hour default and a 256 KiB ceiling.

Android 0.1.28 batches public release metadata from fresh searches, app listings and details on Following lookups and Latest uploads. The next Android build saves up to 64 app names across restarts and keeps the highest comparable version seen for each. It can send up to ten observations on an existing Home or Installed network read, at most once an hour on those routes, or on a daily usage report. Observations carry their original sighting time and expire after 30 days. Turning off usage reporting clears them. These observations contain public release metadata and omit search terms and installed-app lists.

Apps Home ranks category picks by recent Following demand and forum view counts. A verified category Top snapshot can supply more picks for the configured cache lifetime. These historical posts appear only in Discover. When the cache has a newer release of the same app, its link and version take priority. The phone can load one thumbnail per visible Discover card through its release image cache. The shared ranking accepts public Mobilism image IDs.

Each phone picks a category locally. Each distinct followed app gets one day per rotation. When a pick has too few suggestions, Home can use another well-stocked category or omit the row. Installed apps guide the rotation when there are no follows. On one day per week, two categories can share the row if each supplies at least two distinct suggestions. Already loaded releases from Latest can count toward either category.

Installed can read the public catalog separately, matching by package or an exact app name. Opening Home does not add a Following lookup.

Discussion category activity has a separate 5-minute hold per category, including failed attempts. Explicit refresh clears the hold. The category list and first topic page have separate lifetimes under **API controls > Limits > Discussions**.

## Deploy the service

Run the idempotent `services/daily-usage/schema.sql` against the existing database. It adds the singleton `app_control` table without changing usage or sign-in records. Deploy `services/daily-usage` to its existing Vercel project.

The initial configuration contains no notices or threshold overrides. Editing controls requires a session with the relevant page grant, a matching Origin, and a JSON content type. Shared configuration GETs use the CDN cache. Dashboard responses and personalized app-config POSTs use `no-store`.

## User-Agent

Forum API requests and embedded verification browsers use the same User-Agent. The browser identity is followed by `MobilismMaterial/<versionName> (Android; build <versionCode>)`. If the browser identity is unavailable, the app identifier remains.

The identifier comes from the installed package. It does not need another hardcoded version string. Server rules can match it to distinguish builds. User-Agent is client-supplied identification, not authentication.

`app/build.gradle.kts` is the version source. It generates package metadata and `BuildConfig.VERSION_NAME` / `VERSION_CODE`; the same `versionName` selects `CHANGELOG.md` notes. Header prefixes never replace the real version/build suffix. See the [request header example](request-headers.http).

Open **API controls > User-Agent** to create a rule. Choose published app versions, or explicitly select all versions, including future releases. Enter a prefix and review the complete header preview. New rules save disabled; enable them from their saved card. The first enabled, matching rule wins.

**Before every request** is the default. Use it when a server needs to distinguish a new app from clients sending `okhttp/4.12.0`. The optional **After an HTTP response** condition activates on a selected 403, 406, or 426 response, then changes later requests only. It does not set the server's response status, retry the failed request, bypass authentication, or remove rate limits. A 426 response means a protocol upgrade is required; changing User-Agent does not perform that upgrade. See [HTTP status semantics](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5).

Response-triggered activation lasts only in memory. Rule edits, removal, expiry, failed config checks, and process restarts reset it. The shipped header returns whenever no valid rule applies. Config is checked on the existing schedule; headers do not create another polling loop.

The shared Android transport applies the active prefix and installed version/build to API requests, verification browsers, Vercel, images, update checks, file downloads, and debrid services. Per-service credentials and Following check labels keep their own scope. Only eligible Mobilism responses can activate a status-triggered rule. Published v0.1.26 uses the earlier host-specific behavior.
