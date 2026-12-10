/*
 * Archivio degli esiti del Banco: righe compatte con esito, comune, OPT e data dell'esito, pillole con i conteggi,
 * pannello «Esito» con il riepilogo letto dal server, «Successivo» anche oltre la pagina, lettura solo quando la scheda
 * è visibile e ritorno dal dettaglio con gli stessi filtri. Il DOM è quello minimo condiviso dai test dell'interfaccia.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import {
    ArchivioEsiti, corpoEsito, initArchivioEsiti, percorsoFinoAllEsito, rigaArchivio
} from '../../main/resources/static/js/archivio-esiti.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

class DialogFinto extends NodoFinto {
    open = false;
    style = { removeProperty() {}, setProperty() {} };
    show() { this.open = true; }
    showModal() { this.open = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

/** Documento finto: gli elementi si cercano nel body, la sessione resta in memoria. */
function installaDocumento(t) {
    const precedenti = ['document', 'sessionStorage'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]);
    const body = new NodoFinto('body');
    body.dataset = { utente: 'banco-1' };
    const ascoltatori = new Map();
    const memoria = new Map();
    const documento = {
        activeElement: body,
        body,
        createElement: tag => tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        querySelector: selettore => body.querySelector(selettore),
        getElementById: id => body.querySelector('#' + id),
        addEventListener: (nome, fn) => (ascoltatori.get(nome) ?? ascoltatori.set(nome, []).get(nome)).push(fn),
        dispatchEvent: evento => { for (const fn of ascoltatori.get(evento.type) ?? []) fn(evento); return true; }
    };
    const sessione = {
        getItem: chiave => memoria.get(chiave) ?? null,
        setItem: (chiave, valore) => memoria.set(chiave, String(valore))
    };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    Object.defineProperty(globalThis, 'sessionStorage', { value: sessione, configurable: true });
    t.after(() => {
        for (const [nome, descrittore] of precedenti) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    return { documento, memoria };
}

const attendi = async (giri = 10) => {
    for (let i = 0; i < giri; i++) await new Promise(resolve => setImmediate(resolve));
};

const voce = (n, stato = 'CONFERMATA', campi = {}) => ({
    richiesta: { id: 'r' + n, nomeMisura: 'Misura ' + n, stato, inviataIl: '2026-11-24T09:00:00Z' },
    optRichiedente: 'OPT sintetica 215 – Casandrino', comune: 'Napoli', esitoIl: '2026-12-03T16:10:00Z',
    statoPrimaAnnullamento: null, ...campi
});

const riepilogo = (n, campi = {}) => ({
    richiestaId: 'r' + n, nomeMisura: 'Misura ' + n, stato: 'CONFERMATA', comune: 'Napoli (NA)',
    tipoDestinatario: 'PERSONA', personeNucleo: null, optRichiedente: 'OPT sintetica 215 – Casandrino',
    inviataIl: '2026-11-24T09:00:00Z', esitoIl: '2026-12-03T16:10:00Z', giorniAllEsito: 9, erogatoriContattati: 2,
    erogatore: 'OPT sintetica 259 – Napoli',
    appuntamento: { dataOra: '2026-12-10T09:30:00Z', luogo: 'Sede OPT sintetica 259, via Toledo 112, Napoli', aDistanza: false },
    referente: { nome: 'Anna Russo', telefono: '081 555 0123' }, autore: null, motivo: null, statoPrimaAnnullamento: null,
    ...campi
});

const testoDi = nodo => nodo.textContent;

test('la riga dice misura, esito, comune, OPT e giorno dell’esito, con il pallino del colore dell’esito', t => {
    installaDocumento(t);
    const aperte = [];
    const riga = rigaArchivio(voce(1), pulsante => aperte.push(pulsante));
    const pulsante = riga.querySelector('.riga-compatta-apri');

    assert.equal(riga.dataset.richiestaId, 'r1');
    assert.equal(pulsante.querySelector('strong').textContent, 'Misura 1');
    assert.equal(pulsante.querySelector('.riga-sotto').textContent, 'Confermata · Napoli · OPT sintetica 215 – Casandrino');
    assert.equal(pulsante.querySelector('.riga-punto').dataset.punto, 'ok');
    const data = pulsante.querySelector('time');
    assert.equal(data.textContent, '3 dic 2026');
    assert.equal(data.dateTime, '2026-12-03T16:10:00Z');
    pulsante.dispatchEvent({ type: 'click' });
    assert.deepEqual(aperte, [pulsante]);
});

test('rifiutata in rosso, annullata in grigio; l’annullamento dopo la conferma e l’esito senza data si dicono', t => {
    installaDocumento(t);
    const punto = riga => riga.querySelector('.riga-punto').dataset.punto;
    assert.equal(punto(rigaArchivio(voce(1, 'RIFIUTATA'), () => {})), 'no');

    const annullata = rigaArchivio(voce(2, 'ANNULLATA', { statoPrimaAnnullamento: 'CONFERMATA', esitoIl: null }), () => {});
    assert.equal(punto(annullata), 'spento');
    assert.match(annullata.querySelector('.riga-sotto').textContent, /^Annullata dopo la conferma · /);
    assert.equal(annullata.querySelector('time'), null);
    assert.equal(annullata.querySelector('.riga-quando').textContent, 'Senza data');

    const primaDellaConferma = rigaArchivio(voce(3, 'ANNULLATA', { statoPrimaAnnullamento: 'PRESA_IN_CARICO' }), () => {});
    assert.match(primaDellaConferma.querySelector('.riga-sotto').textContent, /^Annullata · /);
    const senzaNomi = rigaArchivio(voce(4, 'RIFIUTATA', {
        optRichiedente: null, comune: null, richiesta: { ...voce(4).richiesta, stato: 'RIFIUTATA', nomeMisura: null }
    }), () => {});
    assert.equal(senzaNomi.querySelector('strong').textContent, 'Nome della misura non disponibile');
    assert.equal(senzaNomi.querySelector('.riga-sotto').textContent, 'Rifiutata');
});

test('il percorso dice dopo quanti giorni e con quanti erogatori, anche senza la data dell’esito', () => {
    assert.equal(percorsoFinoAllEsito({ giorniAllEsito: 9, erogatoriContattati: 2 }),
        'Dopo 9 giorni dall’invio, con 2 erogatori contattati.');
    assert.equal(percorsoFinoAllEsito({ giorniAllEsito: 1, erogatoriContattati: 1 }),
        'Il giorno dopo l’invio, con 1 erogatore contattato.');
    assert.equal(percorsoFinoAllEsito({ giorniAllEsito: 0, erogatoriContattati: 0 }),
        'Lo stesso giorno dell’invio, senza erogatori contattati.');
    assert.equal(percorsoFinoAllEsito({ giorniAllEsito: null, erogatoriContattati: 3 }), 'Con 3 erogatori contattati.');
});

test('il pannello della confermata mostra fatti, esito con il percorso, appuntamento, erogatore e referente', t => {
    installaDocumento(t);
    const blocchi = corpoEsito(riepilogo(1));
    assert.deepEqual(blocchi.map(blocco => blocco.className),
        ['pannello-fatti', 'pannello-esito', 'pannello-sezione', 'pannello-appuntamento', 'pannello-dati']);
    const [fatti, esito, sezione, appuntamento, dati] = blocchi;
    assert.deepEqual(fatti.children.map(testoDi), ['Napoli (NA)', 'OPT sintetica 215 – Casandrino', 'Persona']);
    assert.equal(esito.dataset.tono, 'ok');
    assert.equal(esito.querySelector('.pannello-esito-titolo').textContent, 'Confermata il 3 dic 2026 alle 17:10');
    assert.equal(esito.querySelector('.pannello-esito-testo').textContent,
        'Dopo 9 giorni dall’invio, con 2 erogatori contattati.');
    assert.equal(sezione.textContent, 'Appuntamento');
    assert.equal(appuntamento.querySelector('.pannello-giorno').textContent, '10');
    assert.equal(appuntamento.querySelector('strong').textContent, 'giovedì 10 dic 2026, 10:30');
    assert.match(appuntamento.textContent, /via Toledo 112/);
    assert.deepEqual(dati.children.map(testoDi),
        ['ErogatoreOPT sintetica 259 – Napoli', 'ReferenteAnna Russo · 081 555 0123']);
});

test('la rifiutata non ha appuntamento; a distanza il luogo dice «A distanza»; l’annullata è come nell’avviso', t => {
    installaDocumento(t);
    const rifiutata = corpoEsito(riepilogo(1, {
        stato: 'RIFIUTATA', appuntamento: null, referente: null, erogatore: null, tipoDestinatario: 'NUCLEO', personeNucleo: 3
    }));
    assert.deepEqual(rifiutata.map(blocco => blocco.className), ['pannello-fatti', 'pannello-esito', 'pannello-dati']);
    assert.equal(rifiutata[0].children.at(-1).textContent, 'Nucleo familiare, 3 persone');
    assert.equal(rifiutata[1].dataset.tono, 'no');
    assert.equal(rifiutata[1].querySelector('.pannello-esito-titolo').textContent, 'Rifiutata il 3 dic 2026 alle 17:10');
    assert.equal(rifiutata[2].children.length, 0);

    const distanza = corpoEsito(riepilogo(2, { appuntamento: { dataOra: '2026-12-10T09:30:00Z', luogo: null, aDistanza: true } }));
    assert.match(distanza[3].textContent, /A distanza/);

    const annullata = corpoEsito(riepilogo(3, {
        stato: 'ANNULLATA', autore: 'BANCO', motivo: 'Doppione', statoPrimaAnnullamento: 'PRESA_IN_CARICO', tappa: 1, appuntamento: null
    }));
    assert.equal(annullata[1].querySelector('.pannello-esito-titolo').textContent, 'Annullata dal Banco il 3 dic alle 17:10');
    assert.equal(annullata[1].querySelector('.pannello-esito-testo').textContent, '«Doppione»');
    assert.ok(annullata.some(blocco => blocco.className === 'pannello-tappe'), 'fin dove era arrivata');
});

/** Server simulato: pagine da 2 voci, conteggi fissi, riepiloghi per richiesta con errori o risposte a scelta. */
function server(voci, { errori = {}, riepiloghi = {} } = {}) {
    const chiamate = [];
    const leggi = async url => {
        chiamate.push(url);
        if (url.startsWith('/api/richieste/archivio?')) {
            const parametri = new URLSearchParams(url.split('?')[1]);
            const pagina = Number(parametri.get('pagina'));
            const esito = parametri.get('esito');
            const trovate = esito ? voci.filter(({ richiesta }) => richiesta.stato.toLowerCase() === esito) : voci;
            return {
                elementi: trovate.slice(pagina * 2, pagina * 2 + 2), pagina, dimensione: 2, totale: trovate.length,
                conteggi: { tutti: 4864, confermate: 3920, rifiutate: 611, annullate: 333 }
            };
        }
        const chiesto = url.match(/^\/api\/richieste\/r(\d+)\/esito$/);
        if (chiesto) {
            const errore = errori['r' + chiesto[1]];
            if (errore) throw errore();
            return riepiloghi['r' + chiesto[1]]?.() ?? riepilogo(chiesto[1]);
        }
        throw new Error('Indirizzo inatteso: ' + url);
    };
    return { leggi, chiamate };
}

function costruisci(t, voci, opzioni = {}) {
    const { documento } = installaDocumento(t);
    const vista = new NodoFinto('div', { id: 'richieste-view-archivio' });
    const contenitore = new NodoFinto('div', { id: 'archivio-esiti' });
    vista.append(contenitore);
    documento.body.append(vista);
    const finto = opzioni.leggi ? { leggi: opzioni.leggi, chiamate: [] } : server(voci, opzioni);
    const finestra = { matchMedia: () => ({ matches: true, addEventListener() {} }) };
    const archivio = new ArchivioEsiti(contenitore, { ospite: vista, leggi: finto.leggi, documento, finestra });
    return { vista, contenitore, archivio, ...finto };
}

const righe = contenitore => contenitore.querySelectorAll('.riga-compatta-apri');
const pillola = (contenitore, testo) => contenitore.querySelectorAll('.list-pill')
    .find(pulsante => pulsante.textContent.startsWith(testo));
const pannelloDi = vista => vista.querySelector('.pannello-laterale');

test('le pillole mostrano i conteggi di ogni esito e la pillola scelta diventa il filtro chiesto al server', async t => {
    const { contenitore, archivio, chiamate } = costruisci(t, [voce(1), voce(2, 'RIFIUTATA')]);
    await archivio.carica();
    assert.equal(contenitore.querySelector('input').placeholder, 'Misura, comune o OPT');
    assert.deepEqual(contenitore.querySelectorAll('.list-pill').map(testoDi),
        ['Tutti4864', 'Confermate3920', 'Rifiutate611', 'Annullate333']);
    assert.equal(new URLSearchParams(chiamate[0].split('?')[1]).get('ordine'), 'recenti', 'dal più recente');

    await pillola(contenitore, 'Rifiutate').dispatch('click');
    await attendi();
    assert.equal(new URLSearchParams(chiamate.at(-1).split('?')[1]).get('esito'), 'rifiutata');
    assert.equal(pillola(contenitore, 'Rifiutate').getAttribute('aria-pressed'), 'true');
});

test('una riga apre il pannello «Esito»: subito la misura, poi il riepilogo, che resta in memoria', async t => {
    const { vista, contenitore, archivio, chiamate } = costruisci(t, [voce(1), voce(2)]);
    await archivio.carica();
    const [prima] = righe(contenitore);
    prima.dispatchEvent({ type: 'click' });
    const pannello = pannelloDi(vista);
    assert.ok(pannello.open);
    assert.ok(vista.classList.contains('con-pannello'), 'sullo schermo largo il pannello affianca l’elenco');
    assert.equal(pannello.querySelector('.pannello-etichetta').textContent, 'Esito');
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 1');
    assert.equal(prima.getAttribute('aria-current'), 'true');
    assert.match(pannello.querySelector('.pannello-contenuto').textContent, /Caricamento del dettaglio/);

    await attendi();
    assert.equal(pannello.querySelector('.pannello-esito-titolo').textContent, 'Confermata il 3 dic 2026 alle 17:10');
    assert.equal(pannello.querySelector('.pannello-piede a').href, '/richieste/r1?da=archivio');

    pannello.close();
    assert.equal(prima.getAttribute('aria-current'), null);
    await prima.dispatch('click');
    assert.match(pannello.querySelector('.pannello-esito-titolo').textContent, /^Confermata/, 'il riepilogo noto compare subito');
    assert.equal(chiamate.filter(chiamata => chiamata.endsWith('/esito')).length, 1);
});

test('una riga che cambia esito rilegge il riepilogo, anche col pannello aperto; un esito invariato si riusa', async t => {
    const voci = [voce(1), voce(2)];
    const riepiloghi = {};
    const { vista, contenitore, archivio, chiamate } = costruisci(t, voci, { riepiloghi });
    const titolo = () => pannelloDi(vista).querySelector('.pannello-esito-titolo').textContent;
    const letture = id => chiamate.filter(chiamata => chiamata === '/api/richieste/' + id + '/esito').length;
    const annullataDopo = (n, esitoIl) => {
        voci[n - 1] = voce(n, 'ANNULLATA', { statoPrimaAnnullamento: 'CONFERMATA', esitoIl });
        riepiloghi['r' + n] = () => riepilogo(n, {
            stato: 'ANNULLATA', autore: 'BANCO', motivo: 'Doppione', statoPrimaAnnullamento: 'CONFERMATA', tappa: 3, esitoIl,
            appuntamento: null
        });
    };
    await archivio.carica();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    assert.match(titolo(), /^Confermata/);

    // Pannello chiuso: la richiesta si annulla dopo la conferma, l'archivio si rilegge e la riga si riapre.
    pannelloDi(vista).close();
    annullataDopo(1, '2026-12-05T10:00:00Z');
    await archivio.carica();
    assert.match(contenitore.textContent, /Annullata dopo la conferma/);
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    assert.match(titolo(), /^Annullata/, 'il pannello non mostra più la conferma con l’appuntamento');
    assert.equal(letture('r1'), 2);

    // Pannello aperto sulla seconda riga: l'aggiornamento che la cambia aggiorna anche il pannello.
    await righe(contenitore)[1].dispatch('click');
    await attendi();
    assert.match(titolo(), /^Confermata/);
    annullataDopo(2, '2026-12-05T11:00:00Z');
    await archivio.carica();
    await attendi();
    assert.ok(pannelloDi(vista).open);
    assert.match(titolo(), /^Annullata/);
    assert.equal(letture('r2'), 2);

    // Esiti invariati: nessuna nuova lettura.
    await archivio.carica();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    assert.match(titolo(), /^Annullata/);
    assert.deepEqual([letture('r1'), letture('r2')], [2, 2]);
});

const ANNULLATA_DOPO_CONFERMA = {
    stato: 'ANNULLATA', autore: 'BANCO', motivo: 'Doppione', statoPrimaAnnullamento: 'CONFERMATA', tappa: 3,
    esitoIl: '2026-12-05T10:00:00Z', appuntamento: null
};

test('la rilettura per l’esito cambiato non condivide la lettura in volo, che arrivando dopo non la sovrascrive', async t => {
    const voci = [voce(1)];
    const rete = [];
    const inVolo = new Map();
    // Come api() di area-client.js: una GET uguale a una in corso ne riceve il risultato, salvo condividi: false.
    const leggi = (url, { condividi = true } = {}) => {
        if (url.startsWith('/api/richieste/archivio?')) {
            return Promise.resolve({
                elementi: voci.slice(), pagina: 0, dimensione: 2, totale: voci.length,
                conteggi: { tutti: 1, confermate: 0, rifiutate: 0, annullate: 1 }
            });
        }
        if (condividi && inVolo.has(url)) return inVolo.get(url).promessa;
        const lettura = {};
        lettura.promessa = new Promise(risolvi => {
            lettura.rispondi = dati => {
                if (inVolo.get(url) === lettura) inVolo.delete(url);
                risolvi(dati);
            };
        });
        if (condividi) inVolo.set(url, lettura);
        rete.push(lettura);
        return lettura.promessa;
    };
    const { vista, contenitore, archivio } = costruisci(t, voci, { leggi });
    const titolo = () => pannelloDi(vista).querySelector('.pannello-esito-titolo')?.textContent;
    await archivio.carica();
    await righe(contenitore)[0].dispatch('click');
    assert.equal(rete.length, 1, 'la lettura della conferma è in volo');

    voci[0] = voce(1, 'ANNULLATA', { statoPrimaAnnullamento: 'CONFERMATA', esitoIl: ANNULLATA_DOPO_CONFERMA.esitoIl });
    await archivio.carica();
    assert.equal(rete.length, 2, 'la rilettura va al server invece di aspettare la lettura in volo');

    rete[1].rispondi(riepilogo(1, ANNULLATA_DOPO_CONFERMA));
    await attendi();
    assert.match(titolo(), /^Annullata/);
    rete[0].rispondi(riepilogo(1));
    await attendi();
    assert.match(titolo(), /^Annullata/, 'la conferma arrivata dopo non sovrascrive l’annullamento');

    pannelloDi(vista).close();
    await righe(contenitore)[0].dispatch('click');
    assert.match(titolo(), /^Annullata/, 'in memoria resta l’annullamento');
    assert.equal(rete.length, 2);
});

test('con il filtro «Confermate», la richiesta annullata esce dall’elenco e il pannello aperto si aggiorna', async t => {
    const voci = [voce(1)];
    const riepiloghi = {};
    const { vista, contenitore, archivio, chiamate } = costruisci(t, voci, { riepiloghi });
    const titolo = () => pannelloDi(vista).querySelector('.pannello-esito-titolo')?.textContent;
    await archivio.carica();
    await pillola(contenitore, 'Confermate').dispatch('click');
    await attendi();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    assert.match(titolo(), /^Confermata/);

    voci[0] = voce(1, 'ANNULLATA', { statoPrimaAnnullamento: 'CONFERMATA', esitoIl: ANNULLATA_DOPO_CONFERMA.esitoIl });
    riepiloghi.r1 = () => riepilogo(1, ANNULLATA_DOPO_CONFERMA);
    await archivio.carica();
    await attendi();
    const ultimaPagina = chiamate.filter(chiamata => chiamata.startsWith('/api/richieste/archivio?')).at(-1);
    assert.equal(new URLSearchParams(ultimaPagina.split('?')[1]).get('esito'), 'confermata', 'il filtro è ancora attivo');
    assert.equal(righe(contenitore).length, 0, 'la richiesta annullata non è più fra le confermate');
    assert.ok(pannelloDi(vista).open);
    assert.match(titolo(), /^Annullata/, 'il pannello non resta sulla conferma con l’appuntamento');
    assert.equal(chiamate.filter(chiamata => chiamata === '/api/richieste/r1/esito').length, 2);
    assert.equal(pannelloDi(vista).querySelector('.pannello-piede button').disabled, true, 'nessun successivo fuori elenco');
});

test('se l’annullamento svuota l’ultima pagina delle confermate, l’elenco torna indietro e il pannello si aggiorna', async t => {
    const voci = [voce(1), voce(2), voce(3)];
    const riepiloghi = {};
    const { vista, contenitore, archivio, chiamate } = costruisci(t, voci, { riepiloghi });
    const pannello = () => pannelloDi(vista);
    const titolo = () => pannello().querySelector('.pannello-esito-titolo')?.textContent;
    const successivo = () => pannello().querySelector('.pannello-piede button');
    const pagine = () => chiamate.filter(chiamata => chiamata.startsWith('/api/richieste/archivio?'))
        .map(chiamata => new URLSearchParams(chiamata.split('?')[1]));
    await archivio.carica();
    await pillola(contenitore, 'Confermate').dispatch('click');
    await attendi();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    await successivo().dispatch('click');
    await attendi();
    await successivo().dispatch('click');
    await attendi();
    assert.equal(pagine().at(-1).get('pagina'), '1', 'la terza confermata è sola nella seconda pagina');
    assert.equal(pannello().querySelector('.pannello-titolo').textContent, 'Misura 3');
    assert.match(titolo(), /^Confermata/);
    const letture = () => chiamate.filter(chiamata => chiamata === '/api/richieste/r3/esito').length;
    assert.equal(letture(), 1);

    voci[2] = voce(3, 'ANNULLATA', { statoPrimaAnnullamento: 'CONFERMATA', esitoIl: ANNULLATA_DOPO_CONFERMA.esitoIl });
    riepiloghi.r3 = () => riepilogo(3, ANNULLATA_DOPO_CONFERMA);
    await archivio.carica();
    await attendi();
    assert.deepEqual(pagine().slice(-2).map(parametri => parametri.get('pagina')), ['1', '0'],
        'la seconda pagina è vuota e l’elenco torna da solo alla prima');
    assert.equal(pagine().at(-1).get('esito'), 'confermata');
    assert.deepEqual(righe(contenitore).map(riga => riga.querySelector('strong').textContent), ['Misura 1', 'Misura 2']);
    assert.ok(pannello().open);
    assert.equal(letture(), 2, 'il ritorno automatico non è un passaggio di pagina scelto: la richiesta si rilegge');
    assert.match(titolo(), /^Annullata/, 'il pannello non resta sulla conferma con l’appuntamento');
    assert.equal(pannello().querySelector('.pannello-appuntamento'), null);
    assert.equal(successivo().disabled, true, 'nessun successivo fuori elenco');
});

test('«Successivo» segue l’elenco riletto: si attiva per un esito arrivato dopo e si spegne se quello dopo sparisce', async t => {
    const voci = [voce(1)];
    const { vista, contenitore, archivio } = costruisci(t, voci);
    await archivio.carica();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    const pannello = pannelloDi(vista);
    const [apri, successivo] = pannello.querySelector('.pannello-piede').children;
    assert.equal(successivo.disabled, true, 'l’unico esito non ha un successivo');

    voci.push(voce(2));
    await archivio.carica();
    await attendi();
    assert.equal(righe(contenitore).length, 2);
    assert.equal(pannello.querySelector('.pannello-piede').children[1], successivo, 'il piede non si rifà');
    assert.equal(successivo.disabled, false, 'l’esito arrivato dopo si raggiunge con «Successivo»');
    assert.equal(righe(contenitore)[0].getAttribute('aria-current'), 'true');

    successivo.focus();
    voci.pop();
    await archivio.carica();
    await attendi();
    assert.equal(successivo.disabled, true, 'l’esito che seguiva non c’è più');
    assert.equal(globalThis.document.activeElement, apri, 'il fuoco non resta su un pulsante spento');

    voci.push(voce(2));
    await archivio.carica();
    await attendi();
    successivo.focus();
    await successivo.dispatch('click');
    await attendi();
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 2');
});

test('«Successivo» apre la riga seguente, passa alla pagina dopo e si ferma sull’ultimo esito', async t => {
    const { vista, contenitore, archivio, chiamate } = costruisci(t, [voce(1), voce(2), voce(3)]);
    await archivio.carica();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    const pannello = pannelloDi(vista);
    const successivo = () => pannello.querySelector('.pannello-piede button');

    await successivo().dispatch('click');
    await attendi();
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 2');
    await successivo().dispatch('click');
    await attendi();
    assert.ok(chiamate.some(chiamata => chiamata.includes('pagina=1')));
    assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 3');
    assert.equal(righe(contenitore)[0].getAttribute('aria-current'), 'true');
    assert.equal(successivo().disabled, true, 'dopo l’ultimo esito non c’è altro da aprire');
});

/** Server che trattiene la seconda pagina finché il test non la lascia arrivare. */
function conSecondaPaginaInRitardo(voci) {
    const finto = server(voci);
    let lascia = () => {};
    const leggi = (url, opzioni) => {
        if (!url.startsWith('/api/richieste/archivio?') || !url.includes('pagina=1')) return finto.leggi(url, opzioni);
        return new Promise(resolve => { lascia = () => resolve(finto.leggi(url, opzioni)); });
    };
    return { leggi, lasciaArrivare: async () => { lascia(); await attendi(); } };
}

test('se il pannello si chiude mentre «Successivo» aspetta la pagina dopo, l’arrivo della pagina non lo riapre', async t => {
    // Nel browser close() spegne subito «open» e consegna l'evento «close» più tardi: la pagina può arrivare in mezzo.
    for (const eventoInRitardo of [false, true]) {
        const ritardo = conSecondaPaginaInRitardo([voce(1), voce(2), voce(3)]);
        const { vista, contenitore, archivio } = costruisci(t, [], { leggi: ritardo.leggi });
        await archivio.carica();
        await righe(contenitore)[1].dispatch('click');
        await attendi();
        const pannello = pannelloDi(vista);
        assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura 2');
        let emettiChiusura = () => {};
        if (eventoInRitardo) {
            pannello.close = function () {
                if (!this.open) return;
                this.open = false;
                emettiChiusura = () => this.dispatchEvent({ type: 'close' });
            };
        }

        // Il clic resta in attesa della pagina dopo: non si aspetta.
        void pannello.querySelector('.pannello-piede button').dispatch('click');
        await attendi();
        await pannello.querySelector('.pannello-chiudi').dispatch('click');
        assert.equal(pannello.open, false);
        await ritardo.lasciaArrivare();
        emettiChiusura();
        await attendi();
        assert.deepEqual(righe(contenitore).map(riga => riga.querySelector('strong').textContent), ['Misura 3'],
            'l’elenco completa il passaggio alla pagina dopo');
        assert.equal(pannello.open, false, eventoInRitardo ? 'resta chiuso anche prima dell’evento «close»' : 'resta chiuso');
        assert.equal(righe(contenitore)[0].getAttribute('aria-current'), null);
    }
});

test('se durante l’attesa si apre un’altra richiesta, o si chiude e si riapre la stessa, la pagina dopo non la sostituisce', async t => {
    for (const riga of [0, 1]) {
        const ritardo = conSecondaPaginaInRitardo([voce(1), voce(2), voce(3)]);
        const { vista, contenitore, archivio } = costruisci(t, [], { leggi: ritardo.leggi });
        await archivio.carica();
        await righe(contenitore)[1].dispatch('click');
        await attendi();
        const pannello = pannelloDi(vista);
        const pulsanti = righe(contenitore);

        void pannello.querySelector('.pannello-piede button').dispatch('click');
        await attendi();
        if (riga === 1) await pannello.querySelector('.pannello-chiudi').dispatch('click');
        await pulsanti[riga].dispatch('click');
        await attendi();
        await ritardo.lasciaArrivare();
        assert.ok(pannello.open);
        assert.equal(pannello.querySelector('.pannello-titolo').textContent, 'Misura ' + (riga + 1),
            riga === 0 ? 'resta la richiesta scelta durante l’attesa' : 'resta la richiesta riaperta');
    }
});

test('un riepilogo negato non si riprova; uno non arrivato offre «Riprova»', async t => {
    const ostacoli = { r1: () => Object.assign(new Error('In corso'), { stato: 409 }) };
    ostacoli.r2 = () => Object.assign(new Error('Non disponibile'), { stato: 503 });
    const { vista, contenitore, archivio, chiamate } = costruisci(t, [voce(1), voce(2)], { errori: ostacoli });
    t.mock.method(console, 'error', () => {});
    t.mock.method(console, 'warn', () => {});
    await archivio.carica();
    await righe(contenitore)[0].dispatch('click');
    await attendi();
    const contenuto = () => pannelloDi(vista).querySelector('.pannello-contenuto');
    assert.match(contenuto().textContent, /non è consultabile/);
    assert.equal(contenuto().querySelector('button'), null);

    await righe(contenitore)[1].dispatch('click');
    await attendi();
    assert.match(contenuto().textContent, /Dettaglio non disponibile/);
    delete ostacoli.r2;
    await contenuto().querySelector('button').dispatch('click');
    await attendi();
    assert.match(pannelloDi(vista).querySelector('.pannello-esito-titolo').textContent, /^Confermata/);
    assert.equal(chiamate.filter(chiamata => chiamata === '/api/richieste/r2/esito').length, 2);
});

/** Scheda dell'archivio dentro la sezione Richieste, nascosta finché il test non la mostra. */
function scheda(t) {
    const ambiente = installaDocumento(t);
    const nodi = {
        sezione: new NodoFinto('section', { id: 'richieste' }),
        vista: Object.assign(new NodoFinto('div', { id: 'richieste-view-archivio' }), { hidden: true }),
        box: new NodoFinto('div', { id: 'archivio-esiti' })
    };
    nodi.vista.append(nodi.box);
    nodi.sezione.append(nodi.vista);
    ambiente.documento.body.append(nodi.sezione);
    const chieste = [];
    const leggi = async url => {
        chieste.push(new URL(url, 'http://picus').searchParams);
        return { elementi: [voce(1)], pagina: 0, dimensione: 20, totale: 1, conteggi: { tutti: 1, confermate: 1, rifiutate: 0, annullate: 0 } };
    };
    return { ...ambiente, nodi, chieste, leggi };
}

test('l’archivio si legge solo quando la scheda diventa visibile, poi a ogni segnale sulle richieste', async t => {
    const { documento, nodi, chieste, leggi } = scheda(t);
    const iscrizioni = [];
    const segui = (argomenti, aggiorna) => iscrizioni.push({ argomenti, aggiorna });

    assert.equal(initArchivioEsiti({ documento, leggi, segui }), undefined);
    assert.equal(chieste.length, 0, 'scheda nascosta: nessuna lettura');
    assert.deepEqual(iscrizioni.map(({ argomenti }) => argomenti), ['richieste']);
    const [{ aggiorna }] = iscrizioni;
    await aggiorna();
    assert.equal(chieste.length, 0, 'mai letto: il segnale aspetta la prima apertura');

    nodi.vista.hidden = false;
    pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: nodi.vista }, documento);
    await attendi();
    assert.equal(chieste.length, 1);

    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: nodi.sezione }, documento);
    await attendi();
    assert.equal(chieste.length, 1, 'la scheda già letta non si rilegge a ogni cambio di sezione');

    await aggiorna();
    assert.equal(chieste.length, 2, 'sullo schermo si rilegge subito');
    assert.equal(chieste[1].get('pagina'), chieste[0].get('pagina'));

    nodi.vista.hidden = true;
    await aggiorna();
    assert.equal(chieste.length, 2, 'nascosto non si rilegge...');
    nodi.vista.hidden = false;
    pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: nodi.vista }, documento);
    await attendi();
    assert.equal(chieste.length, 3, '...ma al ritorno sì');
});

test('esito e periodo diventano parametri e restano nella sessione per il ritorno dal dettaglio', async t => {
    const { documento, nodi, chieste, leggi, memoria } = scheda(t);
    nodi.vista.hidden = false;
    await initArchivioEsiti({ documento, leggi });

    const { box } = nodi;
    await pillola(box, 'Annullate').dispatch('click');
    const [dal, al] = ['dal', 'al'].map(chiave => box.querySelector(`input[data-filter="${chiave}"]`));
    dal.value = '2030-03-01';
    await dal.dispatch('change');
    al.value = '2030-03-31';
    await al.dispatch('change');

    const ultimi = chieste.at(-1);
    assert.equal(ultimi.get('esito'), 'annullata');
    assert.equal(ultimi.get('dal'), '2030-03-01');
    assert.equal(ultimi.get('al'), '2030-03-31');
    assert.equal(ultimi.get('pagina'), '0');

    const salvato = JSON.parse(memoria.get('picus.lista.banco-1.archivio-esiti'));
    assert.deepEqual(salvato.date, { dal: '2030-03-01', al: '2030-03-31' });
    assert.equal(salvato.filtri.esito, 'annullata');

    // Al ritorno dal dettaglio la scheda si ricostruisce con gli stessi filtri.
    const ritorno = scheda(t);
    ritorno.memoria.set('picus.lista.banco-1.archivio-esiti', JSON.stringify(salvato));
    ritorno.nodi.vista.hidden = false;
    await initArchivioEsiti({ documento: ritorno.documento, leggi: ritorno.leggi });
    const riletti = ritorno.chieste.at(-1);
    assert.equal(riletti.get('esito'), 'annullata');
    assert.equal(riletti.get('dal'), '2030-03-01');
    assert.equal(pillola(ritorno.nodi.box, 'Annullate').getAttribute('aria-pressed'), 'true');
});

test('senza la scheda nella pagina l’archivio non parte', t => {
    const { documento } = installaDocumento(t);
    assert.equal(initArchivioEsiti({ documento, leggi: () => assert.fail('nessuna lettura') }), undefined);
});
