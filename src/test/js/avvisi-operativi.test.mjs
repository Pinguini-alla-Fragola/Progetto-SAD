import test from 'node:test';
import assert from 'node:assert/strict';

import { creaLetturaAvvisi, avviaPollingDisponibilita, mostraContatoreDisponibilita } from '../../main/resources/static/js/avvisi-operativi.js';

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

test('un contatto disponibile si rilegge finché il Banco non lo assegna; il «Non disponibile» no', async () => {
    let assegnato = false;
    const letture = [];
    const lettura = creaLetturaAvvisi(async url => {
        if (url === '/api/avvisi') return [richiedi('c1'), richiedi('c2')];
        if (url === '/api/catalogo/comuni') return catalogo;
        letture.push(idsDa(url));
        return idsDa(url).map(id => id === 'c1'
            ? { ...dettaglioContatto(id, 'DISPONIBILE'), assegnato }
            : { ...dettaglioContatto(id, 'NON_DISPONIBILE'), assegnato: false });
    });
    assert.equal((await lettura.disponibilita()).contatti[0].dettaglio.assegnato, false);
    assegnato = true;
    assert.equal((await lettura.disponibilita()).contatti[0].dettaglio.assegnato, true, 'assegnata dopo la risposta');
    await lettura.disponibilita();
    assert.deepEqual(letture, [['c1', 'c2'], ['c1']], 'l’assegnazione e il «Non disponibile» sono definitivi');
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

    const risultati = Promise.all([lettura.disponibilita(), lettura.disponibilita()]);
    sblocca([richiedi('c1')]);
    await risultati;
    assert.equal(interrogati.filter(url => url === '/api/avvisi').length, 1);
    assert.equal(interrogati.filter(url => url.startsWith('/api/contatti-disponibilita')).length, 1);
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
