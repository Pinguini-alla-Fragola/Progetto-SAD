import test from 'node:test';
import assert from 'node:assert/strict';

import { calcolaViewBoxStradeComune, calcolaViewBoxComune, calcolaZoomMappa } from '../../main/resources/static/js/mappa-vista.js';

const zoomSullaMappa = (vb, latoPx) => calcolaZoomMappa(latoPx / vb.width);

test('il mirino stringe un comune grande fino allo zoom in cui si vedono le strade, sul suo centro', () => {
    const bounds = [[300, 200], [360, 240]];
    const vb = calcolaViewBoxStradeComune(bounds, [320, 215], 400, 12.6);
    assert.ok(zoomSullaMappa(vb, 400) >= 12.59, 'zoom raggiunto');
    assert.ok(Math.abs(vb.x + vb.width / 2 - 320) < 1e-9 && Math.abs(vb.y + vb.height / 2 - 215) < 1e-9, 'centrata sul centro dato');
    assert.ok(zoomSullaMappa(calcolaViewBoxComune(bounds), 400) < 12.6, 'la vista dell intero comune non bastava');
});

test('un comune piccolo resta inquadrato per intero, già abbastanza vicino', () => {
    const bounds = [[300, 200], [301, 200.6]];
    assert.deepEqual(calcolaViewBoxStradeComune(bounds, null, 400, 12.6), calcolaViewBoxComune(bounds));
});
