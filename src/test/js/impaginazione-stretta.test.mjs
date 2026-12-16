/*
 * Pagine del Banco su tablet: quando la colonna dei contenuti è stretta (tablet in verticale, o in orizzontale con il
 * menu laterale) Panoramica, «Schede ricevute» del monitoraggio e registro delle operazioni passano alla forma compatta
 * invece di uscire dallo schermo. Si leggono i fogli di stile: la soglia di ogni container query deve coprire la
 * larghezza minima della forma a colonne.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

/** Su Windows il checkout può avere CRLF: si confrontano le righe, non le terminazioni. */
const foglio = nome => readFileSync(new URL(`../../main/resources/static/css/${nome}`, import.meta.url), 'utf8')
    .replace(/\r\n/g, '\n');

/** Il contenuto tra le graffe del blocco che inizia a capo esattamente con {@code intestazione}. */
function blocco(css, intestazione) {
    const cercato = new RegExp(`(?:^|\\n)[ \\t]*${intestazione.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')} \\{`);
    const trovato = cercato.exec(css);
    assert.ok(trovato, `manca il blocco «${intestazione}»`);
    const apertura = trovato.index + trovato[0].length - 1;
    let profondita = 0;
    for (let i = apertura; i < css.length; i++) {
        if (css[i] === '{') profondita++;
        if (css[i] === '}' && --profondita === 0) return css.slice(apertura + 1, i);
    }
    throw new Error(`blocco «${intestazione}» non chiuso`);
}

/** Le container query del foglio con soglia {@code max-width} in rem e il loro contenuto. */
function containerStretti(css) {
    return [...css.matchAll(/@container \(max-width: ([\d.]+)rem\)/g)]
        .map(([intestazione, soglia]) => ({ soglia: Number(soglia), regole: blocco(css, intestazione) }));
}

const rem = valore => {
    const [, numero, unita] = /^([\d.]+)(rem|px)?$/.exec(valore.trim());
    return unita === 'px' ? Number(numero) / 16 : Number(numero);
};

test('«Schede ricevute» diventa compatta prima che le sue colonne escano dall\'elenco', () => {
    const css = foglio('monitoraggio.css');
    assert.match(css, /#monitoraggio-invii \{ container-type: inline-size; \}/);
    const colonne = /\.mon-invio \{ grid-template-columns: ([^;]+);/.exec(css)[1];
    const minimi = colonne.replace(/minmax\(([^,]+),[^)]*\)/g, '$1').split(/\s+/).map(rem);
    assert.equal(minimi.length, 5, `colonne lette: ${colonne}`);
    const riga = blocco(css, '.mon-invio');
    const spazio = rem(/gap: ([\d.]+rem)/.exec(riga)[1]);
    const margine = rem(/padding: ([\d.]+rem)/.exec(riga)[1]);
    const larghezzaMinima = minimi.reduce((a, b) => a + b, 0) + spazio * (minimi.length - 1) + margine * 2;
    const compatta = containerStretti(css).find(({ regole }) => regole.includes('#monitoraggio-invii > .list-columns { display: none; }'));
    assert.ok(compatta, 'la riga compatta dipende dalla larghezza dell\'elenco, non solo da quella dello schermo');
    assert.ok(compatta.soglia >= larghezzaMinima,
        `soglia ${compatta.soglia}rem, ma le colonne chiedono almeno ${larghezzaMinima}rem`);
    assert.match(compatta.regole, /\.mon-invio \{ grid-template-columns: auto minmax\(0, 1fr\) 2\.5rem;/);
});

test('#725 · il menu di esportazione resta ancorato al bordo destro anche su una nuova riga', () => {
    const css = foglio('scrivania.css');
    assert.match(blocco(css, '.vista-testata'), /flex-wrap: wrap/);
    assert.match(blocco(css, '.esporta'), /margin-inline-start: auto/);
    const menu = blocco(css, '.esporta-voci');
    assert.match(menu, /right: 0/);
    assert.match(menu, /width: min\([^,]+, calc\(100vw - /);
});

test('#716 · in colonna le etichette delle percentuali restano nell’albero accessibile', () => {
    const css = foglio('scrivania.css');
    const etichetta = blocco(blocco(css, '@container (width > 38rem)'), '.pan-misura-etichetta');
    assert.match(etichetta, /clip-path: inset\(50%\)/);
    assert.doesNotMatch(css, /\.pan-misura-etichetta\s*\{[^}]*display:\s*none/);
});

test('il registro delle operazioni passa ai blocchi quando la sua colonna è stretta, anche fuori dal telefono', () => {
    const css = foglio('scrivania.css');
    assert.match(blocco(css, '.registro-contenitore'), /container-type: inline-size;/);
    const compatto = containerStretti(css).find(({ regole }) => regole.includes('.registro-tabella thead'));
    assert.ok(compatto, 'le righe a blocchi stanno in una container query');
    // A 1024 px in orizzontale la colonna del registro è larga circa 32rem; la tabella a colonne ne chiede circa 41.
    assert.ok(compatto.soglia >= 41, `soglia ${compatto.soglia}rem troppo bassa per la tabella a colonne`);
    assert.match(compatto.regole, /\.registro-tabella tr \{ display: grid;/);
});

test('in Panoramica numero e stato vanno uno sopra l\'altro quando i tre riquadri sono stretti, non sul telefono', () => {
    const css = foglio('scrivania.css');
    assert.match(blocco(css, '.pan-flusso'), /container-type: inline-size;/);
    const tablet = blocco(css, '@media (min-width: 661px)');
    const stretto = blocco(tablet, '@container (max-width: 50rem)');
    assert.match(stretto, /\.pan-stato \{ grid-template-columns: minmax\(0, 1fr\);/);
    assert.match(stretto, /\.pan-stato strong \{ grid-row: auto;/);
});

test('in un riquadro stretto della Panoramica stato e giorni d\'attesa vanno sotto il nome della richiesta', () => {
    const css = foglio('scrivania.css');
    assert.match(blocco(css, '.pan-riquadro'), /container-type: inline-size;/);
    const stretto = containerStretti(css).find(({ regole }) => regole.includes('.pan-lista li'));
    assert.ok(stretto, 'le righe compatte dipendono dalla larghezza del riquadro');
    // Nome della richiesta largo almeno 15rem accanto alle colonne fisse di stato (10.5rem) e attesa (6.5rem).
    assert.ok(stretto.soglia >= 10.5 + 6.5 + 2 + 15, `soglia ${stretto.soglia}rem troppo bassa`);
    assert.match(stretto.regole, /\.pan-lista li \{ grid-template-columns: minmax\(0, 1fr\) auto;/);
});

