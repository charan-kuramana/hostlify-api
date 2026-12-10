# Deploying Hostlify (one VPS, free HTTPS)

Everything runs in Docker on one server: PostgreSQL (not exposed), the API, and Caddy, which serves the web app, proxies `/api`, and gets HTTPS certificates automatically.

## 1. Server
- Any Ubuntu 22.04/24.04 VPS with 2 vCPU / 4 GB RAM (e.g. Hetzner CX22 ≈ €4/month, or Oracle Cloud free tier).
- Point your domain's DNS **A record** (and `www`) to the server IP.
- Install Docker: `curl -fsSL https://get.docker.com | sh`
- Firewall: allow only 22, 80, 443 (`ufw allow OpenSSH && ufw allow 80,443/tcp && ufw enable`).

## 2. Code and settings
```sh
mkdir -p /opt/hostlify && cd /opt/hostlify
git clone -b main https://github.com/<you>/hostlify-api.git
git clone -b main https://github.com/<you>/hostlify-web.git
cd hostlify-api/deploy
cp .env.example .env && chmod 600 .env && nano .env     # fill in every value
mkdir -p aadhaar-certs                                    # put UIDAI's .cer here when you have it
```
Edit `hostlify-web/public/robots.txt`: uncomment the `Sitemap:` line with your domain.

## 3. Start
```sh
docker compose -f docker-compose.prod.yml --env-file .env up -d --build
docker compose -f docker-compose.prod.yml logs -f api     # wait for "Started HostlifyApiApplication"
```
The first start creates the super admin from `BOOTSTRAP_SUPERADMIN_*`. Log in at `https://<domain>/auth/super-admin/login`, then **delete those two lines from `.env`**.

If the API stops at start-up with "Could not resolve placeholder", a required value is missing from `.env`.

## 4. Backups (do this on day one)
```sh
chmod +x backup.sh
crontab -e     # add:  30 2 * * * /opt/hostlify/hostlify-api/deploy/backup.sh >> /var/log/hostlify-backup.log 2>&1
./backup.sh    # run once now and check /opt/hostlify/backups
```
Off-server copy (strongly recommended): install `rclone`, configure a free Backblaze B2 remote, then set `REMOTE=b2:<bucket>` in the cron line.

**Restore test** (do it once):
```sh
gunzip -c /opt/hostlify/backups/db_<stamp>.sql.gz | docker compose -f docker-compose.prod.yml exec -T db psql -U hostlify -d hostlify
```

## 5. Updating
```sh
cd /opt/hostlify/hostlify-web && git pull
cd /opt/hostlify/hostlify-api && git pull
cd deploy && ./backup.sh && docker compose -f docker-compose.prod.yml --env-file .env up -d --build
```
Database migrations run automatically on start. Never run `flyway clean` against production.

## 6. After go-live
- Brevo: verify your sending domain (SPF + DKIM records) so emails don't land in spam.
- Free uptime alert: UptimeRobot → HTTPS monitor on `https://<domain>/`.
- Google Search Console: add the domain and submit `https://<domain>/sitemap.xml`.
- Razorpay webhook (platform plan billing): `https://<domain>/api/payment/razorpay/webhook`, same secret as `RAZORPAY_WEBHOOK_SECRET`.
- Owners' gateway webhooks are shown on their Payment Gateways page.
