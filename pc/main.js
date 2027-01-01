'use strict';
const { app, BrowserWindow, clipboard, dialog, ipcMain, nativeTheme, net, Notification, session, shell } = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { spawn } = require('node:child_process');
const { parseLink } = require('./lib/links');
const { Engine, QUALITIES } = require('./lib/engine');
const { toNetscape, SITES } = require('./lib/cookies');
const { FEED_URL, FILES, readFeed, fetchVerified } = require('./lib/feed');

const WIN = process.platform === 'win32';
if (process.env.YAKALA_DATA) app.setPath('userData', process.env.YAKALA_DATA);
app.setAppUserModelId('app.yakala.pc');
if (!app.requestSingleInstanceLock()) app.quit();

const dataDir = app.getPath('userData');
const stateFile = path.join(dataDir, 'yakala.json');
const resources = app.isPackaged ? process.resourcesPath : path.join(__dirname, 'resources');
const pluginDir = app.isPackaged ? path.join(resources, 'plugins') : path.join(__dirname, '..', 'shared', 'plugins');

let win = null;
let engine = null;
let updating = null;
let state = { dir: null, quality: 'best', theme: 'mor', lastClip: '', history: [], accounts: {}, lastUpdate: 0, bundled: '', newsOn: true, newsShown: '', newsClosed: '' };
const jobs = new Map(); // id -> {item, cancel}
const previews = new Map();

// ---------- kalıcı durum ----------
function load() {
  try { state = { ...state, ...JSON.parse(fs.readFileSync(stateFile, 'utf8')) }; } catch { /* ilk açılış */ }
  state.dir ||= path.join(app.getPath('downloads'), 'Yakala');
}
function save() {
  fs.mkdirSync(dataDir, { recursive: true });
  const tmp = `${stateFile}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(state, null, 1));
  fs.renameSync(tmp, stateFile);
}
const send = (channel, data) => { if (win && !win.isDestroyed()) win.webContents.send(channel, data); };

// ---------- motor ----------
function setupEngine() {
  const exe = WIN ? '.exe' : '';
  let ytdlp = process.env.YAKALA_YTDLP;
  if (!ytdlp) {
    // Motor kendini güncelleyebilsin diye yazılabilir bir klasöre kopyalanır.
    const source = path.join(resources, 'bin', `yt-dlp${exe}`);
    const target = path.join(dataDir, 'bin', `yt-dlp${exe}`);
    if (!fs.existsSync(target) || state.bundled !== app.getVersion()) {
      fs.mkdirSync(path.dirname(target), { recursive: true });
      fs.copyFileSync(source, target);
      state.bundled = app.getVersion();
      save();
    }
    ytdlp = target;
  }
  engine = new Engine({
    ytdlp,
    pluginDir,
    ffmpegDir: process.env.YAKALA_YTDLP ? undefined : path.join(resources, 'bin'),
    // YouTube için gereken JavaScript motoru: ayrıca kurulum istememek için Electron'un kendisi kullanılıyor.
    jsRuntime: `node:${process.execPath}`,
    env: { ELECTRON_RUN_AS_NODE: '1' },
  });
}

function updateEngine() {
  if (updating) return updating;
  send('engine', { status: 'updating' });
  updating = engine.update().then(async (r) => {
    if (r.code === 0) { state.lastUpdate = Date.now(); save(); }
    const version = await engine.version();
    send('engine', { status: r.code === 0 ? 'ok' : 'failed', version });
    return { ok: r.code === 0, version };
  }).finally(() => { updating = null; });
  return updating;
}
// Sosyal medya siteleri sık değiştiği için motor günde bir kez, boştayken güncellenir.
function maybeUpdate() {
  if (process.env.YAKALA_NO_UPDATE || jobs.size || Date.now() - state.lastUpdate < 24 * 3600 * 1000) return;
  updateEngine();
}

// ---------- yeni sürüm ve duyurular ----------
let feed = { update: null, news: [] };
let installing = false;
// Gösterilen ve kapatılan duyuruların kimlikleri, virgülle ayrılmış halde saklanır.
const has = (key, id) => state[key].split(',').includes(id);
const remember = (key, id) => { state[key] = [...state[key].split(',').filter((x) => x && x !== id), id].slice(-30).join(); save(); };
const openNews = () => (state.newsOn ? feed.news.filter((n) => !has('newsClosed', n.id)) : []);
const visibleFeed = () => ({
  update: feed.update && { version: feed.update.version, notes: feed.update.notes },
  news: openNews()[0] || null,
});
async function checkFeed() {
  try {
    const res = await net.fetch(process.env.YAKALA_FEED || FEED_URL, { cache: 'no-store', signal: AbortSignal.timeout(20000) });
    if (!res.ok) return false;
    const today = new Date().toLocaleDateString('sv-SE'); // yerel tarih, 2027-01-01 biçiminde
    feed = readFeed(await res.json(), { version: app.getVersion(), target: 'pc', today, base: process.env.YAKALA_FEED ? 'http' : FILES });
  } catch { return false; }
  send('feed', visibleFeed());
  for (const item of openNews()) {
    if (has('newsShown', item.id)) continue;
    remember('newsShown', item.id);
    if (Notification.isSupported()) {
      const n = new Notification({ title: item.title, body: item.body });
      n.on('click', () => { if (win && !win.isDestroyed()) { win.show(); win.focus(); } });
      n.show();
    }
  }
  return true;
}
/** Kurulum dosyasını indirir, doğrular, sessizce kurar. Kurulum bitince uygulamayı kurucu yeniden açar. */
async function installUpdate() {
  const update = feed.update;
  if (!update || installing) return { error: 'Güncelleme bulunamadı.' };
  if (jobs.size) return { error: 'Önce süren indirmelerin bitmesini bekle.' };
  installing = true;
  try {
    const file = path.join(app.getPath('temp'), 'yakala-guncelleme', 'Yakala-Kurulum.exe');
    let last = -1;
    await fetchVerified((u) => net.fetch(u), update, file, (p) => { if (p !== last) { last = p; send('update-progress', p); } });
    if (jobs.size) return { error: 'Önce süren indirmelerin bitmesini bekle.' };
    if (WIN) {
      await new Promise((resolve, reject) => {
        const child = spawn(file, ['--updated', '/S', '--force-run'], { detached: true, stdio: 'ignore' });
        child.once('spawn', () => { child.unref(); resolve(); });
        child.once('error', reject);
      });
      app.quit();
    }
    return { ok: true };
  } catch { return { error: 'Güncelleme indirilemedi. İnternetini kontrol edip tekrar dene.' }; } finally { installing = false; }
}

// ---------- hesaplar ----------
const partition = () => session.fromPartition('persist:hesaplar');
async function cookieFileFor(login) {
  if (!login || !state.accounts[login]) return null;
  const { domains } = SITES[login];
  const all = await partition().cookies.get({});
  const own = all.filter((c) => domains.some((d) => c.domain === d || c.domain.endsWith(`.${d}`)));
  if (!own.length) return null;
  const file = path.join(app.getPath('temp'), `yakala-${randomUUID()}.txt`);
  fs.writeFileSync(file, toNetscape(own), { mode: 0o600 });
  return file;
}
const dropFile = (file) => { if (file) fs.rm(file, { force: true }, () => {}); };

async function loginTo(key) {
  const site = SITES[key];
  if (!site) return Promise.resolve(false);
  // Eski oturum dururken pencere açılır açılmaz "giriş yapıldı" sanılıp kapanırdı.
  if (state.accounts[key]) await logout(key);
  return new Promise((resolve) => {
    const ses = partition();
    const w = new BrowserWindow({
      parent: win, width: 480, height: 720, title: `${site.name} girişi`, autoHideMenuBar: true,
      webPreferences: { session: ses, sandbox: true, contextIsolation: true, nodeIntegration: false },
    });
    // Google ve benzerleri "Electron" yazan tarayıcı kimliğini reddediyor.
    w.webContents.setUserAgent(w.webContents.getUserAgent().replace(/\s(Electron|yakala)\/\S+/gi, ''));
    let ok = false;
    const check = async () => {
      const found = await ses.cookies.get({ name: site.done });
      if (!ok && found.some((c) => c.value && site.domains.some((d) => c.domain.endsWith(d)))) {
        ok = true;
        state.accounts[key] = true;
        save();
        setTimeout(() => { if (!w.isDestroyed()) w.close(); }, 1500);
      }
    };
    const timer = setInterval(check, 1000);
    w.on('closed', () => { clearInterval(timer); resolve(ok); });
    w.loadURL(site.url).catch(() => {});
  });
}
async function logout(key) {
  const site = SITES[key];
  if (!site) return;
  const ses = partition();
  for (const c of await ses.cookies.get({})) {
    if (site.domains.some((d) => c.domain === d || c.domain.endsWith(`.${d}`))) {
      await ses.cookies.remove(`https://${c.domain.replace(/^\./, '')}${c.path}`, c.name);
    }
  }
  delete state.accounts[key];
  save();
}

// ---------- pano ----------
async function checkClipboard() {
  const text = await clipboard.readText().catch(() => '');
  if (!win || win.isDestroyed()) return;
  if (!text || text === state.lastClip) return;
  const link = parseLink(text);
  if (!link || !link.ask) return;
  state.lastClip = text; // aynı kopya için ikinci kez sorma
  save();
  send('ask', link);
}

// ---------- indirme ----------
function upsertHistory(item) {
  const i = state.history.findIndex((h) => h.id === item.id);
  if (i >= 0) state.history[i] = item; else state.history.unshift(item);
  state.history = state.history.slice(0, 100);
  save();
}

async function startDownload({ url, quality, title, thumbnail }) {
  if (installing) return null;
  const link = parseLink(url);
  if (!link) return null;
  const item = {
    id: randomUUID(), url: link.url, platform: link.platform || new URL(link.url).hostname.replace(/^www\./, ''),
    login: link.login, quality: QUALITIES[quality] ? quality : 'best',
    title: title || link.url, thumbnail: thumbnail || null, status: 'running', percent: 0, at: Date.now(),
  };
  const job = { item, cancelled: false, cancel: () => {} };
  jobs.set(item.id, job);
  send('item', item);
  (async () => {
    let cookieFile = null;
    try {
      if (updating) await updating;
      if (job.cancelled) throw new Error('cancelled');
      fs.mkdirSync(state.dir, { recursive: true });
      cookieFile = await cookieFileFor(link.login);
      if (job.cancelled) throw new Error('cancelled');
      const run = engine.download({
        url: link.url, quality: item.quality, dir: state.dir, cookieFile,
        onProgress: (p) => { Object.assign(item, p); send('item', item); },
      });
      job.cancel = run.cancel;
      const r = await run.result;
      if (job.cancelled) throw new Error('cancelled');
      if (r.error) Object.assign(item, { status: 'error', error: r.error, detail: r.detail });
      else {
        Object.assign(item, { status: 'done', percent: 100, files: r.files });
        if (item.title === item.url) item.title = path.basename(r.files[0]).replace(/ \[[^\]]*\]\.\w+$/, '');
      }
    } catch (e) {
      if (job.cancelled) item.status = 'cancelled';
      else Object.assign(item, { status: 'error', error: { code: 'other', message: 'İndirilemedi.' }, detail: String(e) });
    }
    dropFile(cookieFile);
    jobs.delete(item.id);
    if (item.status === 'cancelled') send('removed', item.id);
    else {
      upsertHistory(item);
      send('item', item);
      if (item.status === 'done' && win && !win.isFocused() && Notification.isSupported()) {
        const n = new Notification({ title: 'Video indi', body: item.title });
        n.on('click', () => { win.show(); win.focus(); });
        n.show();
      }
    }
    if (win && !win.isDestroyed()) win.setProgressBar(jobs.size ? 2 : -1);
  })();
  win.setProgressBar(2);
  return item.id;
}

// ---------- arayüz köprüsü ----------
function wireIpc() {
  ipcMain.handle('init', () => ({
    items: [...[...jobs.values()].map((j) => j.item), ...state.history],
    dir: state.dir, quality: state.quality,
    qualities: Object.entries(QUALITIES).map(([id, q]) => ({ id, label: q.label })),
    sites: Object.entries(SITES).map(([id, s]) => ({ id, name: s.name })),
    accounts: state.accounts, version: app.getVersion(), newsOn: state.newsOn, feed: visibleFeed(),
  }));
  ipcMain.handle('parse', (_e, text) => parseLink(text));
  ipcMain.handle('paste', async () => (await clipboard.readText()).slice(0, 5000));
  ipcMain.handle('preview', async (_e, url) => {
    for (const p of previews.values()) p.cancel();
    previews.clear();
    const link = parseLink(url);
    if (!link) return { error: { code: 'unsupported', message: 'Geçerli bir bağlantı değil.' } };
    const cookieFile = await cookieFileFor(link.login);
    const p = engine.info(link.url, cookieFile);
    const key = randomUUID();
    previews.set(key, p);
    const r = await p.result;
    previews.delete(key);
    dropFile(cookieFile);
    return r;
  });
  ipcMain.handle('download', (_e, req) => startDownload(req || {}));
  ipcMain.handle('cancel', (_e, id) => { const j = jobs.get(id); if (j) { j.cancelled = true; j.cancel(); } });
  ipcMain.handle('remove', (_e, id) => { state.history = state.history.filter((h) => h.id !== id); save(); });
  ipcMain.handle('open', async (_e, id, how) => {
    const file = state.history.find((h) => h.id === id)?.files?.[0];
    if (!file || !fs.existsSync(file)) return false;
    if (how === 'folder') shell.showItemInFolder(file); else await shell.openPath(file);
    return true;
  });
  ipcMain.handle('copy-error', async (_e, id) => {
    const h = state.history.find((x) => x.id === id);
    if (!h) return;
    const text = [`Yakala ${app.getVersion()} (PC), motor ${await engine.version()}`, h.url, `Giriş: ${h.login && state.accounts[h.login] ? 'var' : 'yok'}`,
      h.error?.message, String(h.detail || '').slice(-1500)].join('\n');
    state.lastClip = text; // içindeki link yüzünden tekrar sorma
    save();
    await clipboard.writeText(text);
  });
  ipcMain.handle('open-dir', () => { fs.mkdirSync(state.dir, { recursive: true }); return shell.openPath(state.dir); });
  ipcMain.handle('pick-dir', async () => {
    const r = await dialog.showOpenDialog(win, { properties: ['openDirectory', 'createDirectory'], defaultPath: state.dir });
    if (!r.canceled && r.filePaths[0]) { state.dir = r.filePaths[0]; save(); }
    return state.dir;
  });
  ipcMain.handle('quality', (_e, q) => { if (QUALITIES[q]) { state.quality = q; save(); } });
  ipcMain.handle('theme', (_e, t) => { if (/^[a-z]+$/.test(t)) { state.theme = t; save(); } });
  ipcMain.handle('login', (_e, key) => loginTo(key));
  ipcMain.handle('logout', (_e, key) => logout(key));
  ipcMain.handle('update-engine', async () => (jobs.size ? { ok: false, busy: true } : updateEngine()));
  ipcMain.handle('check-app', async () => ({ ok: await checkFeed(), update: visibleFeed().update }));
  ipcMain.handle('install-update', () => installUpdate());
  ipcMain.handle('close-news', (_e, id) => { remember('newsClosed', String(id)); send('feed', visibleFeed()); });
  ipcMain.handle('news-on', (_e, on) => { state.newsOn = Boolean(on); save(); send('feed', visibleFeed()); });
  ipcMain.handle('engine-version', () => engine.version());
  ipcMain.on('ready', checkClipboard);
}

function createWindow() {
  win = new BrowserWindow({
    width: 560, height: 780, minWidth: 400, minHeight: 520, show: false, title: 'Yakala',
    icon: path.join(__dirname, 'build', 'icon.png'),
    backgroundColor: nativeTheme.shouldUseDarkColors ? '#131116' : '#ffffff', autoHideMenuBar: true,
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false, spellcheck: false },
  });
  win.removeMenu();
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.loadFile(path.join(__dirname, 'renderer', 'index.html'), { query: { theme: state.theme } });
  win.once('ready-to-show', () => win.show());
  setTimeout(() => { if (win && !win.isDestroyed() && !win.isVisible()) win.show(); }, 5000); // çizim gecikse de pencere açılsın
  win.on('focus', checkClipboard);
  win.on('close', (e) => {
    if (!jobs.size) return;
    const choice = dialog.showMessageBoxSync(win, {
      type: 'question', buttons: ['İndirmeye devam et', 'Yine de kapat'], defaultId: 0, cancelId: 0,
      message: 'İndirme sürüyor', detail: 'Kapatırsan yarım kalan indirmeler iptal olur.',
    });
    if (choice === 0) e.preventDefault();
  });
}

app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.on('before-quit', () => { for (const j of jobs.values()) j.cancel(); });
app.on('window-all-closed', () => { for (const j of jobs.values()) j.cancel(); app.quit(); });
app.whenReady().then(() => {
  load();
  // Instagram/Threads kapak resimlerini başka sayfalarda göstermeyi başlıkla yasaklıyor; önizleme için kaldırılır.
  session.defaultSession.webRequest.onHeadersReceived({ urls: ['https://*/*'], types: ['image'] }, (d, cb) => {
    const headers = Object.fromEntries(Object.entries(d.responseHeaders || {}).filter(([k]) => k.toLowerCase() !== 'cross-origin-resource-policy'));
    cb({ responseHeaders: headers });
  });
  setupEngine();
  wireIpc();
  createWindow();
  setTimeout(checkFeed, 3000);
  setInterval(checkFeed, 3 * 3600 * 1000);
  setTimeout(maybeUpdate, 20000);
  setInterval(maybeUpdate, 3600 * 1000);
});
