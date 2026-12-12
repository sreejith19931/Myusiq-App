#!/usr/bin/env python3
"""Copy one CHANGELOG.md section into the file that becomes the release body.

Usage:
    python scripts/extract_release_notes.py v1.9.1 release-notes.txt

Exits with status 1 when CHANGELOG.md has no section for the given tag, so a
release can never go out with a placeholder body instead of its real notes.
"""

import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def extract_section(changelog, version):
    """Return the markdown body of `## [version]`, or None when it is absent."""
    pattern = re.compile(
        r'^##\s+\[' + re.escape(version) + r'\][^\n]*\n(.*?)(?=^##\s+\[|\Z)',
        re.M | re.S,
    )
    match = pattern.search(changelog)
    if not match:
        return None
    return match.group(1).strip()


def main():
    if len(sys.argv) != 3:
        print('Usage: extract_release_notes.py <tag> <output-file>', file=sys.stderr)
        return 2

    tag, output_path = sys.argv[1], sys.argv[2]
    version = tag.strip().lstrip('vV')

    changelog_path = os.path.join(ROOT, 'CHANGELOG.md')
    if not os.path.exists(changelog_path):
        print('CHANGELOG.md is missing', file=sys.stderr)
        return 1

    with open(changelog_path, 'r', encoding='utf-8') as handle:
        changelog = handle.read()

    body = extract_section(changelog, version)
    if body is None:
        print(
            'CHANGELOG.md has no "## [%s]" section. Add the entry before you tag.'
            % version,
            file=sys.stderr,
        )
        return 1
    if '- ' not in body:
        print(
            'The "## [%s]" section has no bullet points, so the release notes would be empty.'
            % version,
            file=sys.stderr,
        )
        return 1

    with open(output_path, 'w', encoding='utf-8', newline='\n') as handle:
        handle.write(body.rstrip() + '\n')

    print('Wrote release notes for v%s to %s (%d characters)'
          % (version, output_path, len(body)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
