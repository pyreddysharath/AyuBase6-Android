// Builds www/ (the files bundled into the Android app) from a checkout of the AyuBase6 web app.
// Web app folder: env WEB_DIR, else ./web (GitHub Actions checks the website repository out there).
// The web app itself is not changed; the Android copy gets a few exact-count patches (each must match once).
import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve(path.dirname(new URL(import.meta.url).pathname), '..');
const web = path.resolve(root, process.env.WEB_DIR || 'web');
const out = path.join(root, 'www');
const LIVE = 'https://ayubase6.com/';

if (!fs.existsSync(web)) {
  console.error('Web app not found at ' + web + ' (set WEB_DIR).');
  process.exit(1);
}
fs.rmSync(out, { recursive: true, force: true });
fs.mkdirSync(path.join(out, 'config'), { recursive: true });

// Base: the website's index.html, which builds the reminder rules (ayuPush.buildRules) that the phone schedules.
const baseName = ['index.html'].find(f => {
  const p = path.join(web, f);
  return fs.existsSync(p) && fs.readFileSync(p, 'utf8').includes('function buildRules(');
});
if (!baseName) { console.error('No web app build with buildRules() found in ' + web); process.exit(1); }
let html = fs.readFileSync(path.join(web, baseName), 'utf8');
function patch(find, repl, label) {
  const n = html.split(find).length - 1;
  if (n !== 1) { console.error('Patch "' + label + '" expected 1 match, found ' + n); process.exit(1); }
  html = html.replace(find, () => repl);
}
patch('<head>\n<meta charset="UTF-8">\n',
  '<head>\n<meta charset="UTF-8">\n<script>window.AYU_ANDROID=true;window.AYU_WWW_VERSION=' + (parseInt(process.env.VERSION_CODE, 10) || 0) + ';window.AYU_LIVE_BASE=' + JSON.stringify(LIVE) + ';</script>\n<script src="android-bridge.js"></script>\n',
  'bridge');
// No white screen while the page loads: the launch picture stays until the first screen has drawn (MainActivity waits for AyuBoot.ready()).
patch('<meta name="viewport" content="width=device-width, initial-scale=1.0">\n',
  '<script>(function(){var d=0;function go(){if(d)return;try{var C=window.Capacitor;if(C&&C.nativePromise){C.nativePromise("AyuReminders","bootReady",{}).catch(function(){});d=1;return}}catch(e){}try{AyuBoot.ready();d=1}catch(e){}if(!d)setTimeout(go,60)}var fin=0,t0=Date.now(),f=function(){if(fin)return;fin=1;requestAnimationFrame(function(){requestAnimationFrame(function(){setTimeout(go,250)})})},wait=function(){var a=document.querySelector(".tab-panel.active");if((a&&a.getBoundingClientRect().height>200)||Date.now()-t0>3500)f();else setTimeout(wait,40)},seen=0;try{new PerformanceObserver(function(l,o){l.getEntries().forEach(function(e){if(e.name==="first-contentful-paint"&&!seen){seen=1;try{o.disconnect()}catch(x){}wait()}})}).observe({type:"paint",buffered:true})}catch(e){seen=0}window.addEventListener("load",function(){setTimeout(function(){if(!seen){seen=1;wait()}},1500)});})();</script>\n<meta name="viewport" content="width=device-width, initial-scale=1.0">\n',
  'boot ready');
// Full screen: the page runs behind the transparent status and gesture bars. viewport-fit=cover lets the page use the whole
// screen; the header and footer take the bar heights as padding so nothing sits under the clock or the gesture line.
patch('<meta name="viewport" content="width=device-width, initial-scale=1.0">\n',
  '<meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover">\n<style id="ayu-edge">html{--ayu-t:0px;--ayu-b:max(env(safe-area-inset-bottom,0px),var(--safe-area-inset-bottom,0px))}html body #app-nav:not(#ayu-x1):not(#ayu-x2){padding-top:var(--ayu-t) !important}html body .app-footer:not(#ayu-x1):not(#ayu-x2){padding-bottom:calc(6px + var(--ayu-b)) !important}html body .ayu-tobottom:not(#ayu-x1):not(#ayu-x2),html body .ayu-totop:not(#ayu-x1):not(#ayu-x2){bottom:calc(41px + var(--ayu-b)) !important}</style>\n<script>(function(){var last="";function tint(h){var m=/^#?([0-9a-f]{6})$/i.exec((h||"").trim());if(!m)return null;var n=parseInt(m[1],16),r=n>>16&255,g=n>>8&255,b=n&255;function t(x){return Math.round(x*.16+255*.84)}return "#"+[t(r),t(g),t(b)].map(function(x){return ("0"+x.toString(16)).slice(-2)}).join("")}function send(){try{var h=document.documentElement.classList.contains("ayu-welcome-on")?"#f6f8fb":tint(getComputedStyle(document.body).getPropertyValue("--ayu-c"));if(!h||h===last)return;var C=window.Capacitor;if(C&&C.nativePromise){last=h;C.nativePromise("AyuReminders","setBarColor",{color:h}).catch(function(){last=""})}}catch(e){}}function init(){send();try{new MutationObserver(send).observe(document.body,{attributes:true,attributeFilter:["class"]});new MutationObserver(send).observe(document.documentElement,{attributes:true,attributeFilter:["class"]})}catch(e){setInterval(send,700)}}if(document.body)init();else document.addEventListener("DOMContentLoaded",init);setTimeout(send,1500)})();</script>\n',
  'full screen');
// The Google Fonts list no longer holds back the first screen (the fonts swap in when they arrive).
patch('<link href="https://fonts.googleapis.com/css2?family=Newsreader:ital,wght@0,400;0,500;0,600;1,400&family=IBM+Plex+Mono:wght@500;600;700&display=swap" rel="stylesheet">',
  '<link href="https://fonts.googleapis.com/css2?family=Newsreader:ital,wght@0,400;0,500;0,600;1,400&family=IBM+Plex+Mono:wght@500;600;700&display=swap" rel="stylesheet" media="print" onload="this.media=\'all\'">',
  'fonts not blocking');
patch("new URL('content/' + folder + '/media/' + file, document.baseURI)",
  "new URL('content/' + folder + '/media/' + file, window.AYU_LIVE_BASE || document.baseURI)",
  'live media');
// The website's "reminders come only from the open app" note does not apply to the app (the phone delivers them).
patch("function phone(){ return typeof NUDGE_IS_PHONE!=='undefined' && !!NUDGE_IS_PHONE; }",
  "function phone(){ return false; }", 'keep-open note off');
// Ads: the website's AdSense (after the person agrees to Advertising) also runs in the app, through Google's
// WebView API for Ads (registered in MainActivity).
// ── Texts that describe the website, said the way the Android app works (reminders arrive with the app closed) ──
function patchBetween(start, end, repl, label) {
  const i = html.indexOf(start), j = i < 0 ? -1 : html.indexOf(end, i);
  if (i < 0 || j < 0 || html.indexOf(start, i + 1) >= 0) { console.error('Patch "' + label + '": markers not found once'); process.exit(1); }
  html = html.slice(0, i) + repl + html.slice(j + end.length);
}
const ALARMS = 'Allow <b>Alarms &amp; reminders</b> for AyuBase6 (Settings → Apps → AyuBase6) so they arrive at the exact minute. If they are late, set Battery to Unrestricted (Settings → Apps → AyuBase6 → Battery).';
// Reminder hours i
patchBetween("<strong>Controls</strong><ul><li>The switch (top right) turns all reminders on or off. The first time, your browser asks for permission.</li>",
  "<li>Each notification window can disable that reminder, disable all, or close.</li></ul>';",
  "<strong>Controls</strong><ul><li>The switch (top right) turns all reminders on or off. The first time, the phone asks for permission to show notifications.</li>'\n"
  + "      +'<li>The reset icon restores the defaults.</li></ul>'\n"
  + "      +'<strong>On this phone</strong><ul><li>Reminders arrive on time even when AyuBase6 is closed, the phone is locked or has been restarted, with or without internet.</li><li>" + ALARMS + "</li></ul>'\n"
  + "      +'<strong>Good to know</strong><ul><li>The “notifications blocked” warning appears when you switch the toggle on, then disappears after a while.</li><li>Tap a notification to open its section.</li></ul>';",
  'reminder hours info');
// Checks Notify Me i
patch("<li>Each notification has <b>Done</b> (ticks it) and <b>Not yet</b>.</li>",
  "<li>Tap a notification to open Checks and tick the activity there.</li>", 'checks notify buttons');
patchBetween("+'<strong>On a computer</strong><ul style=\"margin:4px 0 0 18px;padding:0\">",
  "Everything they say is here.</li></ul>'; }",
  "+'<strong>On this phone</strong><ul style=\"margin:4px 0 0 18px;padding:0\"><li>Notifications arrive on time even when AyuBase6 is closed or the phone is locked, with or without internet.</li><li>" + ALARMS + "</li></ul>'; }",
  'checks notify info');
// Help → Troubleshooting
patchBetween('<div class="trb">', "If it still fails, tell us in Feedback.</p></details>\n    </div>",
  '<div class="trb">\n'
  + '      <details><summary>No notification when the app is closed</summary><p>Tap <b>Test my notifications</b> above and fix any step marked ✕. In Settings → Apps → AyuBase6, allow <b>Notifications</b> and <b>Alarms &amp; reminders</b>, and set Battery to Unrestricted.</p></details>\n'
  + '      <details><summary>No sound</summary><p>Turn the phone\'s notification volume up and check that the reminder\'s sound is not muted in its section. In Settings → Apps → AyuBase6 → Notifications → <b>Reminders</b>, make sure sound is on.</p></details>\n'
  + '      <details><summary>Notifications are blocked</summary><p>Long-press the app icon → App info → Notifications, allow them, then tap Test again.</p></details>\n'
  + '      <details><summary>Reminders are late or skipped</summary><p>Allow <b>Alarms &amp; reminders</b> for AyuBase6 and set Battery to Unrestricted. A reminder missed while the phone was switched off for more than an hour is skipped instead of being shown late, and reminders do not fire on days you did not choose.</p></details>\n'
  + '      <details><summary>Nothing helps</summary><p>Make a Backup first. Then uninstall the app, install it again, allow notifications and run the check, and restore your data from the Backup file. If it still fails, tell us in Feedback.</p></details>\n    </div>',
  'troubleshooting');
fs.writeFileSync(path.join(out, 'index.html'), html);

function copyDir(rel) {
  const src = path.join(web, rel);
  if (fs.existsSync(src)) fs.cpSync(src, path.join(out, rel), { recursive: true });
}
copyDir('icons');
copyDir('favicons');
// PDF reader, PDF maker and the OCR loader are bundled, so Download PDF and reading reports work offline.
// The OCR engine and English data stay on the website and are kept on the phone after first use
// (or "Enable offline reading"), which keeps the APK small.
copyDir('lib/pdfjs');
copyDir('lib/jspdf');
fs.mkdirSync(path.join(out, 'lib', 'tesseract'), { recursive: true });
for (const f of ['tesseract.min.js', 'worker.min.js', 'LICENSE.md', 'LICENSE-core']) {
  const src = path.join(web, 'lib', 'tesseract', f);
  if (fs.existsSync(src)) fs.copyFileSync(src, path.join(out, 'lib', 'tesseract', f));
  else if (/\.js$/.test(f)) { console.error('Missing ' + src); process.exit(1); }
}
for (const f of ['manifest.json', 'OurOtherSites.json', 'tips.json']) {
  const src = path.join(web, 'config', f);
  if (fs.existsSync(src)) fs.copyFileSync(src, path.join(out, 'config', f));
}
fs.copyFileSync(path.join(root, 'src', 'android-bridge.js'), path.join(out, 'android-bridge.js'));
fs.mkdirSync(path.join(out, 'fonts'), { recursive: true });
fs.copyFileSync(path.join(root, 'android', 'app', 'src', 'main', 'res', 'font', 'lora_italic.ttf'), path.join(out, 'fonts', 'lora-italic.ttf'));

const kb = Math.round(fs.statSync(path.join(out, 'index.html')).size / 1024);
console.log('www/ ready from ' + path.join(web, baseName) + ' (index.html ' + kb + ' KB)');
