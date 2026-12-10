/*
 * Checks hls_secure.js without nginx: the shared test vectors (the Java side checks the same file),
 * tampering, path rules and playlist rewriting. Run from deploy/hls-nginx:
 *
 *   docker run --rm -v "$PWD:/w" -w /w nginx:1.29.8-alpine njs -n QuickJS -m -p /w/njs test/selftest.js
 */
import fs from 'fs';
import hls from 'hls_secure.js';

let failures = 0;
function check(name, condition) {
    if (!condition) {
        failures++;
        console.log('FAIL ' + name);
    }
}

const data = JSON.parse(fs.readFileSync('test-vectors.json', 'utf8'));
const key = await hls.aesKey(Buffer.from(data.key, 'base64'));

for (const v of data.vectors) {
    const nonce = new Uint8Array(Buffer.from(v.nonce, 'hex'));
    const sealed = await hls.seal(key, v.route, v.claims, nonce);
    check('seal ' + v.route.type, sealed === v.token);
    const opened = await hls.open(key, v.route, v.token);
    check('open ' + v.route.type, opened && opened.exp === v.claims.exp && opened.ip === v.claims.ip && opened.path === v.claims.path);
    check('lower case is read too ' + v.route.type, (await hls.open(key, v.route, v.token.toLowerCase())) !== null);

    const flipped = v.token.substring(0, 30) + (v.token[30] === 'A' ? 'B' : 'A') + v.token.substring(31);
    check('a flipped character is refused', (await hls.open(key, v.route, flipped)) === null);
    check('another content id is refused', (await hls.open(key, Object.assign({}, v.route, { contentId: 'other' }), v.token)) === null);
    const otherType = v.route.type === 'key' ? 'segment' : 'key';
    check('another type is refused', (await hls.open(key, Object.assign({}, v.route, { type: otherType }), v.token)) === null);
    check('a truncated token is refused', (await hls.open(key, v.route, v.token.substring(0, 40))) === null);
    check('not base32 is refused', (await hls.open(key, v.route, v.token.replace(/.$/, 'U'))) === null);
}
const otherKey = await hls.aesKey(new Uint8Array(32));
check('another key is refused', (await hls.open(otherKey, data.vectors[0].route, data.vectors[0].token)) === null);

// paths
check('relative resolves', hls.resolve('a/hls/master.m3u8', 'video/720p/playlist.m3u8') === 'a/hls/video/720p/playlist.m3u8');
check('.. inside the root resolves', hls.resolve('a/hls/video/720p/playlist.m3u8', '../../keys/x') === 'a/hls/keys/x');
check('.. out of the root is refused', hls.resolve('master.m3u8', '../x.m4s') === null);
check('absolute URLs are refused', hls.resolve('a/master.m3u8', 'https://evil.example/x.m4s') === null);
check('root paths are refused', hls.resolve('a/master.m3u8', '/etc/passwd') === null);
check('hidden files are refused', hls.resolve('a/master.m3u8', '.master.m3u8.lock') === null);
check('a segment may be m4s', hls.allowed('segment', 'a/video/720p/segment_00001.m4s'));
check('a segment may not be a playlist', !hls.allowed('segment', 'a/master.m3u8'));
check('init is mp4 only', !hls.allowed('init', 'a/video/720p/segment_00001.m4s'));
check('a ? in a path is refused', !hls.allowed('segment', 'movies/What If?/hls/video/720p/segment_00000.m4s'));
check('a key is a kid', hls.allowed('key', '7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e') && !hls.allowed('key', '../../etc/passwd'));

// rewriting
const issued = [];
const issue = async (type, path) => {
    if (path === null) {
        throw new Error('unservable');
    }
    issued.push(type + ':' + path);
    return '/movie/3234/' + type + '/T' + issued.length;
};
const master = [
    '#EXTM3U',
    '#EXT-X-VERSION:7',
    '#EXT-X-SESSION-KEY:METHOD=AES-128,URI="metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e"',
    '#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Italiano",LANGUAGE="it",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="audio/it/playlist.m3u8"',
    '#EXT-X-STREAM-INF:BANDWIDTH=1000000,AUDIO="audio"',
    'video/720p/playlist.m3u8',
    '',
].join('\n');
const rewritten = await hls.rewrite(master, 'movies/Heat (1995)/hls/master.m3u8', issue);
check('master: no path is left', !/m3u8"|\.m3u8\n|metopsis-key/.test(rewritten));
check('master: what was issued', JSON.stringify(issued) === JSON.stringify([
    'key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e',
    'playlist:movies/Heat (1995)/hls/audio/it/playlist.m3u8',
    'playlist:movies/Heat (1995)/hls/video/720p/playlist.m3u8',
]));
check('master: other attributes are kept', rewritten.includes('NAME="Italiano",LANGUAGE="it"') && rewritten.includes('#EXT-X-STREAM-INF:BANDWIDTH=1000000,AUDIO="audio"\n/movie/3234/playlist/T3'));

issued.length = 0;
const media = [
    '#EXTM3U',
    '#EXT-X-MAP:URI="init.mp4"',
    '#EXT-X-KEY:METHOD=AES-128,URI="metopsis-key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e"',
    '#EXTINF:6.000000,',
    'segment_00000.m4s',
    '#EXT-X-ENDLIST',
].join('\n');
const media2 = await hls.rewrite(media, 'm/hls/video/720p/playlist.m3u8', issue);
check('media: types', JSON.stringify(issued) === JSON.stringify([
    'init:m/hls/video/720p/init.mp4', 'key:7d0c1f0e-2b8a-4c55-9a0e-1f0f2b3c4d5e', 'segment:m/hls/video/720p/segment_00000.m4s',
]));
check('media: tags are kept', media2.includes('#EXTINF:6.000000,\n/movie/3234/segment/T3\n#EXT-X-ENDLIST'));

let refused = false;
try {
    await hls.rewrite('#EXTM3U\n#EXTINF:6,\nhttps://cdn.example/x.ts', 'm/playlist.m3u8', issue);
} catch (e) {
    refused = true;
}
check('a playlist with an absolute URI is refused whole', refused);
refused = false;
try {
    await hls.rewrite('#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI="https://keys.example/k"', 'm/playlist.m3u8', issue);
} catch (e) {
    refused = true;
}
check('a key Metopsis does not manage is refused', refused);

if (failures > 0) {
    console.log(failures + ' failed');
    throw new Error('selftest failed');
}
console.log('selftest: all passed');
