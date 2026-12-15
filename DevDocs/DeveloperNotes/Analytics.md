# Analytics

`ui/src/components/Analytics.tsx` owns setup for both PostHog and Segment.
Its shared setup promise fetches `/public/analyticsProperties` once across
React islands and initializes the configured provider once per page. The
endpoint is public so published pages can record visits from people who are not
signed in. It reports `loggedIn` from the Shiro subject without creating a
session; the shared anonymous guest that publications sign visitors in as counts
as signed out. It includes `analyticsUserId` only for signed-in users. PostHog
registers `loggedIn` as a property on every event, pageviews included; Segment
identifies only signed-in users and sends `loggedIn` with the page call.

A publication URL's last path segment grants access to a link-only publication,
so `redactPublicationLinks` replaces it with `[redacted]` before data leaves the
page: PostHog's `before_send` rewrites strings at any depth in event properties
and `$set` / `$set_once` (Web Vitals nest the URL in metric objects), skipping
replay `$snapshot` payloads, its replay `maskCapturedNetworkRequestFn` rewrites recorded
page URLs, and a Segment source middleware rewrites event properties and
`context.page`. PostHog session replay and heatmaps are turned off on
publication pages, so a link-only publication's content is never recorded and
its link never reaches heatmap data, which is keyed by the unredacted page URL.
Other pages keep the project's heatmap setting. Failed
setup leaves analytics unavailable and allows a later mount to retry.
PostHog uses the pinned, bundled `posthog-js` dependency. Segment loads its
analytics.js script and configures Intercom, identifies the user, and records
the page as before.

Legacy code calls `RS.trackEvent(name, properties)` from `scripts/global.js`.
It forwards events to `window.analytics.track` when available. Otherwise it
creates a queue and stores events until React Analytics initializes. PostHog
setup replaces the queue with a capture bridge and replays pending events.
Segment setup saves the queued events, removes the legacy object stub so the
Segment snippet can install its array queue, then replays events through
Segment's `track`. Existing Segment snippets and loaded SDKs retain their
normal behavior. When the server reports analytics as disabled, setup replaces
the queue with a no-op, dropping pending events and ignoring later calls. A
failed properties request keeps the queue so a later mount can retry and deliver
it; the queue stops at 100 events so a page whose setup never recovers doesn't
grow it indefinitely.

The global ready handler in `global.js` skips its setup when `currentUser` is
undefined. The public structured document page and the Omero, Clustermarket and
Galaxy dialog pages don't declare the `currentUser` variable that `default.jsp`
supplies, so each sets `window.currentUser` to an empty string after loading
`global.js`. That keeps the setup running there, as the removed `segment.js`
used to. Other pages that load `global.js` without `default.jsp` still skip it.

`WEB-INF/decorators/default.jsp` includes `common/header.jsp`, which loads the
AppBar entrypoint wrapped in Analytics. The published structured
document and notebook pages load `analyticsPageview`, which mounts Analytics on
load so every visit, signed in or not, records a pageview (RSDEV-2135). Other
pages that load `exportModal` set up analytics only when the export dialog
opens. Public pages also load `PreviewInfo`, which wraps stoichiometry previews
in Analytics when those previews render. The Omero, Clustermarket, and Galaxy TinyMCE tracking calls live
in each `plugin.min.js` and run in the editor page, where Analytics initializes,
rather than in the dialog iframe. Each of those dialog entrypoints also wraps its
UI in Analytics, so opening a dialog records its own pageview, as the removed
`segment.js` did.

HelpDocs fetches `/session/ajax/livechatProperties` independently to configure
help and live chat.
