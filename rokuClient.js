globalThis.rokuClient = (() => {
    const bridge = window.RokuBridge;
    const tauri = window.__TAURI__;
    const tauriInvoke = tauri?.invoke?.bind(tauri)
        ?? tauri?.core?.invoke?.bind(tauri.core)
        ?? tauri?.tauri?.invoke?.bind(tauri.tauri);
    const usesNativeBridge = typeof bridge?.postMessage === 'function';
    const usesViteProxy = Boolean(document.querySelector('meta[name="roku-vite-proxy"]'));
    const pending = new Map();
    let nextId = 0;

    if (usesNativeBridge) {
        bridge.onmessage = ({ data }) => {
            let reply;
            try {
                reply = JSON.parse(data);
            } catch {
                return;
            }
            const request = pending.get(reply?.id);
            if (!request) return;

            pending.delete(reply.id);
            clearTimeout(request.timeout);
            if (reply.ok === true && typeof reply.result === 'string') {
                request.resolve(reply.result);
            } else {
                request.reject(new Error(reply.error || 'The Android bridge returned an invalid reply.'));
            }
        };
    }

    function requestAndroid(command, params) {
        const id = String(++nextId);
        return new Promise((resolve, reject) => {
            const timeout = setTimeout(() => {
                pending.delete(id);
                reject(new Error('The Android bridge timed out.'));
            }, 12000);
            pending.set(id, { resolve, reject, timeout });

            try {
                bridge.postMessage(JSON.stringify({ id, command, ...params }));
            } catch (error) {
                clearTimeout(timeout);
                pending.delete(id);
                reject(error);
            }
        });
    }

    async function requestManaged(endpoint, method) {
        const status = method === 'GET' && endpoint === '/query/media-player';
        const keypress = method === 'POST' && /^\/keypress\/([A-Za-z]+)$/.exec(endpoint);
        const launch = method === 'POST' && /^\/launch\/(\d{1,10})(?:\?(.*))?$/.exec(endpoint);
        if (!status && !keypress && !launch) {
            throw new Error('This remote supports button presses, shortcuts and playback status.');
        }
        if (usesNativeBridge) {
            if (status) return requestAndroid('getStatus');
            if (keypress) return requestAndroid('keypress', { key: keypress[1] });
            const params = new URLSearchParams(launch[2]);
            try {
                return await requestAndroid('launch', {
                    appId: launch[1],
                    contentId: params.get('contentId') ?? '',
                    mediaType: params.get('mediaType') ?? ''
                });
            } catch (error) {
                // Apps built before shortcuts reject the command.
                if (error.message === 'Unsupported Roku command or key.') {
                    throw new Error('Update the Troku app to use shortcuts.');
                }
                throw error;
            }
        }

        const response = await fetch('/__roku' + endpoint, {
            method,
            headers: { 'X-Roku-Client': '1' },
            cache: 'no-store',
            signal: AbortSignal.timeout(5000)
        });
        if (response.status === 503) throw new Error(await response.text());
        if (!response.ok) throw new Error(`Roku proxy returned HTTP ${response.status}.`);
        return response.text();
    }

    // Opens the Android app's own Roku picker.
    async function chooseRoku() {
        try {
            await requestAndroid('chooseRoku');
        } catch (error) {
            if (error.message === 'Unsupported Roku command or key.') {
                throw new Error('Use Roku IP in the toolbar, or install the newer Troku app.');
            }
            throw error;
        }
    }

    // A plain browser tab can send commands straight to the Roku, but the Roku sends no CORS headers,
    // so the replies can't be read. Chrome asks for local network access the first time.
    const usesBrowser = !usesNativeBridge && !usesViteProxy && !tauriInvoke && /^https?:$/.test(location.protocol);
    const BROWSER_IP_KEY = 'troku_browser_roku_ip';
    const getBrowserIp = () => localStorage.getItem(BROWSER_IP_KEY) ?? '';

    async function localNetworkPermission() {
        for (const name of ['local-network', 'local-network-access']) {
            try {
                return (await navigator.permissions.query({ name })).state;
            } catch { /* this browser doesn't know that name */ }
        }
        return 'unknown';
    }

    async function fetchBrowser(ip, endpoint, method) {
        const waiting = await localNetworkPermission() === 'prompt';
        try {
            await fetch(`http://${ip}:8060${endpoint}`, {
                method,
                mode: 'no-cors',
                cache: 'no-store',
                credentials: 'omit',
                referrerPolicy: 'no-referrer',
                // Leave time to answer Chrome's permission question.
                signal: AbortSignal.timeout(waiting ? 60000 : 5000)
            });
        } catch (error) {
            console.warn('Direct Roku request failed:', error);
            if (await localNetworkPermission() === 'denied') {
                if (/(Claude|Electron)\//.test(navigator.userAgent)) {
                    throw new Error('This built-in browser blocks local devices. Open this page in regular Chrome.');
                }
                throw new Error('Chrome is blocking this. Allow local network access in the site settings, next to the address bar.');
            }
            throw new Error('Could not reach the Roku. Check its address and Wi-Fi, and use Chrome or Edge.');
        }
    }

    // Checks that the Roku answers, then remembers it for this browser.
    async function connectBrowser(value) {
        const ip = String(value).trim();
        if (!/^(?:10\.\d{1,3}|192\.168|172\.(?:1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}$/.test(ip)) {
            throw new Error('Enter an address like 192.168.1.100.');
        }
        await fetchBrowser(ip, '/query/device-info', 'GET');
        localStorage.setItem(BROWSER_IP_KEY, ip);
    }

    async function requestBrowser(endpoint, method) {
        if (method !== 'POST') throw new Error('A browser cannot read from the Roku.');
        const ip = getBrowserIp();
        if (!ip) throw new Error("Hold Parents, then enter your Roku's address.");
        await fetchBrowser(ip, endpoint, method);
        return '';
    }

    const xhrSupported = typeof XMLHttpRequest !== 'undefined';

    function buildUrl(ip, endpoint) {
        const trimmed = (ip || '').trim();
        if (!trimmed) {
            throw new Error('Missing Roku IP address.');
        }

        const protocolMatch = trimmed.match(/^(https?:\/\/)/i);
        const protocol = protocolMatch ? protocolMatch[1].toLowerCase() : 'http://';
        const remainder = protocolMatch ? trimmed.slice(protocolMatch[1].length) : trimmed;

        const [hostPortRaw] = remainder.split('/');
        if (!hostPortRaw) {
            throw new Error('Invalid Roku address. Double-check the IP in settings.');
        }

        const hostPort = hostPortRaw.includes(':') ? hostPortRaw : `${hostPortRaw}:8060`;
        const path = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;

        return `${protocol}${hostPort}${path}`;
    }

    async function request(ip, endpoint, { method = 'GET', body, headers = {}, responseType = 'text' } = {}) {
        const methodUpper = String(method || 'GET').toUpperCase();
        if (usesNativeBridge || usesViteProxy) {
            const result = await requestManaged(endpoint, methodUpper);
            return responseType === 'json' ? JSON.parse(result) : result;
        }

        if (usesBrowser && !ip) return requestBrowser(endpoint, methodUpper);

        const url = buildUrl(ip, endpoint);

        if (tauriInvoke) {
            try {
                if (methodUpper === 'GET') {
                    const raw = await tauriInvoke('roku_get', { url });
                    if (responseType === 'json') {
                        try {
                            return JSON.parse(raw);
                        } catch (error) {
                            throw new Error('Failed to parse Roku JSON response');
                        }
                    }
                    return raw;
                } else {
                    const payload =
                        body === undefined || body === null
                            ? ''
                            : typeof body === 'string'
                                ? body
                                : JSON.stringify(body);
                    await tauriInvoke('roku_post', { url, body: payload });
                    return '';
                }
            } catch (error) {
                console.warn('Tauri Roku command failed, falling back to web transport:', error);
            }
        }

        if (xhrSupported) {
            try {
                const xhr = new XMLHttpRequest();
                xhr.open(method, url, true);
                Object.entries(headers).forEach(([key, value]) => {
                    xhr.setRequestHeader(key, value);
                });

                return await new Promise((resolve, reject) => {
                    xhr.onreadystatechange = () => {
                        if (xhr.readyState === XMLHttpRequest.DONE) {
                            if (xhr.status >= 200 && xhr.status < 300) {
                                resolve(responseType === 'json' ? JSON.parse(xhr.responseText) : xhr.responseText);
                            } else {
                                reject(new Error(`HTTP ${xhr.status}`));
                            }
                        }
                    };
                    xhr.onerror = () => reject(new Error('Network error'));
                    xhr.send(body ?? null);
                });
            } catch (error) {
                console.warn('XHR request failed, falling back to fetch:', error);
            }
        }

        try {
            const fetchOptions = {
                method,
                headers
            };

            if (body !== undefined && body !== null) {
                fetchOptions.body = body;
            }

            const response = await fetch(url, fetchOptions);
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }

            if (responseType === 'json') {
                return await response.json();
            }

            return await response.text();
        } catch (error) {
            if (error instanceof TypeError || error.message.includes('Failed to fetch')) {
                throw new Error('Direct Roku requests were blocked. Build and run with the Tauri shell to avoid browser CORS limits.');
            }
            throw error;
        }
    }

    async function requestXml(ip, endpoint) {
        const xmlText = await request(ip, endpoint, { responseType: 'text' });
        const parser = new DOMParser();
        return parser.parseFromString(xmlText, 'text/xml');
    }

    return {
        request,
        requestXml,
        chooseRoku,
        tauriInvoke,
        usesNativeBridge,
        usesViteProxy,
        usesBrowser,
        getBrowserIp,
        connectBrowser,
        usesManagedTarget: usesNativeBridge || usesViteProxy,
        hasPlugin: () => Boolean(tauriInvoke)
    };
})();

