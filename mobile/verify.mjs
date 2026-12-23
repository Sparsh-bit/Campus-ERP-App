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
test('Messages: the app only accepts a secure feed, a path on our site, and stops when refused', () => {
    const activity = read('mobile/android/src/solutions/concilio/campus/CampusActivity.java');
    const messages = read('mobile/android/src/solutions/concilio/campus/Messages.java');
    const xml = read('mobile/android/AndroidManifest.xml');
    assert.ok(activity.includes('if (!Messages.FEED.equals(url)) return;') && activity.includes('path.matches("/[a-z][a-z/-]*")'));
    assert.ok(messages.includes('FEED = "https://educare-production-e1eb.up.railway.app/api/notification-feed"'));
    assert.ok(messages.includes('new URL(FEED + "?after="'));
    assert.ok(xml.includes('android:targetSdkVersion="36"'));
    assert.ok(activity.includes('registerOnBackInvokedCallback'));
    assert.ok(messages.includes('status == 401') && messages.includes('setInstanceFollowRedirects(false)'));
    assert.match(xml, /android:name="\.Messages" android:exported="false"\s+android:permission="android\.permission\.BIND_JOB_SERVICE"/);
    for (const p of ['POST_NOTIFICATIONS', 'RECEIVE_BOOT_COMPLETED', 'ACCESS_NETWORK_STATE']) assert.ok(xml.includes('android.permission.' + p));
    // Every page the server links a message to must be one the app will open.
    if (!existsSync(path('backend/src/services/portalNotifications.ts'))) return;
    const service = read('backend/src/services/portalNotifications.ts');
    for (const [, path] of service.matchAll(/'(\/[a-z/]*notices)'/g)) assert.match(path, /^\/[a-z][a-z/-]*$/);
});
test('Paying: the app opens only our own payment page, in the browser', () => {
    const activity = read('mobile/android/src/solutions/concilio/campus/CampusActivity.java');
    const allowed = new RegExp('^' + activity.match(/path\.matches\("(\/pay[^"]+)"\)/)[1] + '$');
    assert.match('/pay/ABC-1#key=eyJh.eyJz.a_-9', allowed);
    for (const bad of ['//evil.example/pay/A#key=a', '/pay/A#key=a&x=https://evil.example', '/login', '/pay/../login#key=a']) assert.doesNotMatch(bad, allowed);
    if (existsSync(path('backend/src/routes/parent.ts'))) assert.ok(read('backend/src/routes/parent.ts').includes('path: `/pay/${'));
});

test('Privacy and account deletion are reachable without portal credentials', () => {
    assert.match(launcher, /href="\/privacy"/);
    assert.match(launcher, /Request account deletion/);
    const contact = 'mailto:team@concilio.solutions?subject=Concilio%20Campus%20account%20deletion';
    assert.ok(launcher.includes(contact));
    if (!existsSync(path('frontend/src/app'))) return;
    assert.ok(read('frontend/src/app/privacy/account-deletion/page.tsx').includes(contact));
    assert.ok(read('frontend/src/app/privacy/page.tsx').includes('/privacy/account-deletion'));
});

test('Production release requires signing inputs and an Android 36 bundle', () => {
    const script = read('mobile/android/build.sh');
    for (const word of ['CAMPUS_KEYSTORE:?', 'CAMPUS_PASS_FILE:?', 'CAMPUS_ALIAS:?', 'android-36/android.jar', '--proto-format', 'build-bundle', 'jarsigner -verify', 'validate --bundle']) assert.ok(script.includes(word));
    assert.doesNotMatch(script, /CAMPUS_STORE_PASS=android/);
});
