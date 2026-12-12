/**
 * Myusiq Website Interactive Functionality
 * Features: Theme Sandbox, Interactive EQ Visualizer, Janitor Before/After Toggle,
 * Screenshot Lightbox, Scroll-Driven 3D Parallax, Audio Wave Canvas, Lyric Sync & Dynamic Theme Morphing.
 */

// --- 0. Release Info (single source of truth) ---
// Update ONLY this object for each new release; every version badge and APK
// link marked with [data-release] is refreshed from it at page load.
const RELEASE = {
    version: '1.9.1',
    apkUrl: 'https://github.com/sreejith19931/Myusiq/releases/download/v1.9.1/Myusiq-v1.9.1.apk',
    wearApkUrl: 'https://github.com/sreejith19931/Myusiq/releases/download/v1.9.1/Myusiq-Wear-v1.9.1.apk',
    notesUrl: 'https://github.com/sreejith19931/Myusiq/releases/tag/v1.9.1',
    releasesUrl: 'https://github.com/sreejith19931/Myusiq/releases',
    repoUrl: 'https://github.com/sreejith19931/Myusiq',
    issuesUrl: 'https://github.com/sreejith19931/Myusiq/issues'
};

function applyRelease() {
    document.querySelectorAll('[data-release]').forEach(el => {
        switch (el.dataset.release) {
            case 'version': el.textContent = 'v' + RELEASE.version; break;
            case 'apk': el.href = RELEASE.apkUrl; break;
            case 'wear': el.href = RELEASE.wearApkUrl; break;
            case 'notes': el.href = RELEASE.notesUrl; break;
            case 'releases': el.href = RELEASE.releasesUrl; break;
            case 'repo': el.href = RELEASE.repoUrl; break;
            case 'issues': el.href = RELEASE.issuesUrl; break;
        }
    });
    // Keep structured data (softwareVersion) in sync for search engines.
    const ld = document.querySelector('script[type="application/ld+json"]');
    if (ld) {
        try {
            const data = JSON.parse(ld.textContent);
            if (data.softwareVersion !== undefined) {
                data.softwareVersion = RELEASE.version;
                ld.textContent = JSON.stringify(data, null, 2);
            }
        } catch (e) { /* leave structured data untouched on parse errors */ }
    }
}

// --- 0b. Newest release from GitHub ---
// The static RELEASE object and the featured card above are written by the
// release workflow. This refresh makes a stale deployment harmless: version,
// links, banner and card text always follow the newest published release, so
// the site can never describe or offer a version that is not on GitHub.
const MONTH_NAMES = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun',
    'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function formatReleaseDate(isoDate) {
    const parts = (isoDate || '').slice(0, 10).split('-');
    if (parts.length !== 3) return '';
    const month = MONTH_NAMES[parseInt(parts[1], 10) - 1];
    return month ? `${month} ${parseInt(parts[2], 10)}, ${parts[0]}` : '';
}

function escapeText(text) {
    return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function markdownToHtml(text) {
    return escapeText(text)
        .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
        .replace(/`([^`]+)`/g, '<code>$1</code>');
}

function shortTitle(item) {
    const clean = item.replace(/[*`]/g, '').trim();
    const head = clean.slice(0, 80);
    if (head.includes(':')) return clean.split(':')[0].trim();
    return clean.split(/\s+/).slice(0, 7).join(' ').replace(/[.,]$/, '');
}

function applyReleaseCard(release, version) {
    const items = (release.body || '').split('\n')
        .map(line => line.trim())
        .filter(line => line.startsWith('- '))
        .map(line => line.slice(2).trim());

    const list = document.getElementById('blog-items');
    if (list) {
        // Older releases were published with an empty note body. Never leave
        // another version's highlights under this version's heading.
        list.innerHTML = items.length
            ? items.slice(0, 6).map(item => `<li>${markdownToHtml(item)}</li>`).join('')
            : `<li><a href="${RELEASE.notesUrl}" target="_blank" rel="noopener" style="color: var(--primary);">See the full release notes on GitHub.</a></li>`;
    }

    const dateText = formatReleaseDate(release.published_at);
    const dateEl = document.querySelector('.blog-card .blog-date');
    if (dateEl && dateText) dateEl.textContent = dateText;

    const intro = document.querySelector('.blog-card .blog-intro');
    if (intro) {
        const base = `<strong>Myusiq v${escapeText(version)}</strong> is out`
            + (dateText ? ` (${escapeText(dateText)})` : '');
        intro.innerHTML = base + (items.length
            ? '. These are the changes in this release.'
            : '. The newest signed APK is below.');
    }

    const download = document.querySelector('.blog-actions a[data-release="apk"]');
    if (download) download.textContent = `⚡ Download Myusiq-v${version}.apk`;
}

function applyBanner(release, version) {
    const full = document.getElementById('banner-text');
    if (!full) return;
    const titles = [];
    for (const line of (release.body || '').split('\n')) {
        if (!line.trim().startsWith('- ')) continue;
        const title = shortTitle(line.trim().slice(2));
        if (title && !titles.includes(title)) titles.push(title);
    }
    if (!titles.length) {
        full.textContent = `🎉 Welcome to Myusiq v${version} — newest release is on GitHub`;
        return;
    }
    let text = `🎉 Welcome to Myusiq v${version} — ${titles.join(' · ')}`;
    if (text.length > 110) text = text.slice(0, 109).replace(/[ ·,]+$/, '') + '…';
    full.textContent = text;
}

async function refreshReleaseFromGitHub() {
    const api = 'https://api.github.com/repos/sreejith19931/Myusiq/releases/latest';
    try {
        const response = await fetch(api, {
            headers: { 'Accept': 'application/vnd.github+json' },
            cache: 'no-cache'
        });
        if (!response.ok) return;
        const release = await response.json();
        const tag = (release.tag_name || '').trim();
        const assets = release.assets || [];
        const apk = assets.find(a => /\.apk$/i.test(a.name) && !/wear/i.test(a.name));
        const wearApk = assets.find(a => /\.apk$/i.test(a.name) && /wear/i.test(a.name));
        if (!tag || !apk) return;
        const version = tag.replace(/^v/i, '');
        RELEASE.version = version;
        RELEASE.apkUrl = apk.browser_download_url;
        if (wearApk) RELEASE.wearApkUrl = wearApk.browser_download_url;
        RELEASE.notesUrl = release.html_url || RELEASE.notesUrl;
        applyRelease();
        applyBanner(release, version);
        applyReleaseCard(release, version);
    } catch (e) { /* offline or rate limited: keep the static values */ }
}

// The dismissed flag stores the version that was hidden, not a plain "1":
// a visitor who closed the 1.9.0 banner must still see the 1.9.1 banner.
// Star count, fetched from the GitHub API. It runs after the page is idle and
// keeps the chip hidden when the API is blocked, rate limited or offline, so it
// can never hold up the first paint or leave an empty box behind.
function formatStarCount(count) {
    if (count < 1000) return String(count) + ' stars';
    const thousands = count / 1000;
    return (thousands >= 10 ? Math.round(thousands) : thousands.toFixed(1).replace(/\.0$/, '')) + 'k stars';
}

function initStarCount() {
    const chip = document.getElementById('star-count');
    const value = document.getElementById('star-count-value');
    if (!chip || !value) return;

    const load = () => fetch('https://api.github.com/repos/sreejith19931/Myusiq', {
        headers: { 'Accept': 'application/vnd.github+json' }
    }).then((response) => (response.ok ? response.json() : null)).then((repo) => {
        const count = repo ? Number(repo.stargazers_count) : NaN;
        // Nothing to show before the first star: "0 stars" reads as a warning.
        if (!Number.isFinite(count) || count < 1) return;
        value.textContent = formatStarCount(count);
        chip.hidden = false;
    }).catch(() => { /* offline: the chip stays hidden */ });

    if ('requestIdleCallback' in window) requestIdleCallback(load, { timeout: 3000 });
    else setTimeout(load, 1200);
}

function closeBanner() {
    const banner = document.getElementById('announcement-banner');
    if (banner) banner.style.display = 'none';
    try {
        localStorage.setItem('myusiq-banner-dismissed', String(RELEASE.version));
    } catch (e) { /* storage unavailable: banner just returns next visit */ }
    syncNavbarOffset();
}

// Restore a previously dismissed announcement banner for this exact release
function initAnnouncementBanner() {
    const banner = document.getElementById('announcement-banner');
    if (!banner) return;
    let dismissed = false;
    try {
        dismissed = localStorage.getItem('myusiq-banner-dismissed') === String(RELEASE.version);
    } catch (e) { dismissed = false; }
    if (dismissed) {
        banner.style.display = 'none';
        syncNavbarOffset();
    }
}

// Keep the fixed navbar below the in-flow announcement banner while it is visible,
// otherwise the banner (z-index 1001) paints over the navbar (z-index 100).
// As the page scrolls past the banner, the navbar slides back to the top.
function syncNavbarOffset() {
    const navbar = document.getElementById('navbar');
    const banner = document.getElementById('announcement-banner');
    if (!navbar) return;
    const bannerVisible = banner && banner.style.display !== 'none' && banner.offsetHeight > 0;
    const bannerH = bannerVisible ? banner.offsetHeight : 0;
    const overlap = Math.max(0, bannerH - window.scrollY);
    navbar.style.top = `${overlap}px`;
}

// --- 1. Theme Sandbox & Dark/Light Mode ---
const defaultThemes = [
    { name: "Purple Ambient", primary: "#A78BFA", container: "#2E1065" },
    { name: "Sky Pulse", primary: "#38BDF8", container: "#0F172A" },
    { name: "Emerald Myusiq", primary: "#43A047", container: "#1B5E20" },
    { name: "Crimson Flame", primary: "#E53935", container: "#B71C1C" },
    { name: "Sunset Gold", primary: "#FB8C00", container: "#E65100" }
];

let isPickerOpen = false;
// Once the visitor picks a sandbox palette, keep it: the scroll-driven section
// theming must not silently override their explicit choice on the next scroll.
let sandboxThemeActive = false;

// Keyboard support for the theme palette dots (Enter / Space activates).
function activateThemeOnEnter(event, primary, container, el) {
    if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        changeTheme(primary, container, el);
    }
}

function toggleThemePicker() {
    const widget = document.getElementById('theme-widget');
    const btn = document.getElementById('toggle-theme-picker');
    if (!widget || !btn) return;

    isPickerOpen = !isPickerOpen;
    if (isPickerOpen) {
        widget.style.display = 'block';
        widget.classList.add('animate-fade-in');
        btn.innerHTML = '🎨 Hide Theme Sandbox';
        btn.style.borderColor = 'var(--primary)';
    } else {
        widget.style.display = 'none';
        btn.innerHTML = '🎨 Test Dynamic Themes';
        btn.style.borderColor = 'var(--outline)';
        // Reset to default theme and hand color control back to scroll morphing
        sandboxThemeActive = false;
        changeTheme(defaultThemes[0].primary, defaultThemes[0].container, document.querySelector('.color-dot'));
    }
}

function changeTheme(primary, container, el) {
    document.documentElement.style.setProperty('--primary', primary);
    document.documentElement.style.setProperty('--primary-container', container);
    // An explicit palette choice (user click or restored preference) wins over
    // scroll-driven section themes until the sandbox is reset.
    if (el !== null && el !== undefined) sandboxThemeActive = true;

    document.querySelectorAll('.color-dot').forEach(dot => dot.classList.remove('active'));
    if (el) el.classList.add('active');

    saveThemeSandbox(primary, container);

    // Subtle scale feedback on active cards
    const heroFrame = document.querySelector('.phone-frame');
    if (heroFrame) {
        heroFrame.style.transform = 'scale(1.02)';
        setTimeout(() => { heroFrame.style.transform = 'none'; }, 200);
    }
}

// Dark / Light Mode Toggle
function initThemeToggle() {
    const toggleBtn = document.getElementById('theme-toggle');
    if (!toggleBtn) return;

    const savedTheme = localStorage.getItem('myusiq-color-scheme') || 'dark';
    if (savedTheme === 'light') {
        document.documentElement.classList.add('light-mode');
    }

    // Screen readers need the state, not just the sun/moon icon.
    const syncPressed = () => toggleBtn.setAttribute(
        'aria-pressed', String(document.documentElement.classList.contains('light-mode')));
    syncPressed();

    toggleBtn.addEventListener('click', () => {
        document.documentElement.classList.toggle('light-mode');
        const isLight = document.documentElement.classList.contains('light-mode');
        localStorage.setItem('myusiq-color-scheme', isLight ? 'light' : 'dark');
        syncPressed();
        syncThemeColorMeta();
    });
}

// Keep the browser-chrome color (Android toolbar / iOS Safari) in sync with
// the page background, which is switched by the in-page toggle, not the OS.
function syncThemeColorMeta() {
    const meta = document.getElementById('metaThemeColor');
    if (!meta) return;
    const surface = getComputedStyle(document.documentElement).getPropertyValue('--surface').trim();
    if (surface) meta.setAttribute('content', surface);
}

// --- Theme Sandbox persistence ---
// Remember the palette picked in the hero sandbox so it survives reloads.
function initThemeSandbox() {
    let saved = null;
    try {
        saved = JSON.parse(localStorage.getItem('myusiq-theme-sandbox') || 'null');
    } catch (e) { saved = null; }
    if (saved && saved.primary && saved.container) {
        changeTheme(saved.primary, saved.container, null);
        document.querySelectorAll('.color-dot').forEach(dot => {
            const onclick = dot.getAttribute('onclick') || '';
            if (onclick.includes(`'${saved.primary}'`) && onclick.includes(`'${saved.container}'`)) {
                dot.classList.add('active');
            }
        });
    }
}

function saveThemeSandbox(primary, container) {
    try {
        localStorage.setItem('myusiq-theme-sandbox', JSON.stringify({ primary, container }));
    } catch (e) { /* storage unavailable: sandbox just resets next visit */ }
}

// --- 1b. Mobile Section Menu (hamburger) ---
function initNavMenu() {
    const toggle = document.getElementById('nav-menu-toggle');
    const menu = document.getElementById('nav-mobile-menu');
    if (!toggle || !menu) return;

    // One place sets the label, the state and the glyph, so they never drift.
    const setMenuState = (open) => {
        menu.hidden = !open;
        toggle.setAttribute('aria-expanded', String(open));
        toggle.setAttribute('aria-label', open ? 'Close menu' : 'Open menu');
        toggle.textContent = open ? '✕' : '☰';
    };

    toggle.addEventListener('click', (e) => {
        e.stopPropagation();
        setMenuState(menu.hidden);
    });

    menu.addEventListener('click', (e) => {
        if (e.target.tagName === 'A') setMenuState(false);
    });

    document.addEventListener('click', (e) => {
        if (!menu.hidden && !menu.contains(e.target) && e.target !== toggle) {
            setMenuState(false);
        }
    });
}

// --- 2. Interactive Equalizer Visualizer ---
function initEqualizer() {
    const eqSliders = document.querySelectorAll('.eq-slider');
    const path = document.getElementById('eq-path');
    if (!eqSliders.length || !path) return;

    function updateCurve() {
        const values = Array.from(eqSliders).map(s => parseInt(s.value));
        // Map 10 band values (-10 to +10) to SVG Y coordinates (height 120, center 60)
        // 10 bands spread across x=17..323 (viewBox 340)
        const coords = values.map((val, idx) => {
            const x = 17 + idx * 34;
            const y = 60 - (val * 4); // +10 dB -> y=20, -10 dB -> y=100
            return { x, y };
        });

        // Construct smooth cubic bezier path
        let d = `M 0 60 C 15 60, ${coords[0].x - 15} ${coords[0].y}, ${coords[0].x} ${coords[0].y}`;
        for (let i = 0; i < coords.length - 1; i++) {
            const curr = coords[i];
            const next = coords[i + 1];
            const cp1x = curr.x + 17;
            const cp2x = next.x - 17;
            d += ` C ${cp1x} ${curr.y}, ${cp2x} ${next.y}, ${next.x} ${next.y}`;
        }
        const last = coords[coords.length - 1];
        d += ` C ${last.x + 15} ${last.y}, 325 60, 340 60`;

        path.setAttribute('d', d);

        // Update gain badges (compact signed number, frequency label sits below)
        eqSliders.forEach((s, idx) => {
            const badge = document.getElementById(`eq-val-${idx}`);
            if (badge) {
                const val = parseInt(s.value);
                badge.innerText = val > 0 ? `+${val}` : `${val}`;
                badge.style.color = val !== 0 ? 'var(--primary)' : 'var(--on-surface-variant)';
            }
        });
    }

    eqSliders.forEach(slider => {
        slider.addEventListener('input', updateCurve);
    });

    updateCurve();
}

// Preset loader for Equalizer
function applyEqPreset(preset) {
    const presets = {
        bass: [8, 7, 5, 4, 2, 0, 0, -1, 0, 1],
        vocal: [-4, -2, -1, 2, 4, 6, 5, 3, 1, 0],
        flat: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
        electronic: [7, 6, 4, 2, 0, -1, 2, 4, 6, 7]
    };

    const vals = presets[preset] || presets.flat;
    const sliders = document.querySelectorAll('.eq-slider');
    if (!sliders.length) return;
    sliders.forEach((s, idx) => {
        s.value = vals[idx];
    });

    const path = document.getElementById('eq-path');
    if (path) {
        // Trigger event
        sliders[0].dispatchEvent(new Event('input'));
    }

    // Active button styling
    document.querySelectorAll('.preset-btn').forEach(btn => btn.classList.remove('active'));
    const clickedBtn = document.querySelector(`.preset-btn[data-preset="${preset}"]`);
    if (clickedBtn) clickedBtn.classList.add('active');
}

// --- 3. Library Janitor Before/After Toggle ---
let isJanitorFixed = false;
function toggleJanitorView() {
    const viewContainer = document.getElementById('janitor-demo');
    const toggleBtn = document.getElementById('janitor-toggle-btn');
    const titleEl = document.getElementById('janitor-title');
    const artistEl = document.getElementById('janitor-artist');
    const artEl = document.querySelector('.janitor-art');

    if (!viewContainer || !toggleBtn) return;

    isJanitorFixed = !isJanitorFixed;
    if (isJanitorFixed) {
        viewContainer.classList.add('repaired');
        if (titleEl) titleEl.innerText = 'Midnight City (Remastered)';
        if (artistEl) {
            artistEl.innerText = 'M83 • Hurry Up, We\'re Dreaming (High-Res Art Fetched)';
            artistEl.style.color = 'var(--primary)';
        }
        if (artEl) {
            artEl.innerHTML = '🎨';
            artEl.style.background = 'linear-gradient(135deg, var(--primary), var(--secondary))';
        }
        toggleBtn.innerText = '↺ Show Original Untagged Track';
        toggleBtn.style.background = 'var(--primary)';
        toggleBtn.style.color = 'var(--on-primary)';
    } else {
        viewContainer.classList.remove('repaired');
        if (titleEl) titleEl.innerText = 'Track_01_Unknown.mp3';
        if (artistEl) {
            artistEl.innerText = 'Unknown Artist • Missing Artwork';
            artistEl.style.color = 'var(--on-surface-variant)';
        }
        if (artEl) {
            artEl.innerHTML = '🎵';
            artEl.style.background = 'var(--outline)';
        }
        toggleBtn.innerText = '✨ Auto-Fix & Fetch Album Art';
        toggleBtn.style.background = 'var(--surface-container-high)';
        toggleBtn.style.color = 'var(--on-surface)';
    }
}

// --- 4. Screenshot Lightbox Modal ---
function openLightbox(imgSrc, captionText) {
    const modal = document.getElementById('lightbox-modal');
    const modalImg = document.getElementById('lightbox-img');
    const modalCaption = document.getElementById('lightbox-caption');
    if (!modal || !modalImg) return;

    lightboxReturnFocus = document.activeElement;
    modalImg.src = imgSrc;
    if (modalCaption) modalCaption.innerText = captionText || '';
    modal.style.display = 'flex';
    document.body.style.overflow = 'hidden';
    modalImg.focus?.();
}

let lightboxReturnFocus = null;

function closeLightbox() {
    const modal = document.getElementById('lightbox-modal');
    if (!modal) return;
    modal.style.display = 'none';
    document.body.style.overflow = 'auto';
    if (lightboxReturnFocus && typeof lightboxReturnFocus.focus === 'function') {
        lightboxReturnFocus.focus();
        lightboxReturnFocus = null;
    }
}

// --- 5. Advanced Scroll Animations, Parallax, Audio Canvas & Theme Morphing ---

let lastScrollY = window.scrollY;
let scrollVelocity = 0;

// Respect the OS "reduce motion" accessibility setting:
// skip the scroll-driven 3D tilt and the animated wave canvas entirely
const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

function initScrollProgressBar() {
    const progressBar = document.getElementById('scroll-progress-bar');
    if (!progressBar) return;

    window.addEventListener('scroll', () => {
        const totalHeight = document.documentElement.scrollHeight - window.innerHeight;
        if (totalHeight > 0) {
            const progress = (window.scrollY / totalHeight) * 100;
            progressBar.style.width = `${progress}%`;
        }
    }, { passive: true });
}

function initHeroPhoneTiltOnScroll() {
    if (prefersReducedMotion) return;

    const phoneFrame = document.querySelector('.phone-frame');
    const heroSection = document.querySelector('.hero');
    if (!phoneFrame || !heroSection) return;

    window.addEventListener('scroll', () => {
        const heroRect = heroSection.getBoundingClientRect();
        if (heroRect.bottom > 0 && heroRect.top < window.innerHeight) {
            const scrollRatio = window.scrollY / (heroSection.offsetHeight || 1);
            const rotateX = Math.min(25, Math.max(-10, (scrollRatio * 30) - 10));
            const rotateY = Math.min(15, Math.max(-15, (scrollRatio * -20) + 10));
            const scale = Math.max(0.9, 1 - (scrollRatio * 0.15));
            const translateY = scrollRatio * 40;

            phoneFrame.style.transform = `perspective(1000px) rotateX(${rotateX}deg) rotateY(${rotateY}deg) scale(${scale}) translateY(${translateY}px)`;
        }
    }, { passive: true });
}

function initScrollThemeMorphing() {
    const sectionThemes = [
        { selector: '.hero', primary: '#A78BFA', container: '#2E1065', glow: 'rgba(167, 139, 250, 0.25)' },
        { selector: '#latest-blog-post', primary: '#8B5CF6', container: '#1E1B4B', glow: 'rgba(139, 92, 246, 0.25)' },
        { selector: '#features', primary: '#38BDF8', container: '#0F172A', glow: 'rgba(56, 189, 248, 0.25)' },
        { selector: '#gallery', primary: '#43A047', container: '#1B5E20', glow: 'rgba(67, 160, 71, 0.25)' },
        { selector: '#download', primary: '#EC4899', container: '#831843', glow: 'rgba(236, 72, 153, 0.25)' }
    ];

    window.addEventListener('scroll', () => {
        const viewportMid = window.innerHeight / 2;
        for (const theme of sectionThemes) {
            const el = document.querySelector(theme.selector);
            if (el) {
                const rect = el.getBoundingClientRect();
                if (rect.top <= viewportMid && rect.bottom >= viewportMid) {
                    // In light mode an inline --primary would override the light
                    // palette and drop text contrast to about 2.6:1, so the
                    // section colours apply to the dark theme only.
                    const isLightMode = document.documentElement.classList.contains('light-mode');
                    if (!isPickerOpen && !sandboxThemeActive && !isLightMode) {
                        document.documentElement.style.setProperty('--primary', theme.primary);
                        document.documentElement.style.setProperty('--primary-container', theme.container);
                        document.documentElement.style.setProperty('--glow-primary', theme.glow);
                    }
                    break;
                }
            }
        }
    }, { passive: true });
}

function initLyricKaraokeScrollDemo() {
    const demoCard = document.getElementById('lyric-scroll-demo');
    if (!demoCard) return;

    const items = demoCard.querySelectorAll('.lyric-line-item');
    if (!items.length) return;

    window.addEventListener('scroll', () => {
        const rect = demoCard.getBoundingClientRect();
        const cardHeight = demoCard.offsetHeight;
        const windowHeight = window.innerHeight;

        if (rect.top < windowHeight && rect.bottom > 0) {
            const progress = Math.min(1, Math.max(0, (windowHeight * 0.7 - rect.top) / cardHeight));
            const activeIndex = Math.min(items.length - 1, Math.floor(progress * items.length));

            items.forEach((item, idx) => {
                if (idx === activeIndex) {
                    item.classList.add('active');
                    const fillPercent = Math.min(100, Math.max(0, ((progress * items.length) - idx) * 100));
                    item.style.setProperty('--lyric-fill-percent', `${fillPercent}%`);
                } else if (idx < activeIndex) {
                    item.classList.remove('active');
                    item.style.setProperty('--lyric-fill-percent', '100%');
                } else {
                    item.classList.remove('active');
                    item.style.setProperty('--lyric-fill-percent', '0%');
                }
            });
        }
    }, { passive: true });
}

function initScrollAudioWaveCanvas() {
    const canvas = document.getElementById('scroll-audio-canvas');
    if (!canvas) return;

    const ctx = canvas.getContext('2d');

    function resizeCanvas() {
        canvas.width = canvas.parentElement.offsetWidth || 400;
        canvas.height = canvas.parentElement.offsetHeight || 570;
    }

    resizeCanvas();
    window.addEventListener('resize', resizeCanvas);

    let phase = 0;

    // Shared wave renderer: used by the animation loop and the
    // reduced-motion static frame
    function renderWaves() {
        const primaryColor = getComputedStyle(document.documentElement).getPropertyValue('--primary').trim() || '#A78BFA';

        const baseAmplitude = 18 + Math.min(40, scrollVelocity * 1.5);
        const baseFrequency = 0.015 + Math.min(0.02, scrollVelocity * 0.001);

        for (let waveIdx = 0; waveIdx < 3; waveIdx++) {
            ctx.beginPath();
            ctx.strokeStyle = primaryColor;
            ctx.globalAlpha = 0.3 / (waveIdx + 1);
            ctx.lineWidth = 3 - waveIdx;

            const waveAmp = baseAmplitude * (1 - waveIdx * 0.25);
            const waveFreq = baseFrequency * (1 + waveIdx * 0.3);
            const centerY = canvas.height / 2 + (waveIdx * 15 - 15);

            for (let x = 0; x < canvas.width; x += 5) {
                const y = centerY + Math.sin(x * waveFreq + phase + waveIdx) * waveAmp;
                if (x === 0) ctx.moveTo(x, y);
                else ctx.lineTo(x, y);
            }
            ctx.stroke();
        }
    }

    function drawWave(now) {
        // Skip work when the hero canvas is scrolled out of view; the
        // IntersectionObserver restarts the loop when it returns.
        if (!heroVisible) return;
        // Cap to ~60fps without busy-waiting: skip frames arriving too early
        if (now !== undefined && now - lastFrameTime < 12) {
            requestAnimationFrame(drawWave);
            return;
        }
        lastFrameTime = now;

        ctx.clearRect(0, 0, canvas.width, canvas.height);

        const currentScrollY = window.scrollY;
        scrollVelocity = Math.abs(currentScrollY - lastScrollY);
        lastScrollY = currentScrollY;

        phase += 0.03 + Math.min(0.05, scrollVelocity * 0.002);

        renderWaves();

        requestAnimationFrame(drawWave);
    }

    if (prefersReducedMotion) {
        // Draw a single static frame instead of running the animation loop
        scrollVelocity = 0;
        ctx.clearRect(0, 0, canvas.width, canvas.height);
        renderWaves();
        return;
    }

    // Pause the animation loop while the hero is off-screen so the page
    // doesn't burn battery on an invisible effect.
    let heroVisible = true;
    if ('IntersectionObserver' in window) {
        heroVisible = false;
        new IntersectionObserver((entries) => {
            const wasVisible = heroVisible;
            heroVisible = entries[0].isIntersecting;
            if (heroVisible && !wasVisible) {
                lastFrameTime = performance.now();
                requestAnimationFrame(drawWave);
            }
        }).observe(canvas);
    }

    let lastFrameTime = 0;
    drawWave();
}

function initScrollAnimations() {
    const observerOptions = {
        threshold: 0.15,
        rootMargin: '0px 0px -50px 0px'
    };

    const observer = new IntersectionObserver((entries) => {
        entries.forEach(entry => {
            if (entry.isIntersecting) {
                entry.target.classList.add('active');
            }
        });
    }, observerOptions);

    document.querySelectorAll('.reveal').forEach(el => observer.observe(el));

    // Navbar Scroll Blur Effect
    const navbar = document.getElementById('navbar');
    if (navbar) {
        syncNavbarOffset();
        window.addEventListener('resize', syncNavbarOffset, { passive: true });
        window.addEventListener('scroll', () => {
            syncNavbarOffset();
            if (window.scrollY > 40) {
                navbar.classList.add('scrolled');
            } else {
                navbar.classList.remove('scrolled');
            }
        }, { passive: true });
    }

    // Initialize all scroll-driven interactive components
    initScrollProgressBar();
    initHeroPhoneTiltOnScroll();
    initScrollThemeMorphing();
    initLyricKaraokeScrollDemo();
    initScrollAudioWaveCanvas();
}

// Filter screenshots gallery
function filterGallery(category, btnEl) {
    document.querySelectorAll('.gallery-tab').forEach(t => t.classList.remove('active'));
    if (btnEl) btnEl.classList.add('active');

    const cards = document.querySelectorAll('.screenshot-card');
    cards.forEach(card => {
        const cardCat = card.getAttribute('data-category');
        if (category === 'all' || cardCat === category) {
            card.style.display = 'block';
            card.classList.add('animate-fade-in');
        } else {
            card.style.display = 'none';
        }
    });
}

// DOM Ready Initialization
document.addEventListener('DOMContentLoaded', () => {
    applyRelease();
    refreshReleaseFromGitHub();
    initStarCount();
    initAnnouncementBanner();
    initThemeToggle();
    initThemeSandbox();
    initNavMenu();
    syncThemeColorMeta();
    initEqualizer();
    initScrollAnimations();

    // ESC key closes lightbox
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') closeLightbox();
    });

    // Keyboard access for screenshot cards (Enter / Space activates)
    document.querySelectorAll('.screenshot-card').forEach(card => {
        card.setAttribute('tabindex', '0');
        card.setAttribute('role', 'button');
        card.addEventListener('keydown', (e) => {
            if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                card.click();
            }
        });
    });

    // Accessibility: lightbox img is a focus target while modal is open
    const lightboxImg = document.getElementById('lightbox-img');
    if (lightboxImg) lightboxImg.setAttribute('tabindex', '-1');
});
