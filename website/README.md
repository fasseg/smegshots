# smegshots website

Static GitHub Pages site for the smegshots backend and web app: landing page, quickstart,
installation guide and documentation. Plain HTML and CSS with a few lines of JavaScript
(copy buttons, screenshot lightbox). No build step, no external requests, no trackers.

| File | Content |
|---|---|
| `index.html` | Landing page: pitch, features, screenshots, one-command quickstart |
| `quickstart.html` | Docker Compose in five steps |
| `install.html` | Docker, systemd (Arch and others), PostgreSQL, nginx, mTLS, updating |
| `docs.html` | Configuration, usage, libraries, backup/restore, privacy, API, troubleshooting, FAQ |
| `privacy.html` | Privacy policy of the Android app, the page whose address the Play Console asks for |
| `assets/` | Stylesheet, script, logo, screenshots (WebP) |

## Publishing on GitHub Pages

This directory is the root of its own public repository, `fasseg/smegshots-site`
(the server's source is `fasseg/smegshots`, which every "Source" link points at).

1. Push the contents, including the empty `.nojekyll` file, to the `main` branch.
2. Repository settings → Pages → "Deploy from a branch", branch `main`, folder `/ (root)`.
   The site is then at `https://fasseg.github.io/smegshots-site/`.
3. Optional custom domain: add a `CNAME` file with the domain and point a DNS record at GitHub.

Preview locally with any static server, e.g. `python -m http.server 8000` in this directory.

## The privacy policy page

`privacy.html` is not edited here. Its source is `docs/PRIVACY.md` in the Android app's
repository, where `./gradlew :app:privacyPolicyHtml` writes `docs/privacy.html`. After a
change of the policy, copy that file here as `privacy.html` and publish it together with
the app update, so the page and the text inside the app say the same. Its address,
`https://fasseg.github.io/smegshots-site/privacy.html`, is the one entered in the Play Console.


## Screenshots

The screenshots show the web app against a demo library of procedurally generated
images (no real photos) with made-up users, albums and an external library.
