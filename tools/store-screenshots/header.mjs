// Renders the App Store creative assets: product page header and universal asset (header + search results).
//
// Input:  tools/store-screenshots/raw/ios/<lang>/<1-5>.png  (falls back to raw/ios/en/)
// Text:   the matching title in tools/store-screenshots/captions.json
// Output: fastlane/store-assets/ios/<ios-locale>/header_3840x1646.png and universal_5244x2950.png
//
// Run from the repository root: node tools/store-screenshots/header.mjs [--guides]
// Needs Playwright with Chromium. --guides draws Apple's art safe area and writes to
// tools/store-screenshots/preview/header/ instead.
//
// Sizes, safe areas and "PNG, no alpha" come from Apple:
// https://developer.apple.com/help/app-store-connect/reference/app-information/creative-assets-specifications/
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)("playwright");
const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.resolve(here, "../..");
const guides = process.argv.includes("--guides");
const captions = JSON.parse(fs.readFileSync(path.join(here, "captions.json"), "utf8"));
const fontDir = path.join(repo, "core/designsystem/src/main/res/font");

const IOS_LOCALE = { en: "en-US", de: "de-DE", fr: "fr-FR", es: "es-ES", pt: "pt-BR", ru: "ru", zh: "zh-Hans", ja: "ja" };
const HTML_LANG = { en: "en", de: "de", fr: "fr", es: "es", pt: "pt-BR", ru: "ru", zh: "zh-Hans", ja: "ja" };

// CJK font by language, see render.mjs.
const FONTS = (l) => `Geist,${l === "ja" ? `"Hiragino Sans","Noto Sans CJK JP"` : `"PingFang SC","Noto Sans CJK SC"`},system-ui,sans-serif`;

// safe: Apple's art safe area [x, y, w, h]. The headline and the part of the main phone (last in the list) that it is
// about sit inside it, the other phones only fill the auxiliary area. text: headline box [x, width] inside the safe
// area, left-aligned and vertically centred; without it the headline is centred above the main phone. phones: [screen, centre x relative to the safe area, top, width, dim].
const ASSETS = {
  "header_3840x1646": {
    w: 3840, h: 1646, safe: [1097, 493, 1646, 661], caption: "4", font: 132, lines: 1,
    phones: [["2", -840, 800, 560, 0.4], ["1", 840, 800, 560, 0.4], ["4", 0, 656, 630, 0]],
  },
  "universal_5244x2950": {
    w: 5244, h: 2950, safe: [1921, 660, 1402, 962], caption: "1", font: 150, lines: 4, text: [40, 550],
    phones: [["2", -1400, 560, 1080, 0.45], ["4", 1400, 560, 1080, 0.45], ["1", 311, 340, 760, 0]],
  },
};

const esc = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/\n/g, "<br>");
const dataUri = (file) => `data:image/png;base64,${fs.readFileSync(file).toString("base64")}`;

function rawFor(lang, key) {
  const f = [lang, "en"].map((l) => path.join(here, "raw/ios", l, `${key}.png`)).find((p) => fs.existsSync(p));
  if (!f) throw new Error(`raw/ios/en/${key}.png is missing`);
  return f;
}

function html(lang, a) {
  const { w: W, h: H, safe: [sx, sy, sw, sh] } = a;
  const cx = sx + sw / 2;
  const headlineBottom = a.phones.at(-1)[2] - W * 0.006; // just above the middle phone, also when it needs one line less
  const phones = a.phones.map(([key, dx, top, w, dim]) => `<div class="phone" style="left:${cx + dx - w / 2}px;top:${top}px;width:${w}px;
    padding:${w * 0.022}px;border-radius:${w * 0.125}px"><img src="${dataUri(rawFor(lang, key))}" style="border-radius:${w * 0.104}px">
    <i style="border-radius:${w * 0.125}px;background:rgba(12,8,6,${dim})"></i></div>`).join("");
  return `<!DOCTYPE html><html lang="${HTML_LANG[lang]}"><head><meta charset="utf-8"><style>
  @font-face{font-family:Geist;font-weight:800;src:url("file://${fontDir}/geist_extrabold.ttf")}
  *{box-sizing:border-box;margin:0}
  html,body{width:${W}px;height:${H}px;overflow:hidden;background:#0C0806}
  body{position:relative;color:#FFF8F0;font-family:${FONTS(lang)};
    background:
      radial-gradient(${W * 0.42}px ${H * 0.75}px at 50% ${H * 0.1}px, rgba(255,122,26,.45), transparent 70%),
      radial-gradient(${W * 0.3}px ${H * 0.6}px at 100% 70%, rgba(13,148,136,.18), transparent 70%),
      radial-gradient(${W * 0.3}px ${H * 0.6}px at 0% 70%, rgba(124,58,237,.16), transparent 70%),
      #0C0806}
  h1{position:absolute;${a.text ? `left:${sx + a.text[0]}px;width:${a.text[1]}px;top:${sy + sh / 2}px;transform:translateY(-50%)`
    : `left:${sx}px;width:${sw}px;bottom:${H - headlineBottom}px;text-align:center`};font-weight:800;font-size:${a.font}px;line-height:1.08;
    letter-spacing:-.02em;text-wrap:balance;word-break:keep-all}
  .phone{position:absolute;background:linear-gradient(160deg,#3a322c,#16110e 45%,#0f0b09);
    box-shadow:0 0 0 3px rgba(255,248,240,.10) inset,0 ${H * 0.02}px ${H * 0.07}px rgba(0,0,0,.7),0 0 ${H * 0.12}px rgba(255,107,0,.2)}
  .phone img{display:block;width:100%}
  .phone i{position:absolute;inset:0}
  .fade{position:absolute;left:0;right:0;bottom:0;height:${H * 0.12}px;background:linear-gradient(transparent,#0C0806)}
  .guide{position:absolute;left:${sx}px;top:${sy}px;width:${sw}px;height:${sh}px;border:6px solid #3f6}
  </style></head><body>${phones}<div class="fade"></div><h1><span>${esc(captions[lang][a.caption].art ?? captions[lang][a.caption].title)}</span></h1>
  ${guides ? `<div class="guide"></div>` : ""}</body></html>`;
}

const browser = await chromium.launch();
const page = await browser.newPage({ deviceScaleFactor: 1 });
for (const lang of Object.keys(IOS_LOCALE)) {
  const outDir = guides ? path.join(here, "preview/header", lang) : path.join(repo, "fastlane/store-assets/ios", IOS_LOCALE[lang]);
  fs.mkdirSync(outDir, { recursive: true });
  for (const [name, a] of Object.entries(ASSETS)) {
    await page.setViewportSize({ width: a.w, height: a.h });
    await page.setContent(html(lang, a), { waitUntil: "load" });
    await page.evaluate(() => document.fonts.ready);
    // Shrink long headlines until they fit the safe area on the wanted number of lines.
    const size = await page.evaluate(({ lines, max }) => {
      const h1 = document.querySelector("h1"), span = h1.firstChild;
      let s = parseFloat(getComputedStyle(h1).fontSize);
      while (h1.offsetHeight > s * 1.08 * lines + 4 || span.getBoundingClientRect().width > max) h1.style.fontSize = `${(s -= 2)}px`;
      return s;
    }, { lines: a.lines, max: a.text ? a.text[1] : a.safe[2] * 0.92 });
    await page.screenshot({ path: path.join(outDir, `${name}.png`), type: "png" });
    console.log(`${IOS_LOCALE[lang]}/${name}.png (headline ${size}px)`);
  }
}
await browser.close();
