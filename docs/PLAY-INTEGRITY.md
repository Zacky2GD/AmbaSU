# Play Integrity checker setup

AmbaSU includes a **read-only** Play Integrity checker (Settings → Play Integrity). It asks Google for your device's real integrity verdicts and shows them. It does not spoof, patch, or hide anything — the verdicts you see are exactly what Google returns for your device and setup.

Google encrypts the verdicts, so the checker needs two things from **your own** free Google Cloud project:

1. A **Project number**, so Google will issue a token.
2. Optionally, a **service-account key**, so the app can decode the token into verdicts on-device.

Setup takes about five minutes, once.

## Step 1 — Create a Google Cloud project

1. Open [console.cloud.google.com](https://console.cloud.google.com) and sign in with any Google account.
2. Create a new project (for example `ambasu-integrity`). The free tier is enough; no billing account is needed for this API.
3. On the project dashboard, find the **Project info** card and copy the numeric **Project number** (digits only — not the Project ID, which contains letters).

## Step 2 — Enable the Play Integrity API

1. Open the API page for your project: [Play Integrity API](https://console.cloud.google.com/apis/library/playintegrity.googleapis.com) (make sure your new project is selected at the top).
2. Click **Enable**.

## Step 3 — Run a check in AmbaSU

1. In AmbaSU go to **Settings → Play Integrity**.
2. Paste the Project number into **Cloud project number** and tap **Save**.
3. Tap **Run check**. You should get a token (the screen shows its length and a copy button).

At this point the verdict rows still say "Awaiting server decode", because only the project owner can decrypt the token. Step 4 fixes that.

## Step 4 — Decode verdicts in the app (optional)

1. In Google Cloud Console open **IAM & Admin → Service Accounts** for your project.
2. Click **Create service account**, name it (for example `ambasu-checker`), and continue.
3. For the role, choose **Editor** (the decode call needs permission on the project), then finish.
4. Open the new service account → **Keys** tab → **Add key → Create new key → JSON**. A `.json` file downloads — keep it private, it is a credential for your project.
5. In AmbaSU: **Settings → Play Integrity → Decode verdicts → Add service-account key**, and pick that JSON file. The key is stored only inside the app's private storage on your phone and never leaves the device.
6. Tap **Run check** again. The verdicts now decode automatically in the app.

## What the verdicts mean

- **MEETS_BASIC_INTEGRITY** — the device passes Google's basic checks (not an obvious emulator/fake environment).
- **MEETS_DEVICE_INTEGRITY** — the device also passes the stronger device checks Google uses for most apps. This is the level most banking and payment apps ask for.
- **MEETS_STRONG_INTEGRITY** — the device additionally passes hardware-backed attestation. This usually requires a locked bootloader with a genuine hardware key chain, so most rooted setups do not meet it.
- **App recognition** — whether Google recognizes this exact app build. AmbaSU is sideloaded, so expect `UNRECOGNIZED_VERSION`; that is normal for any app not distributed through Google Play and does not affect the device verdicts.
- **App licensing** — `UNEVALUATED` for sideloaded apps, also normal.

The three device verdicts are cumulative: STRONG implies DEVICE, and DEVICE implies BASIC.

## Troubleshooting

- **Error -16 (cloud project number invalid):** the API is not enabled on that project, or you pasted the Project ID instead of the numeric Project number. Redo steps 1–2.
- **Decode fails with "API not enabled":** enable the Play Integrity API on the same project the key belongs to, wait a minute, and retry.
- **Decode fails with a permission error:** the service account key belongs to a different project than the Project number, or the account has no role. Use a key from the same project with the Editor role.
- **Verdicts lower than another checker app shows:** different apps ask Google in different ways, and any spoofing modules you run may target specific apps (for example the Play Store) but not AmbaSU. AmbaSU reports the verdict Google returns for AmbaSU itself — that is the honest result for this app.

## Privacy

- The token request goes from your phone to Google Play services; the decode call goes from your phone to Google's Play Integrity API using your key.
- AmbaSU never sends your key, token, or verdicts anywhere else. The diagnostics log records only statuses and verdict outcomes, never the key or token contents.
- You can remove the key any time in the Decode verdicts card, and delete the service account in Google Cloud Console to revoke it completely.
