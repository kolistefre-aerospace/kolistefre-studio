window.KOLISTEFRE_TEMPLATES = {
  dashboard: {
    "index.html": `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Kolistefre Analytics Mini</title>
  <link rel="stylesheet" href="styles.css" />
</head>
<body>
  <div class="wrap">
    <h1>Kolistefre Metrics</h1>
    <div class="grid">
      <div class="card"><span>Requests</span><strong id="reqCount">128</strong></div>
      <div class="card"><span>Latency</span><strong id="latVal">142 ms</strong></div>
      <div class="card"><span>Status</span><strong class="ok">Healthy</strong></div>
    </div>
    <button id="pingBtn">Simulate Ping</button>
  </div>
  <script src="app.js"></script>
</body>
</html>`,
    "styles.css": `body { font-family: system-ui, sans-serif; background: #0f172a; color: #f1f5f9; margin: 0; padding: 24px; }
.wrap { max-width: 520px; margin: 0 auto; }
h1 { margin-top: 0; font-size: 22px; }
.grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; margin: 16px 0; }
.card { background: #1e293b; border: 1px solid #334155; border-radius: 10px; padding: 12px; }
.card span { display: block; font-size: 11px; color: #94a3b8; }
.card strong { font-size: 18px; }
.ok { color: #34d399; }
button { background: #38bdf8; color: #031b29; border: none; border-radius: 8px; padding: 10px 16px; font-weight: 700; cursor: pointer; }`,
    "app.js": `const btn = document.getElementById("pingBtn");
const reqEl = document.getElementById("reqCount");
let count = 128;
btn.addEventListener("click", () => {
  count += 1;
  reqEl.textContent = String(count);
  console.log("Ping #" + count + " logged from live preview");
});`
  },
  landing: {
    "index.html": `<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"/><title>Kolistefre Product</title><link rel="stylesheet" href="styles.css"/></head>
<body>
  <div class="hero">
    <h2>Kolistefre Coder</h2>
    <p>Independent AI engineering workstation built for real developers.</p>
    <button onclick="console.log('CTA clicked')">Get Started</button>
  </div>
</body>
</html>`,
    "styles.css": `body { display: grid; place-items: center; min-height: 90vh; background: #0a0d12; color: #eaf0f7; font-family: system-ui, sans-serif; }
.hero { text-align: center; background: #10151e; border: 1px solid #253042; padding: 32px; border-radius: 16px; max-width: 340px; }
button { margin-top: 12px; background: #10b981; color: #022117; border: none; padding: 10px 18px; border-radius: 8px; font-weight: 700; cursor: pointer; }`,
    "app.js": `console.log("Product card loaded");`
  },
  blank: {
    "index.html": `<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"/><title>Blank</title><link rel="stylesheet" href="styles.css"/></head>
<body>
  <h1>Hello from Kolistefre Studio</h1>
  <script src="app.js"></script>
</body>
</html>`,
    "styles.css": `body { font-family: system-ui, sans-serif; padding: 24px; }`,
    "app.js": `console.log("Studio ready");`
  }
};
