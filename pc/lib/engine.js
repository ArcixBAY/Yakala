'use strict';
// yt-dlp'yi çalıştıran katman. Electron'a bağımlı değildir; böylece tek başına test edilebilir.
const { spawn } = require('node:child_process');
const path = require('node:path');

const QUALITIES = {
  best: { label: 'En iyi (1080p)', args: ['-S', 'res:1080,vcodec:h264,acodec:m4a', '--merge-output-format', 'mp4'] },
  hd: { label: 'HD (720p)', args: ['-S', 'res:720,vcodec:h264,acodec:m4a', '--merge-output-format', 'mp4'] },
  small: { label: 'Küçük boyut (480p)', args: ['-S', 'res:480,vcodec:h264,acodec:m4a', '--merge-output-format', 'mp4'] },
  max: { label: 'En yüksek (2K/4K)', args: ['-S', 'res,vcodec:h264,acodec:m4a', '--merge-output-format', 'mp4'] },
  audio: { label: 'Sadece ses (MP3)', args: ['-f', 'ba/b', '-x', '--audio-format', 'mp3', '--audio-quality', '0'] },
};

const PROGRESS = 'download:YKLP|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s'
  + '|%(progress.speed)s|%(progress.eta)s|%(info.format_id)s|%(info.acodec)s|%(info.playlist_index)s|%(info.n_entries)s';

// Kendi eklentilerimizin (shared/plugins) verdiği hata kodları.
const OWN_ERRORS = {
  YKL_LOGIN: { code: 'login', message: 'Instagram hikâyeleri giriş yapmadan göstermiyor.' },
  YKL_SESSION: { code: 'login', message: 'Instagram oturumu geçersiz. Yeniden giriş yap.' },
  YKL_CHECKPOINT: { code: 'blocked', message: 'Instagram doğrulama istiyor. Instagram uygulamasını açıp onayla, sonra tekrar dene.' },
  YKL_PHOTO: { code: 'novideo', message: 'Bu hikâye fotoğraf, video değil.' },
  YKL_STORY_GONE: { code: 'gone', message: 'Hikâye açılamadı. Süresi dolmuş ya da hesap gizli olabilir.' },
  YKL_SHARE_DEAD: { code: 'gone', message: 'Bu paylaşım linki artık çalışmıyor.' },
};

/** Ham yt-dlp hatasını kullanıcıya gösterilecek kısa bir Türkçe açıklamaya çevirir. */
function explainError(stderr, signedIn = false) {
  const line = String(stderr).split(/\r?\n/).filter((l) => l.startsWith('ERROR')).pop() || String(stderr).trim();
  const has = (re) => re.test(line);
  const own = /YKL_[A-Z_]+/.exec(line);
  if (own && OWN_ERRORS[own[0]]) return OWN_ERRORS[own[0]];
  if (has(/not a bot|sign in|log ?in|login|cookies|logged.in|empty media response|age.restricted|confirm your age|NSFW|private/i)) {
    return { code: 'login', message: signedIn ? 'Giriş yapılmış ama site videoyu vermedi. Yeniden giriş yapmayı dene.' : 'Bu video giriş yapmadan açılmıyor.' };
  }
  if (has(/no video|There is no video|No media|no formats|Requested format/i)) {
    return { code: 'novideo', message: 'Bu bağlantıda indirilebilir video bulunamadı.' };
  }
  if (has(/Unsupported URL|is not a valid URL/i)) return { code: 'unsupported', message: 'Bu site ya da bağlantı türü desteklenmiyor.' };
  if (has(/DRM/i)) return { code: 'drm', message: 'Bu video kopya korumalı (DRM), indirilemiyor.' };
  if (has(/not available in your country|geo|your location/i)) return { code: 'geo', message: 'Bu video bulunduğun ülkede açık değil.' };
  if (has(/unavailable|removed|deleted|HTTP Error 404|does not exist/i)) return { code: 'gone', message: 'Video silinmiş ya da artık yayında değil.' };
  if (has(/429|rate.?limit/i)) return { code: 'rate', message: 'Site kısa süreliğine engelledi. Birkaç dakika sonra tekrar dene.' };
  if (has(/No space left/i)) return { code: 'disk', message: 'Diskte yer kalmadı.' };
  if (has(/getaddrinfo|resolve|timed out|Connection|network|proxy/i)) return { code: 'network', message: 'Bağlanılamadı. İnternetini kontrol edip tekrar dene.' };
  return { code: 'other', message: 'İndirilemedi. Tekrar dene; olmazsa motoru güncelle.' };
}

/** Video ve ses ayrı ayrı iner; ikisini tek ve hiç geri gitmeyen bir yüzdeye çevirir. */
function createProgressMeter() {
  let top = 0;
  return (line) => {
    const f = line.split('|');
    const num = (v) => (v && v !== 'NA' && v !== 'None' ? Number(v) : null);
    const done = num(f[1]);
    const total = num(f[2]) || num(f[3]);
    const item = num(f[8]) || 1;
    const items = Math.max(num(f[9]) || 1, 1);
    let part = total && done != null ? Math.min(done / total, 1) : 0;
    if (f[7] === 'none') part *= 0.9; // yalnızca görüntü: ardından ses de inecek
    const overall = ((item - 1 + part) / items) * 100;
    top = Math.max(top, Math.min(overall, 99));
    return { percent: top, speed: num(f[4]), eta: num(f[5]) };
  };
}

class Engine {
  /** @param {{ytdlp: string, ffmpegDir?: string, pluginDir: string, jsRuntime?: string, env?: object}} opts */
  constructor(opts) { this.opts = opts; }

  baseArgs(cookieFile) {
    const o = this.opts;
    const args = ['--ignore-config', '--no-playlist', '--encoding', 'utf-8', '--color', 'never',
      '--plugin-dirs', o.pluginDir, '--socket-timeout', '20', '--retries', '5'];
    if (o.ffmpegDir) args.push('--ffmpeg-location', o.ffmpegDir);
    if (o.jsRuntime) args.push('--no-js-runtimes', '--js-runtimes', o.jsRuntime);
    if (cookieFile) args.push('--cookies', cookieFile);
    return args;
  }

  run(args, onLine) {
    const child = spawn(this.opts.ytdlp, args, {
      windowsHide: true, env: { ...process.env, ...this.opts.env, PYTHONIOENCODING: 'utf-8' },
      detached: process.platform !== 'win32',
    });
    let stderr = '';
    let out = '';
    let pending = '';
    child.stdout.setEncoding('utf8');
    child.stderr.setEncoding('utf8');
    child.stdout.on('data', (d) => {
      if (!onLine) { out += d; return; }
      pending += d;
      const lines = pending.split(/\r?\n/);
      pending = lines.pop();
      lines.forEach(onLine);
    });
    child.stderr.on('data', (d) => { stderr = (stderr + d).slice(-20000); });
    const result = new Promise((resolve) => {
      child.on('error', (e) => resolve({ code: -1, out, stderr: `ERROR: ${e.message}` }));
      child.on('close', (code) => {
        if (onLine && pending) onLine(pending);
        resolve({ code, out, stderr });
      });
    });
    return { result, cancel: () => killTree(child) };
  }

  /** Soru penceresindeki başlık ve kapak resmi için video bilgisi. */
  info(url, cookieFile) {
    const job = this.run([...this.baseArgs(cookieFile), '-J', '--playlist-end', '1', '--no-warnings', '--', url]);
    const result = job.result.then((r) => {
      if (r.code !== 0) return { error: explainError(r.stderr, Boolean(cookieFile)), detail: r.stderr };
      try {
        const data = JSON.parse(r.out);
        const first = (data.entries && data.entries[0]) || data;
        return {
          title: first.title || data.title || url,
          uploader: first.uploader || first.channel || data.uploader || null,
          duration: first.duration || null,
          thumbnail: first.thumbnail || (first.thumbnails || []).map((t) => t.url).pop() || null,
          live: first.is_live === true,
        };
      } catch { return { error: explainError(''), detail: 'JSON okunamadı' }; }
    });
    return { result, cancel: job.cancel };
  }

  download({ url, quality, dir, cookieFile, onProgress }) {
    const meter = createProgressMeter();
    const files = [];
    const args = [...this.baseArgs(cookieFile), ...(QUALITIES[quality] || QUALITIES.best).args,
      '--newline', '--progress', '--progress-template', PROGRESS,
      '--no-simulate', '--print', 'after_move:YKLF|%(filepath)s',
      '--no-mtime', '--windows-filenames', '--playlist-end', '20', '--concurrent-fragments', '4',
      // Sabit blok: yt-dlp'nin kendi ayarı yavaş işlemcide bloğu 1 bayta kadar küçültüp takılabiliyor.
      '--buffer-size', '64K', '--no-resize-buffer', '--progress-delta', '0.3',
      '-o', path.join(dir.replace(/%/g, '%%'), '%(title).80B [%(id).40B].%(ext)s'), '--', url];
    const job = this.run(args, (line) => {
      if (line.startsWith('YKLP|')) onProgress?.(meter(line));
      else if (line.startsWith('YKLF|')) files.push(line.slice(5));
    });
    const result = job.result.then((r) => {
      // Galeride bir öğe hata verse bile inenleri başarı say.
      if (files.length) return { files };
      return { error: explainError(r.stderr, Boolean(cookieFile)), detail: r.stderr };
    });
    return { result, cancel: job.cancel };
  }

  update() { return this.run(['--ignore-config', '-U']).result; }
  version() { return this.run(['--ignore-config', '--version']).result.then((r) => r.out.trim()); }
}

function killTree(child) {
  if (child.exitCode !== null || !child.pid) return;
  if (process.platform === 'win32') spawn('taskkill', ['/pid', String(child.pid), '/T', '/F'], { windowsHide: true });
  else { try { process.kill(-child.pid, 'SIGTERM'); } catch { child.kill(); } }
}

module.exports = { Engine, QUALITIES, explainError, createProgressMeter };
