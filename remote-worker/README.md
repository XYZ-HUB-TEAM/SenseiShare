# Sensei Share — Wormhole Signaling Worker (`remote-worker`)

This lightweight Cloudflare Worker powers **Sensei Share Live P2P Wormhole**:
- **Zero file bytes** pass through or are stored on the server.
- Files stream **directly phone → phone** (or **phone → browser**) over encrypted **WebRTC DataChannels (DTLS)**.
- Runs on **Cloudflare Workers + D1 Free Tier** (`$0`, no storage needed) and includes a **cross-platform dark-obsidian browser receiver** so iPhone, Windows, Mac, and Linux users can receive without installing an app.

---

## 5-Minute Free Setup

> Run these commands from `remote-worker/` on your computer (needs Node.js 18+ and a free Cloudflare account).

1. **Log in to Cloudflare:**
   ```bash
   npx wrangler login
   ```

2. **Create the free D1 signaling database:**
   ```bash
   npx wrangler d1 create sensei-wormhole
   ```
   Copy the printed `database_id` and paste it into `wrangler.toml` replacing `REPLACE_WITH_YOUR_D1_DATABASE_ID`.

3. **Initialize the tables:**
   ```bash
   npx wrangler d1 execute sensei-wormhole --file=schema.sql --remote
   ```

4. **Deploy the Worker:**
   ```bash
   npx wrangler deploy
   ```
   Wrangler prints your live URL, e.g.:
   `https://sensei-wormhole.<your-subdomain>.workers.dev`

5. **Paste that URL into Sensei Share:**
   Open **Sensei Share → Settings → Wormhole Server** (or directly in **Send → Wormhole**), paste your `workers.dev` URL, and tap **TEST**.
   - **Tip:** Only the **sender** needs to configure the server URL once. Receivers who scan the **Wormhole QR** or open the **share link** automatically connect to the sender's server!

---

## Optional: TURN Relay Fallback (for strict 4G/5G carrier NAT)

Direct P2P works over free **STUN** for most connections. If both phones are on strict carrier CGNAT (some 4G/5G networks or office/campus firewalls), add an optional **TURN** relay using Worker secrets (never committed to git):

### Option A — Cloudflare Realtime TURN
```bash
npx wrangler secret put TURN_KEY_ID
npx wrangler secret put TURN_API_TOKEN
```

### Option B — Custom TURN (e.g., Metered.ca / self-hosted coturn)
```bash
npx wrangler secret put CUSTOM_TURN_URLS   # e.g. turn:a.relay.metered.ca:80,turns:a.relay.metered.ca:443
npx wrangler secret put CUSTOM_TURN_USER
npx wrangler secret put CUSTOM_TURN_PASS
```

Verify TURN is active by visiting `https://<your-worker>.workers.dev/api/health` — it should report `"turnConfigured": true`.

---

## Bake the URL into a custom APK build (optional)
```bash
gradle assembleRelease -PwormholeUrl="https://sensei-wormhole.<your-subdomain>.workers.dev"
```

## Automatic Cleanup
A Cloudflare Cron Trigger (`*/15 * * * *`) automatically deletes expired rooms and ICE signals every 15 minutes. Rooms expire after **30 minutes** (and are deleted immediately once the direct P2P tunnel connects).
