#!/usr/bin/env python3
"""Send the release announcement to Telegram.

The post is built from the CHANGELOG.md section for TAG_NAME, so a release can
never announce another version's notes. Every failure exits non-zero: a run that
cannot announce must not look green.

Environment:
    TELEGRAM_BOT_TOKEN  bot token from BotFather
    TELEGRAM_CHAT_ID    channel username (@myusiq_updates) or numeric chat id
    TAG_NAME            the release tag, for example v1.9.1
    RELEASE_URL, APK_URL, WEAR_APK_URL, CHANGELOG_URL, WEBSITE_URL
"""

import html
import json
import os
import re
import sys
import urllib.request

REPO = 'sreejith19931/Myusiq'
REPO_URL = 'https://github.com/' + REPO
TELEGRAM_TEXT_LIMIT = 4000
ITEM_CHAR_LIMIT = 200


def escape(text):
    return html.escape(text, quote=False)


def format_inline(text):
    """Escape HTML, then turn **bold** and `code` into Telegram tags."""
    escaped = escape(text)
    escaped = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', escaped)
    escaped = re.sub(r'`([^`]+)`', r'<code>\1</code>', escaped)
    return escaped


def plain(text):
    """Drop markdown markers, for titles and length checks."""
    return re.sub(r'[*`]', '', text).strip()


def parse_sections(changelog):
    """Return {version: [(heading or None, [items])]} for every release."""
    releases = {}
    for block in re.split(r'\n(?=##\s+\[)', changelog):
        header = re.match(r'^##\s+\[([^\]]+)\]', block.strip())
        if not header:
            continue
        version = header.group(1).strip().lstrip('vV')
        groups = []
        current_heading = None
        for raw_line in block.split('\n')[1:]:
            line = raw_line.strip()
            if line.startswith('### '):
                current_heading = line[4:].strip()
                continue
            if line.startswith('- '):
                if not groups or groups[-1][0] != current_heading:
                    groups.append((current_heading, []))
                groups[-1][1].append(line[2:].strip())
        releases[version] = groups
    return releases


def shorten(text, limit=ITEM_CHAR_LIMIT):
    """Trim one changelog item to about one line without breaking **bold**."""
    if len(text) <= limit:
        return text
    cut = text[:limit]
    stop = max(cut.rfind('. '), cut.rfind('; '))
    if stop > 60:
        cut = cut[:stop + 1]
    cut = cut.rstrip()
    if cut.count('**') % 2 == 1:
        cut = cut[:cut.rfind('**')].rstrip()
    return cut + ' …'


def url_exists(url):
    """True when the download URL answers with a printable body."""
    if not url:
        return False
    try:
        request = urllib.request.Request(url, headers={'Range': 'bytes=0-0'})
        with urllib.request.urlopen(request, timeout=20) as response:
            return response.getcode() in (200, 206)
    except Exception as err:  # noqa: BLE001 - any failure means "not usable"
        print('APK link check failed for %s: %s' % (url, err), file=sys.stderr)
        return False


def build_message(tag, groups, changelog_url):
    parts = ['🚀 <b>Myusiq %s is now live!</b>' % escape(tag), '']
    for heading, items in groups:
        if heading:
            parts.append('<b>%s</b>' % escape(heading))
        for item in items:
            parts.append('• ' + format_inline(shorten(item)))
        parts.append('')
    parts.append('<i>Studio-grade audio player with Material You dynamic themes. '
                 '100% ad-free and offline.</i>')
    if changelog_url:
        parts.append('<a href="%s">Full changelog</a>' % escape(changelog_url))
    return '\n'.join(parts).strip()


def trim_to_limit(message):
    """Drop trailing items until the message fits Telegram's 4096 characters."""
    if len(message) <= TELEGRAM_TEXT_LIMIT:
        return message
    lines = message.split('\n')
    while len('\n'.join(lines)) > TELEGRAM_TEXT_LIMIT - 40 and len(lines) > 4:
        for index in range(len(lines) - 1, 0, -1):
            if lines[index].startswith('• '):
                del lines[index]
                break
        else:
            break
    lines.append('• …and more in the full changelog')
    return '\n'.join(lines)


def main():
    token = os.environ.get('TELEGRAM_BOT_TOKEN', '').strip()
    chat_id = os.environ.get('TELEGRAM_CHAT_ID', '').strip()
    raw_tag = os.environ.get('TAG_NAME', '').strip()

    if not raw_tag:
        print('TAG_NAME is not set.', file=sys.stderr)
        return 1
    tag = raw_tag if raw_tag.startswith(('v', 'V')) else 'v' + raw_tag
    version = tag.lstrip('vV')

    if not token or not chat_id:
        print('TELEGRAM_BOT_TOKEN or TELEGRAM_CHAT_ID is missing. '
              'Add both in Settings > Secrets and variables > Actions.', file=sys.stderr)
        return 1

    release_url = os.environ.get('RELEASE_URL') or '%s/releases/tag/%s' % (REPO_URL, tag)
    apk_url = os.environ.get('APK_URL') or '%s/releases/download/%s/Myusiq-%s.apk' % (
        REPO_URL, tag, tag)
    wear_apk_url = os.environ.get('WEAR_APK_URL') or '%s/releases/download/%s/Myusiq-Wear-%s.apk' % (
        REPO_URL, tag, tag)
    changelog_url = (os.environ.get('CHANGELOG_URL')
                     or '%s/blob/main/CHANGELOG.md' % REPO_URL)
    website_url = os.environ.get('WEBSITE_URL') or 'https://myusiq.vercel.app'

    root_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    changelog_path = os.path.join(root_dir, 'CHANGELOG.md')
    try:
        with open(changelog_path, 'r', encoding='utf-8') as handle:
            sections = parse_sections(handle.read())
    except OSError as err:
        print('Cannot read CHANGELOG.md: %s' % err, file=sys.stderr)
        return 1

    groups = sections.get(version)
    if not groups:
        print('CHANGELOG.md has no "## [%s]" section, so there are no notes '
              'for %s. Add the entry before you tag.' % (version, tag), file=sys.stderr)
        return 1

    message = trim_to_limit(build_message(tag, groups, changelog_url))

    buttons = []
    if url_exists(apk_url):
        buttons.append([{'text': '⚡ Direct APK Download', 'url': apk_url}])
    else:
        print('::warning::%s is not downloadable, so the APK button is left out.'
              % apk_url, file=sys.stderr)
    if url_exists(wear_apk_url):
        buttons.append([{'text': '⌚ Wear OS APK', 'url': wear_apk_url}])
    buttons.append([{'text': '🌐 Official Website', 'url': website_url}])
    buttons.append([{'text': '📦 Release notes on GitHub', 'url': release_url}])
    if changelog_url:
        buttons.append([{'text': '📜 Full changelog', 'url': changelog_url}])

    payload = {
        'chat_id': chat_id,
        'text': message,
        'parse_mode': 'HTML',
        'disable_web_page_preview': False,
        'reply_markup': {'inline_keyboard': buttons},
    }

    url = 'https://api.telegram.org/bot%s/sendMessage' % token
    try:
        data = json.dumps(payload).encode('utf-8')
        request = urllib.request.Request(
            url, data=data, headers={'Content-Type': 'application/json'})
        with urllib.request.urlopen(request, timeout=30) as response:
            body = json.loads(response.read().decode('utf-8'))
        if not body.get('ok'):
            print('Telegram rejected the message: %s' % body, file=sys.stderr)
            return 1
    except Exception as err:  # noqa: BLE001 - every failure is a failed run
        print('Telegram announcement failed: %s' % err, file=sys.stderr)
        return 1

    print('Telegram announcement sent for %s (%d characters).' % (tag, len(message)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
