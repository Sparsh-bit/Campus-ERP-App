import assert from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import { test } from 'node:test';
const path = name => new URL('../' + name, import.meta.url);
const read = name => readFileSync(path(name), 'utf8');
const base = 'frontend/public/campus/';
const manifest = JSON.parse(read(base + 'app.webmanifest'));
const launcher = read(base + 'index.html');
test('The installed app starts at the bundled mobile launcher', () => {
    assert.equal(manifest.display, 'standalone');
    assert.equal(manifest.start_url, '/campus/index.html');
    for (const size of [180, 192, 512]) {
        const file = readFileSync(path(base + 'icon-' + size + '.png'));
        assert.equal(file.readUInt32BE(16), size);
        assert.equal(file.readUInt32BE(20), size);
    }
});
test('All four school entry points, recovery, fees, signup and provider access resolve', () => {
    const links = new Set([...launcher.matchAll(/href="(\/[^"]+)"/g)].map(m => m[1]));
    for (const role of ['family', 'staff', 'office', 'gate']) assert.ok(links.has('/login?portal=' + role));
    for (const dest of ['/pay', '/forgot-password', '/signup', '/provider/login']) assert.ok(links.has(dest));
    for (const dest of [...links, ...manifest.shortcuts.map(s => s.url)]) {
        const url = new URL(dest, 'https://campus.concilio.solutions');
        assert.equal(url.origin, 'https://campus.concilio.solutions');
        if (existsSync(path('frontend/src/app'))) assert.ok(existsSync(path('frontend/src/app' + url.pathname + '/page.tsx')), dest);
    }
});
test('The default Android build uses the canonical HTTPS site and disables backups', () => {
    const activity = read('mobile/android/src/solutions/concilio/campus/CampusActivity.java');
    assert.ok(activity.includes('SITE = "https://campus.concilio.solutions"'));
    const xml = read('mobile/android/AndroidManifest.xml');
    assert.ok(xml.includes('android:allowBackup="false"'));
    assert.ok(xml.includes('android:usesCleartextTraffic="false"'));
});
