"""Threads (threads.com / threads.net) desteği. yt-dlp'nin kendisinde bu site yok."""
import json
import re

from yt_dlp.extractor.common import InfoExtractor
from yt_dlp.utils import (
    ExtractorError,
    clean_html,
    int_or_none,
    str_or_none,
    traverse_obj,
    unescapeHTML,
    url_or_none,
)


def _dicts(node):
    """İç içe JSON'daki bütün sözlükleri sırayla dolaşır (özyinelemesiz)."""
    stack = [node]
    while stack:
        cur = stack.pop()
        if isinstance(cur, dict):
            yield cur
            stack.extend(reversed(list(cur.values())))
        elif isinstance(cur, list):
            stack.extend(reversed(cur))


class YakalaThreadsIE(InfoExtractor):
    IE_NAME = 'threads'
    _VALID_URL = r'https?://(?:www\.)?threads\.(?:net|com)/(?:@(?P<user>[^/?#]+)/post|t)/(?P<id>[A-Za-z0-9_-]+)'

    # Sayfa, gönderi verisini yalnızca normal bir tarayıcı gezintisine benzeyen isteklere gömüyor.
    _HEADERS = {
        'Accept': 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
        'Sec-Fetch-Dest': 'document',
        'Sec-Fetch-Mode': 'navigate',
        'Sec-Fetch-Site': 'none',
        'Sec-Fetch-User': '?1',
        'Upgrade-Insecure-Requests': '1',
    }

    def _find_post(self, webpage, post_id):
        fallback = None
        for raw in re.findall(r'<script[^>]+type="application/json"[^>]*>(.+?)</script>', webpage, re.DOTALL):
            if post_id not in raw:
                continue
            try:
                data = json.loads(raw)
            except ValueError:
                continue
            for item in _dicts(data):
                if item.get('code') != post_id:
                    continue
                if self._media(item):
                    return item
                fallback = fallback or item
        return fallback

    @staticmethod
    def _media(post):
        """Gönderideki videolar: tekli, galeri, ya da bağlantılı Instagram videosu."""
        found = []
        inline = traverse_obj(post, ('text_post_app_info', 'linked_inline_media', {dict}))
        for node in (post, inline):
            if not node:
                continue
            for media in [node, *(node.get('carousel_media') or [])]:
                if isinstance(media, dict) and media.get('video_versions'):
                    found.append(media)
        return found

    def _formats(self, media):
        formats, seen = [], set()
        for version in media['video_versions']:
            url = url_or_none(version.get('url'))
            if not url or url in seen:
                continue
            seen.add(url)
            formats.append({
                'url': url,
                'format_id': str_or_none(version.get('type')) or str(len(formats)),
                'ext': 'mp4',
                'width': int_or_none(version.get('width')) or int_or_none(media.get('original_width')),
                'height': int_or_none(version.get('height')) or int_or_none(media.get('original_height')),
                # Liste en iyiden kötüye doğru sıralı geliyor.
                'quality': -len(formats),
            })
        return formats

    def _from_embed(self, user, post_id):
        page = self._download_webpage(
            f'https://www.threads.com/@{user or "_"}/post/{post_id}/embed', post_id,
            'Gömülü sayfa indiriliyor', fatal=False, headers=self._HEADERS) or ''
        urls = []
        for block in re.findall(r'<video[^>]*>.*?</video>|<video[^>]*/>', page, re.DOTALL):
            match = re.search(r'src="(https://[^"]+)"', block)
            if match:
                urls.append(unescapeHTML(match.group(1)))
        return list(dict.fromkeys(urls))

    def _real_extract(self, url):
        user, post_id = self._match_valid_url(url).group('user', 'id')
        page_url = f'https://www.threads.com/@{user}/post/{post_id}' if user else f'https://www.threads.com/t/{post_id}'
        webpage = self._download_webpage(page_url, post_id, headers=self._HEADERS)
        post = self._find_post(webpage, post_id) or {}

        caption = traverse_obj(post, ('caption', 'text', {str})) or ''
        user = traverse_obj(post, ('user', 'username', {str})) or user
        title = (caption.strip().splitlines() or [''])[0] or f'Threads - {user or post_id}'
        common = {
            'title': clean_html(title),
            'description': caption or None,
            'uploader': user,
            'uploader_id': user,
            'timestamp': int_or_none(post.get('taken_at')),
        }

        entries = []
        for media in self._media(post):
            formats = self._formats(media)
            if formats:
                entries.append({
                    'formats': formats,
                    'thumbnail': traverse_obj(media, ('image_versions2', 'candidates', 0, 'url', {url_or_none})),
                    'duration': media.get('video_duration'),
                })
        if not entries:
            entries = [{'formats': [{'url': u, 'ext': 'mp4', 'format_id': '0'}]} for u in self._from_embed(user, post_id)]
        if not entries:
            if post or 'og:title' in webpage:
                raise ExtractorError('There is no video in this post', expected=True)
            self.raise_login_required('Threads login required')

        if len(entries) == 1:
            return {'id': post_id, **common, **entries[0]}
        return self.playlist_result(
            [{'id': f'{post_id}_{i}', **common, **e} for i, e in enumerate(entries, 1)],
            post_id, common['title'])
