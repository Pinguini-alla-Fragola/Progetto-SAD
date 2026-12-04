import test from 'node:test';
import assert from 'node:assert/strict';

import { creaLetturaAvvisi, ANNULLAMENTI_CON_DETTAGLIO, avviaPollingDisponibilita, mostraContatoreDisponibilita } from '../../main/resources/static/js/avvisi-operativi.js';

const richiedi = (contattoId, richiestaId = 'r1') => ({
    id: 'a-' + contattoId, tipo: 'RICHIESTA_DISPONIBILITA', richiestaId, contattoId, registratoIl: '2026-10-02T08:00:00Z'
});
const annullata = richiestaId => ({
    id: 'ann-' + richiestaId, tipo: 'RICHIESTA_ANNULLATA', richiestaId, contattoId: null, registratoIl: '2026-10-02T09:00:00Z'
});
const dettaglioContatto = (id, esito, rispondibile = esito === 'IN_ATTESA') => ({
    contatto: { id, richiestaId: 'r1', erogatoreId: 'erogatore', ambito: 'STESSO_COMUNE', esito },
    misuraId: 1, nomeMisura: 'Ascolto', tipoDestinatario: 'PERSONA', comuneCodice: 'napoli', rispondibile
});
const catalogo = [{ codice: 'napoli', nome: 'Napoli' }];

const idsDa = url => decodeURIComponent(url.split('?ids=')[1] ?? '').split(',').filter(Boolean);

function risorsaMancante(stato) {
    return Object.assign(new Error('Risorsa non disponibile'), { stato });
}

test('il conteggio è per contatto e include le sole richieste in attesa', async () => {
    const interrogati = [];
    const lettura = creaLetturaAvvisi(async url => {
        interrogati.push(url);
        if (url === '/api/avvisi') return [richiedi('c1'), richiedi('c1'), richiedi('c2'), annullata('r2'), richiedi('c3')];
        if (url === '/api/catalogo/comuni') return catalogo;
        return idsDa(url).map(id => dettaglioContatto(id, id === 'c3' ? 'DISPONIBILE' : 'IN_ATTESA'));
    });

    const { contatti, inAttesa, comuni } = await lettura.disponibilita();
    assert.equal(inAttesa, 2);
    assert.equal(contatti.length, 3);
    const letture = interrogati.filter(url => url.startsWith('/api/contatti-disponibilita'));
    assert.deepEqual(letture, ['/api/contatti-disponibilita?ids=c1,c2,c3'], 'una sola lettura per tutti i contatti');
    assert.equal(comuni.get('napoli'), 'Napoli');
});

test('un errore temporaneo di dettaglio conserva il contatto in attesa fino a una lettura valida', async () => {
    let esito = 'IN_ATTESA';
    let offline = false;
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return [richiedi('c1')];
        if (url === '/api/catalogo/comuni') return catalogo;
        if (offline) throw risorsaMancante(503);
        return [dettaglioContatto('c1', esito)];
    });
    assert.equal((await lettura.disponibilita()).inAttesa, 1);
    offline = true;
    const incompleta = await lettura.disponibilita();
    assert.equal(incompleta.inAttesa, 1);
    assert.equal(incompleta.incompleta, true);
    offline = false;
    esito = 'NON_DISPONIBILE';
    assert.equal((await lettura.disponibilita()).inAttesa, 0);
});

test('la chiusura della pratica esclude il contatto dal badge e conserva l’esito storico', async () => {
    let rispondibile = true;
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return [richiedi('c1')];
        if (url === '/api/catalogo/comuni') return catalogo;
        return [dettaglioContatto('c1', 'IN_ATTESA', rispondibile)];
    });
    assert.equal((await lettura.disponibilita()).inAttesa, 1);
    rispondibile = false;
    const risultato = await lettura.disponibilita();
    assert.equal(risultato.inAttesa, 0);
    assert.equal(risultato.contatti[0].dettaglio.contatto.esito, 'IN_ATTESA');
});

test('l’avviso di ritiro accompagna il contatto ritirato e lo toglie dal badge', async () => {
    const ritiro = { id: 'rit-c1', tipo: 'CONTATTO_RITIRATO', richiestaId: 'r1', contattoId: 'c1', registratoIl: '2026-10-03T08:00:00Z' };
    let avvisi = [richiedi('c1')];
    let esito = 'IN_ATTESA';
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return avvisi;
        if (url === '/api/catalogo/comuni') return catalogo;
        return [dettaglioContatto('c1', esito)];
    });
    assert.equal((await lettura.disponibilita()).inAttesa, 1);
    avvisi = [richiedi('c1'), ritiro];
    esito = 'RITIRATO';
    const risultato = await lettura.disponibilita();
    assert.equal(risultato.inAttesa, 0);
    assert.equal(risultato.contatti.length, 1, 'il ritiro non aggiunge una riga');
    assert.equal(risultato.contatti[0].dettaglio.contatto.esito, 'RITIRATO');
    assert.deepEqual(risultato.contatti[0].ritiro, ritiro);
});

test('la risposta tardiva accompagna il contatto ritirato senza aggiungere righe', async () => {
    const ritiro = { id: 'rit-c1', tipo: 'CONTATTO_RITIRATO', richiestaId: 'r1', contattoId: 'c1', registratoIl: '2026-10-03T08:00:00Z' };
    const tardiva = { id: 'tar-c1', tipo: 'RISPOSTA_TARDIVA', richiestaId: 'r1', contattoId: 'c1', registratoIl: '2026-10-03T09:00:00Z' };
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return [richiedi('c1'), ritiro, tardiva];
        if (url === '/api/catalogo/comuni') return catalogo;
        return [dettaglioContatto('c1', 'RITIRATO')];
    });
    const risultato = await lettura.disponibilita();
    assert.equal(risultato.contatti.length, 1);
    assert.equal(risultato.inAttesa, 0);
    assert.deepEqual(risultato.contatti[0].ritiro, ritiro);
    assert.deepEqual(risultato.contatti[0].tardiva, tardiva);
});

test('letture sovrapposte condividono la stessa lista di avvisi e gli stessi dettagli', async () => {
    let sblocca;
    const risposta = new Promise(resolve => { sblocca = resolve; });
    const interrogati = [];
    const lettura = creaLetturaAvvisi(async url => {
        interrogati.push(url);
        if (url === '/api/avvisi') return risposta;
        if (url === '/api/catalogo/comuni') return catalogo;
        return [dettaglioContatto('c1', 'IN_ATTESA')];
    });

    const risultati = Promise.all([lettura.disponibilita(), lettura.disponibilita(), lettura.annullamenti()]);
    sblocca([richiedi('c1')]);
    await risultati;
    assert.equal(interrogati.filter(url => url === '/api/avvisi').length, 1);
    assert.equal(interrogati.filter(url => url.startsWith('/api/contatti-disponibilita')).length, 1);
});

test('gli avvisi di annullamento si leggono in blocco e mostrano solo i dettagli concessi', async () => {
    const interrogati = [];
    const lettura = creaLetturaAvvisi(async url => {
        interrogati.push(url);
        if (url === '/api/avvisi') return [annullata('r1'), richiedi('c1'), annullata('r2')];
        if (url === '/api/catalogo/comuni') return catalogo;
        // r2 non è consultabile da questo account: il server la omette.
        return [{
            richiesta: { id: 'r1', inviataIl: '2026-10-02T08:00:00Z', misuraId: 1, nomeMisura: 'Ascolto', stato: 'ANNULLATA' },
            titolareId: 'titolare', tipoDestinatario: 'PERSONA', comuneCodice: 'napoli',
            description: null, erogatoreAssegnatoId: null, accordo: null
        }];
    });
    const { avvisi, comuni } = await lettura.annullamenti();
    assert.deepEqual(avvisi.map(({ avviso, dettaglio, errore }) => [avviso.richiestaId, dettaglio?.richiesta.nomeMisura, errore]), [
        ['r1', 'Ascolto', undefined], ['r2', undefined, 'inaccessibile']
    ]);
    assert.equal(comuni.get('napoli'), 'Napoli');
    assert.deepEqual(interrogati.filter(url => url.startsWith('/api/richieste')), ['/api/richieste?ids=r1,r2']);

    await lettura.annullamenti();
    assert.deepEqual(interrogati.filter(url => url.startsWith('/api/richieste')),
        ['/api/richieste?ids=r1,r2', '/api/richieste?ids=r2'], 'le richieste annullate già lette non si rileggono');
});

test('un errore della lettura in blocco rende temporanei i dettagli degli annullamenti', async () => {
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return [annullata('r3')];
        if (url === '/api/catalogo/comuni') return catalogo;
        throw risorsaMancante(503);
    });
    const { avvisi } = await lettura.annullamenti();
    assert.deepEqual(avvisi.map(({ errore }) => errore), ['temporaneo']);
});

test('il polling sospende le letture mentre la pagina è nascosta e riparte quando torna visibile', t => {
    t.mock.timers.enable({ apis: ['setInterval'] });
    const doc = new EventTarget();
    doc.visibilityState = 'visible';
    let letture = 0;
    avviaPollingDisponibilita(() => { letture++; }, doc);
    assert.equal(letture, 1);

    t.mock.timers.tick(60000);
    assert.ok(letture > 1);
    doc.visibilityState = 'hidden';
    doc.dispatchEvent(new Event('visibilitychange'));
    const lettureVisibili = letture;
    t.mock.timers.tick(120000);
    assert.equal(letture, lettureVisibili);
    doc.visibilityState = 'visible';
    doc.dispatchEvent(new Event('visibilitychange'));
    assert.equal(letture, lettureVisibili + 1);
});

test('il badge ha un numero leggibile e annuncia anche il ritorno a zero', () => {
    const badge = { hidden: true, textContent: '' };
    const stato = { textContent: '' };
    mostraContatoreDisponibilita(badge, stato, 2);
    assert.equal(badge.hidden, false);
    assert.equal(badge.textContent, '2');
    assert.match(stato.textContent, /2 richieste.*in attesa/);
    mostraContatoreDisponibilita(badge, stato, 0);
    assert.equal(badge.hidden, true);
    assert.match(stato.textContent, /Nessuna richiesta.*in attesa/);
});

const dettaglioAnnullata = id => ({
    richiesta: { id, inviataIl: '2026-10-02T08:00:00Z', misuraId: 1, nomeMisura: 'Ascolto ' + id, stato: 'ANNULLATA' },
    titolareId: 'titolare', tipoDestinatario: 'PERSONA', comuneCodice: 'napoli',
    description: null, erogatoreAssegnatoId: null, accordo: null
});

test('con più di 200 annullamenti la lista aspetta solo i dettagli dei più recenti e gli altri si leggono a richiesta', async () => {
    const storico = Array.from({ length: 250 }, (_, i) => ({
        ...annullata('r' + i), registratoIl: new Date(Date.UTC(2026, 9, 1) + i * 60000).toISOString()
    }));
    const interrogati = [];
    const lettura = creaLetturaAvvisi(async url => {
        interrogati.push(url);
        if (url === '/api/avvisi') return storico;
        if (url === '/api/catalogo/comuni') return catalogo;
        return idsDa(url).map(dettaglioAnnullata);
    });

    const { avvisi } = await lettura.annullamenti();

    const richieste = interrogati.filter(url => url.startsWith('/api/richieste'));
    assert.equal(richieste.length, 1, 'una sola lettura per la prima pagina');
    assert.equal(idsDa(richieste[0]).length, ANNULLAMENTI_CON_DETTAGLIO);
    assert.equal(avvisi.length, 250, 'tutti gli avvisi restano nella lista');
    assert.equal(avvisi[0].avviso.richiestaId, 'r249', 'dal più recente');
    assert.ok(avvisi.slice(0, ANNULLAMENTI_CON_DETTAGLIO).every(({ dettaglio }) => dettaglio));
    assert.ok(avvisi.slice(ANNULLAMENTI_CON_DETTAGLIO).every(({ dettaglio, differito }) => !dettaglio && differito));

    const vecchio = await lettura.dettaglioAnnullamento(avvisi.at(-1).avviso);
    assert.equal(vecchio.dettaglio.richiesta.nomeMisura, 'Ascolto r0');
    assert.deepEqual(idsDa(interrogati.filter(url => url.startsWith('/api/richieste')).at(-1)), ['r0']);
});

test('se un blocco successivo fallisce i dettagli dei blocchi già letti restano e gli altri sono temporanei', async () => {
    const contatti = Array.from({ length: 250 }, (_, i) => richiedi('c' + i));
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return contatti;
        if (url === '/api/catalogo/comuni') return catalogo;
        const ids = idsDa(url);
        if (ids.includes('c200')) throw risorsaMancante(503);
        return ids.map(id => dettaglioContatto(id, 'IN_ATTESA'));
    });

    const { contatti: letti, incompleta, inAttesa } = await lettura.disponibilita();

    assert.equal(incompleta, true);
    assert.equal(inAttesa, 200);
    assert.ok(letti.slice(0, 200).every(({ dettaglio, errore }) => dettaglio && !errore));
    assert.ok(letti.slice(200).every(({ dettaglio, errore }) => !dettaglio && errore === 'temporaneo'));
});

test('un dettaglio chiesto a richiesta che non risponde resta temporaneo', async () => {
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/catalogo/comuni') return catalogo;
        throw risorsaMancante(503);
    });
    const esito = await lettura.dettaglioAnnullamento(annullata('r9'));
    assert.equal(esito.errore, 'temporaneo');
});
