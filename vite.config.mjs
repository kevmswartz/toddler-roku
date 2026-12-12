import { defineConfig, loadEnv } from 'vite';
import androidReleaseUrl from './scripts/android-release.cjs';

export default defineConfig(({ mode, command }) => {
    const { ANDROID_RELEASE_REPO } = loadEnv(mode, process.cwd(), '');

    const buildId = command === 'build' ? Date.now().toString(36) : 'dev';

    return {
        define: { __BUILD_ID__: JSON.stringify(buildId) },
        build: { rollupOptions: { input: ['index.html', 'admin.html'] } },
        plugins: [{
            // Open copies of the app compare this with their own build and reload when it changes.
            name: 'troku-version',
            generateBundle() {
                this.emitFile({ type: 'asset', fileName: 'version.json', source: JSON.stringify({ build: buildId }) });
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
