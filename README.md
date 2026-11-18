# sva

One Android app that installs and updates all my test apps: **AI Worldwire** (reader), **Svādhyāya**, **Noter** and **Kshana mHealth**. Testers install the store once; after that, new builds reach their phones on their own.

```
app repos (private)          this repo (public)                         testers' phones
───────────────────          ──────────────────                         ───────────────
reader-app-latest  ─┐        Build catalog workflow                     sva app
test-latest         ├─────►  · reads each newest APK (SOURCE_READ_TOKEN)  · reads catalog.json
noter.apk (file)    │        · checks package, version, signing key       · downloads + verifies
v* releases        ─┘        · copies APK into a release here     ─────►  · installs / updates
                             · writes docs/catalog.json → GitHub Pages      (silently on Android 12+)
```

| Folder | What |
|---|---|
| `android/` | The store app (Kotlin, Jetpack Compose) |
| `catalog/sources.json` | Which apps are in the store and where their APKs come from |
| `catalog/build_catalog.py` | Builds `docs/catalog.json`; run by the workflow |
| `docs/` | The landing page testers open (GitHub Pages) |
| `.github/workflows/` | `store-app.yml` builds the store; `catalog.yml` builds the catalog |
| `snippets/` | Optional step for app repos so new builds show up within a minute |

## One-time setup (about 20 minutes)

1. **The repo** `bharath-hk/sva-app-store` is public and holds this code. Only the store's code and the APK copies are public. Your app repos stay private.

2. **Make the store's signing key** (once, then keep it forever: a new key means every tester has to uninstall the store):
   ```bash
   keytool -genkeypair -v -keystore sva.jks -alias sva \
     -keyalg RSA -keysize 4096 -validity 10000
   base64 -w0 sva.jks > sva.jks.b64     # macOS: base64 -i sva.jks
   ```
   Back up `sva.jks` and its password somewhere safe. Then go to **Settings → Secrets and variables → Actions** and add:
   `STORE_KEYSTORE_BASE64` (contents of the .b64 file), `STORE_KEYSTORE_PASSWORD`, `STORE_KEY_ALIAS` (`sva`) and `STORE_KEY_PASSWORD`.

3. **Let the catalog read your private app repos.** On GitHub, open **Settings → Developer settings → Fine-grained tokens → Generate new token**:
   - Repository access: *Only select repositories* → `aiworldwire-site`, `svadhyaya-android`, `noter`, `vitals-logbook`
   - Permissions: **Contents: Read-only** (Metadata: Read-only is added automatically)
   - Set an expiry you're comfortable with, and put a reminder in your calendar to renew it.

   Add it to this repo as the secret `SOURCE_READ_TOKEN`.

4. **Turn on Pages.** Open **Settings → Pages → Build and deployment → Source: GitHub Actions**.
   Also check **Settings → Actions → General → Workflow permissions: Read and write permissions**.

5. **First build.** Go to **Actions → Store app release → Run workflow**. When it finishes, it starts **Build catalog** automatically. The first catalog run copies all five APKs, which takes a few minutes.

6. **Share** `https://bharath-hk.github.io/sva-app-store/` with your testers. The page has the download button, setup steps and a QR code.

## Adding an app later

Add an entry to `catalog/sources.json` and push. The catalog workflow runs on that push. (The `//` comments below are explanations only; JSON doesn't allow them, so leave them out.)

```json
{
  "id": "parampara",                       // short, unique, never change it
  "name": "Parampara",
  "summary": "One line shown in the store.",
  "packageName": "com.example.parampara",   // optional but recommended: catches wrong APKs
  "source": {
    "type": "github-release",              // or "repo-file" with "path": "dist/app.apk"
    "repo": "bharath-hk/parampara",
    "tag": "latest",                       // "latest" = newest normal release, or a fixed tag
    "asset": "^parampara-.*\\.apk$"        // which file in the release
  }
}
```

Optional fields: `"changelog": "full" | "first-line" | "none"` (from the release notes), `"iconUrl"` (see Icons below), and `"signerSha256"` (only to allow an intentional signing-key change).

Also add the new repo to the `SOURCE_READ_TOKEN` token (step 3), or the catalog can't see it.

**Every app must follow two rules**, or its testers can't update:
- **Always the same signing key.** The catalog refuses a build signed with a different key than the one already published.
- **`versionCode` goes up with every build.** The catalog refuses a new file that has the same or a lower `versionCode`. All four current apps already use the CI run number, so they're fine.

## How updates reach testers

- **Within about 30 minutes:** the catalog checks every 30 minutes. For near-instant pickup, add the step in `snippets/notify-store-step.yml` to each app's build workflow.
- **On the phone:** the store checks every ~3 hours (only on Wi-Fi by default; testers can change this in the ⋮ menu), and also whenever it's opened.
- **Silently on Android 12+**, for apps the store installed itself. On older Android, or for apps a tester installed some other way, testers get a notification to tap instead.

## Good to know

- **The first install of each app always needs a tap.** That's Android's rule. Only updates can be silent.
- **Testers who already installed an app from a GitHub link** should uninstall it and reinstall it from the store once. Otherwise every update asks for confirmation. The store shows a note on those apps.
- **Xiaomi / Redmi / POCO (MIUI, HyperOS) and some other brands** limit background work. If updates don't arrive on their own, testers can enable *Autostart* for sva and set its battery use to *No restrictions*.
- **APK links are public.** Anyone who has a download link can install the APK. Source code stays private, and the page is marked `noindex`. If any of these apps shouldn't be downloadable by strangers at all, tell me and we can put the downloads behind a password, for example with Cloudflare R2 and a Worker.
- **Icons:** Noter's icon is read from its APK. The other three use vector-only launcher icons, so the store shows a letter tile for them. To use a real icon, add a square PNG URL as `"iconUrl"` in `sources.json`.
- **Android developer verification (2027):** before Google's global rollout reaches India, verify yourself in the Android Developer Console and register all package names, including `com.bharathhk.sva`. Otherwise testers will get Google's slower install flow for unverified apps.
- **Moving an app to Google Play later:** Play re-signs apps with Google's key, so testers will need to uninstall the test build and install from Play once.

## Changing the store itself

- Display name: `android/app/src/main/res/values/strings.xml` and `"storeName"` in `sources.json`.
- Package name `com.bharathhk.sva`: `android/gradle.properties`. **Set it before the first release and never change it afterwards.**
- The store's own entry in `sources.json` has the id `sva`. The landing page uses that id to find the download link.
