// Small app images for the READMEs and the website, from the raw screenshots.
//
// Input:  tools/store-screenshots/raw/<android|ios>/<lang>/<1-4>.png
// Output: docs/bilder/<lang>/<motif>-<android|iphone>.webp  (840 px high, rounded corners, transparent)
//
// Run from the repository root: node tools/store-screenshots/web.mjs
// Needs Playwright with Chromium. Motifs without a raw screenshot are left alone.
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)("playwright");
const here = path.dirname(fileURLToPath(import.meta.url));
const out = path.resolve(here, "../../docs/bilder");
const LANGS = ["en", "de", "fr", "es", "pt", "ru", "zh", "ja"];
const MOTIFS = { 1: "training", 2: "start", 3: "coach", 4: "statistik" };
const HEIGHT = 840;
// Raw folder, name in the file, width at 840 px, corner radius.
const PHONES = [
  { raw: "android", name: "android", width: 378, radius: 26 },
  { raw: "ios", name: "iphone", width: 387, radius: 46 },
];

const browser = await chromium.launch();
const page = await browser.newPage();
let count = 0, bytes = 0;
for (const lang of LANGS) {
  for (const [number, motif] of Object.entries(MOTIFS)) {
    for (const phone of PHONES) {
      const source = path.join(here, "raw", phone.raw, lang, `${number}.png`);
      if (!fs.existsSync(source)) {
        console.warn(`missing: ${path.relative(process.cwd(), source)}`);
        continue;
      }
      const url = await page.evaluate(async ({ png, width, height, radius }) => {
        const image = new Image();
        image.src = `data:image/png;base64,${png}`;
        await image.decode();
        const bitmap = await createImageBitmap(image, { resizeWidth: width, resizeHeight: height, resizeQuality: "high" });
        const canvas = Object.assign(document.createElement("canvas"), { width, height });
        const context = canvas.getContext("2d");
        context.beginPath();
        context.roundRect(0, 0, width, height, radius);
        context.clip();
        context.drawImage(bitmap, 0, 0);
        context.lineWidth = 3;
        context.strokeStyle = "#3A302A";
        context.beginPath();
        context.roundRect(1, 1, width - 2, height - 2, radius - 1);
        context.stroke();
        return canvas.toDataURL("image/webp", 0.72);
      }, { png: fs.readFileSync(source).toString("base64"), width: phone.width, height: HEIGHT, radius: phone.radius });
      const file = path.join(out, lang, `${motif}-${phone.name}.webp`);
      fs.mkdirSync(path.dirname(file), { recursive: true });
      const data = Buffer.from(url.split(",")[1], "base64");
      fs.writeFileSync(file, data);
      count += 1;
      bytes += data.length;
    }
  }
}
await browser.close();
console.log(`Wrote ${count} images, ${Math.round(bytes / 1024)} KB`);
