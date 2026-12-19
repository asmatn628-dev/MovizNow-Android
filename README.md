# MovizNow Android Application

A native Android application (`com.moviznow.app`) built with Kotlin and Jetpack Compose (Material 3).

## Features

- **GitHub Cloud & Disk Storage Driven**: Over 1,000+ movies and web series fetched directly from private GitHub repo `moviznow/MovizNow` (`data/` folder) and cached locally on device for fast fuzzy search and offline viewing. Saves ~3 MB in APK size.
- **HubCloud Link Extraction**: On-device extraction and normalization for HubCloud, VCloud, and mirror streaming servers.
- **Versatile Playback Engine**:
  - Embedded **Media3 (ExoPlayer)** with playback controls, timeline scrubbing, and audio options.
  - External player integration: **VLC Media Player**, **MX Player**, and default Android Video Player.
  - **Android DownloadManager** for direct media downloads.
  - Quick link copy to system clipboard.
- **Firebase Firestore Live Sync**: Connected to `moviznow-app` database for user profiles, favorites, watchlists, and membership status.
- **All 15 User Screens Included**:
  1. Home (Hero carousels, category filters, trending rows, full grid)
  2. Movie & Series Details (Backdrop, trailer, specs, seasons, episodes, quality links, recommendations)
  3. Free Movies (Dedicated 100% free catalog view)
  4. Membership & Plans (Basic, VIP, Lifetime comparison & WhatsApp order flow)
  5. Reviews & Ratings (Verified reviews & rating submission)
  6. Favorites (Bookmarked movies with cloud sync)
  7. Watch Later (Saved watchlist with cloud sync)
  8. 10-Day Free Trial (Promo activation & referral sharing)
  9. Cart & Top-Up (Manual payment receipts and verification)
  10. About MovizNow (Platform overview & highlights)
  11. Contact & Support (WhatsApp, Telegram, Email, and FAQs)
  12. Terms of Service
  13. Privacy Policy
  14. Settings & Preferences (System/Dark/Light theme toggle, cache cleaner, sign-out)
  15. Login (Google Sign-In with Credential Manager & Guest mode transition)
- **Official Branding**:
  - Exact MovizNow adaptive launcher icon and in-app brand logos.
  - Material 3 theming with Emerald `#10B981` accents and deep Zinc surfaces.

## GitHub Over-The-Air (OTA) Content Synchronization

When you publish or edit movies, series, or reviews on GitHub, the entire app synchronizes automatically using a lightweight content version contract:

### How to push new content to all users:

1. **Commit your updated catalog, reviews, and version manifest in `data/`**:
   - `data/version.json`
   - `data/movie_chunk_*.json` / `data/series_chunk_*.json`
   - `data/metadata.json`, `data/collections.json`, `data/UserReviews.json`, `data/appsettings.json`

2. **Update timestamps in `data/version.json`**:
   ```json
   {
     "Settings": "2026-12-19T02:07:51.172Z",
     "chunks": "2026-12-19T08:41:47.692Z",
     "metadata": "2026-11-23T07:44:19.239+05:00",
     "Collections": "2026-12-19T02:30:01.008Z,2",
     "UserReviews": "2026-12-19T08:13:19.588Z,9",
     "movie_chunks": { "0": "2026-12-18T03:45:04.215Z,491" },
     "series_chunks": { "0": "2026-12-16T03:16:19.596Z,200" }
   }
   ```

### How the app receives it:
- **Zero-Waste Startup Check**: On launch, the app checks `POST /api/github/check-version` against `data/version.json`. If local chunk and auxiliary versions match, no files are downloaded.
- **Automatic Incremental Sync**: When versions change, only updated chunks/metadata/collections/reviews are downloaded, persisted locally, and merged into memory.
- **Manual Sync**: Users and admins can also trigger an immediate sync at any time from **Settings -> Sync Movie Catalog**.

