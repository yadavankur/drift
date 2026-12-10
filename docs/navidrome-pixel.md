# A spare Pixel as Drift's home music server (Navidrome in Termux)

Status: **draft, not yet tried end to end.** Commands may need small changes on the day.

## Steps
1. Get the Pixel ready (charging limit, Wi-Fi, no sleep for Termux)
2. Install Termux (from F-Droid or GitHub, not the Play Store)
3. Install Navidrome
4. Put the music on the Pixel
5. Make an HTTPS certificate
6. Start Navidrome with HTTPS
7. Create your account (and an API key)
8. Keep it running after a restart (Termux:Boot)
9. Add the server in Drift (and trust its certificate)
10. Optional: Tailscale, to listen away from home

## 1. Get the Pixel ready
- Settings → Battery → **Charging optimisation → Limit to 80%** (if your Android version has it). Keep it plugged in somewhere cool.
- Give it a fixed address on your router (a "DHCP reservation"), so Drift always finds it at the same IP.
- Settings → Apps → Termux → Battery → **Unrestricted**.

## 2. Install Termux
Install **Termux** and **Termux:Boot** from F-Droid (or their GitHub releases). The Play Store versions are outdated.

## 3. Install Navidrome
```
pkg update && pkg upgrade
pkg search navidrome
```
- If it's listed: `pkg install navidrome ffmpeg`
- If not: run it inside a small Linux with `pkg install proot-distro`, then `proot-distro install debian`, and use Navidrome's official `linux_arm64` download inside it.

## 4. Put the music on the Pixel
```
termux-setup-storage
mkdir -p ~/storage/shared/Music
```
Copy the music into the Pixel's `Music` folder (USB from the PC, or ripped CDs).

## 5. Make an HTTPS certificate
```
pkg install openssl-tool
mkdir -p ~/navidrome
cd ~/navidrome
openssl req -x509 -newkey rsa:2048 -nodes -days 3650 \
  -keyout key.pem -out cert.pem -subj "/CN=pixel-music" \
  -addext "subjectAltName=IP:192.168.1.50"
```
Change `192.168.1.50` to the Pixel's fixed address from step 1.

## 6. Start Navidrome with HTTPS
```
cd ~/navidrome
termux-wake-lock
ND_MUSICFOLDER=~/storage/shared/Music ND_DATAFOLDER=~/navidrome/data \
ND_PORT=4533 ND_TLSCERT=cert.pem ND_TLSKEY=key.pem \
navidrome
```

## 7. Create your account
- On any device on the same Wi-Fi, open `https://192.168.1.50:4533`. The browser will warn about the certificate; that's expected for a home server.
- The first account you create is the admin. Make one account per family member.
- Optional: create an **API key** in your user settings. Drift prefers it to a password.

## 8. Keep it running after a restart
Put the command from step 6 into `~/.termux/boot/start-navidrome` and make it executable:
```
chmod +x ~/.termux/boot/start-navidrome
```
Termux:Boot runs it when the phone starts.

## 9. Add it in Drift
- Tap your circle → **Music servers** → **Add server** → Navidrome / Subsonic.
- Enter the address (`https://192.168.1.50:4533`), then the username and password or API key.
- Drift shows the certificate's fingerprint. Check it matches the one this command prints on the Pixel, then tap **Trust**:
  ```
  openssl x509 -in cert.pem -noout -fingerprint -sha256
  ```

## 10. Optional: Tailscale (away from home)
Install Tailscale on the Pixel and on each phone. Use the Pixel's Tailscale address in Drift instead of the home IP. Nothing is opened to the internet.
