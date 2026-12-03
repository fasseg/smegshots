# docs

This folder holds two things:

- the project's reference documents, [API.md](API.md) (the API contract) and
  [BACKUP.md](BACKUP.md) (backup and restore), which are read on GitHub;
- the project website, published by GitHub Pages from this folder at
  `https://fasseg.github.io/smegshots/`.

The website is static: landing page, quickstart, installation guide and documentation. Plain
HTML and CSS with a few lines of JavaScript (copy buttons, screenshot lightbox). No build step,
no external requests, no trackers.

| File | Content |
|---|---|
| `index.html` | Landing page: pitch, features, screenshots, one-command quickstart |
| `quickstart.html` | Docker Compose in five steps |
| `install.html` | Docker, systemd (Arch and others), PostgreSQL, nginx, mTLS, updating |
| `docs.html` | Configuration, usage, libraries, backup/restore, privacy, API, troubleshooting, FAQ |
| `privacy.html` | Privacy policy of the Android app, the page whose address the Play Console asks for |
| `assets/` | Stylesheet, script, logo, screenshots (WebP) |

## Publishing on GitHub Pages

1. Repository settings → Pages → "Deploy from a branch", branch `main`, folder `/docs`.
   The site is then at `https://fasseg.github.io/smegshots/`, and every push to `main` that
   changes this folder publishes it again.
2. Optional custom domain: add a `CNAME` file with the domain and point a DNS record at GitHub.

The empty `.nojekyll` file stays: it makes Pages serve the files as they are. The Markdown
documents are therefore reachable as plain text next to the pages, which is harmless.

Preview locally with any static server, e.g. `python -m http.server 8000` in this folder.

## The privacy policy page

`privacy.html` is not edited here. Its source is `docs/PRIVACY.md` in the Android app's
repository, where `./gradlew :app:privacyPolicyHtml` writes `docs/privacy.html`. After a
change of the policy, copy that file here as `privacy.html` and publish it together with
the app update, so the page and the text inside the app say the same. Its address,
`https://fasseg.github.io/smegshots/privacy.html`, is the one entered in the Play Console.

## Screenshots

The screenshots show the web app against a demo library of procedurally generated
images (no real photos) with made-up users, albums and an external library.
