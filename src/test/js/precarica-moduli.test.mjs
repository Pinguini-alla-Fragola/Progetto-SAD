/**
 * Le pagine principali dichiarano con modulepreload tutti i moduli che la loro entry importa staticamente, così il
 * browser li scarica in parallelo. Gli elenchi in fragments/precarica.html sono scritti a mano: qui si confrontano con
 * il grafo degli import, che cambia quando cambia un modulo. Gli import dinamici (la mappa) restano fuori apposta.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const JS = new URL('../../main/resources/static/js/', import.meta.url);
const TEMPLATE = new URL('../../main/resources/templates/', import.meta.url);
const IMPORT_STATICO = /^\s*(?:import|export)\s[^;]*?from\s+['"](\.\/[^'"]+)['"]|^\s*import\s+['"](\.\/[^'"]+)['"]/gm;

/** Moduli raggiunti dagli import statici dell'entry, entry esclusa. */
function grafoStatico(entry) {
    const visti = new Set([entry]);
    const coda = [entry];
    while (coda.length) {
        const modulo = coda.shift();
        const testo = readFileSync(new URL(modulo, JS), 'utf8');
        for (const [, daFrom, senzaNomi] of testo.matchAll(IMPORT_STATICO)) {
            const dipendenza = new URL(daFrom ?? senzaNomi, new URL(modulo, JS)).href.slice(JS.href.length);
            if (visti.has(dipendenza)) continue;
            visti.add(dipendenza);
            coda.push(dipendenza);
        }
    }
    visti.delete(entry);
    return [...visti].sort();
}

/** Moduli elencati in un frammento di precarica.html. */
function precaricati(frammento) {
    const html = readFileSync(new URL('fragments/precarica.html', TEMPLATE), 'utf8');
    const blocco = html.match(new RegExp(`th:fragment="${frammento}">([\\s\\S]*?)</th:block>`));
    assert.ok(blocco, `frammento ${frammento} presente`);
    const moduli = [...blocco[1].matchAll(/<link rel="modulepreload" th:href="@\{\/js\/([^}]+)\}">/g)].map(([, nome]) => nome);
    assert.equal(new Set(moduli).size, moduli.length, `nessun modulo ripetuto in ${frammento}`);
    return moduli.sort();
}

for (const [frammento, entry, pagine] of [
    ['dashboard', 'area.js', ['banco/dashboard.html', 'opt/dashboard.html', 'operatore/dashboard.html']],
    ['richiesta', 'pagina-richiesta.js', ['richieste/dettaglio.html']],
    ['comunicazione', 'pagina-comunicazione.js', ['comunicazioni/dettaglio.html']]
]) {
    test(`il frammento ${frammento} precarica esattamente gli import statici di ${entry}`, () => {
        const attesi = grafoStatico(entry);
        assert.ok(attesi.length > 0, `${entry} importa altri moduli`);
        assert.deepEqual(precaricati(frammento), attesi,
            'aggiorna fragments/precarica.html: un modulo aggiunto va precaricato, uno tolto va rimosso');
    });

    test(`le pagine con ${entry} includono il frammento ${frammento} subito dopo l'entry`, () => {
        for (const pagina of pagine) {
            const html = readFileSync(new URL(pagina, TEMPLATE), 'utf8');
            const entryEFrammento = new RegExp(`<script th:src="@\\{/js/${entry.replace('.', '\\.')}\\}" type="module"></script>\\s*`
                + `<th:block th:replace="~\\{fragments/precarica :: ${frammento}\\}"></th:block>`);
            assert.match(html, entryEFrammento, pagina);
        }
    });
}

test('la mappa non è tra i moduli precaricati: si scarica solo quando serve', () => {
    for (const frammento of ['dashboard', 'richiesta']) {
        const moduli = precaricati(frammento);
        assert.ok(!moduli.includes('mappa-erogatori.js'), `${frammento}: la mappa non si precarica`);
        assert.ok(!moduli.some(nome => nome.startsWith('vendor/')), `${frammento}: le librerie della mappa non si precaricano`);
    }
});
