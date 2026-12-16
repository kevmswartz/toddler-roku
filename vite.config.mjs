import { defineConfig, loadEnv } from 'vite';
import { readFileSync, readdirSync } from 'node:fs';
import androidReleaseUrl from './scripts/android-release.cjs';

// The phone app's version, so pages can tell an older installed app that a new one is out.
function androidVersion() {
    const gradle = readFileSync('android/app/build.gradle.kts', 'utf8');
    const code = Number(/versionCode = (\d+)/.exec(gradle)?.[1]);
    const name = /versionName = "([^"]+)"/.exec(gradle)?.[1];
    if (!code || !name) throw new Error('Could not read the app version from android/app/build.gradle.kts.');
    return { code, name };
}

export default defineConfig(({ mode, command }) => {
    const { ANDROID_RELEASE_REPO } = loadEnv(mode, process.cwd(), '');

    const buildId = command === 'build' ? Date.now().toString(36) : 'dev';

    return {
        define: {
            __BUILD_ID__: JSON.stringify(buildId),
            __APK_URL__: JSON.stringify(androidReleaseUrl(ANDROID_RELEASE_REPO))
        },
        build: { rollupOptions: { input: ['index.html', 'admin.html'] } },
        plugins: [{
            // Open copies of the app compare this with their own build and reload when it changes.
            name: 'troku-version',
            generateBundle() {
                this.emitFile({ type: 'asset', fileName: 'version.json', source: JSON.stringify({ build: buildId, app: androidVersion() }) });
            }
        }, {
            // The service worker keeps every file of this build on the phone.
            name: 'troku-offline',
            generateBundle: {
                order: 'post',
                handler(_options, bundle) {
                    const files = [...Object.keys(bundle).filter(name => name.startsWith('assets/')), ...readdirSync('public')];
                    const source = readFileSync('src/sw.js', 'utf8').replace('__BUILD__', buildId)
                        .replace('__FILES__', JSON.stringify(files.map(name => `/${name}`)));
                    this.emitFile({ type: 'asset', fileName: 'sw.js', source });
                }
            }
        }, {
            name: 'troku-apk-download',
            transformIndexHtml(html) {
                const url = androidReleaseUrl(ANDROID_RELEASE_REPO);
                return html.replace('name="troku-apk-url" content=""', `name="troku-apk-url" content="${url}"`);
            }
        }, {
            name: 'troku-admin-route',
            apply: 'serve',
            configureServer(server) {
                // Cloudflare serves admin.html at /admin.
                server.middlewares.use((request, _response, next) => {
                    if (request.url === '/admin') request.url = '/admin.html';
                    next();
                });
            }
        }],
        server: {
            host: '127.0.0.1',
            proxy: { '/api/': 'http://127.0.0.1:8787' }
        }
    };
});
