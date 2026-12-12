#!/usr/bin/env python3
"""Point the website at a release, using CHANGELOG.md as the source.

Usage:
    python scripts/update_website.py          # newest section in CHANGELOG.md
    python scripts/update_website.py v1.9.1   # one specific release

Rewrites:
    docs/main.js    the RELEASE object (version and every link)
    docs/index.html the announcement banner, the featured release card, the
                    static version-specific links and the schema.org version

Exits non-zero when the version has no CHANGELOG section or a marker cannot be
found, so the release job fails instead of publishing a page that describes a
different release.
"""

import os
import re
import sys

REPO = 'sreejith19931/Myusiq'
REPO_URL = 'https://github.com/' + REPO
MAX_CARD_ITEMS = 6
BANNER_LIMIT = 110


def format_date(iso_date):
    months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun',
              'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
    parts = iso_date.split('-')
    if len(parts) != 3:
        return iso_date
    try:
        return '%s %d, %s' % (months[int(parts[1]) - 1], int(parts[2]), parts[0])
    except (ValueError, IndexError):
        return iso_date


def parse_changelog(path):
    """Return {version: {'date': ..., 'groups': [(heading, [items])]}}."""
    with open(path, 'r', encoding='utf-8') as handle:
        content = handle.read()

    releases = {}
    order = []
    for block in re.split(r'\n(?=##\s+\[)', content):
        header = re.match(r'^##\s+\[([^\]]+)\]\s*-\s*([\d-]+)', block.strip())
        if not header:
            continue
        version = header.group(1).strip().lstrip('vV')
        groups = []
        for raw_line in block.split('\n')[1:]:
            line = raw_line.strip()
            if line.startswith('### '):
                groups.append((line[4:].strip(), []))
                continue
            if line.startswith('- '):
                if not groups:
                    groups.append((None, []))
                groups[-1][1].append(line[2:].strip())
        releases[version] = {'date': header.group(2).strip(), 'groups': groups}
        order.append(version)
    return releases, order


def markdown_to_html(text):
    """Escape for HTML, then convert **bold** and `code`."""
    escaped = (text.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;'))
    escaped = re.sub(r'\*\*(.+?)\*\*', r'<strong>\1</strong>', escaped)
    escaped = re.sub(r'`([^`]+)`', r'<code>\1</code>', escaped)
    return escaped


def plain(text):
    return re.sub(r'[*`]', '', text).strip()


def item_title(text):
    """The short labelled part of an item: before ':' when there is one."""
    clean = plain(text)
    if ':' in clean[:80]:
        return clean.split(':', 1)[0].strip()
    return ' '.join(clean.split()[:7]).rstrip('.,')


def flatten(groups):
    return [item for _, items in groups for item in items]


def build_card(version, date_text, groups):
    items = flatten(groups)[:MAX_CARD_ITEMS]
    items_html = '\n'.join(
        '                            <li>%s</li>' % markdown_to_html(item)
        for item in items
    )
    apk_url = '%s/releases/download/v%s/Myusiq-v%s.apk' % (REPO_URL, version, version)
    notes_url = '%s/releases/tag/v%s' % (REPO_URL, version)
    return f"""    <!-- Latest Release Blog Announcement -->
    <section id="latest-blog-post" class="blog-announcement-section">
        <div class="container">
            <div class="glass-card blog-card reveal">
                <div class="blog-header">
                    <div class="blog-badge-wrap">
                        <span class="blog-badge">🚀 FEATURED RELEASE</span>
                        <span class="blog-version" data-release="version">v{version}</span>
                    </div>
                    <span class="blog-date">{date_text}</span>
                </div>
                <h2 class="blog-title">What's New in Myusiq <span data-release="version">v{version}</span></h2>
                <div class="blog-body">
                    <p class="blog-intro"><strong>Myusiq v{version}</strong> is out ({date_text}). These are the changes in this release.</p>
                    <div class="blog-highlights-box">
                        <h4 class="blog-highlights-title">✨ Key Highlights</h4>
                        <ul class="blog-items-list" id="blog-items">
{items_html}
                        </ul>
                    </div>
                </div>
                <div class="blog-actions">
                    <a href="{apk_url}" data-release="apk" class="btn btn-primary btn-sm">
                        ⚡ Download Myusiq-v{version}.apk
                    </a>
                    <a href="{notes_url}" data-release="notes" target="_blank" rel="noopener" class="btn btn-secondary btn-sm">
                        📦 View Release Notes on GitHub
                    </a>
                </div>
            </div>
        </div>
    </section>"""


def build_banner(version, groups):
    titles = []
    for item in flatten(groups):
        title = item_title(item)
        if title and title not in titles:
            titles.append(title)
    summary = ' · '.join(titles)
    text = '🎉 Welcome to Myusiq v%s — %s' % (version, summary)
    if len(text) > BANNER_LIMIT:
        text = text[:BANNER_LIMIT - 1].rstrip(' ·,') + '…'
    return text


def update_main_js(path, version):
    with open(path, 'r', encoding='utf-8') as handle:
        source = handle.read()

    block = """const RELEASE = {
    version: '%s',
    apkUrl: '%s/releases/download/v%s/Myusiq-v%s.apk',
    wearApkUrl: '%s/releases/download/v%s/Myusiq-Wear-v%s.apk',
    notesUrl: '%s/releases/tag/v%s',
    releasesUrl: '%s/releases',
    repoUrl: '%s',
    issuesUrl: '%s/issues'
};""" % (version, REPO_URL, version, version, REPO_URL, version, version,
         REPO_URL, version, REPO_URL, REPO_URL, REPO_URL)

    new_source, count = re.subn(r'const RELEASE = \{.*?\n\};', block, source,
                                count=1, flags=re.S)
    if count != 1 or "version: '%s'" % version not in new_source:
        raise SystemExit('Could not find the RELEASE object in %s' % path)

    with open(path, 'w', encoding='utf-8', newline='\n') as handle:
        handle.write(new_source)
    return True


def update_index_html(path, version, date_text, groups):
    with open(path, 'r', encoding='utf-8') as handle:
        page = handle.read()

    apk_url = '%s/releases/download/v%s/Myusiq-v%s.apk' % (REPO_URL, version, version)
    notes_url = '%s/releases/tag/v%s' % (REPO_URL, version)

    # 1. Old name and stale version-specific links, so no 404 can survive.
    page = page.replace('sreejith19931/Myusiq-App', REPO)
    def download_link(match):
        wear = match.group(1) or ''
        return 'releases/download/v%s/Myusiq%s-v%s.apk' % (version, wear, version)

    page = re.sub(r'releases/download/v[\d.]+/Myusiq(-Wear)?-v[\d.]+\.apk',
                  download_link, page)
    page = re.sub(r'releases/tag/v[\d.]+', 'releases/tag/v%s' % version, page)

    # 2. schema.org version
    page = re.sub(r'"softwareVersion":\s*"[^"]*"',
                  '"softwareVersion": "%s"' % version, page, count=1)

    # 3. Announcement banner (line based: the spans contain nested <span> tags)
    banner = build_banner(version, groups)
    lines = page.split('\n')
    for index, line in enumerate(lines):
        if 'id="banner-text"' not in line:
            continue
        indent = line[:len(line) - len(line.lstrip())]
        lines[index] = ('%s<span id="banner-text" class="banner-text-full">%s</span>'
                        % (indent, banner))
        if index + 1 < len(lines) and 'banner-text-short' in lines[index + 1]:
            lines[index + 1] = (
                '%s<span class="banner-text-short">🎉 Myusiq '
                '<span data-release="version">v%s</span> is out!</span>'
                % (indent, version))
        break
    else:
        raise SystemExit('Could not find the announcement banner in %s' % path)
    page = '\n'.join(lines)
    page = re.sub(r'(<div id="announcement-banner"[^>]*style="display:\s*)[^;"]+',
                  r'\1flex', page, count=1)

    # 4. Featured release card
    card = build_card(version, date_text, groups)
    card_pattern = re.compile(
        r'<!-- Latest Release Blog Announcement -->[\s\S]*?</section>')
    page, card_count = card_pattern.subn(card, page, count=1)
    if card_count != 1:
        raise SystemExit('Could not find the featured release card in %s' % path)

    for marker in (apk_url, notes_url, 'v%s' % version):
        if marker not in page:
            raise SystemExit('Missing %s in %s after the update' % (marker, path))

    with open(path, 'w', encoding='utf-8', newline='\n') as handle:
        handle.write(page)
    return True


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    changelog_path = os.path.join(root, 'CHANGELOG.md')
    main_js_path = os.path.join(root, 'docs', 'main.js')
    index_path = os.path.join(root, 'docs', 'index.html')

    for path in (changelog_path, main_js_path, index_path):
        if not os.path.exists(path):
            print('Missing %s' % path, file=sys.stderr)
            return 1

    releases, order = parse_changelog(changelog_path)
    if not order:
        print('CHANGELOG.md has no release sections.', file=sys.stderr)
        return 1

    if len(sys.argv) > 1:
        version = sys.argv[1].strip().lstrip('vV')
    else:
        version = order[0]

    release = releases.get(version)
    if not release:
        print('CHANGELOG.md has no "## [%s]" section, so the website cannot '
              'describe it.' % version, file=sys.stderr)
        return 1
    if not flatten(release['groups']):
        print('The "## [%s]" section has no bullet points.' % version, file=sys.stderr)
        return 1

    date_text = format_date(release['date'])
    update_main_js(main_js_path, version)
    update_index_html(index_path, version, date_text, release['groups'])

    print('Website updated to v%s (%s), %d highlight(s).'
          % (version, date_text, min(len(flatten(release['groups'])), MAX_CARD_ITEMS)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
