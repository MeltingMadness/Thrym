// Frames raw phone screenshots for the App Store and Google Play / F-Droid.
//
// Input:  tools/store-screenshots/raw/<ios|android>/<lang>/<1-5>.png  (falls back to raw/<platform>/en/)
// Text:   tools/store-screenshots/captions.json (title and line per screenshot and language)
// Output: fastlane/screenshots/<ios-locale>/  (App Store, iPhone 6.3" 1206 x 2622 and 6.9" 1320 x 2868)
//         fastlane/metadata/android/<locale>/images/phoneScreenshots/  (1080 x 2160)
//         fastlane/metadata/android/<locale>/images/featureGraphic.jpg  (1024 x 500)
//
// Run from the repository root: node tools/store-screenshots/render.mjs [--preview]
// Needs Playwright with Chromium. --preview renders missing screenshots as placeholders
// into tools/store-screenshots/preview/ instead of the fastlane folders.
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)("playwright");
const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.resolve(here, "../..");
const preview = process.argv.includes("--preview");
const captions = JSON.parse(fs.readFileSync(path.join(here, "captions.json"), "utf8"));
const fontDir = path.join(repo, "core/designsystem/src/main/res/font");
const iconSvg = fs.readFileSync(path.join(repo, "docs/brand/icon.svg"), "utf8");
const lockupSvg = fs.readFileSync(path.join(repo, "docs/brand/lockup-light.svg"), "utf8");

const LANGS = ["en", "de", "fr", "es", "pt", "ru", "zh", "ja"];
const IOS_LOCALE = { en: "en-US", de: "de-DE", fr: "fr-FR", es: "es-ES", pt: "pt-BR", ru: "ru", zh: "zh-Hans", ja: "ja" };
const ANDROID_LOCALE = { en: "en-US", de: "de-DE", fr: "fr-FR", es: "es-ES", pt: "pt-BR", ru: "ru-RU", zh: "zh-CN", ja: "ja-JP" };
const HTML_LANG = { en: "en", de: "de", fr: "fr", es: "es", pt: "pt-BR", ru: "ru", zh: "zh-Hans", ja: "ja" };
// CJK font by language: Chinese and Japanese share code points but not glyph shapes, and one headline must not mix two fonts.
const FONTS = (l) => `Geist,${l === "ja" ? `"Hiragino Sans","Noto Sans CJK JP"` : `"PingFang SC","Noto Sans CJK SC"`},system-ui,sans-serif`;
// phone: width and top as a share of the image. The iPhone fits completely; the Android image is shorter (2 : 1),
// there the phone runs out of the bottom edge behind a fade.
const PLATFORMS = {
  // App Store Connect requires the 6.3" size; the 6.9" one is optional and keeps large phones sharp.
  ios63: { raw: "ios", w: 1206, h: 2622, phone: { w: 0.76, top: 0.236 }, out: (l) => path.join(repo, "fastlane/screenshots", IOS_LOCALE[l]), name: (k) => `0${k}_iphone63.jpg` },
  ios: { w: 1320, h: 2868, phone: { w: 0.76, top: 0.236 }, out: (l) => path.join(repo, "fastlane/screenshots", IOS_LOCALE[l]), name: (k) => `0${k}_iphone69.jpg` },
  android: { w: 1080, h: 2160, phone: { w: 0.8, top: 0.27, fade: true }, out: (l) => path.join(repo, "fastlane/metadata/android", ANDROID_LOCALE[l], "images/phoneScreenshots"), name: (k) => `${k}.jpg` },
};
const KEYS = ["1", "2", "3", "4", "5", "6"];

const esc = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/\n/g, "<br>");
const dataUri = (file) => `data:image/png;base64,${fs.readFileSync(file).toString("base64")}`;
const fontFace = ["regular:400", "medium:500", "bold:700", "extrabold:800"]
  .map((s) => s.split(":"))
  .map(([n, w]) => `@font-face{font-family:Geist;font-weight:${w};src:url("file://${fontDir}/geist_${n}.ttf")}`)
  .join("");

function css(lang, { w: W, h: H, phone }) {
  return `${fontFace}
  *{box-sizing:border-box;margin:0}
  html,body{width:${W}px;height:${H}px;overflow:hidden;background:#0C0806;color:#FFF8F0;
    font-family:${FONTS(lang)}}
  body{position:relative;
    background:
      radial-gradient(${W * 0.85}px ${H * 0.28}px at 50% ${H * 0.02}px, rgba(255,122,26,.42), transparent 70%),
      radial-gradient(${W * 0.6}px ${H * 0.22}px at 100% ${H * 0.55}px, rgba(13,148,136,.16), transparent 70%),
      radial-gradient(${W * 0.6}px ${H * 0.22}px at 0% ${H * 0.75}px, rgba(124,58,237,.14), transparent 70%),
      #0C0806}
  .head{position:absolute;left:${W * 0.08}px;right:${W * 0.08}px;top:${H * 0.065}px;text-align:center}
  h1{word-break:keep-all;overflow-wrap:anywhere;font-weight:800;font-size:${W * 0.078}px;line-height:1.08;letter-spacing:-.02em;text-wrap:balance}
  p.sub{margin-top:${W * 0.03}px;font-weight:500;font-size:${W * 0.04}px;line-height:1.3;color:#BCC2CC;text-wrap:balance}
  .phone{position:absolute;left:50%;transform:translateX(-50%);top:${H * phone.top}px;width:${W * phone.w}px;
    padding:${W * 0.018}px;border-radius:${W * 0.1}px;
    background:linear-gradient(160deg,#3a322c,#16110e 45%,#0f0b09);
    box-shadow:0 0 0 2px rgba(255,248,240,.10) inset,0 ${W * 0.04}px ${W * 0.12}px rgba(0,0,0,.65),0 0 ${W * 0.22}px rgba(255,107,0,.22)}
  .phone img{display:block}
  .fade{position:absolute;left:0;right:0;bottom:0;height:${H * 0.027}px;background:linear-gradient(transparent,#0C0806)}
  .phone img,.phone .ph{width:100%;border-radius:${W * 0.083}px}
  .ph{aspect-ratio:9/19.5;background:linear-gradient(180deg,#1b1511,#0f0c0a);display:flex;align-items:center;justify-content:center;
    color:#5d534c;font-size:${W * 0.04}px;font-weight:700;border:2px dashed #3a322c}
  .panel{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:0 ${W * 0.1}px;text-align:center}
  .panel .icon{width:${W * 0.26}px;height:${W * 0.26}px;border-radius:${W * 0.058}px;overflow:hidden;box-shadow:0 ${W * 0.03}px ${W * 0.12}px rgba(255,107,0,.45)}
  .panel .icon svg{width:100%;height:100%;display:block}
  .panel h1{margin-top:${W * 0.08}px}
  .panel ul{list-style:none;padding:0;margin-top:${W * 0.08}px;display:flex;flex-direction:column;gap:${W * 0.03}px;align-items:flex-start}
  .panel li{font-size:${W * 0.053}px;white-space:nowrap;font-weight:700;display:flex;align-items:center;gap:${W * 0.04}px}
  .panel li::before{content:"";width:${W * 0.024}px;height:${W * 0.024}px;border-radius:${W * 0.005}px;background:#F58B20;transform:rotate(45deg);flex:none}
  .panel .foot{position:absolute;bottom:${H * 0.05}px;font-size:${W * 0.032}px;color:#BCC2CC;font-weight:500}`;
}

function shotHtml(lang, spec, cap, raw) {
  const screen = raw ? `<img src="${dataUri(raw)}">` : `<div class="ph">Screenshot</div>`;
  return `<!DOCTYPE html><html lang="${HTML_LANG[lang]}"><head><meta charset="utf-8"><style>${css(lang, spec)}</style></head><body>
    <div class="head"><h1>${esc(cap.title)}</h1>${cap.sub ? `<p class="sub">${esc(cap.sub)}</p>` : ""}</div>
    <div class="phone">${screen}</div>${spec.phone.fade ? `<div class="fade"></div>` : ""}</body></html>`;
}

function panelHtml(lang, spec, cap) {
  const items = cap.points.map((p) => `<li>${esc(p)}</li>`).join("");
  return `<!DOCTYPE html><html lang="${HTML_LANG[lang]}"><head><meta charset="utf-8"><style>${css(lang, spec)}</style></head><body>
    <div class="panel"><div class="icon">${iconSvg}</div><h1>${esc(cap.title)}</h1><ul>${items}</ul>
    <p class="foot">Apache License 2.0</p></div></body></html>`;
}

function featureHtml(lang, cap) {
  const W = 1024, H = 500;
  return `<!DOCTYPE html><html lang="${HTML_LANG[lang]}"><head><meta charset="utf-8"><style>${fontFace}
    *{margin:0;box-sizing:border-box}
    body{width:${W}px;height:${H}px;overflow:hidden;color:#FFF8F0;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:34px;
      font-family:${FONTS(lang)};
      background:radial-gradient(560px 300px at 50% 0%, rgba(255,122,26,.45), transparent 70%),
        radial-gradient(380px 260px at 100% 100%, rgba(13,148,136,.16), transparent 70%),
        radial-gradient(380px 260px at 0% 100%, rgba(124,58,237,.14), transparent 70%),#0C0806}
    .lockup svg{height:110px;width:auto;display:block}
    p{font-size:40px;font-weight:800;letter-spacing:-.01em}</style></head>
    <body><div class="lockup">${lockupSvg}</div><p>${esc(cap.title.replace(/\n/g, "\u3000"))}</p></body></html>`;
}

function rawFor(platform, lang, key) {
  for (const l of [lang, "en"]) {
    const f = path.join(here, "raw", PLATFORMS[platform].raw ?? platform, l, `${key}.png`);
    if (fs.existsSync(f)) return f;
  }
  return null;
}

const browser = await chromium.launch();
const page = await browser.newPage({ deviceScaleFactor: 1 });
let written = 0, missing = 0;
for (const lang of LANGS) {
  for (const [platform, spec] of Object.entries(PLATFORMS)) {
    const outDir = preview ? path.join(here, "preview", platform, lang) : spec.out(lang);
    // Without any raw screenshot for this platform, the text panel alone would be a lonely listing.
    if (!preview && KEYS.slice(0, 5).every((k) => !rawFor(platform, lang, k))) { missing += 5; continue; }
    for (const key of KEYS) {
      const cap = captions[lang][key];
      let html;
      if (key === "6") html = panelHtml(lang, spec, cap);
      else {
        const raw = rawFor(platform, lang, key);
        if (!raw && !preview) { missing++; continue; }
        html = shotHtml(lang, spec, cap, raw);
      }
      await page.setViewportSize({ width: spec.w, height: spec.h });
      await page.setContent(html, { waitUntil: "load" });
      await page.evaluate(() => document.fonts.ready);
      fs.mkdirSync(outDir, { recursive: true });
      await page.screenshot({ path: path.join(outDir, spec.name(key)), type: "jpeg", quality: 92 });
      written++;
    }
  }
  const fgDir = preview ? path.join(here, "preview", "android", lang) : path.join(repo, "fastlane/metadata/android", ANDROID_LOCALE[lang], "images");
  fs.mkdirSync(fgDir, { recursive: true });
  await page.setViewportSize({ width: 1024, height: 500 });
  await page.setContent(featureHtml(lang, captions[lang]["6"]), { waitUntil: "load" });
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: path.join(fgDir, "featureGraphic.jpg"), type: "jpeg", quality: 92 });
  written++;
}
await browser.close();
console.log(`${written} images written${missing ? `, ${missing} skipped (no raw screenshot)` : ""}.`);
