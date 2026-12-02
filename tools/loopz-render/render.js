// Renders a scene frame by frame with headless Chromium (software WebGL) into PNG files.
//   node render.js <scene> <outDir> [width height] [frameStart frameEnd]
const { chromium } = require(process.env.PLAYWRIGHT || 'playwright');
const http = require('http'), fs = require('fs'), path = require('path');
const [scene, out, W = '1600', H = '500', f0 = '0', f1 = ''] = process.argv.slice(2);
fs.mkdirSync(out, { recursive: true });
const site = path.join(__dirname, 'site');
const mime = { '.js': 'text/javascript', '.html': 'text/html', '.png': 'image/png' };
const server = http.createServer((q, r) => { const f = path.join(site, decodeURIComponent(q.url.split('?')[0])); fs.readFile(f, (e, d) => { if (e) { r.writeHead(404); r.end(); } else { r.writeHead(200, { 'Content-Type': mime[path.extname(f)] || 'application/octet-stream' }); r.end(d); } }); }).listen(0, async () => {
  const port = server.address().port;
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const p = await b.newPage({ viewport: { width: +W, height: +H } });
  p.on('pageerror', (e) => console.log('page error:', e.message));
  await p.goto(`http://localhost:${port}/index.html?scene=${scene}&w=${W}&h=${H}`);
  await p.waitForFunction('window.ready', null, { timeout: 120000 });
  const info = await p.evaluate('window.info');
  const total = Math.round(info.duration * info.fps);
  const end = f1 === '' ? total : Math.min(total, +f1);
  const t0 = Date.now();
  for (let f = +f0; f < end; f++) {
    await p.evaluate((t) => window.frame(t), f / info.fps);
    const name = path.join(out, `f${String(f).padStart(5, '0')}.png`);
    if (process.env.HIDE) { const [a,b]=process.env.HIDE.split(',').map(Number); await p.evaluate(([a,b])=>window.hideRange(a,b),[a,b]); }
    if (process.env.BIG) console.log(JSON.stringify(await p.evaluate('window.big()')));
    const data = await p.evaluate(() => document.querySelector('canvas').toDataURL('image/png'));
    fs.writeFileSync(name, Buffer.from(data.split(',')[1], 'base64'));
    if (f % 20 === 0) console.log(`${scene} frame ${f}/${total} (${((Date.now() - t0) / 1000).toFixed(0)} s)`);
  }
  console.log(JSON.stringify(info));
  await b.close(); server.close();
});
