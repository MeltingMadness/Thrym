#!/usr/bin/env python3
"""Builds the Thrym website (landing, privacy policy, support) for GitHub Pages.

Texts: site/i18n/<lang>.json (one file per app language, English is the root).
Settings: site/config.json (operator, contact email, legal links, store links).
App images: docs/bilder/<lang>/, captions from tools/store-screenshots/captions.json.
Output: site/_build/ (git-ignored). Run: python3 site/build.py (Python 3.9 or newer).
"""
import html
import json
import re
import shutil
from pathlib import Path

SITE = Path(__file__).resolve().parent
REPO = SITE.parent
OUT = SITE / "_build"
LANGS = ["en", "de", "fr", "es", "pt", "ru", "zh", "ja"]
HTML_LANG = {"en": "en", "de": "de", "fr": "fr", "es": "es", "pt": "pt-BR", "ru": "ru", "zh": "zh-Hans", "ja": "ja"}
REPO_URL = "https://github.com/MeltingMadness/Thrym"
GITHUB_PRIVACY = "https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement"
STORE_LABELS = {"app_store": "App Store", "google_play": "Google Play", "f_droid": "F-Droid", "testflight": "TestFlight"}
# Motif in docs/bilder/<lang>/ and its number in captions.json; the phones with the width of their image.
SCREENS = [("training", "1"), ("start", "2"), ("coach", "3"), ("statistik", "4")]
PHONES = [("android", 378), ("iphone", 387)]
SCREEN_HEIGHT = 840

e = html.escape


def page(lang, t, cfg, kind, title, body, depth):
    root = "../" * depth
    def href(target_lang, target_kind):
        prefix = "" if target_lang == "en" else f"{target_lang}/"
        suffix = "" if target_kind == "home" else f"{target_kind}/"
        return f"{root}{prefix}{suffix}"
    current = ' aria-current="true"'
    switch = " · ".join(
        f'<a href="{href(l, kind)}" lang="{HTML_LANG[l]}"{current if l == lang else ""}>{e(cfg["_labels"][l])}</a>'
        for l in LANGS
    )
    nav = (
        f'<a href="{href(lang, "home")}" class="brand" aria-label="Thrym"><img src="{root}assets/lockup-light.svg" alt="Thrym" width="132" height="44"></a>'
        f'<span class="links"><a href="{href(lang, "privacy")}">{e(t["nav"]["privacy"])}</a>'
        f'<a href="{href(lang, "support")}">{e(t["nav"]["support"])}</a>'
        f'<a href="{REPO_URL}">{e(t["nav"]["source"])}</a></span>'
    )
    alternates = "\n".join(
        f'<link rel="alternate" hreflang="{HTML_LANG[l]}" href="{href(l, kind)}">' for l in LANGS
    )
    return f"""<!DOCTYPE html>
<html lang="{HTML_LANG[lang]}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{e(title)}</title>
<meta name="description" content="{e(t["home"]["description"])}">
<meta name="color-scheme" content="dark">
<meta name="theme-color" content="#0C0806">
<link rel="icon" href="{root}assets/icon.svg" type="image/svg+xml">
<link rel="stylesheet" href="{root}assets/style.css">
{alternates}
</head>
<body class="{kind}">
<div class="glow" aria-hidden="true"></div>
<header><nav>{nav}</nav></header>
<main>
{body}
</main>
<footer>
<p class="langs">{switch}</p>
<p class="legal"><a href="{e(cfg["imprint_url"])}" hreflang="de">{e(t["imprint"])}</a></p>
<p>{e(t["footer"])}</p>
</footer>
</body>
</html>
"""


def screens(lang, t, captions):
    s = t["home"]["screens"]
    figures = ""
    for motif, number in SCREENS:
        images = "".join(
            f'<img src="{{root}}assets/screens/{lang}/{motif}-{phone}.webp" width="{width}" height="{SCREEN_HEIGHT}" '
            f'alt="{e(s["alt_" + phone].replace("{screen}", s[motif]))}" loading="lazy" decoding="async">'
            for phone, width in PHONES
        )
        caption = captions[lang][number]
        # The line breaks belong to the store images. Chinese and Japanese go on without a space.
        title, sub = (caption[k].replace("\n", "" if lang in ("zh", "ja") else " ") for k in ("title", "sub"))
        figures += (
            f'<figure><div class="phones">{images}</div>'
            f'<figcaption><strong>{e(title)}</strong> {e(sub)}</figcaption></figure>'
        )
    return f'<section class="screens">\n<h2>{e(s["title"])}</h2>\n<div class="grid">{figures}</div>\n</section>'


def home(lang, t, cfg, captions):
    h = t["home"]
    pillars = "".join(f'<li><h3>{e(a)}</h3><p>{e(b)}</p></li>' for a, b in h["pillars"])
    features = "".join(f"<li>{e(x)}</li>" for x in h["features"])
    stores = [(STORE_LABELS[k], v) for k, v in cfg["stores"].items() if v]
    store_html = (
        '<p class="stores">' + "".join(f'<a class="pill" href="{e(url)}">{e(label)}</a>' for label, url in stores) + "</p>"
        if stores else ""
    )
    return f"""
<section class="hero">
<img class="icon" src="{{root}}assets/icon.svg" alt="" width="96" height="96">
<h1>{e(h["tagline"])}</h1>
<p class="lead">{e(h["lead"])}</p>
</section>
<ul class="pillars">{pillars}</ul>
{screens(lang, t, captions)}
<section class="card">
<h2>{e(h["features_title"])}</h2>
<ul class="features">{features}</ul>
</section>
<section class="card">
<h2>{e(h["get_title"])}</h2>
<p>{e(h["get_text"])}</p>
{store_html}
<p class="muted">{e(h["requirements"])}</p>
<p class="muted">{e(h["languages"])}</p>
</section>
"""


def fill(text, values):
    """Escapes text, then replaces {name} placeholders with the given HTML snippets."""
    out = e(text)
    for name, snippet in values.items():
        out = out.replace("{" + name + "}", snippet)
    left = re.findall(r"\{[a-z_]+\}", out)
    if left:
        raise SystemExit(f"Unknown placeholder {left[0]} in: {text}")
    return out


def privacy(t, cfg):
    p = t["privacy"]
    authority = cfg["supervisory_authority"]
    if cfg["email"]:
        mail = f'<a href="mailto:{e(cfg["email"])}">{e(cfg["email"])}</a>'
        contact = fill(p["contact_email"], {"email": mail})
    else:
        mail = f'<a href="{REPO_URL}/issues">GitHub</a>'
        contact = f'<a href="{REPO_URL}/issues">{e(p["contact_github"])}</a>'
    values = {
        "operator": e(cfg["operator"]),
        "email": mail,
        "imprint": f'<a href="{e(cfg["imprint_url"])}" hreflang="de">{e(p["imprint_link"])}</a>',
        "authority": f'<a href="{e(authority["url"])}" hreflang="de">{e(authority["name"])}</a>',
    }
    secs = ""
    for head, paras in p["sections"]:
        body = "".join(f"<p>{fill(x, values)}</p>" for x in paras)
        body = body.replace("GitHub Privacy Statement", f'<a href="{GITHUB_PRIVACY}">GitHub Privacy Statement</a>')
        secs += f"<h2>{e(head)}</h2>{body}"
    return f"""
<article class="card prose">
<h1>{e(p["title"])}</h1>
<p class="muted">{e(p["updated"])}</p>
<p class="summary">{e(p["summary"])}</p>
{secs}
<h2>{e(p["contact_h"])}</h2>
<p>{contact}</p>
</article>
"""


def support(t, cfg):
    s = t["support"]
    faq = "".join(f"<details><summary>{e(q)}</summary><p>{e(a)}</p></details>" for q, a in s["faq"])
    email = ""
    if cfg["email"]:
        mail = f'<a href="mailto:{e(cfg["email"])}">{e(cfg["email"])}</a>'
        email = "<p>" + e(s["email"]).replace("{email}", mail) + "</p>"
    return f"""
<article class="card prose">
<h1>{e(s["title"])}</h1>
<p class="lead">{e(s["lead"])}</p>
<h2>{e(s["report_h"])}</h2>
<p>{e(s["report"])}</p>
<p><a class="pill" href="{REPO_URL}/issues/new/choose">{e(s["report_link"])}</a></p>
{email}
<h2>{e(s["faq_h"])}</h2>
{faq}
<p class="muted security">{e(s["security"]).replace("Security", f'<a href="{REPO_URL}/security">Security</a>', 1)}</p>
</article>
"""


def key_paths(obj, prefix=""):
    if not isinstance(obj, dict):
        return set()
    paths = set()
    for k, v in obj.items():
        paths.add(prefix + k)
        paths |= key_paths(v, prefix + k + ".")
    return paths


def main():
    cfg = json.loads((SITE / "config.json").read_text(encoding="utf-8"))
    texts = {l: json.loads((SITE / "i18n" / f"{l}.json").read_text(encoding="utf-8")) for l in LANGS}
    for l in LANGS:
        missing = sorted(key_paths(texts["en"]) - key_paths(texts[l]))
        if missing:
            raise SystemExit(f"site/i18n/{l}.json is missing: {', '.join(missing)}")
    captions = json.loads((REPO / "tools" / "store-screenshots" / "captions.json").read_text(encoding="utf-8"))
    cfg["_labels"] = {l: texts[l]["label"] for l in LANGS}
    if OUT.exists():
        shutil.rmtree(OUT)
    (OUT / "assets" / "fonts").mkdir(parents=True)
    shutil.copy(SITE / "assets" / "style.css", OUT / "assets" / "style.css")
    shutil.copy(REPO / "docs" / "brand" / "lockup-light.svg", OUT / "assets" / "lockup-light.svg")
    shutil.copy(REPO / "docs" / "brand" / "icon.svg", OUT / "assets" / "icon.svg")
    for lang in LANGS:
        (OUT / "assets" / "screens" / lang).mkdir(parents=True)
        for motif, _ in SCREENS:
            for phone, _ in PHONES:
                shutil.copy(REPO / "docs" / "bilder" / lang / f"{motif}-{phone}.webp", OUT / "assets" / "screens" / lang)
    for weight in ("regular", "medium", "bold", "extrabold"):
        shutil.copy(REPO / "core" / "designsystem" / "src" / "main" / "res" / "font" / f"geist_{weight}.ttf", OUT / "assets" / "fonts")
    shutil.copy(REPO / "docs" / "licenses" / "Geist-OFL.txt", OUT / "assets" / "fonts" / "OFL.txt")
    (OUT / ".nojekyll").write_text("")
    for lang in LANGS:
        t = texts[lang]
        base = OUT if lang == "en" else OUT / lang
        d0 = 0 if lang == "en" else 1
        pages = {
            "home": (base, t["home"]["title"], home(lang, t, cfg, captions), d0),
            "privacy": (base / "privacy", f'{t["privacy"]["title"]} · Thrym', privacy(t, cfg), d0 + 1),
            "support": (base / "support", f'{t["support"]["title"]} · Thrym', support(t, cfg), d0 + 1),
        }
        for kind, (folder, title, body, depth) in pages.items():
            folder.mkdir(parents=True, exist_ok=True)
            body = body.replace("{root}", "../" * depth)
            (folder / "index.html").write_text(page(lang, t, cfg, kind, title, body, depth), encoding="utf-8")
    print(f"Built {len(LANGS) * 3} pages into {OUT.relative_to(REPO)}")


if __name__ == "__main__":
    main()
