import { defineConfig, loadEnv } from 'vite';
import tailwindcss from 'tailwindcss';
import androidReleaseUrl from './scripts/android-release.cjs';

export default defineConfig(({ mode, command }) => {
    const { ROKU_IP, ROKU_ANDROID_RELEASE_REPO } = loadEnv(mode, process.cwd(), '');
    if (command === 'serve' && ROKU_IP && !/^(?:(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(?:25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$/.test(ROKU_IP)) {
        throw new Error('ROKU_IP must be a valid IPv4 address.');
    }

    const buildId = command === 'build' ? Date.now().toString(36) : 'dev';

    return {
        define: { __BUILD_ID__: JSON.stringify(buildId) },
        build: { rollupOptions: { input: ['index.html', 'admin.html'] } },
        css: { postcss: { plugins: [tailwindcss()] } },
        plugins: [{
            // Open copies of the app compare this with their own build and reload when it changes.
            name: 'troku-version',
            generateBundle() {
                this.emitFile({ type: 'asset', fileName: 'version.json', source: JSON.stringify({ build: buildId }) });
            }
        }, {
            name: 'troku-apk-download',
            transformIndexHtml(html) {
                const url = androidReleaseUrl(ROKU_ANDROID_RELEASE_REPO);
                return html.replace('name="troku-apk-url" content=""', `name="troku-apk-url" content="${url}"`);
            }
        }, {
            name: 'roku-desktop-development',
            apply: 'serve',
            transformIndexHtml(html) {
                return html
                    .replace('<head>', '<head><meta name="roku-vite-proxy">')
                    .replace('data-troku-return hidden', '')
                    .replace('href="tailwind.css"', 'href="/styles/tailwind.css"');
            },
            configureServer(server) {
                // Cloudflare serves admin.html at /admin.
                server.middlewares.use((request, _response, next) => {
                    if (request.url === '/admin') request.url = '/admin.html';
                    next();
                });
                if (ROKU_IP) return;
                server.middlewares.use('/__roku', (_request, response) => {
                    response.writeHead(503, { 'Content-Type': 'text/plain' });
                    response.end('Set ROKU_IP in .env.local and restart Vite.');
                });
            }
        }],
        server: {
            host: '127.0.0.1',
            proxy: {
                '/api/': 'http://127.0.0.1:8787',
                ...(ROKU_IP && { '/__roku/': {
                    target: `http://${ROKU_IP}:8060`,
                    changeOrigin: true,
                    proxyTimeout: 4000,
                    rewrite: path => path.slice('/__roku'.length),
                    bypass(request, response) {
                        const status = request.method === 'GET' && request.url === '/__roku/query/media-player';
                        const keypress = request.method === 'POST' && /^\/__roku\/keypress\/(Home|Rev|Fwd|Play|Select|Left|Right|Down|Up|Back|InstantReplay|Info|Backspace|Search|Enter|VolumeDown|VolumeMute|VolumeUp|PowerOff|ChannelUp|ChannelDown)$/.test(request.url);
                        const launch = request.method === 'POST' && /^\/__roku\/launch\/\d{1,10}(\?contentId=[^&]{1,600}(&mediaType=[A-Za-z]{1,20})?)?$/.test(request.url);
                        if (request.headers['x-roku-client'] === '1' && (status || keypress || launch)) return;
                        response.writeHead(403).end();
                        return false;
                    }
                } })
            }
        }
    };
});
