<p align="center"><img src="web/public/keepit-icon.svg" width="72" height="72" alt=""></p>

<div align="center">

# keepIT

**Self-hosted notes and checklists for the web and Android.**

*An independent fork of [keepIT](https://github.com/Richy1989/keepIT) by Richard Leopold.*

[Run the server](#quick-start) · [Get the Android app](#get-it) · [Use Android offline](#no-server-use-it-standalone)

<picture>
  <source media="(max-width: 600px)" srcset="images/readme/cover-mobile.webp">
  <img src="images/readme/cover-desktop.webp" alt="The same pinned notes on two screens. The browser shows the light notes board, and the Android phone shows the board in dark mode." width="100%">
</picture>

[![Docker](https://img.shields.io/badge/Docker-ready-2496ED?logo=docker&logoColor=white)](https://github.com/devtud/keepIT/pkgs/container/keepit)
[![Android](https://img.shields.io/badge/Android-app-3DDC84?logo=android&logoColor=white)](#the-android-app)
[![License: MIT](https://img.shields.io/badge/License-MIT-green)](LICENSE)

</div>

Notes, checklists, lists, reminders and sharing in a fast web app and a native Android client,
syncing live across your devices. It all runs on your own server: no cloud account, no
subscription. Just want notes on your phone? The Android app also works on its own, with no server
at all.

> [!NOTE]
> **This is a fork, not the original keepIT.** It isn't affiliated with the original project or
> supported by it, so please [report problems here](https://github.com/devtud/keepIT/issues), not there.
> If you want the keepIT on F-Droid and Google Play, go to
> [Richy1989/keepIT](https://github.com/Richy1989/keepIT).

## What this fork changes

It started from keepIT 1.12.2 and adds:

- **Single sign-on** through an OpenID Connect provider such as Authelia, Authentik or Keycloak, on
  the web and Android, with or without passwords beside it.
- **More careful merging** when several people or devices edit one note: an edit is applied once, and
  changes to different words of a line give one line.
- **Much lighter sync**: a changed note is fetched by itself, not along with all the others.
- **Checklists on Android closer to Google Keep's**: long items wrap, the list makes room while you
  drag, and a swipe nests an item.
- **Nested lists** in text notes.
- **Faster typing and ticking** in very long notes on Android.
- **No licence key to build it**: pictures are processed by libvips instead of ImageSharp.

The [CHANGELOG](CHANGELOG.md) has the details.

## Features

- 📝 **Notes and checklists** with rich text and photos.
- 🎙️ **Voice notes**, recorded on Android (even offline) and played anywhere.
- 🗂️ **Lists, pins, search** and one-time or recurring **reminders**.
- 👥 **Live sharing**: let others view or edit a note.
- 🌐 **Public links** for people without an account, with an optional password and expiry.
- 📱 **Offline Android app** with a home-screen widget, with or without a server.
- 🔒 **Your data** stays on your server or phone. Export and restore it as a ZIP.

[Watch the keepIT demo](docs/video/keepit-promo-readme.mp4)

<p align="center">
  <a href="images/web-editor-light.png"><img src="images/web-editor-light.png" alt="Garden visitors open in light mode, with a hummingbird photo and a voice recording" width="390"></a>
  <a href="images/web-editor-dark.png"><img src="images/web-editor-dark.png" alt="Weekend in Puglia open in dark mode, with photos from the trip" width="390"></a>
</p>
<p align="center">
  <img src="images/readme/android-notes.webp" alt="Pinned notes in dark mode on Android, and a light note with a hummingbird photo and a voice recording" width="390">
  <img src="images/readme/android-checklist-widget.webp" alt="Two Android screens showing the shared Lisbon trip checklist and the keepIT home-screen widget" width="390">
</p>

## Quick start

One command, no database to set up:

```bash
docker run -d \
  --name keepit \
  -p 8080:80 \
  -v keepit-data:/data \
  -e Jwt__Key="your-random-secret-at-least-32-chars" \
  ghcr.io/devtud/keepit:latest
```

Open **http://localhost:8080** and create your account.

- **`Jwt__Key`** keeps sign-ins secure: any random string of 32+ characters, the same across restarts.
- **Your data** lives in the `keepit-data` volume. Back it up ([how](FAQ.md#how-do-i-back-up-the-whole-server)).
- **Close sign-up** once your accounts exist: `-e App__AllowRegistration=false`.

To update, pull the new image and start the container again; your data comes along. What's new is
in the **[CHANGELOG](CHANGELOG.md)**. Reverse proxies, HTTPS, email and anything not working are
in the **[FAQ](FAQ.md)**. On Unraid, use the template in
[`deploy/keepit.unraid.xml`](deploy/keepit.unraid.xml).

<details>
<summary><strong>Docker Compose, with PostgreSQL</strong></summary>

App, web server and PostgreSQL, built from a clone of this repo:

```bash
cp .env.example .env          # set JWT_KEY (32+ chars), optionally POSTGRES_PASSWORD
docker compose up -d --build
```

</details>

<details>
<summary><strong>PostgreSQL with the single container</strong></summary>

Add `-e POSTGRES_HOST=<host> -e POSTGRES_PASSWORD=<pass>` to the command above (port, database and
user default to `5432`/`keepit`/`keepit`), or give a full connection string with
`-e "ConnectionStrings__Postgres=Host=<host>;Port=5432;Database=keepit;Username=keepit;Password=<pass>"`.

</details>

<details>
<summary><strong>Build the image yourself</strong></summary>

```bash
docker build -f deploy/Dockerfile -t keepit:local .
```

</details>

<details>
<summary><strong>All settings</strong></summary>

| Variable | Default | Description |
| --- | --- | --- |
| `Jwt__Key` | *(required)* | Random secret, 32+ chars, that keeps sign-ins secure. |
| `JWT_KEY` | *(none)* | Compose only: the `.env` value passed through as `Jwt__Key`. |
| `ConnectionStrings__Postgres` | *(built-in SQLite)* | Full Postgres connection string. Takes precedence over `POSTGRES_*`. |
| `POSTGRES_HOST` | *(none)* | Setting it switches to Postgres, built from the `POSTGRES_*` variables. |
| `POSTGRES_PORT` / `POSTGRES_DB` / `POSTGRES_USER` | `5432` / `keepit` / `keepit` | Postgres port, database and user. |
| `POSTGRES_PASSWORD` | `keepit` | Postgres password (Compose uses it for the database too). |
| `App__AllowRegistration` | `true` | Whether new accounts may be created. |
| `Auth__Oidc__Authority` | *(none)* | Single sign-on: your provider's https address, e.g. `https://auth.example.com`. Needs the two below and `App__PublicBaseUrl`. |
| `Auth__Oidc__ClientId` / `Auth__Oidc__ClientSecret` | *(none)* | The client you made for keepIT at the provider. Its redirect address is `<App__PublicBaseUrl>/api/auth/oidc/callback`. |
| `Auth__Oidc__Name` | `SSO` | What the button calls it: "Sign in with …". |
| `Auth__Oidc__AllowSignUp` | `true` | Whether someone new whom the provider lets in gets an account. |
| `Auth__PasswordLogin` | `true` | `false` leaves single sign-on as the only way in. |
| `App__DataRoot` | `./App_Data` | Folder for the database, security keys and media. |
| `App__ForwardedProxyHops` | `1` | Reverse-proxy hops in front of the app: `2` with another proxy (e.g. Traefik) in front. |
| `App__Media__MaxImagePixels` | `100000000` | Largest image a note takes, in pixels. Lower it on a server with little memory. |
| `App__Media__MaxBytesPerUser` | `5368709120` | Space for one account's images and voice notes, in bytes (5 GiB). `0`: no limit. |
| `App__Media__MinFreeDiskBytes` | `536870912` | Uploads must leave this many bytes free on the disk (512 MiB). `0`: off. |
| `App__PublicBaseUrl` | *(none)* | The address users open keepIT at, e.g. `https://notes.example.com`. Needed for reset emails; public links use it too. |
| `App__WelcomeNote` | `true` | Whether a new account starts with a welcome note. |
| `Email__SmtpHost` | *(none)* | SMTP server for password-reset emails (needs `App__PublicBaseUrl`). Without it, reset links go to the server log. |
| `Email__From` | *(none)* | From address, e.g. `keepIT <no-reply@example.com>`. Required with SMTP. |
| `Email__SmtpUsername` / `Email__SmtpPassword` | *(none)* | SMTP login. Leave both empty for an unauthenticated relay. |
| `Email__SmtpPort` | `587` | `587` for STARTTLS, `465` for implicit TLS (with `Email__UseStartTls=false`). |
| `Email__UseStartTls` | `true` | `true` = STARTTLS, `false` = implicit TLS. |
| `Email__AllowUnencrypted` | `false` | Lets mail go out unencrypted when the server offers no STARTTLS. Only for a relay on a network you trust. |
| `Auth__RefreshCookie__Secure` | `true` (Compose) / `false` (single container) | HTTPS-only sign-in cookie even on plain HTTP. `false` lets a LAN address stay signed in. |
| `Jwt__AccessTokenMinutes` / `Jwt__RefreshTokenDays` | `15` / `14` | How long sign-in tokens last. |
| `TZ` | `UTC` | Time zone for reminders from devices that don't name theirs, e.g. `Europe/Vienna`. |
| `ASPNETCORE_ENVIRONMENT` | `Production` | `Development` for verbose logging and the API explorer at `/scalar/v1`. |

Compose reads only `JWT_KEY`, `POSTGRES_PASSWORD`, `REFRESH_COOKIE_SECURE`, `FORWARDED_PROXY_HOPS`,
`ALLOW_REGISTRATION` and `TZ` from `.env`.

</details>

## The Android app

Offline-first, live sync, reminders, sharing and a home-screen widget, with your own server or
without one.

### Get it

Download the APK from the [latest release](https://github.com/devtud/keepIT/releases/latest), or add
`https://github.com/devtud/keepIT` to [Obtainium](https://github.com/ImranR98/Obtainium) to get
updates too. This fork isn't on F-Droid or Google Play; the keepIT you find there is the original.

It is an app of its own, with its own signing key. It installs beside the original keepIT and doesn't
update it.

### No server? Use it standalone

Tap **Use without a server** on the sign-in screen and everything stays on your phone. Sharing and
sync are off. Save a copy now and then under **Settings → Your data**. When you set up a server
later, **Settings → This phone only → Connect to a server** uploads it all.

Any 1.x app of this fork works with any 1.x server of it. Something that needs a newer server stays
hidden until you update it.

## For developers

The design and the reasoning behind it are in **[`ARCHITECTURE.md`](ARCHITECTURE.md)**: an
ASP.NET Core (.NET 10) API with SignalR, a React 19 web app and a Kotlin/Compose Android app.

With the .NET 10 SDK and Node.js 22+:

```bash
bash deploy/run-dev.sh        # Windows: ./deploy/run-dev.ps1
```

That serves the web app on **http://localhost:5173** and the API on **http://localhost:5025**,
signed in as `test@test.com` / `Test1234#1234`. The Android app: open `app/` in Android Studio, or
`cd app && ./gradlew :app:installDebug`. From the emulator your machine is `http://10.0.2.2:5025`.

## Support

Check the **[FAQ](FAQ.md)** or [open an issue](https://github.com/devtud/keepIT/issues).

## Credits

Most of what you see here is the work of **Richard Leopold**, who made
[keepIT](https://github.com/Richy1989/keepIT), and of its contributors. If this fork is useful to you,
you can [buy the original author a coffee](https://buymeacoffee.com/spaceelephant): it goes to them,
not to this fork.

keepIT collects nothing: no ads, analytics or trackers ([Privacy Policy](PRIVACY.md),
[Terms of Use](TERMS.md)). Released under the [MIT License](LICENSE). © 2026 Richard Leopold, © 2027 devtud.

Google Keep and Google Play are trademarks of Google LLC.
