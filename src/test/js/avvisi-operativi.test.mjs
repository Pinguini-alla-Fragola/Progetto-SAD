import test from 'node:test';
import assert from 'node:assert/strict';

import { creaLetturaAvvisi, mostraContatoreDisponibilita } from '../../main/resources/static/js/avvisi-operativi.js';
import { rispostaInSospeso } from './supporto/ambiente.mjs';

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

/**
 * Lettura degli avvisi su un server finto: {@code avvisi} dà la lista degli avvisi, {@code dettagli} i dettagli dei
 * contatti chiesti; entrambe si richiamano a ogni lettura. Gli indirizzi chiesti finiscono in {@code interrogati}.
 */
function letturaCon({ avvisi, dettagli, interrogati = [] }) {
    return creaLetturaAvvisi(async url => {
        interrogati.push(url);
        if (url === '/api/avvisi') return avvisi();
        if (url === '/api/catalogo/comuni') return catalogo;
        return dettagli(idsDa(url));
    });
}

test('il conteggio è per contatto e include le sole richieste in attesa', async () => {
    const interrogati = [];
    const lettura = letturaCon({
        interrogati,
        avvisi: () => [richiedi('c1'), richiedi('c1'), richiedi('c2'), annullata('r2'), richiedi('c3')],
        dettagli: ids => ids.map(id => dettaglioContatto(id, id === 'c3' ? 'DISPONIBILE' : 'IN_ATTESA'))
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
    const lettura = letturaCon({
        avvisi: () => [richiedi('c1')],
        dettagli: () => {
            if (offline) throw risorsaMancante(503);
            return [dettaglioContatto('c1', esito)];
        }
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
    const lettura = letturaCon({
        avvisi: () => [richiedi('c1')], dettagli: () => [dettaglioContatto('c1', 'IN_ATTESA', rispondibile)]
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
    const lettura = letturaCon({ avvisi: () => avvisi, dettagli: () => [dettaglioContatto('c1', esito)] });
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
    const lettura = letturaCon({
        avvisi: () => [richiedi('c1'), ritiro, tardiva], dettagli: () => [dettaglioContatto('c1', 'RITIRATO')]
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
    const lettura = letturaCon({
        avvisi: () => [richiedi('c1'), richiedi('c2')],
        dettagli: ids => {
            letture.push(ids);
            return ids.map(id => id === 'c1'
                ? { ...dettaglioContatto(id, 'DISPONIBILE'), assegnato }
                : { ...dettaglioContatto(id, 'NON_DISPONIBILE'), assegnato: false });
        }
    });
    assert.equal((await lettura.disponibilita()).contatti[0].dettaglio.assegnato, false);
    assegnato = true;
    assert.equal((await lettura.disponibilita()).contatti[0].dettaglio.assegnato, true, 'assegnata dopo la risposta');
    await lettura.disponibilita();
    assert.deepEqual(letture, [['c1', 'c2'], ['c1']], 'l’assegnazione e il «Non disponibile» sono definitivi');
});

test('letture sovrapposte condividono la stessa lista di avvisi e gli stessi dettagli', async () => {
    const { risposta, consegna } = rispostaInSospeso();
    const interrogati = [];
    const lettura = letturaCon({ interrogati, avvisi: () => risposta, dettagli: () => [dettaglioContatto('c1', 'IN_ATTESA')] });

    const risultati = Promise.all([lettura.disponibilita(), lettura.disponibilita()]);
    consegna([richiedi('c1')]);
    await risultati;
    assert.equal(interrogati.filter(url => url === '/api/avvisi').length, 1);
    assert.equal(interrogati.filter(url => url.startsWith('/api/contatti-disponibilita')).length, 1);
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
    // I dettagli si leggono a blocchi di 200: il primo riesce, il secondo (da c200) no.
    const LETTI = 200;
    const contatti = Array.from({ length: 250 }, (_, i) => richiedi('c' + i));
    const lettura = letturaCon({
        avvisi: () => contatti,
        dettagli: ids => {
            if (ids.includes('c' + LETTI)) throw risorsaMancante(503);
            return ids.map(id => dettaglioContatto(id, 'IN_ATTESA'));
        }
    });

    const { contatti: letti, incompleta, inAttesa } = await lettura.disponibilita();

    assert.equal(incompleta, true);
    assert.equal(inAttesa, LETTI);
    assert.ok(letti.slice(0, LETTI).every(({ dettaglio, errore }) => dettaglio && !errore), 'i blocchi letti restano');
    assert.ok(letti.slice(LETTI).every(({ dettaglio, errore }) => !dettaglio && errore === 'temporaneo'),
        'il blocco fallito è temporaneo');
});
