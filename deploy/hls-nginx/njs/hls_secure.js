/*
 * Metopsis secure HLS delivery for nginx (njs 0.9).
 *
 * Every URL is  /<prefix>/<contentId>/<type>/<TOKEN>  with type one of master, playlist, init,
 * segment, key. The token is AES-256-GCM over the file's path (relative to the media root) and an
 * expiry, so no folder or file name is ever visible, and it is bound to its URL (prefix, content
 * id and type are the associated data): a segment token is not a key token, a token of content
 * 3234 is not one of 3235.
 *
 * Metopsis seals the master token. This module opens it, reads the playlist from disk and replaces
 * every URI in it with a token of its own (same expiry, same client binding), so the whole tree is
 * reachable from the master link and nothing else is.
 *
 *   token     = base32(nonce[12] || ciphertext || tag[16])          Crockford, upper case
 *   plaintext = 0x01 | exp (uint32, big-endian) | ipLength (uint8) | ip (ASCII) | path (UTF-8)
 *   aad       = "<prefix>/<contentId>/<type>"
 *
 * The same format is implemented in Java (PlaybackTokens); deploy/hls-nginx/test-vectors.json
 * keeps the two identical.
 */
import fs from 'fs';

const VERSION = 1;
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const KID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const KEY_SCHEME = 'metopsis-key:';
const EXTENSIONS = {
    master: ['m3u8'],
    playlist: ['m3u8'],
    init: ['mp4'],
    segment: ['m4s', 'ts', 'vtt'],
};
const MEDIA_ROOT = '/media/';
const PLAYLIST_TYPE = 'application/vnd.apple.mpegurl';

// ---- base32 (Crockford) -------------------------------------------------------------------------

function base32Encode(bytes) {
    let out = '';
    let buffer = 0;
    let bits = 0;
    for (let i = 0; i < bytes.length; i++) {
        buffer = (buffer << 8) | bytes[i];
        bits += 8;
        while (bits >= 5) {
            out += ALPHABET[(buffer >>> (bits - 5)) & 31];
            bits -= 5;
        }
        buffer &= (1 << bits) - 1;
    }
    if (bits > 0) {
        out += ALPHABET[(buffer << (5 - bits)) & 31];
    }
    return out;
}

function base32Decode(text) {
    const out = [];
    let buffer = 0;
    let bits = 0;
    for (let i = 0; i < text.length; i++) {
        const v = ALPHABET.indexOf(text[i].toUpperCase());
        if (v < 0) {
            return null;
        }
        buffer = (buffer << 5) | v;
        bits += 5;
        if (bits >= 8) {
            out.push((buffer >>> (bits - 8)) & 255);
            bits -= 8;
        }
        buffer &= (1 << bits) - 1;
    }
    return new Uint8Array(out);
}

// ---- tokens -------------------------------------------------------------------------------------

function secret() {
    const value = process.env.HLS_TOKEN_KEY;
    const bytes = value ? Buffer.from(value, 'base64') : null;
    if (!bytes || bytes.length !== 32) {
        throw new Error('HLS_TOKEN_KEY must be 32 bytes, base64');
    }
    return bytes;
}

async function aesKey(raw) {
    return crypto.subtle.importKey('raw', raw || secret(), { name: 'AES-GCM' }, false, ['encrypt', 'decrypt']);
}

function aad(prefix, contentId, type) {
    return new TextEncoder().encode(prefix + '/' + contentId + '/' + type);
}

/** Seals a token; {@code nonce} only for test vectors (12 random bytes otherwise). */
async function seal(key, route, claims, nonce) {
    const path = new TextEncoder().encode(claims.path);
    const ip = new TextEncoder().encode(claims.ip || '');
    const plain = new Uint8Array(6 + ip.length + path.length);
    plain[0] = VERSION;
    plain[1] = (claims.exp >>> 24) & 255;
    plain[2] = (claims.exp >>> 16) & 255;
    plain[3] = (claims.exp >>> 8) & 255;
    plain[4] = claims.exp & 255;
    plain[5] = ip.length;
    plain.set(ip, 6);
    plain.set(path, 6 + ip.length);
    const iv = nonce || crypto.getRandomValues(new Uint8Array(12));
    const params = { name: 'AES-GCM', iv: iv, additionalData: aad(route.prefix, route.contentId, route.type) };
    const encrypted = await crypto.subtle.encrypt(params, key, plain);
    const sealed = new Uint8Array(encrypted);
    const token = new Uint8Array(12 + sealed.length);
    token.set(iv, 0);
    token.set(sealed, 12);
    return base32Encode(token);
}

/** The claims of a token, or null when it is not a token of this route under this key. */
async function open(key, route, token) {
    const bytes = base32Decode(token);
    if (!bytes || bytes.length < 12 + 16 + 6) {
        return null;
    }
    const params = { name: 'AES-GCM', iv: bytes.slice(0, 12), additionalData: aad(route.prefix, route.contentId, route.type) };
    let decrypted;
    try {
        decrypted = await crypto.subtle.decrypt(params, key, bytes.slice(12));
    } catch (e) {
        return null;
    }
    const plain = new Uint8Array(decrypted);
    if (plain.length < 6 || plain[0] !== VERSION || 6 + plain[5] > plain.length) {
        return null;
    }
    const exp = ((plain[1] << 24) >>> 0) + (plain[2] << 16) + (plain[3] << 8) + plain[4];
    const decoder = new TextDecoder();
    return {
        exp: exp,
        ip: decoder.decode(plain.slice(6, 6 + plain[5])),
        path: decoder.decode(plain.slice(6 + plain[5])),
    };
}

// ---- paths --------------------------------------------------------------------------------------

/**
 * {@code reference} resolved against the folder of {@code base} (both relative to the media root),
 * or null when it leaves the root, is absolute, or has a hidden segment.
 */
function resolve(base, reference) {
    if (/^[a-z][a-z0-9+.-]*:/i.test(reference) || reference.startsWith('/') || reference.includes('\\')) {
        return null;
    }
    const parts = base.split('/').slice(0, -1);
    for (const part of reference.split(/[?#]/)[0].split('/')) {
        if (part === '..') {
            if (parts.length === 0) {
                return null;
            }
            parts.pop();
        } else if (part !== '.' && part !== '') {
            parts.push(part);
        }
    }
    return safePath(parts.join('/')) ? parts.join('/') : null;
}

function safePath(path) {
    // '?' would split the internal redirect into a path and arguments
    if (!path || path.startsWith('/') || path.includes('\\') || path.includes('\0') || path.includes('?')) {
        return false;
    }
    return path.split('/').every(p => p.length > 0 && !p.startsWith('.'));
}

/** Whether the claims may be served as {@code type}. */
function allowed(type, path) {
    if (type === 'key') {
        return KID.test(path);
    }
    const dot = path.lastIndexOf('.');
    return safePath(path) && dot > 0 && EXTENSIONS[type].indexOf(path.substring(dot + 1).toLowerCase()) >= 0;
}

// ---- playlists ----------------------------------------------------------------------------------

/**
 * The playlist at {@code path} with every URI replaced by a token URL. A URI it cannot serve (an
 * absolute URL, a path out of the media root) fails the whole playlist: a player would otherwise
 * get a partial package.
 */
async function rewrite(text, path, issue) {
    const lines = text.split(/\r?\n/);
    const out = [];
    let variantPending = false;
    // njs does not allow await inside call arguments: every awaited value gets its own variable
    for (const line of lines) {
        let rewritten = line;
        if (line.startsWith('#EXT-X-STREAM-INF')) {
            variantPending = true;
        } else if (line.startsWith('#EXT-X-MEDIA:') || line.startsWith('#EXT-X-I-FRAME-STREAM-INF:')) {
            rewritten = await replaceUri(line, 'playlist', uri => resolve(path, uri), issue);
        } else if (line.startsWith('#EXT-X-MAP:')) {
            rewritten = await replaceUri(line, 'init', uri => resolve(path, uri), issue);
        } else if (line.startsWith('#EXT-X-KEY:') || line.startsWith('#EXT-X-SESSION-KEY:')) {
            rewritten = await replaceUri(line, 'key', kidOf, issue);
        } else if (line.length > 0 && !line.startsWith('#')) {
            const type = variantPending ? 'playlist' : 'segment';
            const target = resolve(path, line.trim());
            rewritten = await issue(type, target);
            variantPending = false;
        }
        out.push(rewritten);
    }
    return out.join('\n');
}

async function replaceUri(line, type, target, issue) {
    const match = /URI="([^"]*)"/.exec(line);
    if (!match) {
        return line;
    }
    const resolved = target(match[1]);
    const url = await issue(type, resolved);
    return line.substring(0, match.index) + 'URI="' + url + '"' + line.substring(match.index + match[0].length);
}

function kidOf(uri) {
    if (!uri.startsWith(KEY_SCHEME)) {
        return null;
    }
    const kid = uri.substring(KEY_SCHEME.length);
    return KID.test(kid) ? kid : null;
}

// ---- nginx --------------------------------------------------------------------------------------

function deny(r, status) {
    r.headersOut['Cache-Control'] = 'no-store';
    r.return(status);
}

async function serve(r) {
    if (r.method === 'OPTIONS') {
        r.headersOut['Access-Control-Allow-Methods'] = 'GET, HEAD, OPTIONS';
        r.headersOut['Access-Control-Allow-Headers'] = 'Range';
        r.headersOut['Access-Control-Max-Age'] = '3600';
        r.return(204);
        return;
    }
    if (r.method !== 'GET' && r.method !== 'HEAD') {
        r.return(405);
        return;
    }
    const route = { prefix: r.variables.hls_prefix, contentId: r.variables.hls_cid, type: r.variables.hls_type };
    let key;
    try {
        key = await aesKey();
    } catch (e) {
        r.error('hls: ' + e.message);
        r.return(500);
        return;
    }
    const claims = await open(key, route, r.variables.hls_token);
    const now = Math.floor(Date.now() / 1000);
    if (!claims || claims.exp <= now || (claims.ip && claims.ip !== r.remoteAddress) || !allowed(route.type, claims.path)) {
        deny(r, 403);
        return;
    }
    if (route.type === 'key') {
        r.internalRedirect('/_keys/' + claims.path + '.key');
        return;
    }
    if (route.type === 'init' || route.type === 'segment') {
        r.internalRedirect('/_media/' + claims.path);
        return;
    }
    let text;
    try {
        text = fs.readFileSync(MEDIA_ROOT + claims.path, 'utf8');
    } catch (e) {
        deny(r, e.code === 'ENOENT' ? 404 : 403);
        return;
    }
    const issue = async (type, path) => {
        if (path === null) {
            throw new Error('unservable URI in ' + claims.path);
        }
        const token = await seal(key, { prefix: route.prefix, contentId: route.contentId, type: type }, { exp: claims.exp, ip: claims.ip, path: path });
        return '/' + route.prefix + '/' + route.contentId + '/' + type + '/' + token;
    };
    let body;
    try {
        body = await rewrite(text, claims.path, issue);
    } catch (e) {
        r.error('hls: ' + e.message);
        deny(r, 403);
        return;
    }
    r.headersOut['Content-Type'] = PLAYLIST_TYPE;
    r.headersOut['Cache-Control'] = 'private, no-cache';
    r.return(200, body);
}

/** The request's Origin when HLS_ALLOWED_ORIGINS lists it (comma-separated, or "*"). */
function corsOrigin(r) {
    const origin = r.headersIn.Origin;
    const allowedOrigins = (process.env.HLS_ALLOWED_ORIGINS || '').split(',').map(o => o.trim()).filter(o => o);
    if (!origin) {
        return '';
    }
    return allowedOrigins.indexOf('*') >= 0 || allowedOrigins.indexOf(origin) >= 0 ? origin : '';
}

export default { serve, corsOrigin, seal, open, aesKey, rewrite, resolve, allowed, base32Encode, base32Decode };
