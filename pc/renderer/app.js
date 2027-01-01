'use strict';
const api = window.yakala;
const THEMES = { mor: 'Mor', mavi: 'Mavi', yesil: 'Yeşil', pembe: 'Pembe', kirmizi: 'Kırmızı', turuncu: 'Turuncu' };
// Ana süreç rengi adreste yolluyor; böylece pencere ilk karede doğru renkle açılıyor.
const startTheme = new URLSearchParams(location.search).get('theme');
document.documentElement.dataset.theme = THEMES[startTheme] ? startTheme : 'mor';
const $ = (id) => document.getElementById(id);
const items = new Map();
let cfg = null;
let ask = null; // sorulan link: {link, info}

function el(tag, props = {}, ...kids) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...kids.filter((k) => k != null));
  return node;
}
function picture(url) {
  const img = el('img', { alt: '' });
  img.addEventListener('error', () => img.remove());
  img.src = url;
  return img;
}
function clock(sec) {
  const s = Math.round(sec);
  const parts = [Math.floor(s / 3600), Math.floor((s % 3600) / 60), s % 60];
  if (!parts[0]) parts.shift();
  return parts.map((n, i) => (i ? String(n).padStart(2, '0') : n)).join(':');
}
const speed = (b) => (b > 1e6 ? `${(b / 1e6).toFixed(1).replace('.', ',')} MB/sn` : `${Math.round(b / 1e3)} KB/sn`);
const qualityName = (id) => cfg.qualities.find((q) => q.id === id)?.label || '';

// ---------- liste ----------
function describe(it) {
  if (it.status === 'running') {
    if (it.percent >= 99) return 'Birleştiriliyor';
    if (!it.percent) return `${it.platform}, hazırlanıyor`;
    return [`%${Math.floor(it.percent)}`, it.speed && speed(it.speed), it.eta && `${clock(it.eta)} kaldı`].filter(Boolean).join(', ');
  }
  if (it.status === 'error') return it.error?.message || 'İndirilemedi.';
  const extra = it.files?.length > 1 ? `, ${it.files.length} dosya` : '';
  return `İndi. ${it.platform}, ${qualityName(it.quality)}${extra}`;
}

function button(label, fn) { const b = el('button', { textContent: label }); b.addEventListener('click', fn); return b; }

function build(it) {
  const acts = el('div', { className: 'acts' });
  if (it.status === 'running') acts.append(button('İptal', () => api.cancel(it.id)));
  if (it.status === 'done') {
    const go = (how) => async () => { if (!await api.open(it.id, how)) row.querySelector('.meta').textContent = 'Dosya taşınmış ya da silinmiş.'; };
    acts.append(button('Aç', go('file')), button('Klasörde göster', go('folder')));
  }
  if (it.status === 'error') {
    const site = cfg.sites.find((s) => s.id === it.login);
    if (it.error?.code === 'login' && site) {
      acts.append(button(`${site.name} hesabına giriş yap`, async () => { if (await api.login(site.id)) { cfg.accounts[site.id] = true; retry(it); } }));
    }
    acts.append(button('Tekrar dene', () => retry(it)));
    acts.append(button('Hatayı kopyala', async (e) => { const b = e.target; await api.copyError(it.id); b.textContent = 'Kopyalandı'; }));
  }
  if (it.status !== 'running') acts.append(button('Listeden sil', () => { api.remove(it.id); drop(it.id); }));
  const meta = el('p', { className: `meta ${it.status === 'error' ? 'err' : it.status === 'done' ? 'ok' : ''}`, textContent: describe(it) });
  const bar = it.status === 'running' ? el('progress', { max: 100, value: it.percent || 0 }) : null;
  const row = el('li', {},
    el('div', { className: 'pic' }, it.thumbnail ? picture(it.thumbnail) : it.platform),
    el('div', {}, el('p', { className: 'name', textContent: it.title, title: it.url }), meta, bar, acts));
  row.dataset.status = it.status;
  return row;
}
async function retry(it) {
  api.remove(it.id);
  drop(it.id);
  await api.download({ url: it.url, quality: it.quality, title: it.title === it.url ? null : it.title, thumbnail: it.thumbnail });
}
function drop(id) { items.get(id)?.remove(); items.delete(id); refreshEmpty(); }
function refreshEmpty() { $('empty').hidden = items.size > 0; }
function show(it, atEnd) {
  const old = items.get(it.id);
  if (old && it.status === 'running' && old.dataset.status === 'running') {
    old.querySelector('.meta').textContent = describe(it);
    old.querySelector('progress').value = it.percent || 0;
    return;
  }
  const row = build(it);
  if (old) old.replaceWith(row); else if (atEnd) $('list').append(row); else $('list').prepend(row);
  items.set(it.id, row);
  refreshEmpty();
}

// ---------- yeni sürüm ve duyuru kartları ----------
let laterVersion = ''; // "Sonra" denince uygulama yeniden açılana kadar sorma
let feedNow = { update: null, news: null };
let installing = false;
let onProgress = () => {};
api.onUpdateProgress((p) => onProgress(p));
function card(title, body, ...acts) {
  return el('section', { className: 'card' }, el('h2', { textContent: title }), body ? el('p', { textContent: body }) : null, el('div', { className: 'acts' }, ...acts));
}
function renderCards(f) {
  feedNow = f;
  if (installing) return;
  const cards = [];
  if (f.update && f.update.version !== laterVersion) {
    const go = Object.assign(button('Güncelle', install), { className: 'main' });
    cards.push(card(`Yeni sürüm var: ${f.update.version}. Güncelleyeyim mi?`, f.update.notes, go,
      button('Sonra', () => { laterVersion = f.update.version; renderCards(feedNow); })));
  }
  if (f.news) cards.push(card(f.news.title, f.news.body, button('Tamam', () => { api.closeNews(f.news.id); renderCards({ ...feedNow, news: null }); })));
  $('cards').replaceChildren(...cards);
}
async function install() {
  if (installing) return;
  installing = true;
  $('settings').close();
  const line = el('p', { textContent: 'İndiriliyor' });
  line.setAttribute('role', 'status');
  const bar = el('progress', { max: 100, value: 0 });
  $('cards').replaceChildren(el('section', { className: 'card' }, el('h2', { textContent: 'Yakala güncelleniyor' }), line, bar));
  onProgress = (p) => { bar.value = p; line.textContent = p >= 100 ? 'Kuruluyor. Yakala kapanıp yeniden açılacak.' : `İndiriliyor, %${p}`; };
  const r = await api.installUpdate();
  if (r.error) {
    installing = false;
    laterVersion = '';
    renderCards(feedNow);
    $('cards').querySelector('.card p, .card h2')?.after(el('p', { className: 'err', textContent: r.error }));
  }
}

// ---------- "indirmek ister misin?" ----------
async function openAsk(link) {
  const current = { link, info: null };
  ask = current;
  $('ask-platform').textContent = link.platform || new URL(link.url).hostname.replace(/^www\./, '');
  $('ask-dur').textContent = '';
  $('ask-title').textContent = link.url;
  $('ask-err').hidden = true;
  $('ask-yes').textContent = 'İndir';
  $('ask-thumb').querySelector('img')?.remove();
  $('ask-thumb').classList.add('wait');
  $('ask-quality').querySelectorAll('input').forEach((r) => { r.checked = r.value === cfg.quality; });
  $('settings').close();
  if (!$('ask').open) $('ask').showModal();
  $('ask-yes').focus();

  const info = await api.preview(link.url);
  if (ask !== current) return; // bu arada başka link soruldu ya da pencere kapandı
  $('ask-thumb').classList.remove('wait');
  if (info.error) {
    current.error = info.error;
    $('ask-err').textContent = info.error.message;
    $('ask-err').hidden = false;
    if (info.error.code === 'login' && cfg.sites.some((s) => s.id === link.login)) $('ask-yes').textContent = 'Giriş yap ve indir';
    return;
  }
  current.info = info;
  $('ask-title').textContent = [info.title, info.uploader].filter(Boolean).join(' · ');
  if (info.duration) $('ask-dur').textContent = clock(info.duration);
  if (info.live) { $('ask-err').textContent = 'Bu bir canlı yayın; yayın bitene kadar indirme sürer.'; $('ask-err').hidden = false; }
  if (info.thumbnail) $('ask-thumb').prepend(picture(info.thumbnail));
}
$('ask').addEventListener('close', () => { ask = null; });
$('ask').addEventListener('click', (e) => { if (e.target === $('ask')) $('ask').close(); });
$('ask-no').addEventListener('click', () => $('ask').close());
$('ask-yes').addEventListener('click', async () => {
  if (!ask) return;
  const { link, info, error } = ask;
  $('ask').close();
  if (error?.code === 'login' && link.login) {
    if (!await api.login(link.login)) return;
    cfg.accounts[link.login] = true;
  }
  $('url').value = '';
  syncGo();
  await api.download({ url: link.url, quality: cfg.quality, title: info?.title, thumbnail: info?.thumbnail });
});

// ---------- elle yapıştırma ----------
function syncGo() { $('btn-go').textContent = $('url').value.trim() ? 'İndir' : 'Yapıştır'; }
$('url').addEventListener('input', () => { $('form-msg').textContent = ''; syncGo(); });
$('form').addEventListener('submit', async (e) => {
  e.preventDefault();
  if (!$('url').value.trim()) { $('url').value = (await api.paste()).trim(); syncGo(); }
  const link = await api.parse($('url').value);
  if (!link) {
    $('form-msg').textContent = $('url').value ? 'Bu bir link değil. Videonun linkini yapıştır.' : 'Panoda link yok. Önce videonun linkini kopyala.';
    $('url').value = '';
    syncGo();
    return;
  }
  $('form-msg').textContent = '';
  openAsk(link);
});

// ---------- ayarlar ----------
function renderAccounts() {
  $('set-accounts').replaceChildren(...cfg.sites.map((s) => {
    const on = cfg.accounts[s.id];
    return el('div', { className: 'line' }, el('span', { textContent: on ? `${s.name}, giriş yapıldı` : s.name }),
      Object.assign(button(on ? 'Çıkış yap' : 'Giriş yap', async () => {
        if (on) { await api.logout(s.id); delete cfg.accounts[s.id]; } else if (await api.login(s.id)) cfg.accounts[s.id] = true;
        renderAccounts();
      }), { className: 'quiet' }));
  }));
}
$('set-theme').append(...Object.entries(THEMES).map(([id, name]) => {
  const radio = el('input', { type: 'radio', name: 'theme', value: id, checked: id === document.documentElement.dataset.theme });
  radio.addEventListener('change', () => { document.documentElement.dataset.theme = id; api.theme(id); });
  const swatch = el('label', {}, radio, el('i'), el('span', { textContent: name }));
  swatch.querySelector('i').dataset.theme = id;
  return swatch;
}));
$('btn-settings').addEventListener('click', async () => {
  $('set-dir').textContent = cfg.dir;
  renderAccounts();
  $('set-app').textContent = feedNow.update ? `Yeni sürüm var: ${feedNow.update.version}` : `Sürüm ${cfg.version}`;
  $('set-check').textContent = feedNow.update ? 'Güncelle' : 'Denetle';
  $('settings').showModal();
  const v = await api.engineVersion();
  $('set-engine').textContent = v ? `Sürüm ${v}` : 'Sürüm okunamadı';
});
$('set-close').addEventListener('click', () => $('settings').close());
$('set-pick').addEventListener('click', async () => { cfg.dir = await api.pickDir(); $('set-dir').textContent = cfg.dir; });
$('set-update').addEventListener('click', async () => {
  $('set-update').disabled = true;
  $('set-engine').textContent = 'Güncelleniyor';
  const r = await api.updateEngine();
  $('set-engine').textContent = r.busy ? 'Önce süren indirmelerin bitmesini bekle' : r.ok ? `Güncel, sürüm ${r.version}` : 'Güncellenemedi. İnternetini kontrol et.';
  $('set-update').disabled = false;
});
$('set-check').addEventListener('click', async () => {
  if (feedNow.update) { install(); return; }
  $('set-check').disabled = true;
  $('set-app').textContent = 'Denetleniyor';
  const r = await api.checkApp();
  $('set-check').disabled = false;
  $('set-app').textContent = !r.ok ? 'Denetlenemedi. İnternetini kontrol et.' : r.update ? `Yeni sürüm var: ${r.update.version}` : `Güncel, sürüm ${cfg.version}`;
  if (r.update) $('set-check').textContent = 'Güncelle';
});
$('set-news').addEventListener('change', (e) => api.newsOn(e.target.checked));
$('btn-dir').addEventListener('click', () => api.openDir());

(async () => {
  cfg = await api.init();
  $('ask-quality').append(...cfg.qualities.map((q) => {
    const radio = el('input', { type: 'radio', name: 'q', value: q.id });
    radio.addEventListener('change', () => { cfg.quality = q.id; api.quality(q.id); });
    return el('label', {}, radio, el('span', { textContent: q.label }));
  }));
  cfg.items.forEach((it) => show(it, true));
  refreshEmpty();
  $('set-news').checked = cfg.newsOn;
  renderCards(cfg.feed);
  api.onFeed(renderCards);
  api.onAsk(openAsk);
  api.onItem((it) => show(it));
  api.onRemoved(drop);
  api.ready();
})();
