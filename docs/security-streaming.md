# Streaming: threat model (draft for #56)

Status: **draft for Ankur to agree**. No streaming code exists yet.

## What we're adding

Drift plays songs from four new kinds of source, alongside the phone's own files:

| Source | How Drift talks to it | Login |
|---|---|---|
| Jellyfin | HTTPS REST API | user + password once, then an access token |
| Subsonic API (Navidrome, …) | HTTPS REST API | API key where the server supports it; otherwise salt + MD5 token (weak, see below) |
| SMB share (NAS, PC) | SMB 2/3 (smbj) | user + password, or guest |
| Internet radio | HTTP(S) audio stream, M3U/PLS playlists | none |

## What we protect

1. **Server credentials** (passwords, tokens, API keys, SMB passwords).
2. **What's on the servers** (the library and the files themselves).
3. **The phone**: Drift must not become a way in (malformed data, huge downloads, redirects into local files).
4. **Privacy**: what you listen to isn't leaked to the TV, the network, logs or backups.

## Who we defend against

- **Someone on the same Wi-Fi** (café, hotel, a guest on the home network): sniffing plain HTTP, spoofing a server, probing Drift's Cast server.
- **A hostile or broken server, or radio station**: oversized or malformed responses, script-like text in titles, redirects, endless streams.
- **Someone who gets the phone or a backup file**: Drift's backup zip, Google's cloud backup of app data, a shared fade log or screenshot.
- **Guest profile users**: can listen, but mustn't see or change servers.

Out of scope: a rooted phone or malware with root, and a compromised server you control.

## Rules

### Credentials
- Stored encrypted with a key in the **Android Keystore** (AES-GCM, key never leaves the hardware-backed store). Never in plain SharedPreferences.
- Passwords are used once to get a token where the server allows it. The password itself isn't kept unless the protocol needs it (SMB, old Subsonic).
- Never written to logs, toasts, error text, the fade log, Share text, crash text or notifications.
- **Not in backups.** `Backup.kt` zips every `*.json` in filesDir plus prefs, so secrets live in a separate file that doesn't end in `.json` and is skipped explicitly. The manifest has `android:allowBackup="true"` (Google cloud backup): secrets are excluded there too (`dataExtractionRules`). A restored phone asks you to sign in again.
- Server *addresses* and the library cache can be backed up; secrets can't.
- Subsonic salt + MD5 is weak (MD5 of password + salt goes over the wire). Prefer API keys (OpenSubsonic `apiKey`); if only salt + MD5 is available, allow it **only over HTTPS** and say so in the UI.

### Transport
- **HTTPS by default** for Jellyfin and Subsonic.
- **No trust-all certificates, ever.** A self-signed certificate on a home server is handled with **trust on first use**: Drift shows the certificate's fingerprint, you confirm, and Drift pins it for that server. A changed certificate later is refused with a clear warning.
- **Plain HTTP:** see decision 1 below. Android's network-security-config can't allow "private IPs only", so allowing any HTTP means turning cleartext on app-wide and enforcing the rule in Drift's own code.
- SMB 2 or 3 only, **never SMBv1**; signing required; encryption used when the share supports it.
- Redirects: followed only to `https:` (or `http:` where decision 1 allows). Never to `file:`, `content:`, `android.resource:` or anything else.

### Untrusted input (servers, radio)
- Limits on everything: response size (e.g. 5 MB of JSON/XML, 64 KB for a playlist file), timeouts, number of items per page.
- Parsers: platform JSON/XML (XXE and external entities off); M3U/PLS parsed by hand with only `http(s):` entries kept.
- Text from servers and radio (titles, artist, ICY "now playing") is trimmed, control characters removed and length-capped before it reaches the screen, notification, lock screen or Android Auto.
- Cover art from servers: size-capped and decoded with a bounded size, like local covers.
- Radio is an endless stream: Drift never tries to measure or cache it whole.

### Chromecast
- `CastServer` already serves local songs to the TV over the LAN at `http://<phone>:<port>/<16-hex secret>/…`.
- **Server tokens never go in a URL sent to the TV.** Streamed songs are fetched by the phone and passed to the TV through the same secret-path server, with the same Range handling.
- Radio can be sent to the TV directly (it has no token).

### Downloads, cache and fades
- The loudness measuring for fades (Wave.kt) reads a whole song. For streamed songs: measure only on unmetered networks (Wi-Fi) by default, cap bytes per song, and skip radio.
- Cached audio and art live only in app-private storage (not readable by other apps), with a size cap, and are **wiped when a server is removed**.

### Profiles
- Guest can't add, see, edit or remove servers.
- See decision 2 for whether servers are per listener or shared.

### Dependencies and permissions
- New libraries: as few as possible, well known, pinned versions (smbj for SMB; HTTP through what Drift already ships (Media3 and Android's own HTTPS)).
- No new broad permissions. `INTERNET` is already granted. `ACCESS_NETWORK_STATE` (already granted) is used to tell metered from unmetered networks.

## Decisions needed from Ankur

1. **Plain HTTP:** HTTPS only (safest; many radio stations then won't play), or allow HTTP for local-network servers and for radio, enforced in Drift's code?
2. **Servers:** shared by every listener (one login), or each listener signs in with their own server account (separate libraries and server-side favourites)?
3. **Self-signed certificates:** OK to trust on first use, with the fingerprint shown?
4. **Google cloud backup** (`allowBackup`): exclude only the secrets, or turn it off entirely since Drift has its own backup?
5. **Offline cache:** none, a fixed cap (e.g. 1 GB), or "keep what you've played recently"?
6. **Which source first:** whichever server you actually run.
