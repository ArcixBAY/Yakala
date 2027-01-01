"""Instagram paylaşım kısaltmaları (/share/...) ve tek hikâye (story) indirme.

YKL_ ile başlayan hata kodlarını uygulamalar (engine.js, Engine.kt) Türkçe açıklamaya çevirir.
"""
import urllib.parse

from yt_dlp.cookies import YoutubeDLCookieJar
from yt_dlp.extractor.common import InfoExtractor
from yt_dlp.extractor.instagram import InstagramStoryIE
from yt_dlp.networking import Request
from yt_dlp.utils import ExtractorError, traverse_obj


class YakalaInstagramShareIE(InfoExtractor):
    IE_NAME = 'instagram:share'
    _VALID_URL = r'https?://(?:www\.)?instagram\.com/share/(?:[a-z]+/)?(?P<id>[\w-]+)'

    def _real_extract(self, url):
        share_id = self._match_id(url)
        # Bilerek çerezsiz: oturum çerezi gönderilince Instagram asıl içerik yerine ana sayfaya yönlendirebiliyor.
        request = Request(url, headers={'Sec-Fetch-Mode': 'navigate'}, extensions={'cookiejar': YoutubeDLCookieJar()})
        # Yönlendirme giriş sayfasında biter; o sayfa 429 verse bile asıl adres "next" içinde durur.
        handle = self._request_webpage(request, share_id, 'Kısa link açılıyor', expected_status=429)
        target = handle.url
        parsed = urllib.parse.urlparse(target)
        if handle.status == 429 and parsed.path.startswith('/share/'):
            raise ExtractorError('HTTP Error 429: Too Many Requests', expected=True)
        if parsed.path.startswith('/accounts/login'):
            target = urllib.parse.urljoin(target, urllib.parse.parse_qs(parsed.query).get('next', ['/'])[0])
            parsed = urllib.parse.urlparse(target)
        if parsed.path in ('', '/') or parsed.path.startswith(('/share/', '/accounts/')):
            raise ExtractorError('YKL_SHARE_DEAD', expected=True)
        return self.url_result(target)


class YakalaInstagramStoryIE(InstagramStoryIE):
    IE_NAME = 'instagram:story:tek'
    _VALID_URL = r'https?://(?:www\.)?instagram\.com/stories/(?!highlights/)(?P<user>[^/?#]+)/(?P<id>\d+)'
    _TESTS = []

    # Oturum telefonda açıldıysa Instagram masaüstü kimliğini reddedebiliyor; ikisi de denenir.
    _CLIENTS = (
        ('masaüstü', {}),
        ('mobil', {
            'X-IG-App-ID': '1217981644879628',
            'User-Agent': 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36',
        }),
    )

    def _real_extract(self, url):
        user, story_id = self._match_valid_url(url).group('user', 'id')
        if not self._is_logged_in:
            self.raise_login_required('YKL_LOGIN Instagram stories need an account')

        problems = []
        for name, extra in self._CLIENTS:
            res = self._download_webpage_handle(
                f'https://www.instagram.com/api/v1/media/{story_id}/info/', story_id,
                f'Hikâye bilgisi alınıyor ({name})', fatal=False, expected_status=lambda _: True,
                headers={**self._api_headers, 'Referer': url, **extra})
            if not res:
                problems.append(f'{name}: no response')
                continue
            body, handle = res
            data = self._parse_json(body, story_id, fatal=False, errnote=False) or {}
            item = traverse_obj(data, ('items', 0, {dict}))
            if item:
                info = self._extract_product(item, get_comments=False)
                if not info.get('formats'):
                    raise ExtractorError('YKL_PHOTO', expected=True)
                info['title'] = f'{user} hikâyesi'
                return info
            message = traverse_obj(data, ('message', {str})) or ''
            problems.append(f'{name}: HTTP {handle.status} {urllib.parse.urlparse(handle.url).path} {message[:120]}')
            if self._is_login_redirect(handle.url) or data.get('require_login') or 'login_required' in message:
                raise ExtractorError(f'YKL_SESSION {"; ".join(problems)}', expected=True)
            if 'checkpoint' in message or 'challenge' in message:
                raise ExtractorError(f'YKL_CHECKPOINT {"; ".join(problems)}', expected=True)

        self.report_warning(f'Doğrudan hikâye isteği olmadı: {"; ".join(problems)}')
        try:
            info = super()._real_extract(url)
        except ExtractorError as e:
            problems.append(f'yt-dlp: {e.orig_msg[:120]}')
            info = None
        if not info:
            raise ExtractorError(f'YKL_STORY_GONE {"; ".join(problems)}', expected=True)
        return info
