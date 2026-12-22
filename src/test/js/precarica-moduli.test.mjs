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
    ['comunicazione', 'pagina-comunicazione.js', ['comunicazioni/dettaglio.html']],
    ['disponibilita', 'pagina-disponibilita.js', ['richieste/rispondi.html', 'richieste/contatti.html']],
    ['nuova-richiesta', 'pagina-nuova-richiesta.js', ['richieste/nuova.html']],
    ['accesso', 'pagina-login.js', ['login.html']],
    ['credenziali', 'pagina-credenziali.js', ['credenziali.html']],
    ['recupero', 'pagina-recupero.js', ['recupero.html']]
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

for (const [frammento, sezioni, pagine] of [
    ['dashboard-banco', 'dashboard-banco.js', ['banco/dashboard.html']],
    ['dashboard-persone', 'dashboard-persone.js', ['opt/dashboard.html', 'operatore/dashboard.html']]
]) {
    test(`il frammento ${frammento} precarica le sezioni del ruolo e i loro import, oltre alla parte comune`, () => {
        const comuni = grafoStatico('area.js');
        const attesi = [sezioni, ...grafoStatico(sezioni)].filter(nome => nome !== 'area.js' && !comuni.includes(nome));
        assert.deepEqual(precaricati(frammento), [...new Set(attesi)].sort(),
            'aggiorna fragments/precarica.html: un modulo aggiunto va precaricato, uno tolto va rimosso');
    });

    test(`le dashboard di ${sezioni} includono ${frammento} subito dopo la parte comune`, () => {
        for (const pagina of pagine) {
            const html = readFileSync(new URL(pagina, TEMPLATE), 'utf8');
            assert.match(html, new RegExp('<th:block th:replace="~\\{fragments/precarica :: dashboard\\}"></th:block>\\s*'
                + `<th:block th:replace="~\\{fragments/precarica :: ${frammento}\\}"></th:block>`), pagina);
        }
    });
}

test('il frammento testata precarica le entry del menu dell’account e del centro notifiche con i loro import', () => {
    const entry = ['avvio-menu-account.js', 'avvio-centro-notifiche.js'];
    const attesi = new Set([...entry, ...entry.flatMap(grafoStatico)]);
    assert.deepEqual(precaricati('testata'), [...attesi].sort());
    for (const pagina of ['banco/dashboard.html', 'opt/dashboard.html', 'operatore/dashboard.html', 'richieste/dettaglio.html',
        'richieste/dettaglio-titolare.html', 'richieste/rispondi.html', 'richieste/contatti.html', 'richieste/nuova.html',
        'comunicazioni/dettaglio.html']) {
        const html = readFileSync(new URL(pagina, TEMPLATE), 'utf8');
        assert.match(html, /<th:block th:replace="~\{fragments\/precarica :: testata\}"><\/th:block>/, pagina);
    }
});

test('ogni dashboard scarica solo le sezioni del suo ruolo', () => {
    const comuni = grafoStatico('area.js');
    const banco = grafoStatico('dashboard-banco.js');
    const persone = grafoStatico('dashboard-persone.js');
    for (const soloBanco of ['account-banco.js', 'importazione-opt.js', 'offerte-lato-banco.js', 'sblocco-impostazioni.js']) {
        assert.ok(!comuni.includes(soloBanco) && !persone.includes(soloBanco), soloBanco);
        assert.ok(banco.includes(soloBanco), soloBanco);
    }
    for (const soloPersone of ['offerte-lato-opt.js', 'profilo-opt.js', 'calendario-appuntamenti.js']) {
        assert.ok(!comuni.includes(soloPersone) && !banco.includes(soloPersone), soloPersone);
    }
    for (const mappa of ['mappa-sedi.js', 'mappa-dati.js']) {
        assert.ok(![...comuni, ...banco, ...persone].includes(mappa), `${mappa} arriva solo con la mappa`);
    }
});

test('la mappa non è tra i moduli precaricati: si scarica solo quando serve', () => {
    for (const frammento of ['dashboard', 'dashboard-banco', 'dashboard-persone', 'richiesta']) {
        const moduli = precaricati(frammento);
        assert.ok(!moduli.includes('mappa-erogatori.js'), `${frammento}: la mappa non si precarica`);
        assert.ok(!moduli.some(nome => nome.startsWith('vendor/')), `${frammento}: le librerie della mappa non si precaricano`);
    }
});
