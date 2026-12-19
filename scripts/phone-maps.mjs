#!/usr/bin/env node
// Renders the real maps behind the phone screenshots (make phone-maps).
//
//   node scripts/phone-maps.mjs DIR
//
// MapLibre's native renderer does not run on the JVM, so the screenshot tests
// save each map view they show to DIR/<view>.json, named by a hash of the
// view: the route and the rest of RouteMap's model, its colours, the part of
// the map that the search bar and the sheet cover, and light or dark. This
// script draws each view as RouteMap does on the phone, with MapLibre GL JS,
// OpenFreeMap's styles and RouteMap's layers and camera, in headless Chrome at
// the screenshots' size (411 x 891 dp at 2.625 px per dp), into
// DIR/<view>.png, which the tests then draw. Views drawn before are skipped;
// after changing this script, delete DIR to draw them all again.
//
// Needs Node 22 or later, Chrome or Chromium (CHROME overrides the binary) and
// the network: MapLibre GL JS comes from unpkg, the map from OpenFreeMap.

import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import http from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const MAPLIBRE = 'https://unpkg.com/maplibre-gl@5.24.2/dist';
// RouteMap's STYLE_LIGHT, STYLE_DARK and STYLE_MUTED.
const STYLE_LIGHT = 'https://tiles.openfreemap.org/styles/liberty';
const STYLE_DARK = 'https://tiles.openfreemap.org/styles/dark';
const STYLE_MUTED = 'https://tiles.openfreemap.org/styles/positron';
// The screenshots' device: w411dp-h891dp at 420 dpi.
const WIDTH_DP = 411;
const HEIGHT_DP = 891;
const PX_PER_DP = 2.625;
const RENDER_TIMEOUT_MS = 60_000;

// The page that draws one view, a copy of RouteMap's addLayers and camera:
// keep the two in step.
const PAGE = `<!DOCTYPE html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="${MAPLIBRE}/maplibre-gl.css">
<script src="${MAPLIBRE}/maplibre-gl.js"></script>
<style>html, body, #map { margin: 0; width: 100%; height: 100%; }</style>
</head><body><div id="map"></div><script>
// RouteMap's pinBitmap: 64 x 84 px, at the screen's density.
function pin(colour) {
    const width = 64, height = 84, canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const g = canvas.getContext('2d');
    const r = width / 2 - 4, cx = width / 2, cy = r + 4;
    const path = new Path2D();
    path.arc(cx, cy, r, 0, 2 * Math.PI);
    path.moveTo(cx - r * 0.62, cy + r * 0.78);
    path.lineTo(cx, height - 2);
    path.lineTo(cx + r * 0.62, cy + r * 0.78);
    path.closePath();
    g.strokeStyle = '#ffffff';
    g.lineWidth = 6;
    g.stroke(path);
    g.fillStyle = colour;
    g.fill(path);
    g.fillStyle = '#ffffff';
    g.beginPath();
    g.arc(cx, cy, r * 0.38, 0, 2 * Math.PI);
    g.fill();
    return g.getImageData(0, 0, width, height);
}

function collection(features) {
    return { type: 'FeatureCollection', features };
}

function lines(parts) {
    return collection(parts.filter((p) => p && p.length >= 2).map((p) => ({
        type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: p } })));
}

function coloured(list) {
    return collection(list.filter((l) => l.points.length >= 2).map((l) => ({
        type: 'Feature', properties: { colour: l.colour }, geometry: { type: 'LineString', coordinates: l.points } })));
}

function points(list) {
    return collection(list.filter(Boolean).map((p) => ({ type: 'Feature', properties: {}, geometry: { type: 'Point', coordinates: p } })));
}

// RouteMap's byZoom: a width that grows with the zoom.
function byZoom(...stops) {
    return ['interpolate', ['exponential', 1.5], ['zoom'], ...stops.flat()];
}

window.render = (view) => new Promise((resolve, reject) => {
    const c = view.colours;
    const map = new maplibregl.Map({
        container: 'map',
        style: view.dark ? '${STYLE_DARK}' : view.heat.length ? '${STYLE_MUTED}' : '${STYLE_LIGHT}',
        center: [10, 30],
        zoom: 1.5,
        attributionControl: false,
        interactive: false,
        fadeDuration: 0,
    });
    map.on('error', (e) => reject(String(e.error && e.error.message || e)));
    map.once('load', () => {
        const route = view.ride ? c.cycling : c.route;
        map.addSource('route', { type: 'geojson', data: lines([view.route]) });
        map.addSource('planned', { type: 'geojson', data: lines([view.planned]) });
        map.addSource('walked', { type: 'geojson', data: lines(view.walked) });
        map.addSource('marks', { type: 'geojson', data: points(view.marks) });
        map.addSource('stops', { type: 'geojson', data: points(view.stops) });
        map.addSource('rides', { type: 'geojson', data: coloured(view.rides) });
        map.addSource('destination', { type: 'geojson', data: points([view.destination]) });
        map.addSource('here', { type: 'geojson', data: points([view.here]) });
        map.addSource('start', { type: 'geojson', data: points([view.start]) });
        map.addSource('heat', { type: 'geojson', data: coloured(view.heat) });
        map.addImage('pin', pin(c.route), { pixelRatio: window.devicePixelRatio });
        map.addImage('pin-ride', pin(c.cycling), { pixelRatio: window.devicePixelRatio });
        // Under the street names, over everything else.
        const layers = map.getStyle().layers;
        const shapes = layers.findLastIndex((l) => l.type !== 'symbol');
        const labels = (layers.slice(shapes + 1).find((l) => l.type === 'symbol') || {}).id;
        const round = { 'line-cap': 'round', 'line-join': 'round' };
        const fromData = ['to-color', ['get', 'colour']];
        const below = [
            { id: 'heat-edge', type: 'line', source: 'heat', layout: round, paint: {
                'line-color': fromData, 'line-width': byZoom([10, 8], [14, 12], [17, 22]),
                'line-blur': byZoom([10, 5], [14, 7], [17, 12]), 'line-opacity': 0.12 } },
            { id: 'heat', type: 'line', source: 'heat', layout: round, paint: {
                'line-color': fromData, 'line-width': byZoom([10, 3], [14, 4.5], [17, 9]), 'line-opacity': 0.45 } },
            { id: 'route-casing', type: 'line', source: 'route', layout: round,
                paint: { 'line-color': '#ffffff', 'line-width': 10 } },
            { id: 'route', type: 'line', source: 'route', layout: round,
                paint: { 'line-color': route, 'line-width': 6 } },
            { id: 'planned', type: 'line', source: 'planned', layout: { 'line-join': 'round' },
                paint: { 'line-color': c.route, 'line-width': 4, 'line-dasharray': [1.5, 1.5] } },
            { id: 'rides', type: 'line', source: 'rides', layout: round,
                paint: { 'line-color': fromData, 'line-width': 6 } },
            { id: 'walked', type: 'line', source: 'walked', layout: round,
                paint: { 'line-color': c.walked, 'line-width': 5 } },
        ];
        below.forEach((layer) => map.addLayer(layer, labels));
        map.addLayer({ id: 'stops', type: 'circle', source: 'stops', paint: {
            'circle-radius': 6, 'circle-color': c.stop, 'circle-stroke-color': '#ffffff', 'circle-stroke-width': 2 } });
        map.addLayer({ id: 'marks', type: 'circle', source: 'marks', paint: {
            'circle-radius': 9, 'circle-color': 'rgba(0, 0, 0, 0)', 'circle-stroke-color': c.reroute, 'circle-stroke-width': 3 } });
        map.addLayer({ id: 'start', type: 'circle', source: 'start', paint: {
            'circle-radius': 6, 'circle-color': '#ffffff', 'circle-stroke-color': route, 'circle-stroke-width': 4 } });
        map.addLayer({ id: 'here', type: 'circle', source: 'here', paint: {
            'circle-radius': 8, 'circle-color': c.here, 'circle-stroke-color': '#ffffff', 'circle-stroke-width': 3 } });
        map.addLayer({ id: 'destination', type: 'symbol', source: 'destination', layout: {
            'icon-image': view.ride ? 'pin-ride' : 'pin', 'icon-anchor': 'bottom',
            'icon-allow-overlap': true, 'icon-ignore-placement': true } });

        // MARGIN_DP 24 around the fitted lines, PIN_DP 36 more at the top; PLACE_ZOOM 15.
        const pad = view.padding, margin = 24, pinDp = 36;
        const focus = [...(view.route || []), ...(view.planned || []), ...view.walked.flat(), ...view.heatFocus];
        if (view.destination) focus.push(view.destination);
        if (view.start) focus.push(view.start);
        if (view.here && view.route && !view.start) focus.push(view.here);
        if (focus.length >= 2) {
            const bounds = new maplibregl.LngLatBounds(focus[0], focus[0]);
            focus.forEach((p) => bounds.extend(p));
            map.fitBounds(bounds, { animate: false, padding: {
                left: pad.left + margin, top: pad.top + margin + pinDp,
                right: pad.right + margin, bottom: pad.bottom + margin } });
        } else if (view.destination || view.here) {
            map.jumpTo({ center: view.destination || view.here, zoom: 15, padding: pad });
        }
        map.once('idle', () => resolve());
    });
});
</script></body></html>`;

function chromeBinary() {
    if (process.env.CHROME) return process.env.CHROME;
    const names = ['google-chrome', 'google-chrome-stable', 'chromium', 'chromium-browser'];
    for (const dir of (process.env.PATH || '').split(':')) {
        for (const name of names) if (existsSync(join(dir, name))) return join(dir, name);
    }
    throw new Error('Chrome not found: install it or set CHROME');
}

// Starts headless Chrome with a throwaway profile; resolves with its DevTools URL.
function startChrome(profile) {
    const chrome = spawn(chromeBinary(), [
        '--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`,
        '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--hide-scrollbars',
        '--no-first-run', '--no-default-browser-check', '--mute-audio', 'about:blank',
    ], { stdio: ['ignore', 'ignore', 'pipe'] });
    return new Promise((resolve, reject) => {
        let err = '';
        chrome.stderr.on('data', (chunk) => {
            err += chunk;
            const found = /DevTools listening on (ws:\/\/\S+)/.exec(err);
            if (found) resolve({ chrome, url: found[1] });
        });
        chrome.on('exit', (code) => reject(new Error(`Chrome exited (${code}): ${err.slice(-500)}`)));
    });
}

// A minimal Chrome DevTools Protocol client over Node's WebSocket.
async function connect(url) {
    const socket = new WebSocket(url);
    await new Promise((resolve, reject) => {
        socket.onopen = resolve;
        socket.onerror = () => reject(new Error('cannot connect to Chrome'));
    });
    let next = 0;
    const pending = new Map();
    const waiters = [];
    socket.onmessage = (event) => {
        const msg = JSON.parse(event.data);
        if (msg.id !== undefined) {
            const call = pending.get(msg.id);
            pending.delete(msg.id);
            if (msg.error) call.reject(new Error(`${call.method}: ${msg.error.message}`));
            else call.resolve(msg.result);
        } else {
            for (const w of waiters.splice(0)) {
                if (w.method === msg.method && w.sessionId === msg.sessionId) w.resolve(msg.params);
                else waiters.push(w);
            }
        }
    };
    return {
        send(method, params = {}, sessionId) {
            const id = ++next;
            socket.send(JSON.stringify({ id, method, params, sessionId }));
            return new Promise((resolve, reject) => pending.set(id, { method, resolve, reject }));
        },
        once(method, sessionId) {
            return new Promise((resolve) => waiters.push({ method, sessionId, resolve }));
        },
        close() {
            socket.close();
        },
    };
}

function withTimeout(promise, ms, what) {
    let timer;
    const timeout = new Promise((_, reject) => {
        timer = setTimeout(() => reject(new Error(`${what}: no answer in ${ms / 1000} s`)), ms);
    });
    return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

async function renderView(cdp, pageUrl, view) {
    const { targetId } = await cdp.send('Target.createTarget', { url: 'about:blank' });
    const { sessionId } = await cdp.send('Target.attachToTarget', { targetId, flatten: true });
    try {
        await cdp.send('Emulation.setDeviceMetricsOverride',
            { width: WIDTH_DP, height: HEIGHT_DP, deviceScaleFactor: PX_PER_DP, mobile: true }, sessionId);
        await cdp.send('Page.enable', {}, sessionId);
        const loaded = cdp.once('Page.loadEventFired', sessionId);
        await cdp.send('Page.navigate', { url: pageUrl }, sessionId);
        await withTimeout(loaded, RENDER_TIMEOUT_MS, 'loading MapLibre');
        const result = await withTimeout(cdp.send('Runtime.evaluate', {
            expression: `render(${JSON.stringify(view)})`, awaitPromise: true,
        }, sessionId), RENDER_TIMEOUT_MS, 'drawing the map');
        if (result.exceptionDetails) {
            const e = result.exceptionDetails;
            throw new Error((e.exception && (e.exception.value || e.exception.description)) || e.text);
        }
        const { data } = await cdp.send('Page.captureScreenshot', { format: 'png' }, sessionId);
        return Buffer.from(data, 'base64');
    } finally {
        await cdp.send('Target.closeTarget', { targetId });
    }
}

async function main() {
    const dir = process.argv[2];
    if (!dir || process.argv.length > 3) {
        console.error('usage: node scripts/phone-maps.mjs DIR');
        process.exit(2);
    }
    if (!existsSync(dir)) {
        console.error(`${dir} does not exist: run make phone-screenshots first`);
        process.exit(1);
    }
    const views = readdirSync(dir).filter((f) => f.endsWith('.json')).map((f) => f.slice(0, -'.json'.length)).sort();
    const todo = views.filter((view) => !existsSync(join(dir, `${view}.png`)));
    console.log(`phone-maps: ${views.length} views, ${todo.length} to draw`);
    if (todo.length === 0) return;

    const server = http.createServer((req, res) => {
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
        res.end(PAGE);
    });
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
    const pageUrl = `http://127.0.0.1:${server.address().port}/`;
    const profile = mkdtempSync(join(tmpdir(), 'phone-maps-'));
    const { chrome, url } = await startChrome(profile);
    let failed = 0;
    try {
        const cdp = await connect(url);
        for (const view of todo) {
            try {
                const png = await renderView(cdp, pageUrl, JSON.parse(readFileSync(join(dir, `${view}.json`), 'utf8')));
                writeFileSync(join(dir, `${view}.png`), png);
                console.log(`  ${view}.png`);
            } catch (e) {
                failed++;
                console.error(`  ${view}: ${e.message}`);
            }
        }
        cdp.close();
    } finally {
        if (chrome.exitCode === null) {
            const exited = new Promise((resolve) => chrome.once('exit', resolve));
            chrome.kill();
            await exited;
        }
        server.close();
        rmSync(profile, { recursive: true, force: true });
    }
    if (failed) process.exit(1);
}

main().catch((e) => {
    console.error(`phone-maps: ${e.message}`);
    process.exit(1);
});
